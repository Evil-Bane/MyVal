use std::collections::HashMap;

use base64::engine::general_purpose::STANDARD;
use base64::Engine;
use chrono::Utc;
use reqwest::header::{HeaderMap, HeaderValue, AUTHORIZATION, CONTENT_TYPE};
use serde::Deserialize;
use url::Url;

use crate::error::MyValError;
use crate::models::auth::{RefreshedSessionBundle, RegionShard, RiotSession};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedRedirectTokens {
    pub access_token: String,
    pub id_token: String,
    pub expires_in_secs: i64,
}

#[derive(Debug, Deserialize)]
struct EntitlementsResp {
    entitlements_token: String,
}

#[derive(Debug, Deserialize)]
struct UserInfoResp {
    sub: String,
    #[serde(default)]
    acct: Option<UserInfoAcct>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct UserInfoAcct {
    game_name: String,
    tag_line: String,
}

#[derive(Debug, Deserialize)]
struct RiotGeoResp {
    #[serde(default)]
    affinities: RiotGeoAffinities,
}

#[derive(Debug, Default, Deserialize)]
#[serde(default)]
struct RiotGeoAffinities {
    live: String,
}

pub fn build_riot_login_url() -> String {
    "https://auth.riotgames.com/authorize?redirect_uri=https%3A%2F%2Fplayvalorant.com%2Fopt_in&client_id=play-valorant-web-prod&response_type=token%20id_token&nonce=1&scope=account%20openid".to_string()
}

pub fn parse_redirect_url(redirect_url: &str) -> Result<ParsedRedirectTokens, MyValError> {
    let parsed = Url::parse(redirect_url.trim())
        .map_err(|e| MyValError::InvalidInput(format!("Invalid redirect URL: {e}")))?;

    let mut params: HashMap<String, String> = HashMap::new();
    if let Some(fragment) = parsed.fragment() {
        for (k, v) in url::form_urlencoded::parse(fragment.as_bytes()) {
            params.insert(k.into_owned(), v.into_owned());
        }
    }
    for (k, v) in parsed.query_pairs() {
        params.entry(k.into_owned()).or_insert_with(|| v.into_owned());
    }

    if let Some(err) = params.get("error") {
        let desc = params
            .get("error_description")
            .cloned()
            .unwrap_or_else(|| err.clone());
        return Err(MyValError::Unauthorized(desc));
    }

    let access_token = params
        .get("access_token")
        .filter(|s| !s.is_empty())
        .cloned()
        .ok_or_else(|| MyValError::InvalidInput("Missing access_token in redirect URL".to_string()))?;

    let id_token = params
        .get("id_token")
        .filter(|s| !s.is_empty())
        .cloned()
        .ok_or_else(|| MyValError::InvalidInput("Missing id_token in redirect URL".to_string()))?;

    let expires_in_secs = params
        .get("expires_in")
        .and_then(|s| s.parse::<i64>().ok())
        .filter(|v| (60..=86_400 * 30).contains(v))
        .unwrap_or(3600);

    Ok(ParsedRedirectTokens {
        access_token,
        id_token,
        expires_in_secs,
    })
}

pub fn region_to_shard(region: &str) -> RegionShard {
    let norm = region.trim().to_lowercase();
    let region_clean = if norm.is_empty() {
        "na".to_string()
    } else {
        norm.clone()
    };
    let shard = match region_clean.as_str() {
        "latam" | "br" => "na".to_string(),
        "eu" | "ap" | "kr" | "na" => region_clean.clone(),
        _ => "na".to_string(),
    };
    RegionShard {
        region: region_clean,
        shard,
    }
}

pub fn build_client_platform_b64() -> String {
    let json = r#"{"platformType":"PC","platformOS":"Windows","platformOSVersion":"10.0.19042.1.256.64bit","platformChipset":"Unknown"}"#;
    STANDARD.encode(json.as_bytes())
}

pub fn build_riot_headers(
    session: &RiotSession,
    riot_client_version: &str,
) -> Result<HeaderMap, MyValError> {
    let mut headers = HeaderMap::new();
    let bearer = format!("Bearer {}", session.access_token);
    headers.insert(
        AUTHORIZATION,
        HeaderValue::from_str(&bearer).map_err(|e| MyValError::InvalidInput(e.to_string()))?,
    );
    headers.insert(
        "X-Riot-Entitlements-JWT",
        HeaderValue::from_str(&session.entitlements_token)
            .map_err(|e| MyValError::InvalidInput(e.to_string()))?,
    );
    headers.insert(
        "X-Riot-ClientPlatform",
        HeaderValue::from_str(&build_client_platform_b64())
            .map_err(|e| MyValError::InvalidInput(e.to_string()))?,
    );
    headers.insert(
        "X-Riot-ClientVersion",
        HeaderValue::from_str(riot_client_version)
            .map_err(|e| MyValError::InvalidInput(e.to_string()))?,
    );
    headers.insert(CONTENT_TYPE, HeaderValue::from_static("application/json"));
    Ok(headers)
}

async fn complete_auth_from_redirect_url_with_fallback(
    http: &reqwest::Client,
    redirect_url: &str,
    fallback_region: Option<(&str, &str)>,
) -> Result<RiotSession, MyValError> {
    let tokens = parse_redirect_url(redirect_url)?;

    let (ent_res, user_res, geo_res) = tokio::join!(
        http.post("https://entitlements.auth.riotgames.com/api/token/v1")
            .bearer_auth(&tokens.access_token)
            .header(CONTENT_TYPE, "application/json")
            .body("{}")
            .send(),
        http.get("https://auth.riotgames.com/userinfo")
            .bearer_auth(&tokens.access_token)
            .send(),
        http.put("https://riot-geo.pas.si.riotgames.com/pas/v1/product/valorant")
            .bearer_auth(&tokens.access_token)
            .json(&serde_json::json!({ "id_token": tokens.id_token }))
            .send(),
    );

    let ent_resp = ent_res?;
    if ent_resp.status().as_u16() == 401 {
        return Err(MyValError::Unauthorized("Access token rejected by entitlements".to_string()));
    }
    if !ent_resp.status().is_success() {
        return Err(MyValError::Api {
            status: ent_resp.status().as_u16(),
            message: "Failed to fetch Riot entitlements JWT".to_string(),
        });
    }
    let entitlements_token = ent_resp.json::<EntitlementsResp>().await?.entitlements_token;

    let user_resp = user_res?;
    if user_resp.status().as_u16() == 401 {
        return Err(MyValError::Unauthorized("Access token rejected by Riot userinfo".to_string()));
    }
    if !user_resp.status().is_success() {
        return Err(MyValError::Api {
            status: user_resp.status().as_u16(),
            message: "Failed to fetch Riot userinfo".to_string(),
        });
    }
    let user_info: UserInfoResp = user_resp.json().await?;
    let acct = user_info.acct.unwrap_or_default();

    let geo_resp = geo_res?;
    let geo_status = geo_resp.status().as_u16();
    let rs = if geo_resp.status().is_success() {
        let region_raw = geo_resp
            .json::<RiotGeoResp>()
            .await
            .map(|g| g.affinities.live)
            .unwrap_or_default();
        if region_raw.trim().is_empty() {
            if let Some((reg, sh)) = fallback_region {
                RegionShard {
                    region: reg.to_string(),
                    shard: sh.to_string(),
                }
            } else {
                return Err(MyValError::Network(
                    "Riot geo service returned empty affinity — please retry".to_string(),
                ));
            }
        } else {
            region_to_shard(&region_raw)
        }
    } else if let Some((reg, sh)) = fallback_region {
        if geo_status == 401 {
            return Err(MyValError::Unauthorized("Access token rejected by riot-geo".to_string()));
        }
        RegionShard {
            region: reg.to_string(),
            shard: sh.to_string(),
        }
    } else if geo_status == 401 {
        return Err(MyValError::Unauthorized("Access token rejected by riot-geo".to_string()));
    } else {
        return Err(MyValError::Api {
            status: geo_status,
            message: "Failed to detect Riot server region — please retry".to_string(),
        });
    };

    Ok(RiotSession {
        puuid: user_info.sub,
        game_name: acct.game_name,
        tag_line: acct.tag_line,
        region: rs.region,
        shard: rs.shard,
        access_token: tokens.access_token,
        id_token: tokens.id_token,
        entitlements_token,
        expires_at_epoch_secs: Utc::now().timestamp().saturating_add(tokens.expires_in_secs),
    })
}

/// Completes on-device Riot Sign-On after the visible WebView redirects with tokens.
pub async fn complete_auth_from_redirect_url(
    http: &reqwest::Client,
    redirect_url: &str,
) -> Result<RiotSession, MyValError> {
    complete_auth_from_redirect_url_with_fallback(http, redirect_url, None).await
}

/// Merges `Set-Cookie` response headers into an existing Riot `Cookie` header string,
/// preserving long-lived sliding cookies (`tdid`, `csid`, `clid`, `sub`, `ssid`) across refreshes.
pub fn merge_cookie_headers(existing_cookie_header: &str, set_cookies: &[String]) -> String {
    let mut order: Vec<String> = Vec::new();
    let mut values: HashMap<String, String> = HashMap::new();

    for part in existing_cookie_header.split(';') {
        let trimmed = part.trim();
        if let Some((name, val)) = trimmed.split_once('=') {
            let clean_name = name.trim().to_string();
            let clean_val = val.trim().to_string();
            if !clean_name.is_empty() && !clean_val.is_empty() {
                if !values.contains_key(&clean_name) {
                    order.push(clean_name.clone());
                }
                values.insert(clean_name, clean_val);
            }
        }
    }

    for sc in set_cookies {
        let first_pair = sc.split(';').next().unwrap_or("").trim();
        if let Some((name, val)) = first_pair.split_once('=') {
            let clean_name = name.trim().to_string();
            let clean_val = val.trim().to_string();
            if clean_name.is_empty() {
                continue;
            }
            if clean_val.is_empty() || clean_val.eq_ignore_ascii_case("deleted") {
                values.remove(&clean_name);
                order.retain(|n| n != &clean_name);
            } else {
                if !values.contains_key(&clean_name) {
                    order.push(clean_name.clone());
                }
                values.insert(clean_name, clean_val);
            }
        }
    }

    order
        .into_iter()
        .filter_map(|k| values.get(&k).map(|v| format!("{k}={v}")))
        .collect::<Vec<_>>()
        .join("; ")
}

const DEFAULT_MOBILE_USER_AGENT: &str =
    "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

/// Silently refreshes an existing Riot session using `auth.riotgames.com` SSO cookies,
/// returning both the fresh session AND the rotated merged cookie header string.
pub async fn refresh_session_from_cookie_bundle(
    http: &reqwest::Client,
    cookie_header: &str,
    user_agent: Option<&str>,
    fallback_region: Option<(&str, &str)>,
) -> Result<RefreshedSessionBundle, MyValError> {
    let mut merged_cookies = cookie_header.trim().to_string();
    if merged_cookies.is_empty() {
        return Err(MyValError::Unauthorized(
            "No Riot SSO cookies present".to_string(),
        ));
    }
    let ua = user_agent
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(DEFAULT_MOBILE_USER_AGENT);
    let no_redirect = reqwest::Client::builder()
        .redirect(reqwest::redirect::Policy::none())
        .user_agent(ua)
        .timeout(std::time::Duration::from_secs(15))
        .build()?;

    let mut current_url = build_riot_login_url();
    for _hop in 0..4 {
        let resp = no_redirect
            .get(&current_url)
            .header(reqwest::header::COOKIE, &merged_cookies)
            .send()
            .await?;

        let set_cookies: Vec<String> = resp
            .headers()
            .get_all(reqwest::header::SET_COOKIE)
            .iter()
            .filter_map(|v| v.to_str().ok().map(ToString::to_string))
            .collect();
        if !set_cookies.is_empty() {
            merged_cookies = merge_cookie_headers(&merged_cookies, &set_cookies);
        }

        let Some(loc) = resp
            .headers()
            .get(reqwest::header::LOCATION)
            .and_then(|v| v.to_str().ok())
            .map(str::to_string)
        else {
            break;
        };

        if loc.contains("access_token=") {
            let session =
                complete_auth_from_redirect_url_with_fallback(http, &loc, fallback_region).await?;
            return Ok(RefreshedSessionBundle {
                session,
                merged_cookies,
            });
        }

        let next_url = if loc.starts_with('/') {
            format!("https://auth.riotgames.com{loc}")
        } else {
            loc
        };
        if !next_url.starts_with("https://auth.riotgames.com/") {
            break;
        }
        current_url = next_url;
    }

    Err(MyValError::Unauthorized(
        "Riot SSO cookie expired — re-authentication required".to_string(),
    ))
}

pub async fn refresh_session_from_cookie(
    http: &reqwest::Client,
    cookie_header: &str,
) -> Result<RiotSession, MyValError> {
    refresh_session_from_cookie_bundle(http, cookie_header, None, None)
        .await
        .map(|b| b.session)
}

pub fn serialize_session_json(session: &crate::models::auth::RiotSession) -> String {
    serde_json::to_string(session).unwrap_or_default()
}
