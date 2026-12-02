use std::collections::{HashMap, HashSet};

use reqwest::header::HeaderMap;
use serde::Deserialize;
use url::Url;

use crate::auth::region_to_shard;
use crate::cache::LocalCache;
use crate::error::MyValError;
use crate::models::assets::{MapInfo, SeasonInfo};
use crate::models::auth::RiotSession;
use crate::models::career::{
    AccountPenalty, AgentPerformanceStat, CareerSnapshot, CompetitiveMatchUpdate,
    ContractProgressSnapshot, MapPerformanceStat, MatchDetailSnapshot, MatchHistoryItem,
    MatchPartyBadge, MatchWeaponStat, MissionProgress, PlayerDuelRecord, PlayerProfileSnapshot,
    ReplayPlayerSnapshot, RoundKillEvent, RoundReplayData, ScoreboardPlayer,
};
use crate::pd::{
    build_rank_info, fetch_names_batched, fetch_player_mmr_ext, fetch_recent_match_ids_ext,
    pd_base, resolve_current_act_info,
};
use crate::rate_limit::RateLimiter;

pub const PLAYER_PROFILE_CACHE_TTL_SECS: i64 = 5 * 60;

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawCompUpdatesResp {
    #[serde(deserialize_with = "null_to_default")]
    pub matches: Vec<RawCompUpdateEntry>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawCompUpdateEntry {
    #[serde(rename = "MatchID", deserialize_with = "null_to_default")]
    pub match_id: String,
    #[serde(rename = "MapID", deserialize_with = "null_to_default")]
    pub map_id: String,
    pub match_start_time: i64,
    pub tier_after_update: i32,
    pub tier_before_update: i32,
    pub ranked_rating_after_update: i32,
    pub ranked_rating_earned: i32,
    #[serde(deserialize_with = "null_to_default")]
    pub competitive_movement: String,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawMatchDetailResp {
    pub match_info: RawMatchInfo,
    #[serde(deserialize_with = "null_to_default")]
    pub players: Vec<RawMatchPlayer>,
    #[serde(deserialize_with = "null_to_default")]
    pub teams: Vec<RawMatchTeam>,
    #[serde(deserialize_with = "null_to_default")]
    pub round_results: Vec<RawRoundResult>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawMatchInfo {
    #[serde(deserialize_with = "null_to_default")]
    pub match_id: String,
    #[serde(deserialize_with = "null_to_default")]
    pub map_id: String,
    pub game_length_millis: i64,
    pub game_start_millis: i64,
    #[serde(rename = "queueID", deserialize_with = "null_to_default")]
    pub queue_id: String,
    #[serde(deserialize_with = "null_to_default")]
    pub provisioning_flow: String,
    pub is_ranked: Option<bool>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawMatchPlayer {
    pub subject: String,
    pub game_name: String,
    pub tag_line: String,
    pub team_id: String,
    pub party_id: String,
    pub character_id: String,
    pub competitive_tier: i32,
    pub player_card: String,
    pub player_title: String,
    pub account_level: i32,
    pub stats: Option<RawPlayerStats>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawMatchPartyResp {
    pub match_info: RawMatchInfo,
    pub players: Vec<RawMatchPartyPlayer>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawMatchPartyPlayer {
    pub subject: String,
    pub party_id: String,
}

pub fn is_valid_riot_party_id(party_id: &str) -> bool {
    let clean = party_id.trim();
    !clean.is_empty() && !clean.chars().all(|c| c == '0' || c == '-')
}

pub fn build_cached_match_party_map<'a, I>(queue_id: &str, players: I) -> crate::cache::CachedMatchPartyMap
where
    I: IntoIterator<Item = (&'a str, &'a str)>,
{
    let q = queue_id.trim().to_lowercase();
    let mut player_parties = HashMap::new();
    if !q.eq_ignore_ascii_case("deathmatch") && !q.eq_ignore_ascii_case("custom") {
        for (subject, party_id) in players {
            let sub = subject.trim().to_lowercase();
            let pid = party_id.trim().to_lowercase();
            if !sub.is_empty() && is_valid_riot_party_id(&pid) {
                player_parties.insert(sub, pid);
            }
        }
    }
    crate::cache::CachedMatchPartyMap {
        queue_id: q,
        player_parties,
    }
}

pub async fn fetch_match_party_map(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    shard: &str,
    headers: &HeaderMap,
    match_id: &str,
) -> Option<crate::cache::CachedMatchPartyMap> {
    if let Some(cached) = cache.get_cached_match_party_map(match_id) {
        return Some(cached);
    }
    let url = format!("{}/match-details/v1/matches/{match_id}", pd_base(shard));
    let raw: RawMatchPartyResp = limiter
        .request_json(|| http.get(&url).headers(headers.clone()))
        .await
        .ok()?;
    let effective_q = resolve_match_queue_id(&raw.match_info);
    let party_map = build_cached_match_party_map(
        &effective_q,
        raw.players
            .iter()
            .map(|p| (p.subject.as_str(), p.party_id.as_str())),
    );
    let _ = cache.put_cached_match_party_map(match_id, &party_map);
    Some(party_map)
}

fn resolve_match_queue_id(info: &RawMatchInfo) -> String {
    let q = info.queue_id.trim();
    if info.provisioning_flow.eq_ignore_ascii_case("CustomGame") || q.eq_ignore_ascii_case("custom") {
        "custom".to_string()
    } else if q.is_empty() {
        if info.is_ranked == Some(false) {
            "custom".to_string()
        } else {
            "competitive".to_string()
        }
    } else {
        q.to_string()
    }
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawPlayerStats {
    pub score: i32,
    pub rounds_played: i32,
    pub kills: i32,
    pub deaths: i32,
    pub assists: i32,
    pub ability_casts: Option<RawAbilityCasts>,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawAbilityCasts {
    pub grenade_casts: i32,
    pub ability1_casts: i32,
    pub ability2_casts: i32,
    pub ultimate_casts: i32,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawMatchTeam {
    pub team_id: String,
    pub won: bool,
    pub rounds_won: i32,
}

fn null_to_default<'de, D, T>(deserializer: D) -> Result<T, D::Error>
where
    T: Default + Deserialize<'de>,
    D: serde::Deserializer<'de>,
{
    Ok(Option::<T>::deserialize(deserializer)?.unwrap_or_default())
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawRoundResult {
    pub round_num: u32,
    #[serde(deserialize_with = "null_to_default")]
    pub round_result: String,
    #[serde(deserialize_with = "null_to_default")]
    pub round_ceremony: String,
    #[serde(deserialize_with = "null_to_default")]
    pub winning_team: String,
    pub plant_round_time: i64,
    #[serde(deserialize_with = "null_to_default")]
    pub plant_site: String,
    #[serde(deserialize_with = "null_to_default")]
    pub bomb_planter: String,
    pub plant_location: Option<RawGameCoords>,
    #[serde(deserialize_with = "null_to_default")]
    pub plant_player_locations: Vec<RawPlayerLocation>,
    pub defuse_round_time: i64,
    #[serde(deserialize_with = "null_to_default")]
    pub bomb_defuser: String,
    pub defuse_location: Option<RawGameCoords>,
    #[serde(deserialize_with = "null_to_default")]
    pub defuse_player_locations: Vec<RawPlayerLocation>,
    #[serde(deserialize_with = "null_to_default")]
    pub player_stats: Vec<RawRoundPlayerStat>,
}

#[derive(Debug, Clone, Copy, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawGameCoords {
    pub x: f64,
    pub y: f64,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawRoundPlayerStat {
    #[serde(deserialize_with = "null_to_default")]
    pub subject: String,
    pub score: i32,
    #[serde(deserialize_with = "null_to_default")]
    pub damage: Vec<RawRoundDamage>,
    #[serde(deserialize_with = "null_to_default")]
    pub kills: Vec<RawRoundKill>,
    pub economy: Option<RawRoundEconomy>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawRoundEconomy {
    pub loadout_value: i32,
    #[serde(deserialize_with = "null_to_default")]
    pub weapon: String,
    #[serde(deserialize_with = "null_to_default")]
    pub armor: String,
    pub remaining: i32,
    pub spent: i32,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawRoundDamage {
    #[serde(deserialize_with = "null_to_default")]
    pub receiver: String,
    pub damage: i32,
    pub headshots: i32,
    pub bodyshots: i32,
    pub legshots: i32,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawRoundKill {
    pub round_time: i64,
    #[serde(deserialize_with = "null_to_default")]
    pub killer: String,
    #[serde(deserialize_with = "null_to_default")]
    pub victim: String,
    #[serde(deserialize_with = "null_to_default")]
    pub assistants: Vec<String>,
    #[serde(deserialize_with = "null_to_default")]
    pub victim_location: RawGameCoords,
    #[serde(deserialize_with = "null_to_default")]
    pub player_locations: Vec<RawPlayerLocation>,
    #[serde(deserialize_with = "null_to_default")]
    pub finishing_damage: RawFinishingDamage,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawPlayerLocation {
    #[serde(deserialize_with = "null_to_default")]
    pub subject: String,
    pub view_radians: f64,
    #[serde(deserialize_with = "null_to_default")]
    pub location: RawGameCoords,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawFinishingDamage {
    pub damage_type: String,
    pub damage_item: String,
}

fn resolve_finishing_weapon(
    cache: &LocalCache,
    finishing: &RawFinishingDamage,
    killer_agent: Option<&crate::models::assets::Agent>,
) -> (String, Option<String>) {
    let item = finishing.damage_item.trim();
    if let Some(w) = cache.lookup_weapon(item) {
        let icon = w.kill_stream_icon_url();
        return (w.display_name, icon);
    }
    if finishing.damage_type.eq_ignore_ascii_case("Bomb") || item.eq_ignore_ascii_case("Bomb") {
        return ("Spike".to_string(), None);
    }
    if finishing.damage_type.eq_ignore_ascii_case("Ability")
        || item.eq_ignore_ascii_case("Ability1")
        || item.eq_ignore_ascii_case("Ability2")
        || item.eq_ignore_ascii_case("GrenadeAbility")
        || item.eq_ignore_ascii_case("Ultimate")
    {
        if let Some(agent) = killer_agent {
            let target_slot = if item.eq_ignore_ascii_case("GrenadeAbility") {
                "Grenade"
            } else {
                item
            };
            if let Some(ab) = agent
                .abilities
                .iter()
                .find(|a| a.slot.eq_ignore_ascii_case(target_slot))
            {
                let name = if ab.display_name.trim().is_empty() {
                    "Ability".to_string()
                } else {
                    ab.display_name.clone()
                };
                return (name, ab.display_icon.clone());
            }
        }
        return ("Ability".to_string(), None);
    }
    ("Ability / Rifle".to_string(), None)
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawContractsResp {
    #[serde(deserialize_with = "null_to_default")]
    pub contracts: Vec<RawContractEntry>,
    #[serde(deserialize_with = "null_to_default")]
    pub missions: Vec<RawMissionEntry>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawMissionEntry {
    #[serde(rename = "ID", deserialize_with = "null_to_default")]
    pub id: String,
    #[serde(deserialize_with = "null_to_default")]
    pub objectives: HashMap<String, i32>,
    #[serde(deserialize_with = "null_to_default")]
    pub complete: bool,
    pub expiration_time: Option<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawContractEntry {
    #[serde(rename = "ContractDefinitionID")]
    pub contract_definition_id: String,
    pub progression_level_reached: u32,
    pub progression_towards_next_level: i64,
    pub contract_progression: RawContractProg,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawContractProg {
    pub total_earned: i64,
}

/// Converts Valorant in-engine world `(x, y)` coordinates into normalized `[0.0, 1.0]`
/// minimap coordinates using `valorant-api.com` map multipliers & scalars.
pub fn transform_minimap_coords(game_x: f64, game_y: f64, map: &MapInfo) -> (f64, f64) {
    if map.x_multiplier.abs() < 1e-9 || map.y_multiplier.abs() < 1e-9 {
        return (0.5, 0.5);
    }
    let norm_x = (game_y * map.x_multiplier + map.x_scalar_to_add).clamp(0.02, 0.98);
    let norm_y = (game_x * map.y_multiplier + map.y_scalar_to_add).clamp(0.02, 0.98);
    (norm_x, norm_y)
}

/// Projects Unreal Engine world `viewRadians` onto the 2D minimap screen angle
/// (0 = right, +pi/2 = down), accounting for the swapped X/Y axes and multiplier signs.
pub fn project_view_angle_rad(view_radians: f64, map: &MapInfo) -> f64 {
    let sx = if map.x_multiplier >= 0.0 { 1.0 } else { -1.0 };
    let sy = if map.y_multiplier >= 0.0 { 1.0 } else { -1.0 };
    let dx = view_radians.sin() * sx;
    let dy = view_radians.cos() * sy;
    dy.atan2(dx)
}

fn build_replay_player_snapshots(
    raw_locs: &[RawPlayerLocation],
    player_lookup: &HashMap<String, (String, String, Option<String>)>,
    map_meta: &MapInfo,
) -> Vec<ReplayPlayerSnapshot> {
    raw_locs
        .iter()
        .filter(|pl| !pl.subject.trim().is_empty())
        .map(|pl| {
            let (nx, ny) = transform_minimap_coords(pl.location.x, pl.location.y, map_meta);
            let angle = project_view_angle_rad(pl.view_radians, map_meta);
            let (name, team, icon) = player_lookup
                .get(&pl.subject.to_lowercase())
                .cloned()
                .unwrap_or_else(|| ("Player".into(), "Blue".into(), None));
            ReplayPlayerSnapshot {
                puuid: pl.subject.clone(),
                display_name: name,
                team_id: team,
                agent_icon: icon,
                norm_x: nx,
                norm_y: ny,
                view_angle_rad: angle,
            }
        })
        .collect()
}

pub async fn fetch_match_detail(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
    match_id: &str,
) -> Result<MatchDetailSnapshot, MyValError> {
    fetch_match_detail_for_player(http, limiter, cache, session, headers, &session.puuid, match_id).await
}

pub async fn fetch_match_detail_for_player(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
    perspective_puuid: &str,
    match_id: &str,
) -> Result<MatchDetailSnapshot, MyValError> {
    let shard = cache
        .get_meta(&format!("player_shard_{}", perspective_puuid.trim().to_lowercase()))
        .ok()
        .flatten()
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| session.shard.clone());
    fetch_match_detail_on_shard(
        http,
        limiter,
        cache,
        &shard,
        headers,
        perspective_puuid,
        match_id,
    )
    .await
}

pub async fn fetch_match_detail_on_shard(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    shard: &str,
    headers: &HeaderMap,
    perspective_puuid: &str,
    match_id: &str,
) -> Result<MatchDetailSnapshot, MyValError> {
    if let Some(cached) = cache.get_cached_match_detail(match_id, perspective_puuid) {
        return Ok(cached);
    }
    let url = format!("{}/match-details/v1/matches/{match_id}", pd_base(shard));
    let raw: RawMatchDetailResp = limiter
        .request_json(|| http.get(&url).headers(headers.clone()))
        .await?;

    let mut cached_match_names: Vec<(String, String, String)> = Vec::new();
    for p in &raw.players {
        if !p.game_name.trim().is_empty() && !p.subject.trim().is_empty() {
            cached_match_names.push((
                p.subject.to_lowercase(),
                p.game_name.trim().to_string(),
                p.tag_line.trim().to_string(),
            ));
        }
    }
    if !cached_match_names.is_empty() {
        let _ = cache.put_cached_names(&cached_match_names);
    }

    let puuids: Vec<String> = raw.players.iter().map(|p| p.subject.clone()).collect();
    let names = fetch_names_batched(http, limiter, cache, shard, headers, &puuids).await;

    let effective_q = resolve_match_queue_id(&raw.match_info);
    let party_map = build_cached_match_party_map(
        &effective_q,
        raw.players
            .iter()
            .map(|p| (p.subject.as_str(), p.party_id.as_str())),
    );
    let _ = cache.put_cached_match_party_map(match_id, &party_map);

    let detail = parse_match_detail(cache, perspective_puuid, &names, raw);
    let _ = cache.put_cached_match_detail(&detail);
    Ok(detail)
}

fn resolve_match_player_name(
    p: &RawMatchPlayer,
    names: &HashMap<String, (String, String)>,
    agent_name: &str,
) -> String {
    let lookup = names
        .get(&p.subject.to_lowercase())
        .or_else(|| names.get(&p.subject));
    if let Some((gn, tl)) = lookup {
        let g = gn.trim();
        let t = tl.trim();
        if !g.is_empty() {
            return if t.is_empty() {
                g.to_string()
            } else {
                format!("{g}#{t}")
            };
        }
    }
    let g = p.game_name.trim();
    let t = p.tag_line.trim();
    if !g.is_empty() {
        return if t.is_empty() {
            g.to_string()
        } else {
            format!("{g}#{t}")
        };
    }
    agent_name.to_string()
}

fn stack_size_label(size: usize) -> String {
    match size {
        2 => "DUO".to_string(),
        3 => "TRIO".to_string(),
        n => format!("{n}-STACK"),
    }
}

fn classify_buy_type(avg_loadout: i32, round_idx: u32) -> String {
    if avg_loadout <= 0 {
        return String::new();
    }
    if (round_idx == 0 || round_idx == 12) && avg_loadout < 2200 {
        "Pistol".to_string()
    } else if avg_loadout >= 3900 {
        "Full Buy".to_string()
    } else if avg_loadout >= 2100 {
        "Force / Half".to_string()
    } else {
        "Eco".to_string()
    }
}

fn humanize_ceremony(raw: &str) -> String {
    let stripped = raw
        .trim()
        .strip_prefix("Ceremony")
        .or_else(|| raw.trim().strip_prefix("ceremony"))
        .unwrap_or(raw.trim());
    if stripped.is_empty() || stripped.eq_ignore_ascii_case("Default") {
        return String::new();
    }
    match stripped.to_lowercase().as_str() {
        "teamace" => "Team Ace".to_string(),
        "ace" => "Ace".to_string(),
        "clutch" => "Clutch".to_string(),
        "flawless" => "Flawless".to_string(),
        "thrifty" => "Thrifty".to_string(),
        "closer" => "Closer".to_string(),
        _ => humanize_penalty_token(stripped),
    }
}

#[derive(Default)]
struct PlayerMatchAccum {
    dmg_dealt: i32,
    dmg_taken: i32,
    headshots: i32,
    total_shots: i32,
    first_bloods: i32,
    first_deaths: i32,
    multikills_2k: u32,
    multikills_3k: u32,
    multikills_4k: u32,
    aces: u32,
    clutches_won: u32,
    clutches_attempts: u32,
    plants: u32,
    defuses: u32,
    kast_rounds: u32,
    weapon_kills: HashMap<String, (String, Option<String>, u32)>,
}

fn parse_match_detail(
    cache: &LocalCache,
    my_puuid: &str,
    names: &HashMap<String, (String, String)>,
    raw: RawMatchDetailResp,
) -> MatchDetailSnapshot {
    let map_meta = cache
        .lookup_map_by_url_or_id(&raw.match_info.map_id)
        .unwrap_or_else(|| MapInfo {
            display_name: "Match Map".to_string(),
            x_multiplier: 0.00007,
            y_multiplier: -0.00007,
            x_scalar_to_add: 0.5,
            y_scalar_to_add: 0.5,
            ..Default::default()
        });

    let effective_queue_id = resolve_match_queue_id(&raw.match_info);
    let is_deathmatch = effective_queue_id.eq_ignore_ascii_case("deathmatch");
    let is_tdm = effective_queue_id.eq_ignore_ascii_case("hurm");
    let is_custom = effective_queue_id.eq_ignore_ascii_case("custom");

    let my_team_id = raw
        .players
        .iter()
        .find(|p| p.subject.eq_ignore_ascii_case(my_puuid))
        .map(|p| p.team_id.clone())
        .filter(|t| !t.trim().is_empty())
        .unwrap_or_else(|| "Blue".to_string());

    let mut my_team_score = 0;
    let mut enemy_team_score = 0;
    let mut won = false;
    for t in &raw.teams {
        if t.team_id.eq_ignore_ascii_case(&my_team_id) {
            my_team_score = t.rounds_won;
            won = t.won;
        } else {
            enemy_team_score = enemy_team_score.max(t.rounds_won);
        }
    }

    let mut player_lookup: HashMap<String, (String, String, Option<String>)> = HashMap::new();
    let mut player_agent_name: HashMap<String, String> = HashMap::new();
    let mut player_team: HashMap<String, String> = HashMap::new();
    let mut killer_agent_by_puuid: HashMap<String, crate::models::assets::Agent> = HashMap::new();
    let mut team_rosters: HashMap<String, HashSet<String>> = HashMap::new();

    for p in &raw.players {
        cache.cache_player_identity_meta(
            &p.subject,
            Some(&p.player_card),
            Some(&p.player_title),
            Some(p.account_level),
        );
        let ag = cache.lookup_agent(&p.character_id);
        let agent_name = ag
            .as_ref()
            .map(|a| a.display_name.clone())
            .unwrap_or_else(|| "Agent".to_string());
        let resolved_name = resolve_match_player_name(p, names, &agent_name);
        let key = p.subject.to_lowercase();
        player_agent_name.insert(key.clone(), agent_name);
        if !p.team_id.trim().is_empty() {
            player_team.insert(key.clone(), p.team_id.clone());
            team_rosters
                .entry(p.team_id.to_lowercase())
                .or_default()
                .insert(key.clone());
        }
        if let Some(agent_model) = ag.as_ref() {
            killer_agent_by_puuid.insert(key.clone(), agent_model.clone());
        }
        player_lookup.insert(
            key,
            (
                resolved_name,
                p.team_id.clone(),
                ag.and_then(|a| a.display_icon),
            ),
        );
    }

    // Exact in-match party stacks (ignored for Deathmatch & Custom games).
    let mut party_groups: Vec<MatchPartyBadge> = Vec::new();
    let mut player_party_meta: HashMap<String, (String, String, u32)> = HashMap::new();
    if !is_deathmatch && !is_custom {
        let mut by_party: HashMap<String, Vec<(String, String, String)>> = HashMap::new();
        for p in &raw.players {
            let pid = p.party_id.trim().to_lowercase();
            if is_valid_riot_party_id(&pid) {
                let key = p.subject.to_lowercase();
                let disp = player_lookup
                    .get(&key)
                    .map(|(n, _, _)| n.clone())
                    .unwrap_or_else(|| "Player".to_string());
                by_party
                    .entry(pid)
                    .or_default()
                    .push((key, disp, p.team_id.clone()));
            }
        }
        let mut stack_list: Vec<(String, Vec<(String, String, String)>)> = by_party
            .into_iter()
            .filter(|(_, members)| members.len() >= 2)
            .collect();
        stack_list.sort_by(|a, b| {
            let a_mine = a.1.iter().any(|(k, _, _)| k.eq_ignore_ascii_case(my_puuid));
            let b_mine = b.1.iter().any(|(k, _, _)| k.eq_ignore_ascii_case(my_puuid));
            b.1.len()
                .cmp(&a.1.len())
                .then_with(|| b_mine.cmp(&a_mine))
                .then_with(|| a.0.cmp(&b.0))
        });
        for (idx, (_, members)) in stack_list.into_iter().enumerate() {
            let group_id = format!("P{}", idx + 1);
            let label = stack_size_label(members.len());
            let size = members.len() as u32;
            let team_id = members
                .first()
                .map(|(_, _, t)| t.clone())
                .unwrap_or_default();
            let member_names = members.iter().map(|(_, n, _)| n.clone()).collect();
            for (k, _, _) in members {
                player_party_meta.insert(k, (group_id.clone(), label.clone(), size));
            }
            party_groups.push(MatchPartyBadge {
                group_id,
                label,
                team_id,
                member_names,
            });
        }
    }

    let my_key = my_puuid.trim().to_lowercase();
    let mut accum: HashMap<String, PlayerMatchAccum> = HashMap::new();
    let mut duels_map: HashMap<String, PlayerDuelRecord> = HashMap::new();
    let mut my_weapon_kills: HashMap<String, MatchWeaponStat> = HashMap::new();
    let mut all_weapon_kills: HashMap<String, MatchWeaponStat> = HashMap::new();

    let track_clutches = !is_deathmatch && !is_tdm && team_rosters.len() >= 2;
    let mut rounds = Vec::with_capacity(raw.round_results.len());

    for rr in &raw.round_results {
        if !rr.bomb_planter.trim().is_empty() {
            accum
                .entry(rr.bomb_planter.trim().to_lowercase())
                .or_default()
                .plants += 1;
        }
        if !rr.bomb_defuser.trim().is_empty() {
            accum
                .entry(rr.bomb_defuser.trim().to_lowercase())
                .or_default()
                .defuses += 1;
        }

        let mut my_loadout_sum = 0i32;
        let mut my_loadout_cnt = 0i32;
        let mut enemy_loadout_sum = 0i32;
        let mut enemy_loadout_cnt = 0i32;

        let mut round_kills = Vec::new();
        let mut round_kill_counts: HashMap<String, u32> = HashMap::new();
        let mut round_killers: HashSet<String> = HashSet::new();
        let mut round_assisters: HashSet<String> = HashSet::new();
        let mut round_deaths: HashMap<String, Vec<(String, f64)>> = HashMap::new();

        for ps in &rr.player_stats {
            let att_key = ps.subject.trim().to_lowercase();
            if let Some(econ) = &ps.economy {
                if econ.loadout_value > 0 {
                    let is_ally_team = player_team
                        .get(&att_key)
                        .map(|t| t.eq_ignore_ascii_case(&my_team_id))
                        .unwrap_or(false);
                    if is_ally_team {
                        my_loadout_sum += econ.loadout_value;
                        my_loadout_cnt += 1;
                    } else if !is_deathmatch {
                        enemy_loadout_sum += econ.loadout_value;
                        enemy_loadout_cnt += 1;
                    }
                }
            }

            for d in &ps.damage {
                let rec_key = d.receiver.trim().to_lowercase();
                if !rec_key.is_empty() && rec_key == att_key {
                    continue;
                }
                {
                    let att_acc = accum.entry(att_key.clone()).or_default();
                    att_acc.dmg_dealt += d.damage;
                    att_acc.headshots += d.headshots;
                    att_acc.total_shots += d.headshots + d.bodyshots + d.legshots;
                }
                if !rec_key.is_empty() {
                    accum.entry(rec_key.clone()).or_default().dmg_taken += d.damage;
                    if att_key == my_key {
                        let rec = duels_map.entry(rec_key.clone()).or_insert_with(|| {
                            build_duel_skeleton(
                                &rec_key,
                                &player_lookup,
                                &player_agent_name,
                                &player_party_meta,
                            )
                        });
                        rec.damage_dealt += d.damage;
                    } else if rec_key == my_key {
                        let rec = duels_map.entry(att_key.clone()).or_insert_with(|| {
                            build_duel_skeleton(
                                &att_key,
                                &player_lookup,
                                &player_agent_name,
                                &player_party_meta,
                            )
                        });
                        rec.damage_taken += d.damage;
                    }
                }
            }

            for k in &ps.kills {
                let killer_key = k.killer.trim().to_lowercase();
                let victim_key = k.victim.trim().to_lowercase();
                let time_secs = (k.round_time as f64 / 1000.0).max(0.0);

                if !killer_key.is_empty() && killer_key != victim_key {
                    *round_kill_counts.entry(killer_key.clone()).or_insert(0) += 1;
                    round_killers.insert(killer_key.clone());
                }
                if !victim_key.is_empty() {
                    round_deaths
                        .entry(victim_key.clone())
                        .or_default()
                        .push((killer_key.clone(), time_secs));
                }
                for ast in &k.assistants {
                    let ast_key = ast.trim().to_lowercase();
                    if !ast_key.is_empty() {
                        round_assisters.insert(ast_key.clone());
                        if ast_key == my_key && !victim_key.is_empty() {
                            let rec = duels_map.entry(victim_key.clone()).or_insert_with(|| {
                                build_duel_skeleton(
                                    &victim_key,
                                    &player_lookup,
                                    &player_agent_name,
                                    &player_party_meta,
                                )
                            });
                            rec.assists += 1;
                        }
                    }
                }

                let (v_nx, v_ny) =
                    transform_minimap_coords(k.victim_location.x, k.victim_location.y, &map_meta);
                let killer_loc = k
                    .player_locations
                    .iter()
                    .find(|pl| pl.subject.eq_ignore_ascii_case(&k.killer))
                    .map(|pl| pl.location)
                    .unwrap_or(k.victim_location);
                let (k_nx, k_ny) = transform_minimap_coords(killer_loc.x, killer_loc.y, &map_meta);

                let (k_name, k_team, k_icon) = player_lookup
                    .get(&killer_key)
                    .cloned()
                    .unwrap_or_else(|| ("Player".into(), "Blue".into(), None));
                let (v_name, v_team, v_icon) = player_lookup
                    .get(&victim_key)
                    .cloned()
                    .unwrap_or_else(|| ("Player".into(), "Red".into(), None));
                let (weapon_name, weapon_icon) = resolve_finishing_weapon(
                    cache,
                    &k.finishing_damage,
                    killer_agent_by_puuid.get(&killer_key),
                );

                if !killer_key.is_empty() && killer_key != victim_key {
                    let killer_acc = accum.entry(killer_key.clone()).or_default();
                    let wkey = weapon_name.to_lowercase();
                    let w_entry = killer_acc
                        .weapon_kills
                        .entry(wkey.clone())
                        .or_insert_with(|| (weapon_name.clone(), weapon_icon.clone(), 0));
                    w_entry.2 += 1;

                    let all_w = all_weapon_kills.entry(wkey.clone()).or_insert_with(|| MatchWeaponStat {
                        weapon_name: weapon_name.clone(),
                        weapon_icon: weapon_icon.clone(),
                        kills: 0,
                    });
                    all_w.kills += 1;

                    if killer_key == my_key {
                        let my_w = my_weapon_kills.entry(wkey).or_insert_with(|| MatchWeaponStat {
                            weapon_name: weapon_name.clone(),
                            weapon_icon: weapon_icon.clone(),
                            kills: 0,
                        });
                        my_w.kills += 1;

                        if !victim_key.is_empty() {
                            let rec = duels_map.entry(victim_key.clone()).or_insert_with(|| {
                                build_duel_skeleton(
                                    &victim_key,
                                    &player_lookup,
                                    &player_agent_name,
                                    &player_party_meta,
                                )
                            });
                            rec.kills += 1;
                        }
                    } else if victim_key == my_key {
                        let rec = duels_map.entry(killer_key.clone()).or_insert_with(|| {
                            build_duel_skeleton(
                                &killer_key,
                                &player_lookup,
                                &player_agent_name,
                                &player_party_meta,
                            )
                        });
                        rec.deaths += 1;
                    }
                }

                let player_positions =
                    build_replay_player_snapshots(&k.player_locations, &player_lookup, &map_meta);

                round_kills.push(RoundKillEvent {
                    round_num: rr.round_num + 1,
                    time_in_round_secs: time_secs,
                    killer_puuid: k.killer.clone(),
                    killer_name: k_name,
                    killer_team: k_team,
                    killer_agent_icon: k_icon,
                    victim_puuid: k.victim.clone(),
                    victim_name: v_name,
                    victim_team: v_team,
                    victim_agent_icon: v_icon,
                    weapon_name,
                    weapon_icon,
                    killer_norm_x: k_nx,
                    killer_norm_y: k_ny,
                    victim_norm_x: v_nx,
                    victim_norm_y: v_ny,
                    player_positions,
                });
            }
        }

        round_kills.sort_by(|a, b| {
            a.time_in_round_secs
                .partial_cmp(&b.time_in_round_secs)
                .unwrap_or(std::cmp::Ordering::Equal)
        });

        if let Some(fb) = round_kills.first() {
            let fk = fb.killer_puuid.trim().to_lowercase();
            let fd = fb.victim_puuid.trim().to_lowercase();
            if !fk.is_empty() && fk != fd {
                accum.entry(fk.clone()).or_default().first_bloods += 1;
                if fk == my_key && !fd.is_empty() {
                    duels_map
                        .entry(fd.clone())
                        .or_insert_with(|| {
                            build_duel_skeleton(
                                &fd,
                                &player_lookup,
                                &player_agent_name,
                                &player_party_meta,
                            )
                        })
                        .first_kills += 1;
                }
            }
            if !fd.is_empty() && fk != fd {
                accum.entry(fd.clone()).or_default().first_deaths += 1;
                if fd == my_key && !fk.is_empty() {
                    duels_map
                        .entry(fk.clone())
                        .or_insert_with(|| {
                            build_duel_skeleton(
                                &fk,
                                &player_lookup,
                                &player_agent_name,
                                &player_party_meta,
                            )
                        })
                        .first_deaths += 1;
                }
            }
        }

        // Multikills for this round
        for (killer_key, kcount) in &round_kill_counts {
            let acc = accum.entry(killer_key.clone()).or_default();
            match *kcount {
                2 => acc.multikills_2k += 1,
                3 => acc.multikills_3k += 1,
                4 => acc.multikills_4k += 1,
                n if n >= 5 => acc.aces += 1,
                _ => {}
            }
        }

        // 1vX clutch detection for this round
        if track_clutches {
            let mut alive = team_rosters.clone();
            let mut clutch_contenders: HashSet<String> = HashSet::new();
            for rk in &round_kills {
                let vkey = rk.victim_puuid.trim().to_lowercase();
                for set in alive.values_mut() {
                    set.remove(&vkey);
                }
                let total_alive: usize = alive.values().map(|s| s.len()).sum();
                for set in alive.values() {
                    if set.len() == 1 && total_alive > 1 {
                        if let Some(sole) = set.iter().next() {
                            clutch_contenders.insert(sole.clone());
                        }
                    }
                }
            }
            for contender in clutch_contenders {
                let acc = accum.entry(contender.clone()).or_default();
                acc.clutches_attempts += 1;
                let won_round = player_team
                    .get(&contender)
                    .map(|t| t.eq_ignore_ascii_case(&rr.winning_team))
                    .unwrap_or(false);
                if won_round {
                    acc.clutches_won += 1;
                }
            }
        }

        // KAST credit for every known player in this round
        for (pkey, pteam) in &player_team {
            let has_kast = round_killers.contains(pkey)
                || round_assisters.contains(pkey)
                || !round_deaths.contains_key(pkey)
                || round_deaths.get(pkey).is_some_and(|deaths| {
                    deaths.iter().any(|(killer_key, death_t)| {
                        round_kills.iter().any(|k2| {
                            let rk_killer = k2.killer_puuid.trim().to_lowercase();
                            let rk_victim = k2.victim_puuid.trim().to_lowercase();
                            rk_victim == *killer_key
                                && rk_killer != *pkey
                                && player_team
                                    .get(&rk_killer)
                                    .is_some_and(|kt| kt.eq_ignore_ascii_case(pteam))
                                && k2.time_in_round_secs >= *death_t - 0.001
                                && k2.time_in_round_secs <= *death_t + 5.0
                        })
                    })
                });
            if has_kast {
                accum.entry(pkey.clone()).or_default().kast_rounds += 1;
            }
        }

        let (p_nx, p_ny) = match rr.plant_location {
            Some(loc) if loc.x.abs() > 1.0 || loc.y.abs() > 1.0 => {
                let (nx, ny) = transform_minimap_coords(loc.x, loc.y, &map_meta);
                (Some(nx), Some(ny))
            }
            _ => (None, None),
        };
        let plant_time_secs = if p_nx.is_some() && rr.plant_round_time > 0 {
            Some(rr.plant_round_time as f64 / 1000.0)
        } else {
            None
        };
        let plant_site = if !rr.plant_site.trim().is_empty() {
            Some(rr.plant_site.trim().to_string())
        } else {
            None
        };
        let planter_name = if !rr.bomb_planter.trim().is_empty() {
            player_lookup
                .get(&rr.bomb_planter.to_lowercase())
                .map(|(n, _, _)| n.clone())
        } else {
            None
        };
        let plant_player_positions =
            build_replay_player_snapshots(&rr.plant_player_locations, &player_lookup, &map_meta);

        let (d_nx, d_ny) = match rr.defuse_location {
            Some(loc) if loc.x.abs() > 1.0 || loc.y.abs() > 1.0 => {
                let (nx, ny) = transform_minimap_coords(loc.x, loc.y, &map_meta);
                (Some(nx), Some(ny))
            }
            _ => (None, None),
        };
        let defuse_time_secs = if d_nx.is_some() && rr.defuse_round_time > 0 {
            Some(rr.defuse_round_time as f64 / 1000.0)
        } else {
            None
        };
        let defuser_name = if !rr.bomb_defuser.trim().is_empty() {
            player_lookup
                .get(&rr.bomb_defuser.to_lowercase())
                .map(|(n, _, _)| n.clone())
        } else {
            None
        };
        let defuse_player_positions =
            build_replay_player_snapshots(&rr.defuse_player_locations, &player_lookup, &map_meta);

        let my_avg_loadout = if my_loadout_cnt > 0 {
            my_loadout_sum / my_loadout_cnt
        } else {
            0
        };
        let enemy_avg_loadout = if enemy_loadout_cnt > 0 {
            enemy_loadout_sum / enemy_loadout_cnt
        } else {
            0
        };

        rounds.push(RoundReplayData {
            round_num: rr.round_num + 1,
            winning_team: rr.winning_team.clone(),
            end_type: rr.round_result.clone(),
            ceremony: humanize_ceremony(&rr.round_ceremony),
            my_team_loadout_value: my_loadout_sum,
            enemy_team_loadout_value: enemy_loadout_sum,
            my_team_buy_type: classify_buy_type(my_avg_loadout, rr.round_num),
            enemy_team_buy_type: classify_buy_type(enemy_avg_loadout, rr.round_num),
            plant_time_secs,
            plant_site,
            planter_name,
            plant_norm_x: p_nx,
            plant_norm_y: p_ny,
            plant_player_positions,
            defuse_time_secs,
            defuser_name,
            defuse_norm_x: d_nx,
            defuse_norm_y: d_ny,
            defuse_player_positions,
            kills: round_kills,
        });
    }

    let num_round_results = rounds.len() as i32;
    let total_team_rounds = (my_team_score + enemy_team_score).max(1);
    let effective_match_rounds = if is_deathmatch || is_tdm {
        num_round_results.max(1)
    } else {
        total_team_rounds.max(num_round_results).max(1)
    };
    let kast_denom = rounds.len().max(1) as f64;

    let mut scoreboard: Vec<ScoreboardPlayer> = raw
        .players
        .into_iter()
        .map(|p| {
            let key = p.subject.trim().to_lowercase();
            let st = p.stats.clone().unwrap_or_default();
            let r_played = if is_deathmatch {
                st.rounds_played.max(1)
            } else {
                st.rounds_played.max(effective_match_rounds).max(1)
            };
            let acc = accum.get(&key);
            let dmg_dealt = acc.map(|a| a.dmg_dealt).unwrap_or(0);
            let dmg_taken = acc.map(|a| a.dmg_taken).unwrap_or(0);
            let hs = acc.map(|a| a.headshots).unwrap_or(0);
            let shots = acc.map(|a| a.total_shots).unwrap_or(0);
            let hs_pct = if shots > 0 {
                ((hs as f64 / shots as f64) * 1000.0).round() / 10.0
            } else {
                0.0
            };
            let kast_pct = if !rounds.is_empty() {
                let kr = acc.map(|a| a.kast_rounds).unwrap_or(0) as f64;
                ((kr / kast_denom) * 1000.0).round() / 10.0
            } else {
                0.0
            };
            let (top_weapon_name, top_weapon_kills) = acc
                .and_then(|a| {
                    a.weapon_kills
                        .values()
                        .max_by_key(|(_, _, kills)| *kills)
                        .map(|(n, _, k)| (n.clone(), *k))
                })
                .unwrap_or_default();
            let casts = st.ability_casts.unwrap_or_default();
            let g_casts = casts.grenade_casts.max(0) as u32;
            let a1_casts = casts.ability1_casts.max(0) as u32;
            let a2_casts = casts.ability2_casts.max(0) as u32;
            let u_casts = casts.ultimate_casts.max(0) as u32;

            let agent = cache.lookup_agent(&p.character_id);
            let agent_name = agent
                .as_ref()
                .map(|a| a.display_name.clone())
                .unwrap_or_else(|| "Agent".to_string());
            let display_name = resolve_match_player_name(&p, names, &agent_name);
            let rank = build_rank_info(cache, p.competitive_tier, 0);
            let (party_group_id, party_group_label, party_group_size) = player_party_meta
                .get(&key)
                .map(|(gid, lbl, sz)| (Some(gid.clone()), Some(lbl.clone()), *sz))
                .unwrap_or((None, None, 1));

            ScoreboardPlayer {
                puuid: p.subject.clone(),
                display_name,
                team_id: p.team_id,
                is_me: p.subject.eq_ignore_ascii_case(my_puuid),
                agent_name,
                agent_icon: agent.and_then(|a| a.display_icon),
                rank_name: rank.tier_name,
                rank_color: rank.color_hex,
                party_group_id,
                party_group_label,
                party_group_size,
                kills: st.kills,
                deaths: st.deaths,
                assists: st.assists,
                acs: st.score / r_played,
                adr: dmg_dealt / r_played,
                hs_percent: hs_pct,
                kast_percent: kast_pct,
                damage_dealt: dmg_dealt,
                damage_taken: dmg_taken,
                damage_delta_per_round: (dmg_dealt - dmg_taken) / r_played,
                first_bloods: acc.map(|a| a.first_bloods).unwrap_or(0),
                first_deaths: acc.map(|a| a.first_deaths).unwrap_or(0),
                multikills_2k: acc.map(|a| a.multikills_2k).unwrap_or(0),
                multikills_3k: acc.map(|a| a.multikills_3k).unwrap_or(0),
                multikills_4k: acc.map(|a| a.multikills_4k).unwrap_or(0),
                aces: acc.map(|a| a.aces).unwrap_or(0),
                clutches_won: acc.map(|a| a.clutches_won).unwrap_or(0),
                clutches_attempts: acc.map(|a| a.clutches_attempts).unwrap_or(0),
                plants: acc.map(|a| a.plants).unwrap_or(0),
                defuses: acc.map(|a| a.defuses).unwrap_or(0),
                top_weapon_name,
                top_weapon_kills,
                ability_casts_total: g_casts + a1_casts + a2_casts + u_casts,
                grenade_casts: g_casts,
                ability1_casts: a1_casts,
                ability2_casts: a2_casts,
                ultimate_casts: u_casts,
            }
        })
        .collect();

    scoreboard.sort_by(|a, b| b.acs.cmp(&a.acs));

    let my_party_label = scoreboard
        .iter()
        .find(|p| p.is_me)
        .and_then(|p| p.party_group_label.clone());

    let mut duels: Vec<PlayerDuelRecord> = duels_map.into_values().collect();
    duels.sort_by(|a, b| {
        (b.kills + b.deaths)
            .cmp(&(a.kills + a.deaths))
            .then_with(|| b.damage_dealt.cmp(&a.damage_dealt))
    });

    let mut weapon_stats: Vec<MatchWeaponStat> = if !my_weapon_kills.is_empty() {
        my_weapon_kills.into_values().collect()
    } else {
        all_weapon_kills.into_values().collect()
    };
    weapon_stats.sort_by(|a, b| b.kills.cmp(&a.kills).then_with(|| a.weapon_name.cmp(&b.weapon_name)));

    MatchDetailSnapshot {
        match_id: raw.match_info.match_id,
        map_name: map_meta.display_name,
        map_splash: map_meta.list_view_icon.or(map_meta.splash),
        map_minimap_icon: map_meta.display_icon,
        queue_id: effective_queue_id,
        start_time_epoch_secs: raw.match_info.game_start_millis / 1000,
        duration_secs: raw.match_info.game_length_millis / 1000,
        my_team_id,
        my_team_score,
        enemy_team_score,
        won,
        my_party_label,
        party_groups,
        scoreboard,
        rounds,
        duels,
        weapon_stats,
    }
}

fn build_duel_skeleton(
    opp_key: &str,
    player_lookup: &HashMap<String, (String, String, Option<String>)>,
    player_agent_name: &HashMap<String, String>,
    player_party_meta: &HashMap<String, (String, String, u32)>,
) -> PlayerDuelRecord {
    let (name, _, icon) = player_lookup
        .get(opp_key)
        .cloned()
        .unwrap_or_else(|| ("Opponent".to_string(), String::new(), None));
    let agent = player_agent_name
        .get(opp_key)
        .cloned()
        .unwrap_or_else(|| "Agent".to_string());
    let party_label = player_party_meta
        .get(opp_key)
        .map(|(_, lbl, _)| lbl.clone());
    PlayerDuelRecord {
        opponent_puuid: opp_key.to_string(),
        opponent_name: name,
        opponent_agent: agent,
        opponent_agent_icon: icon,
        party_label,
        ..Default::default()
    }
}

fn humanize_penalty_token(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    trimmed
        .split(['_', '-'])
        .filter(|s| !s.is_empty())
        .map(|word| {
            let mut chars = word.chars();
            match chars.next() {
                Some(first) => {
                    format!("{}{}", first.to_uppercase(), chars.as_str().to_lowercase())
                }
                None => String::new(),
            }
        })
        .collect::<Vec<_>>()
        .join(" ")
}

fn find_json_str(val: &serde_json::Value, keys: &[&str]) -> Option<String> {
    for k in keys {
        if let Some(s) = val.get(*k).and_then(|v| v.as_str()) {
            let trimmed = s.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    None
}

fn find_json_i32(val: &serde_json::Value, keys: &[&str]) -> Option<i32> {
    for k in keys {
        if let Some(n) = val.get(*k).and_then(|v| v.as_i64()) {
            return Some(n as i32);
        }
    }
    None
}

pub async fn fetch_account_penalties(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    session: &RiotSession,
    headers: &HeaderMap,
) -> Vec<AccountPenalty> {
    let url = format!("{}/restrictions/v3/penalties", pd_base(&session.shard));
    let Ok(Some(json)) = limiter
        .request_json_opt::<serde_json::Value, _>(|| http.get(&url).headers(headers.clone()))
        .await
    else {
        return Vec::new();
    };
    let Some(arr) = json.get("Penalties").and_then(|v| v.as_array()) else {
        return Vec::new();
    };

    let mut out = Vec::new();
    for item in arr {
        let mut raw_reason = find_json_str(item, &["Reason", "AutomatedDetectionID", "RestrictionType"]);
        let mut games_remaining = find_json_i32(item, &["GamesRemaining", "RemainingGames"]);
        if let Some(obj) = item.as_object() {
            for (k, sub) in obj {
                if sub.is_object() {
                    if raw_reason.is_none() {
                        raw_reason = find_json_str(
                            sub,
                            &["AutomatedDetectionID", "RestrictionReason", "Reason", "Effect"],
                        );
                    }
                    if games_remaining.is_none() {
                        games_remaining = find_json_i32(sub, &["GamesRemaining", "RemainingGames"]);
                    }
                    if raw_reason.is_none() && k.contains("Effect") {
                        raw_reason = Some(k.clone());
                    }
                }
            }
        }
        let reason = raw_reason
            .map(|r| humanize_penalty_token(&r))
            .filter(|r| !r.is_empty())
            .unwrap_or_else(|| "Account Restriction".to_string());
        let expires_at = find_json_str(item, &["Expiry", "ExpiresAt"]).map(|raw_exp| {
            chrono::DateTime::parse_from_rfc3339(&raw_exp)
                .map(|dt| dt.with_timezone(&chrono::Utc).format("%d %b %Y %H:%M UTC").to_string())
                .unwrap_or(raw_exp)
        });
        out.push(AccountPenalty {
            reason,
            expires_at,
            games_remaining,
        });
    }
    out
}

fn check_unauthorized_errs<'a>(
    errs: impl IntoIterator<Item = Option<&'a MyValError>>,
) -> Result<(), MyValError> {
    for err in errs.into_iter().flatten() {
        if err.is_unauthorized() {
            return Err(MyValError::Unauthorized(err.to_string()));
        }
    }
    Ok(())
}

fn build_rr_trend(
    cache: &LocalCache,
    comp_entries: &[RawCompUpdateEntry],
    detail_outcome_by_id: &HashMap<String, (bool, bool)>,
) -> Vec<CompetitiveMatchUpdate> {
    let mut rr_trend = Vec::new();
    for entry in comp_entries {
        if entry.match_id.trim().is_empty() || entry.map_id.trim().is_empty() {
            continue;
        }
        if (entry.tier_before_update < 3 && entry.ranked_rating_earned == 0)
            || (entry.tier_after_update < 3 && entry.ranked_rating_earned == 0)
        {
            continue;
        }
        let movement = entry.competitive_movement.trim();
        let (won, is_draw) = if let Some(&(d_won, d_draw)) = detail_outcome_by_id.get(&entry.match_id.to_lowercase()) {
            (d_won, d_draw)
        } else if movement.eq_ignore_ascii_case("PROMOTED") {
            (true, false)
        } else if movement.eq_ignore_ascii_case("RANK_SHIELD")
            || movement.eq_ignore_ascii_case("DEMOTED")
        {
            (false, false)
        } else if entry.ranked_rating_earned > 0 {
            (true, false)
        } else if entry.ranked_rating_earned < 0 {
            (false, false)
        } else if entry.tier_after_update > entry.tier_before_update && entry.tier_before_update >= 3
        {
            (true, false)
        } else if entry.tier_after_update < entry.tier_before_update
            && entry.tier_before_update >= 3
            && entry.tier_after_update >= 3
        {
            (false, false)
        } else {
            (false, true)
        };
        let map_meta = cache.lookup_map_by_url_or_id(&entry.map_id);
        let rank_meta =
            build_rank_info(cache, entry.tier_after_update, entry.ranked_rating_after_update);
        rr_trend.push(CompetitiveMatchUpdate {
            match_id: entry.match_id.clone(),
            map_name: map_meta
                .as_ref()
                .map(|m| m.display_name.clone())
                .unwrap_or_else(|| "Competitive".to_string()),
            map_splash: map_meta.and_then(|m| m.list_view_icon.or(m.splash)),
            start_time_epoch_secs: entry.match_start_time / 1000,
            tier_after: entry.tier_after_update,
            tier_name: rank_meta.tier_name,
            tier_color: rank_meta.color_hex,
            rr_after: entry.ranked_rating_after_update,
            rr_delta: entry.ranked_rating_earned,
            won,
            is_draw,
        });
    }
    rr_trend
}

fn build_match_history_item(
    detail: &MatchDetailSnapshot,
    me: &ScoreboardPlayer,
    rr_delta: Option<i32>,
) -> MatchHistoryItem {
    let is_draw = !detail.won
        && !detail.queue_id.eq_ignore_ascii_case("deathmatch")
        && detail.my_team_score == detail.enemy_team_score;
    MatchHistoryItem {
        match_id: detail.match_id.clone(),
        map_name: detail.map_name.clone(),
        map_splash: detail.map_splash.clone(),
        queue_id: detail.queue_id.clone(),
        start_time_epoch_secs: detail.start_time_epoch_secs,
        duration_secs: detail.duration_secs,
        my_team_rounds: detail.my_team_score,
        enemy_team_rounds: detail.enemy_team_score,
        won: detail.won,
        is_draw,
        my_agent_name: me.agent_name.clone(),
        my_agent_icon: me.agent_icon.clone(),
        my_kills: me.kills,
        my_deaths: me.deaths,
        my_assists: me.assists,
        my_acs: me.acs,
        my_hs_percent: me.hs_percent,
        my_adr: me.adr,
        kast_percent: me.kast_percent,
        damage_delta_per_round: me.damage_delta_per_round,
        party_size: me.party_group_size,
        party_label: me.party_group_label.clone(),
        rr_delta,
    }
}

fn resolve_active_season_uuid(cache: &LocalCache) -> Option<String> {
    let now_iso = chrono::Utc::now().format("%Y-%m-%dT%H:%M:%SZ").to_string();
    let mut acts: Vec<SeasonInfo> = cache.list_category("season").unwrap_or_default();
    acts.sort_by(|a, b| b.start_time.cmp(&a.start_time));
    acts.into_iter()
        .find(|s| {
            !s.start_time.is_empty()
                && !s.end_time.is_empty()
                && s.start_time <= now_iso
                && s.end_time >= now_iso
        })
        .map(|s| s.uuid.to_lowercase())
}

fn select_best_battlepass_contract(
    cache: &LocalCache,
    contracts: Vec<RawContractEntry>,
) -> ContractProgressSnapshot {
    let bp_assets: HashMap<String, _> = cache
        .lookup_battlepass_contracts()
        .into_iter()
        .map(|a| (a.uuid.to_lowercase(), a))
        .collect();
    let active_season_uuid = resolve_active_season_uuid(cache);

    let best = if !bp_assets.is_empty() {
        contracts
            .iter()
            .filter(|e| {
                let id_l = e.contract_definition_id.trim().to_lowercase();
                active_season_uuid.as_ref().is_some_and(|su| {
                    bp_assets
                        .get(&id_l)
                        .is_some_and(|a| a.season_uuid.eq_ignore_ascii_case(su))
                })
            })
            .max_by_key(|e| (e.progression_level_reached, e.progression_towards_next_level))
            .cloned()
            .or_else(|| {
                contracts
                    .iter()
                    .filter(|e| {
                        let id_l = e.contract_definition_id.trim().to_lowercase();
                        bp_assets.contains_key(&id_l) && e.progression_level_reached < 50
                    })
                    .max_by_key(|e| {
                        (
                            e.progression_level_reached,
                            e.progression_towards_next_level,
                            e.contract_progression.total_earned,
                        )
                    })
                    .cloned()
            })
            .or_else(|| {
                contracts
                    .iter()
                    .filter(|e| bp_assets.contains_key(&e.contract_definition_id.trim().to_lowercase()))
                    .max_by_key(|e| {
                        (
                            e.progression_level_reached,
                            e.progression_towards_next_level,
                            e.contract_progression.total_earned,
                        )
                    })
                    .cloned()
            })
    } else {
        None
    }
    .or_else(|| {
        contracts
            .iter()
            .filter(|e| e.progression_level_reached < 50 && e.progression_towards_next_level > 0)
            .max_by_key(|e| {
                (
                    e.progression_level_reached,
                    e.progression_towards_next_level,
                    e.contract_progression.total_earned,
                )
            })
            .cloned()
    })
    .or_else(|| {
        contracts.into_iter().max_by_key(|e| {
            (
                e.progression_level_reached,
                e.progression_towards_next_level,
                e.contract_progression.total_earned,
            )
        })
    });

    best.map(|chosen| {
        let name = bp_assets
            .get(&chosen.contract_definition_id.trim().to_lowercase())
            .map(|a| a.display_name.clone())
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| "Season Battlepass".to_string());
        ContractProgressSnapshot {
            active_contract_name: name,
            current_level: chosen.progression_level_reached,
            max_level: 50,
            xp_in_level: chosen.progression_towards_next_level,
            xp_required_for_next: 25_000,
            total_xp: chosen.contract_progression.total_earned,
        }
    })
    .unwrap_or_else(|| ContractProgressSnapshot {
        active_contract_name: "Season Battlepass".to_string(),
        current_level: 0,
        max_level: 50,
        xp_in_level: 0,
        xp_required_for_next: 25_000,
        total_xp: 0,
    })
}

pub async fn fetch_career_snapshot(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
) -> Result<CareerSnapshot, MyValError> {
    let comp_url = format!(
        "{}/mmr/v1/players/{}/competitiveupdates?startIndex=0&endIndex=15&queue=competitive",
        pd_base(&session.shard),
        session.puuid
    );
    let contracts_url = format!(
        "{}/contracts/v1/contracts/{}",
        pd_base(&session.shard),
        session.puuid
    );

    let (mmr_res, comp_res, contracts_res, recent_ids_res, penalties) = tokio::join!(
        fetch_player_mmr_ext(http, limiter, cache, &session.shard, headers, &session.puuid, false, true),
        limiter.request_json_opt::<RawCompUpdatesResp, _>(|| http.get(&comp_url).headers(headers.clone())),
        limiter.request_json_opt::<RawContractsResp, _>(|| http.get(&contracts_url).headers(headers.clone())),
        fetch_recent_match_ids_ext(http, limiter, cache, &session.shard, headers, &session.puuid, 10, false, true),
        fetch_account_penalties(http, limiter, session, headers),
    );

    check_unauthorized_errs([
        mmr_res.as_ref().err(),
        comp_res.as_ref().err(),
        contracts_res.as_ref().err(),
        recent_ids_res.as_ref().err(),
    ])?;

    if mmr_res.is_err() && comp_res.is_err() && contracts_res.is_err() && recent_ids_res.is_err() {
        return Err(mmr_res.unwrap_err());
    }

    let mmr_summary = mmr_res.unwrap_or_default();
    let comp_entries = comp_res.ok().flatten().map(|r| r.matches).unwrap_or_default();
    let recent_ids = recent_ids_res.unwrap_or_default();

    let mut rr_by_match: HashMap<String, i32> = HashMap::new();
    for entry in &comp_entries {
        if !entry.match_id.trim().is_empty() && !entry.map_id.trim().is_empty() {
            rr_by_match.insert(entry.match_id.to_lowercase(), entry.ranked_rating_earned);
        }
    }

    let mut match_ids: Vec<String> = Vec::with_capacity(10);
    for id in recent_ids {
        if !match_ids.iter().any(|existing| existing.eq_ignore_ascii_case(&id)) {
            match_ids.push(id);
            if match_ids.len() >= 10 {
                break;
            }
        }
    }
    for entry in &comp_entries {
        if match_ids.len() >= 10 {
            break;
        }
        if entry.match_id.trim().is_empty() || entry.map_id.trim().is_empty() {
            continue;
        }
        if !match_ids.iter().any(|existing| existing.eq_ignore_ascii_case(&entry.match_id)) {
            match_ids.push(entry.match_id.clone());
        }
    }

    let detail_tasks = match_ids.iter().map(|mid| {
        let hdr = headers.clone();
        let mid_str = mid.clone();
        async move { fetch_match_detail(http, limiter, cache, session, &hdr, &mid_str).await }
    });
    let details_res: Vec<Result<MatchDetailSnapshot, MyValError>> =
        futures_util::future::join_all(detail_tasks).await;
    check_unauthorized_errs(details_res.iter().map(|r| r.as_ref().err()))?;

    let mut detail_outcome_by_id: HashMap<String, (bool, bool)> = HashMap::new();
    let mut recent_matches = Vec::new();
    for detail in details_res.into_iter().flatten() {
        let is_draw = !detail.won
            && !detail.queue_id.eq_ignore_ascii_case("deathmatch")
            && detail.my_team_score == detail.enemy_team_score;
        detail_outcome_by_id.insert(detail.match_id.to_lowercase(), (detail.won, is_draw));
        if let Some(me) = detail.scoreboard.iter().find(|p| p.is_me) {
            recent_matches.push(build_match_history_item(
                &detail,
                me,
                rr_by_match.get(&detail.match_id.to_lowercase()).copied(),
            ));
        }
    }

    let rr_trend = build_rr_trend(cache, &comp_entries, &detail_outcome_by_id);
    let agent_stats = compute_agent_stats_from_history(&recent_matches);
    let map_stats = compute_map_stats_from_history(&recent_matches);
    let net_rr: i32 = rr_trend.iter().take(10).map(|u| u.rr_delta).sum();
    let wins_10 = rr_trend.iter().take(10).filter(|u| u.won).count();
    let decisive_10 = rr_trend.iter().take(10).filter(|u| !u.is_draw).count().max(1);
    let win_rate = ((wins_10 as f64 / decisive_10 as f64) * 1000.0).round() / 10.0;

    let streak_label = compute_streak_label(&rr_trend);
    let contracts_parsed = contracts_res.ok().flatten();
    let missions: Vec<MissionProgress> = contracts_parsed
        .as_ref()
        .map(|c| {
            c.missions
                .iter()
                .filter(|m| !m.id.trim().is_empty())
                .map(|m| {
                    let meta = cache.lookup_mission(&m.id);
                    let current_progress: i32 = m.objectives.values().copied().sum();
                    let target_progress = meta
                        .as_ref()
                        .map(|a| a.progress_to_complete)
                        .filter(|&t| t > 0)
                        .unwrap_or_else(|| current_progress.max(1));
                    let title = meta
                        .as_ref()
                        .map(|a| a.title.clone())
                        .filter(|t| !t.trim().is_empty())
                        .unwrap_or_else(|| "Weekly Mission".to_string());
                    let xp_grant = meta.as_ref().map(|a| a.xp_grant).unwrap_or(0);
                    let expires_at = m.expiration_time.as_deref().map(|raw_exp| {
                        chrono::DateTime::parse_from_rfc3339(raw_exp)
                            .map(|dt| dt.with_timezone(&chrono::Utc).format("%d %b").to_string())
                            .unwrap_or_else(|_| raw_exp.to_string())
                    });
                    MissionProgress {
                        mission_id: m.id.clone(),
                        title,
                        current_progress: if m.complete {
                            target_progress.max(current_progress)
                        } else {
                            current_progress
                        },
                        target_progress,
                        xp_grant,
                        completed: m.complete || current_progress >= target_progress,
                        expires_at,
                    }
                })
                .collect()
        })
        .unwrap_or_default();

    let contract = select_best_battlepass_contract(
        cache,
        contracts_parsed.map(|c| c.contracts).unwrap_or_default(),
    );

    let (current_act_name, current_act_end_label) = resolve_current_act_info(cache);

    let snap = CareerSnapshot {
        puuid: session.puuid.clone(),
        current_rank: mmr_summary.current_rank,
        peak_rank: mmr_summary.peak_rank,
        previous_act_rank: mmr_summary.previous_act_rank,
        current_act_name,
        current_act_end_label,
        peak_rank_act_name: mmr_summary.peak_rank_act_name,
        net_rr_last_10: net_rr,
        win_rate_last_10: win_rate,
        current_streak_label: streak_label,
        rr_trend,
        recent_matches,
        agent_stats,
        map_stats,
        act_history: mmr_summary.act_history,
        contract,
        penalties,
        missions,
    };
    let _ = cache.put_cached_career(&session.puuid, &snap);
    Ok(snap)
}

fn compute_streak_label(updates: &[CompetitiveMatchUpdate]) -> String {
    let Some(first) = updates.first() else {
        return "EVEN".to_string();
    };
    if first.is_draw {
        return "DRAW".to_string();
    }
    let target = first.won;
    let count = updates
        .iter()
        .take_while(|u| !u.is_draw && u.won == target)
        .count();
    if target {
        format!("{count}W STREAK")
    } else {
        format!("{count}L STREAK")
    }
}

pub fn compute_map_stats_from_history(matches: &[MatchHistoryItem]) -> Vec<MapPerformanceStat> {
    let mut grouped: HashMap<String, (Option<String>, u32, u32, u32, i32, i32, i32, f64)> =
        HashMap::new();
    for m in matches {
        if m.map_name.trim().is_empty() {
            continue;
        }
        let e = grouped.entry(m.map_name.clone()).or_insert((
            m.map_splash.clone(),
            0,
            0,
            0,
            0,
            0,
            0,
            0.0,
        ));
        e.1 += 1;
        if m.won {
            e.2 += 1;
        } else if !m.is_draw {
            e.3 += 1;
        }
        e.4 += m.my_acs;
        e.5 += m.my_kills;
        e.6 += m.my_deaths;
        e.7 += m.kast_percent;
    }
    let mut stats: Vec<MapPerformanceStat> = grouped
        .into_iter()
        .map(
            |(name, (splash, count, wins, losses, sum_acs, sum_k, sum_d, sum_kast))| {
                let c = count.max(1) as f64;
                let decisive = (wins + losses).max(1) as f64;
                MapPerformanceStat {
                    map_name: name,
                    map_splash: splash,
                    matches_played: count,
                    wins,
                    win_rate_percent: ((wins as f64 / decisive) * 1000.0).round() / 10.0,
                    avg_acs: ((sum_acs as f64 / c) * 10.0).round() / 10.0,
                    kd_ratio: ((sum_k as f64 / sum_d.max(1) as f64) * 100.0).round() / 100.0,
                    kast_percent: ((sum_kast / c) * 10.0).round() / 10.0,
                }
            },
        )
        .collect();
    stats.sort_by(|a, b| {
        b.matches_played
            .cmp(&a.matches_played)
            .then_with(|| {
                b.win_rate_percent
                    .partial_cmp(&a.win_rate_percent)
                    .unwrap_or(std::cmp::Ordering::Equal)
            })
    });
    stats
}

pub fn compute_agent_stats_from_history(matches: &[MatchHistoryItem]) -> Vec<AgentPerformanceStat> {
    let mut grouped: HashMap<String, (Option<String>, u32, u32, i32, i32, i32, f64)> = HashMap::new();
    for m in matches {
        let e = grouped.entry(m.my_agent_name.clone()).or_insert((
            m.my_agent_icon.clone(),
            0,
            0,
            0,
            0,
            0,
            0.0,
        ));
        e.1 += 1;
        if m.won {
            e.2 += 1;
        }
        e.3 += m.my_acs;
        e.4 += m.my_kills;
        e.5 += m.my_deaths;
        e.6 += m.my_hs_percent;
    }
    let mut stats: Vec<AgentPerformanceStat> = grouped
        .into_iter()
        .map(|(name, (icon, count, wins, sum_acs, sum_k, sum_d, sum_hs))| {
            let c = count.max(1) as f64;
            AgentPerformanceStat {
                agent_uuid: name.to_lowercase(),
                agent_name: name,
                agent_icon: icon,
                matches_played: count,
                wins,
                win_rate_percent: ((wins as f64 / c) * 1000.0).round() / 10.0,
                avg_acs: ((sum_acs as f64 / c) * 10.0).round() / 10.0,
                kd_ratio: ((sum_k as f64 / (sum_d.max(1) as f64)) * 100.0).round() / 100.0,
                hs_percent: ((sum_hs / c) * 10.0).round() / 10.0,
            }
        })
        .collect();
    stats.sort_by(|a, b| b.matches_played.cmp(&a.matches_played));
    stats
}

pub async fn fetch_player_profile(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
    target_puuid: &str,
    force_refresh: bool,
) -> Result<PlayerProfileSnapshot, MyValError> {
    let saved_shard = cache
        .get_meta(&format!("player_shard_{}", target_puuid.trim().to_lowercase()))
        .ok()
        .flatten()
        .filter(|s| !s.is_empty());
    fetch_player_profile_on_shard(
        http,
        limiter,
        cache,
        session,
        headers,
        target_puuid,
        saved_shard.as_deref(),
        force_refresh,
    )
    .await
}

pub async fn fetch_player_profile_on_shard(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
    target_puuid: &str,
    shard_override: Option<&str>,
    force_refresh: bool,
) -> Result<PlayerProfileSnapshot, MyValError> {
    fetch_player_profile_on_shard_ext(
        http,
        limiter,
        cache,
        session,
        headers,
        target_puuid,
        shard_override,
        force_refresh,
        true,
    )
    .await
}

pub async fn fetch_player_profile_on_shard_ext(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
    target_puuid: &str,
    shard_override: Option<&str>,
    force_refresh: bool,
    cache_result: bool,
) -> Result<PlayerProfileSnapshot, MyValError> {
    let target = target_puuid.trim();
    if target.is_empty() {
        return Err(MyValError::InvalidInput("Player PUUID cannot be empty".to_string()));
    }
    if !force_refresh {
        if let Some(cached) = cache.get_cached_player_profile(target, PLAYER_PROFILE_CACHE_TTL_SECS) {
            return Ok(cached);
        }
    }

    let active_shard = shard_override
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(session.shard.as_str());

    let comp_url = format!(
        "{}/mmr/v1/players/{target}/competitiveupdates?startIndex=0&endIndex=15&queue=competitive",
        pd_base(active_shard)
    );
    let puuid_vec = vec![target.to_string()];

    let (mut names, mmr_res, comp_res, recent_ids_res) = tokio::join!(
        fetch_names_batched(http, limiter, cache, active_shard, headers, &puuid_vec),
        fetch_player_mmr_ext(http, limiter, cache, active_shard, headers, target, force_refresh, cache_result),
        limiter.request_json_opt::<RawCompUpdatesResp, _>(|| http.get(&comp_url).headers(headers.clone())),
        fetch_recent_match_ids_ext(http, limiter, cache, active_shard, headers, target, 10, force_refresh, cache_result),
    );

    check_unauthorized_errs([
        mmr_res.as_ref().err(),
        comp_res.as_ref().err(),
        recent_ids_res.as_ref().err(),
    ])?;

    if mmr_res.is_err() && comp_res.is_err() && recent_ids_res.is_err() {
        return Err(mmr_res.unwrap_err());
    }

    let mmr_summary = mmr_res.unwrap_or_default();
    let comp_entries = comp_res.ok().flatten().map(|r| r.matches).unwrap_or_default();
    let recent_ids = recent_ids_res.unwrap_or_default();

    if target.eq_ignore_ascii_case(&session.puuid) && !session.game_name.trim().is_empty() {
        names
            .entry(session.puuid.to_lowercase())
            .or_insert_with(|| (session.game_name.clone(), session.tag_line.clone()));
    }

    let display_name = names
        .get(&target.to_lowercase())
        .or_else(|| names.get(target))
        .map(|(g, t)| {
            if t.trim().is_empty() {
                g.trim().to_string()
            } else {
                format!("{}#{}", g.trim(), t.trim())
            }
        })
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "Valorant Player".to_string());

    let mut rr_by_match: HashMap<String, i32> = HashMap::new();
    for entry in &comp_entries {
        if !entry.match_id.trim().is_empty() && !entry.map_id.trim().is_empty() {
            rr_by_match.insert(entry.match_id.to_lowercase(), entry.ranked_rating_earned);
        }
    }

    let mut match_ids: Vec<String> = Vec::with_capacity(8);
    for entry in &comp_entries {
        if match_ids.len() >= 8 {
            break;
        }
        if entry.match_id.trim().is_empty() || entry.map_id.trim().is_empty() {
            continue;
        }
        if !match_ids.iter().any(|existing| existing.eq_ignore_ascii_case(&entry.match_id)) {
            match_ids.push(entry.match_id.clone());
        }
    }
    if match_ids.len() < 8 {
        for id in recent_ids {
            if !match_ids.iter().any(|existing| existing.eq_ignore_ascii_case(&id)) {
                match_ids.push(id);
                if match_ids.len() >= 8 {
                    break;
                }
            }
        }
    }

    let detail_tasks = match_ids.iter().map(|mid| {
        let hdr = headers.clone();
        let mid_str = mid.clone();
        async move {
            fetch_match_detail_on_shard(http, limiter, cache, active_shard, &hdr, target, &mid_str)
                .await
        }
    });
    let details_res: Vec<Result<MatchDetailSnapshot, MyValError>> =
        futures_util::future::join_all(detail_tasks).await;
    check_unauthorized_errs(details_res.iter().map(|r| r.as_ref().err()))?;

    let mut detail_outcome_by_id: HashMap<String, (bool, bool)> = HashMap::new();
    let mut recent_matches = Vec::new();
    for detail in details_res.into_iter().flatten() {
        let is_draw = !detail.won
            && !detail.queue_id.eq_ignore_ascii_case("deathmatch")
            && detail.my_team_score == detail.enemy_team_score;
        detail_outcome_by_id.insert(detail.match_id.to_lowercase(), (detail.won, is_draw));
        if let Some(me) = detail
            .scoreboard
            .iter()
            .find(|p| p.puuid.eq_ignore_ascii_case(target))
        {
            recent_matches.push(build_match_history_item(
                &detail,
                me,
                rr_by_match.get(&detail.match_id.to_lowercase()).copied(),
            ));
        }
    }

    let rr_trend = build_rr_trend(cache, &comp_entries, &detail_outcome_by_id);

    let matches_analyzed = recent_matches.len() as u32;
    let wins = recent_matches.iter().filter(|m| m.won).count() as u32;
    let losses = recent_matches
        .iter()
        .filter(|m| !m.won && !m.is_draw)
        .count() as u32;
    let total_kills: i32 = recent_matches.iter().map(|m| m.my_kills).sum();
    let total_deaths: i32 = recent_matches.iter().map(|m| m.my_deaths).sum();
    let total_assists: i32 = recent_matches.iter().map(|m| m.my_assists).sum();
    let total_acs: i32 = recent_matches.iter().map(|m| m.my_acs).sum();
    let total_adr: i32 = recent_matches.iter().map(|m| m.my_adr).sum();
    let total_hs: f64 = recent_matches.iter().map(|m| m.my_hs_percent).sum();

    let denom = matches_analyzed.max(1) as f64;
    let decisive_denom = (wins + losses).max(1) as f64;
    let kd_ratio = if matches_analyzed > 0 {
        ((total_kills as f64 / total_deaths.max(1) as f64) * 100.0).round() / 100.0
    } else {
        0.0
    };
    let avg_acs = if matches_analyzed > 0 {
        ((total_acs as f64 / denom) * 10.0).round() / 10.0
    } else {
        0.0
    };
    let avg_adr = if matches_analyzed > 0 {
        ((total_adr as f64 / denom) * 10.0).round() / 10.0
    } else {
        0.0
    };
    let hs_percent = if matches_analyzed > 0 {
        ((total_hs / denom) * 10.0).round() / 10.0
    } else {
        0.0
    };
    let avg_kills = if matches_analyzed > 0 {
        ((total_kills as f64 / denom) * 10.0).round() / 10.0
    } else {
        0.0
    };
    let avg_deaths = if matches_analyzed > 0 {
        ((total_deaths as f64 / denom) * 10.0).round() / 10.0
    } else {
        0.0
    };
    let avg_assists = if matches_analyzed > 0 {
        ((total_assists as f64 / denom) * 10.0).round() / 10.0
    } else {
        0.0
    };
    let win_rate_percent = if wins + losses > 0 {
        ((wins as f64 / decisive_denom) * 1000.0).round() / 10.0
    } else if !rr_trend.is_empty() {
        let w = rr_trend.iter().filter(|u| u.won).count() as f64;
        let dec = rr_trend.iter().filter(|u| !u.is_draw).count().max(1) as f64;
        ((w / dec) * 1000.0).round() / 10.0
    } else {
        0.0
    };

    let agent_stats = compute_agent_stats_from_history(&recent_matches);
    let map_stats = compute_map_stats_from_history(&recent_matches);
    let net_rr_last_10: i32 = rr_trend.iter().take(10).map(|u| u.rr_delta).sum();
    let current_streak_label = compute_streak_label(&rr_trend);

    let (card_id, title_id, account_level) = cache.get_cached_player_identity_meta(target);
    let card_asset = card_id.as_deref().and_then(|id| cache.lookup_player_card(id));
    let player_card_small = card_asset.as_ref().and_then(|c| c.small_art.clone());
    let player_card_wide = card_asset
        .as_ref()
        .and_then(|c| c.wide_art.clone().or_else(|| c.large_art.clone()));
    let player_title = title_id
        .as_deref()
        .and_then(|id| cache.lookup_title(id))
        .map(|t| t.title_text)
        .filter(|t| !t.trim().is_empty());

    let profile = PlayerProfileSnapshot {
        puuid: target.to_string(),
        display_name,
        account_level,
        player_card_small,
        player_card_wide,
        player_title,
        current_rank: mmr_summary.current_rank,
        peak_rank: mmr_summary.peak_rank,
        previous_act_rank: mmr_summary.previous_act_rank,
        leaderboard_rank: mmr_summary.leaderboard_rank,
        matches_analyzed,
        wins,
        losses,
        win_rate_percent,
        kd_ratio,
        avg_acs,
        avg_adr,
        hs_percent,
        avg_kills,
        avg_deaths,
        avg_assists,
        net_rr_last_10,
        current_streak_label,
        rr_trend,
        agent_stats,
        map_stats,
        act_history: mmr_summary.act_history,
        recent_matches,
    };

    if cache_result {
        let _ = cache.put_cached_player_profile(target, &profile);
    }
    Ok(profile)
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct RawRiotAliasEntry {
    pub puuid: String,
    pub active: bool,
    pub alias: Option<RawRiotAliasName>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct RawRiotAliasName {
    #[serde(alias = "gameName")]
    pub game_name: String,
    #[serde(alias = "tagLine")]
    pub tag_line: String,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default, rename_all = "camelCase")]
struct RawOfficialAccountResp {
    pub puuid: String,
    pub game_name: String,
    pub tag_line: String,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct RawHenrikAccountEnvelope {
    pub status: u16,
    pub data: Option<RawHenrikAccountData>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct RawHenrikAccountData {
    pub puuid: String,
    pub region: String,
    pub account_level: i32,
    pub name: String,
    pub tag: String,
    pub card: Option<RawHenrikCard>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct RawHenrikCard {
    pub id: String,
}

pub fn parse_riot_id(input: &str) -> Result<(String, String), MyValError> {
    let trimmed = input.trim();
    let Some((name_part, tag_part)) = trimmed.rsplit_once('#') else {
        return Err(MyValError::InvalidInput(
            "Enter a full Riot ID including tag (e.g. PlayerName#TAG)".to_string(),
        ));
    };
    let name = name_part.trim();
    let tag = tag_part.trim();
    if name.is_empty() || tag.is_empty() {
        return Err(MyValError::InvalidInput(
            "Both Name and #TAG are required (e.g. PlayerName#TAG)".to_string(),
        ));
    }
    Ok((name.to_string(), tag.to_string()))
}

pub struct ResolvedRiotAccount {
    pub puuid: String,
    pub game_name: String,
    pub tag_line: String,
    pub shard_hint: Option<String>,
}

/// Resolves ANY Riot ID (GameName#TagLine) to a PUUID via:
/// 1. Local SQLite name_cache (instant)
/// 2. Riot's RSO-authenticated Account Alias service (api.account.riotgames.com/aliases/v1/aliases)
/// 3. Optional user-configured free HenrikDev (api.henrikdev.xyz) or official Riot Dev (RGAPI-) key
pub async fn resolve_riot_id_to_puuid(
    http: &reqwest::Client,
    cache: &LocalCache,
    session: &RiotSession,
    game_name: &str,
    tag_line: &str,
) -> Result<ResolvedRiotAccount, MyValError> {
    // Tier 1: Local exact cache
    if let Some(puuid) = cache.find_cached_puuid_by_riot_id(game_name, tag_line) {
        let shard_hint = cache
            .get_meta(&format!("player_shard_{}", puuid.to_lowercase()))
            .ok()
            .flatten()
            .filter(|s| !s.is_empty());
        return Ok(ResolvedRiotAccount {
            puuid,
            game_name: game_name.to_string(),
            tag_line: tag_line.to_string(),
            shard_hint,
        });
    }

    // Tier 2: Riot RSO Account Alias lookup (uses user's own Riot Bearer token)
    let mut rso_not_found = false;
    if let Ok(url) = Url::parse_with_params(
        "https://api.account.riotgames.com/aliases/v1/aliases",
        &[("gameName", game_name), ("tagLine", tag_line)],
    ) {
        if let Ok(resp) = http
            .get(url)
            .header("Authorization", format!("Bearer {}", session.access_token))
            .send()
            .await
        {
            let status = resp.status().as_u16();
            if status == 200 {
                if let Ok(entries) = resp.json::<Vec<RawRiotAliasEntry>>().await {
                    let chosen = entries
                        .iter()
                        .find(|e| e.active && !e.puuid.trim().is_empty())
                        .or_else(|| entries.iter().find(|e| !e.puuid.trim().is_empty()));
                    if let Some(entry) = chosen {
                        let gn = entry
                            .alias
                            .as_ref()
                            .map(|a| a.game_name.trim())
                            .filter(|s| !s.is_empty())
                            .unwrap_or(game_name)
                            .to_string();
                        let tl = entry
                            .alias
                            .as_ref()
                            .map(|a| a.tag_line.trim())
                            .filter(|s| !s.is_empty())
                            .unwrap_or(tag_line)
                            .to_string();
                        let _ = cache.put_cached_names(&[(entry.puuid.to_lowercase(), gn.clone(), tl.clone())]);
                        return Ok(ResolvedRiotAccount {
                            puuid: entry.puuid.clone(),
                            game_name: gn,
                            tag_line: tl,
                            shard_hint: None,
                        });
                    }
                    rso_not_found = true;
                }
            } else if status == 404 {
                rso_not_found = true;
            } else if status == 401 {
                return Err(MyValError::Unauthorized(
                    "Riot access token expired during Riot ID lookup".to_string(),
                ));
            } else {
                let err_body = resp.text().await.unwrap_or_default();
                if crate::rate_limit::is_unauthorized_riot_error(status, &err_body) {
                    return Err(MyValError::Unauthorized(format!(
                        "Riot session invalid ({status})"
                    )));
                }
            }
        }
    }

    // Tier 3: Optional user-provided HenrikDev or Official Riot Dev API key
    if let Some(api_key) = cache.get_lookup_api_key() {
        if api_key.to_uppercase().starts_with("RGAPI-") {
            let mut url = Url::parse("https://asia.api.riotgames.com/riot/account/v1/accounts/by-riot-id")
                .map_err(|e| MyValError::Parse(e.to_string()))?;
            if let Ok(mut segs) = url.path_segments_mut() {
                segs.push(game_name);
                segs.push(tag_line);
            }
            let resp = http
                .get(url)
                .header("X-Riot-Token", &api_key)
                .send()
                .await?;
            let status = resp.status().as_u16();
            if status == 200 {
                let parsed: RawOfficialAccountResp = resp.json().await?;
                if !parsed.puuid.trim().is_empty() {
                    let gn = if parsed.game_name.trim().is_empty() {
                        game_name.to_string()
                    } else {
                        parsed.game_name
                    };
                    let tl = if parsed.tag_line.trim().is_empty() {
                        tag_line.to_string()
                    } else {
                        parsed.tag_line
                    };
                    let _ = cache.put_cached_names(&[(parsed.puuid.to_lowercase(), gn.clone(), tl.clone())]);
                    return Ok(ResolvedRiotAccount {
                        puuid: parsed.puuid,
                        game_name: gn,
                        tag_line: tl,
                        shard_hint: None,
                    });
                }
            } else if status == 404 {
                return Err(MyValError::InvalidInput(format!(
                    "No Riot account found for {game_name}#{tag_line}"
                )));
            } else if status == 401 || status == 403 {
                return Err(MyValError::Unauthorized(
                    "Saved Riot API key expired or invalid (Riot Dev keys expire after 24h) — update it in Lookup Settings."
                        .to_string(),
                ));
            }
        } else {
            // HenrikDev API key (free from api.henrikdev.xyz/dashboard)
            let mut url = Url::parse("https://api.henrikdev.xyz/valorant/v1/account")
                .map_err(|e| MyValError::Parse(e.to_string()))?;
            if let Ok(mut segs) = url.path_segments_mut() {
                segs.push(game_name);
                segs.push(tag_line);
            }
            let resp = http
                .get(url)
                .header("Authorization", &api_key)
                .send()
                .await?;
            let status = resp.status().as_u16();
            if status == 200 {
                let env: RawHenrikAccountEnvelope = resp.json().await?;
                if let Some(data) = env.data {
                    if !data.puuid.trim().is_empty() {
                        let gn = if data.name.trim().is_empty() {
                            game_name.to_string()
                        } else {
                            data.name
                        };
                        let tl = if data.tag.trim().is_empty() {
                            tag_line.to_string()
                        } else {
                            data.tag
                        };
                        let shard_hint = if data.region.trim().is_empty() {
                            None
                        } else {
                            Some(region_to_shard(&data.region).shard)
                        };
                        let _ = cache.put_cached_names(&[(data.puuid.to_lowercase(), gn.clone(), tl.clone())]);
                        if let Some(ref sh) = shard_hint {
                            let _ = cache.set_meta(&format!("player_shard_{}", data.puuid.to_lowercase()), sh);
                        }
                        cache.cache_player_identity_meta(
                            &data.puuid,
                            data.card.as_ref().map(|c| c.id.as_str()),
                            None,
                            Some(data.account_level),
                        );
                        return Ok(ResolvedRiotAccount {
                            puuid: data.puuid,
                            game_name: gn,
                            tag_line: tl,
                            shard_hint,
                        });
                    }
                }
            } else if status == 404 {
                return Err(MyValError::InvalidInput(format!(
                    "No Valorant account found for {game_name}#{tag_line}"
                )));
            } else if status == 401 || status == 403 {
                return Err(MyValError::Unauthorized(
                    "Saved HenrikDev API key was rejected — check your key at api.henrikdev.xyz/dashboard."
                        .to_string(),
                ));
            }
        }
    }

    if rso_not_found {
        return Err(MyValError::InvalidInput(format!(
            "No Riot account found for {game_name}#{tag_line}"
        )));
    }

    Err(MyValError::InvalidInput(
        "Riot requires an API key to look up players you haven't played with yet. Add a free HenrikDev key (api.henrikdev.xyz/dashboard) or Riot Dev key below to search any player globally."
            .to_string(),
    ))
}

pub async fn lookup_player_profile_by_riot_id(
    http: &reqwest::Client,
    limiter: &RateLimiter,
    cache: &LocalCache,
    session: &RiotSession,
    headers: &HeaderMap,
    riot_id_input: &str,
) -> Result<PlayerProfileSnapshot, MyValError> {
    let (game_name, tag_line) = parse_riot_id(riot_id_input)?;
    let resolved = resolve_riot_id_to_puuid(http, cache, session, &game_name, &tag_line).await?;

    let initial_shard = resolved
        .shard_hint
        .as_deref()
        .unwrap_or(session.shard.as_str());
    let mut winning_shard = initial_shard.to_string();
    let mut profile = fetch_player_profile_on_shard_ext(
        http,
        limiter,
        cache,
        session,
        headers,
        &resolved.puuid,
        Some(initial_shard),
        false,
        false,
    )
    .await?;

    // If shard wasn't known and home shard had zero data, probe the other Valorant shards automatically
    if resolved.shard_hint.is_none()
        && profile.current_rank.tier == 0
        && profile.recent_matches.is_empty()
        && profile.rr_trend.is_empty()
    {
        for alt_shard in ["na", "eu", "ap", "kr"] {
            if alt_shard.eq_ignore_ascii_case(initial_shard) {
                continue;
            }
            match fetch_player_profile_on_shard_ext(
                http,
                limiter,
                cache,
                session,
                headers,
                &resolved.puuid,
                Some(alt_shard),
                true,
                false,
            )
            .await
            {
                Err(e) if e.is_unauthorized() => return Err(e),
                Ok(alt_profile)
                    if alt_profile.current_rank.tier > 0
                        || !alt_profile.recent_matches.is_empty()
                        || !alt_profile.rr_trend.is_empty() =>
                {
                    let _ = cache.set_meta(
                        &format!("player_shard_{}", resolved.puuid.to_lowercase()),
                        alt_shard,
                    );
                    winning_shard = alt_shard.to_string();
                    profile = alt_profile;
                    break;
                }
                _ => {}
            }
        }
    }

    if profile.display_name == "Valorant Player" || profile.display_name.trim().is_empty() {
        profile.display_name = format!("{}#{}", resolved.game_name, resolved.tag_line);
    }
    if resolved.shard_hint.is_some()
        || profile.current_rank.tier > 0
        || !profile.recent_matches.is_empty()
        || !profile.rr_trend.is_empty()
    {
        let _ = cache.set_meta(
            &format!("player_shard_{}", resolved.puuid.to_lowercase()),
            &winning_shard,
        );
        let _ = cache.put_cached_player_profile(&resolved.puuid, &profile);
    }

    Ok(profile)
}

#[cfg(test)]
pub(crate) fn parse_match_detail_json_for_test(
    cache: &LocalCache,
    my_puuid: &str,
    raw_json: &str,
) -> MatchDetailSnapshot {
    let raw: RawMatchDetailResp = serde_json::from_str(raw_json).expect("valid match detail JSON");
    parse_match_detail(cache, my_puuid, &HashMap::new(), raw)
}
