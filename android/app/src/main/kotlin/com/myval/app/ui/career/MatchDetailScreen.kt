package com.myval.app.ui.career

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.myval.app.ui.components.GlossyCardBrush
import com.myval.app.ui.components.GlossyElevatedBrush
import com.myval.app.ui.components.InnerCardShape
import com.myval.app.ui.components.SharpCardShape
import com.myval.app.ui.components.SharpChipShape
import com.myval.app.ui.components.TacticalBadge
import com.myval.app.ui.components.formatDuration
import com.myval.app.ui.components.friendlyQueueLabel
import com.myval.app.ui.components.matchResultColor
import com.myval.app.ui.components.matchResultTag
import com.myval.app.ui.components.parseHexColor
import com.myval.app.ui.components.stackBadgeColor
import com.myval.app.ui.theme.ObsidianBg
import com.myval.app.ui.theme.SurfaceCard
import com.myval.app.ui.theme.SurfaceElevated
import com.myval.app.ui.theme.SurfaceStroke
import com.myval.app.ui.theme.TextMuted
import com.myval.app.ui.theme.TextPrimary
import com.myval.app.ui.theme.TextSecondary
import com.myval.app.ui.theme.ValAmber
import com.myval.app.ui.theme.ValCyan
import com.myval.app.ui.theme.ValDrawSlate
import com.myval.app.ui.theme.ValGold
import com.myval.app.ui.theme.ValGreen
import com.myval.app.ui.theme.ValPurple
import com.myval.app.ui.theme.ValRed
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import uniffi.myval_ffi.MatchDetailSnapshot
import uniffi.myval_ffi.MatchWeaponStat
import uniffi.myval_ffi.PlayerDuelRecord
import uniffi.myval_ffi.ReplayPlayerSnapshot
import uniffi.myval_ffi.RoundKillEvent
import uniffi.myval_ffi.RoundReplayData
import uniffi.myval_ffi.ScoreboardPlayer
import kotlin.math.PI

private enum class HeatmapMetric(val label: String) {
    KILLS("Kills"),
    DEATHS("Deaths"),
    FIRST_BLOODS("First Bloods"),
    PLANTS("Plants"),
}

private enum class HeatmapHalf(val label: String) {
    ALL("All Rounds"),
    FIRST_HALF("1st Half"),
    SECOND_HALF("2nd Half"),
}

private enum class ReplaySpeed(val label: String, val stepDelayMs: Long, val animMs: Int) {
    SLOW("0.7x", 2_400L, 420),
    NORMAL("1x", 1_400L, 280),
    FAST("2x", 750L, 180),
}

private enum class MatchDetailTab(val label: String) {
    SCOREBOARD("Scoreboard"),
    PERFORMANCE("Performance"),
    DUELS("Head-to-Head"),
    ROUNDS("Rounds & Econ"),
}

private enum class ScoreboardLayout {
    TEAM_BASED,
    COMBINED,
}

private enum class ScoreboardSort(val label: String) {
    ACS("ACS"),
    KD("K/D"),
    ADR("ADR"),
    KAST("KAST%"),
    DD_DELTA("DDΔ"),
    FIRST_KILLS("FK"),
}

private sealed class RoundTimelineEvent(
    val timeSecs: Double,
    val shortTag: String,
    val summary: String,
    val playerPositions: List<ReplayPlayerSnapshot>,
) {
    class Kill(
        killIndex: Int,
        val kill: RoundKillEvent,
        val isFirstBlood: Boolean,
        val isTrade: Boolean,
    ) : RoundTimelineEvent(
        timeSecs = kill.timeInRoundSecs,
        shortTag = if (killIndex == 0) "FB" else "K${killIndex + 1}",
        summary = "${kill.killerName} [${kill.weaponName}] → ${kill.victimName}",
        playerPositions = kill.playerPositions,
    )

    class Plant(
        timeSecs: Double,
        site: String?,
        planterName: String?,
        positions: List<ReplayPlayerSnapshot>,
    ) : RoundTimelineEvent(
        timeSecs = timeSecs,
        shortTag = if (!site.isNullOrBlank()) "PLANT $site" else "PLANT",
        summary = "Spike planted${site?.let { " ($it)" } ?: ""}${planterName?.let { " by $it" } ?: ""}",
        playerPositions = positions,
    )

    class Defuse(
        timeSecs: Double,
        defuserName: String?,
        positions: List<ReplayPlayerSnapshot>,
    ) : RoundTimelineEvent(
        timeSecs = timeSecs,
        shortTag = "DEFUSE",
        summary = "Spike defused${defuserName?.let { " by $it" } ?: ""}",
        playerPositions = positions,
    )
}

/**
 * Full-screen Match Report overlay featuring:
 * - Match Hero Banner (map splash, score, party stack badges, viewed-player KPI strip)
 * - Collapsed-by-default 2D Replay & Thermal Heatmap media player (expands on tap)
 * - Tabbed Tracker analytics: Scoreboard (Team-Based or Combined + sort), Performance,
 *   Head-to-Head Duel Matrix, and Rounds & Economy breakdown.
 */
@Composable
internal fun MatchReplayAndScoreboardView(
    detail: MatchDetailSnapshot,
    activeSessionPuuid: String? = null,
    onInspectPlayer: (puuid: String, displayName: String) -> Unit = { _, _ -> },
    onClose: () -> Unit,
) {
    val viewedPlayer = remember(detail.scoreboard, activeSessionPuuid) {
        detail.scoreboard.firstOrNull { it.isMe }
            ?: activeSessionPuuid?.let { active ->
                detail.scoreboard.firstOrNull { it.puuid.equals(active, ignoreCase = true) }
            }
            ?: detail.scoreboard.firstOrNull { it.teamId.equals(detail.myTeamId, ignoreCase = true) }
            ?: detail.scoreboard.firstOrNull()
    }
    val viewedPuuid = viewedPlayer?.puuid

    val isDraw = detail.myTeamScore == detail.enemyTeamScore && !detail.won
    val resultAccent = matchResultColor(won = detail.won, isDraw = isDraw)
    val resultTag = matchResultTag(won = detail.won, isDraw = isDraw)

    val distinctTeams = remember(detail.scoreboard) {
        detail.scoreboard.map { it.teamId.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().size
    }
    val isTeamModeSupported = distinctTeams <= 2

    var activeTab by remember(detail.matchId) { mutableStateOf(MatchDetailTab.SCOREBOARD) }
    var scoreboardLayout by remember(detail.matchId, isTeamModeSupported) {
        mutableStateOf(if (isTeamModeSupported) ScoreboardLayout.TEAM_BASED else ScoreboardLayout.COMBINED)
    }
    var scoreboardSort by remember(detail.matchId) { mutableStateOf(ScoreboardSort.ACS) }
    var selectedPerfPuuid by remember(detail.matchId, viewedPuuid) { mutableStateOf(viewedPuuid) }

    // Media-player state for the collapsible 2D Tactical Replay & Heatmaps card
    var replayExpanded by remember(detail.matchId) { mutableStateOf(false) }
    var selectedRoundIdx by remember(detail.matchId) { mutableIntStateOf(0) }
    var heatmapMode by remember(detail.matchId) { mutableStateOf(false) }
    var heatmapMetric by remember(detail.matchId) { mutableStateOf(HeatmapMetric.KILLS) }
    var heatmapHalf by remember(detail.matchId) { mutableStateOf(HeatmapHalf.ALL) }
    var heatmapScope by remember(detail.matchId, viewedPuuid) {
        mutableStateOf(viewedPuuid?.lowercase() ?: "ALL")
    }
    var replaySpeed by remember(detail.matchId) { mutableStateOf(ReplaySpeed.NORMAL) }
    var selectedEventIdx by remember(detail.matchId, selectedRoundIdx) { mutableIntStateOf(0) }
    var isAutoPlaying by remember(detail.matchId, selectedRoundIdx) { mutableStateOf(false) }

    val activeRound = detail.rounds.getOrNull(selectedRoundIdx)
    val timelineEvents = remember(activeRound) {
        if (activeRound == null) {
            emptyList()
        } else {
            buildList {
                activeRound.kills.forEachIndexed { idx, k ->
                    val isFirstBlood = idx == 0
                    val isTrade = (0 until idx).any { prevIdx ->
                        val prev = activeRound.kills[prevIdx]
                        val dt = k.timeInRoundSecs - prev.timeInRoundSecs
                        dt in 0.0..5.0 &&
                            prev.killerPuuid.equals(k.victimPuuid, ignoreCase = true) &&
                            !prev.killerTeam.equals(k.killerTeam, ignoreCase = true)
                    }
                    add(RoundTimelineEvent.Kill(idx, k, isFirstBlood = isFirstBlood, isTrade = isTrade))
                }
                val pt = activeRound.plantTimeSecs
                if (pt != null && activeRound.plantNormX != null && activeRound.plantNormY != null) {
                    add(
                        RoundTimelineEvent.Plant(
                            timeSecs = pt,
                            site = activeRound.plantSite,
                            planterName = activeRound.planterName,
                            positions = activeRound.plantPlayerPositions,
                        ),
                    )
                }
                val dt = activeRound.defuseTimeSecs
                if (dt != null && activeRound.defuseNormX != null && activeRound.defuseNormY != null) {
                    add(
                        RoundTimelineEvent.Defuse(
                            timeSecs = dt,
                            defuserName = activeRound.defuserName,
                            positions = activeRound.defusePlayerPositions,
                        ),
                    )
                }
            }.sortedBy { it.timeSecs }
        }
    }

    val safeEventIdx = if (timelineEvents.isEmpty()) 0 else selectedEventIdx.coerceIn(0, timelineEvents.lastIndex)
    val activeEvent = timelineEvents.getOrNull(safeEventIdx)

    LaunchedEffect(replayExpanded, isAutoPlaying, safeEventIdx, timelineEvents.size, heatmapMode, replaySpeed) {
        if (replayExpanded && isAutoPlaying && !heatmapMode && timelineEvents.isNotEmpty()) {
            delay(replaySpeed.stepDelayMs)
            if (safeEventIdx < timelineEvents.lastIndex) {
                selectedEventIdx = safeEventIdx + 1
            } else {
                isAutoPlaying = false
            }
        }
    }

    val enemyDuelRecords = remember(detail.duels) {
        detail.duels.associate { d -> d.opponentPuuid.trim().lowercase() to (d.kills to d.deaths) }
    }

    val matchMvpPuuid = remember(detail.scoreboard) {
        detail.scoreboard.maxByOrNull { it.acs }?.puuid
    }
    val allyMvpPuuid = remember(detail.scoreboard, detail.myTeamId) {
        detail.scoreboard.filter { it.teamId.equals(detail.myTeamId, ignoreCase = true) }
            .maxByOrNull { it.acs }?.puuid
    }
    val enemyMvpPuuid = remember(detail.scoreboard, detail.myTeamId) {
        detail.scoreboard.filter { !it.teamId.equals(detail.myTeamId, ignoreCase = true) }
            .maxByOrNull { it.acs }?.puuid
    }

    val sortedScoreboard = remember(detail.scoreboard, scoreboardSort) {
        sortScoreboardPlayers(detail.scoreboard, scoreboardSort)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCard)
                .border(0.5.dp, SurfaceStroke)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close match report", tint = TextPrimary)
            }
            Spacer(modifier = Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = detail.mapName.uppercase(),
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TacticalBadge(resultTag, resultAccent)
                    Text(
                        text = "${detail.myTeamScore} - ${detail.enemyTeamScore}",
                        fontWeight = FontWeight.Black,
                        fontSize = 14.sp,
                        color = resultAccent,
                    )
                }
                Text(
                    text = "${friendlyQueueLabel(detail.queueId)} • ${formatDuration(detail.durationSecs)}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            detail.myPartyLabel?.takeIf { it.isNotBlank() }?.let { partyLabel ->
                TacticalBadge(partyLabel, ValPurple)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Match Hero Summary Card
            item {
                MatchHeroCard(
                    detail = detail,
                    viewedPlayer = viewedPlayer,
                    resultTag = resultTag,
                    resultAccent = resultAccent,
                )
            }

            // 2. Collapsible 2D Replay & Thermal Heatmap Media-Player Card (Collapsed on Entry)
            item {
                CollapsibleReplayMediaCard(
                    detail = detail,
                    replayExpanded = replayExpanded,
                    onToggleExpand = { expand ->
                        replayExpanded = expand
                        if (!expand) isAutoPlaying = false
                    },
                    heatmapMode = heatmapMode,
                    onSelectHeatmapMode = { isHeatmap ->
                        heatmapMode = isHeatmap
                        isAutoPlaying = false
                        replayExpanded = true
                    },
                    selectedRoundIdx = selectedRoundIdx,
                    onSelectRound = { idx ->
                        selectedRoundIdx = idx
                        selectedEventIdx = 0
                        isAutoPlaying = false
                    },
                    activeRound = activeRound,
                    timelineEvents = timelineEvents,
                    safeEventIdx = safeEventIdx,
                    activeEvent = activeEvent,
                    isAutoPlaying = isAutoPlaying,
                    onToggleAutoPlay = {
                        if (!isAutoPlaying && safeEventIdx >= timelineEvents.lastIndex) {
                            selectedEventIdx = 0
                        }
                        isAutoPlaying = !isAutoPlaying
                    },
                    onSelectEvent = { idx ->
                        isAutoPlaying = false
                        selectedEventIdx = idx
                    },
                    replaySpeed = replaySpeed,
                    onCycleSpeed = {
                        val next = (ReplaySpeed.entries.indexOf(replaySpeed) + 1) % ReplaySpeed.entries.size
                        replaySpeed = ReplaySpeed.entries[next]
                    },
                    heatmapMetric = heatmapMetric,
                    onSelectHeatmapMetric = { heatmapMetric = it },
                    heatmapHalf = heatmapHalf,
                    onSelectHeatmapHalf = { heatmapHalf = it },
                    heatmapScope = heatmapScope,
                    onSelectHeatmapScope = { heatmapScope = it },
                    viewedPuuid = viewedPuuid,
                )
            }

            // 3. Tracker-Style 4-Tab Bar
            item {
                MatchDetailTabStrip(
                    activeTab = activeTab,
                    onSelectTab = { activeTab = it },
                )
            }

            // 4. Tab Content
            when (activeTab) {
                MatchDetailTab.SCOREBOARD -> {
                    item {
                        ScoreboardControlsBar(
                            layout = scoreboardLayout,
                            isTeamModeSupported = isTeamModeSupported,
                            onSelectLayout = { scoreboardLayout = it },
                            sort = scoreboardSort,
                            onSelectSort = { scoreboardSort = it },
                        )
                    }

                    if (scoreboardLayout == ScoreboardLayout.TEAM_BASED && isTeamModeSupported) {
                        val allies = sortedScoreboard.filter { it.teamId.equals(detail.myTeamId, ignoreCase = true) }
                        val enemies = sortedScoreboard.filter { !it.teamId.equals(detail.myTeamId, ignoreCase = true) }

                        if (allies.isNotEmpty()) {
                            item {
                                TeamSectionHeader(
                                    title = "YOUR TEAM",
                                    players = allies,
                                    accent = ValCyan,
                                    teamScore = detail.myTeamScore,
                                )
                            }
                            itemsIndexed(allies, key = { idx, p -> "ally_${idx}_${p.puuid}" }) { idx, p ->
                                MatchScoreboardPlayerCard(
                                    player = p,
                                    rankPosition = idx + 1,
                                    showRankPosition = false,
                                    isAlly = true,
                                    isMatchMvp = p.puuid == matchMvpPuuid,
                                    isTeamMvp = p.puuid != matchMvpPuuid && p.puuid == allyMvpPuuid,
                                    isActualSelf = activeSessionPuuid != null && p.puuid.equals(activeSessionPuuid, ignoreCase = true),
                                    isViewed = p.puuid.equals(viewedPuuid, ignoreCase = true),
                                    duelVsViewed = null,
                                    onClick = { onInspectPlayer(p.puuid, p.displayName) },
                                )
                            }
                        }

                        if (enemies.isNotEmpty()) {
                            item {
                                TeamSectionHeader(
                                    title = "ENEMY TEAM",
                                    players = enemies,
                                    accent = ValRed,
                                    teamScore = detail.enemyTeamScore,
                                )
                            }
                            itemsIndexed(enemies, key = { idx, p -> "enemy_${idx}_${p.puuid}" }) { idx, p ->
                                MatchScoreboardPlayerCard(
                                    player = p,
                                    rankPosition = idx + 1,
                                    showRankPosition = false,
                                    isAlly = false,
                                    isMatchMvp = p.puuid == matchMvpPuuid,
                                    isTeamMvp = p.puuid != matchMvpPuuid && p.puuid == enemyMvpPuuid,
                                    isActualSelf = activeSessionPuuid != null && p.puuid.equals(activeSessionPuuid, ignoreCase = true),
                                    isViewed = p.puuid.equals(viewedPuuid, ignoreCase = true),
                                    duelVsViewed = enemyDuelRecords[p.puuid.trim().lowercase()],
                                    onClick = { onInspectPlayer(p.puuid, p.displayName) },
                                )
                            }
                        }
                    } else {
                        itemsIndexed(sortedScoreboard, key = { idx, p -> "lb_${idx}_${p.puuid}" }) { idx, p ->
                            val isAlly = p.teamId.equals(detail.myTeamId, ignoreCase = true)
                            val isTeamMvp = p.puuid != matchMvpPuuid &&
                                (p.puuid == allyMvpPuuid || p.puuid == enemyMvpPuuid)
                            MatchScoreboardPlayerCard(
                                player = p,
                                rankPosition = idx + 1,
                                showRankPosition = true,
                                isAlly = isAlly,
                                isMatchMvp = p.puuid == matchMvpPuuid,
                                isTeamMvp = isTeamMvp,
                                isActualSelf = activeSessionPuuid != null && p.puuid.equals(activeSessionPuuid, ignoreCase = true),
                                isViewed = p.puuid.equals(viewedPuuid, ignoreCase = true),
                                duelVsViewed = if (!isAlly) enemyDuelRecords[p.puuid.trim().lowercase()] else null,
                                onClick = { onInspectPlayer(p.puuid, p.displayName) },
                            )
                        }
                    }
                }

                MatchDetailTab.PERFORMANCE -> {
                    val targetPlayer = detail.scoreboard.firstOrNull {
                        selectedPerfPuuid != null && it.puuid.equals(selectedPerfPuuid, ignoreCase = true)
                    } ?: viewedPlayer
                    val totalRoundsPlayed = (detail.myTeamScore + detail.enemyTeamScore).coerceAtLeast(detail.rounds.size).coerceAtLeast(1)

                    if (detail.scoreboard.isNotEmpty()) {
                        item {
                            PerformancePlayerPickerRow(
                                players = sortedScoreboard,
                                myTeamId = detail.myTeamId,
                                selectedPuuid = targetPlayer?.puuid,
                                viewedPuuid = viewedPuuid,
                                onSelectPlayer = { selectedPerfPuuid = it },
                            )
                        }
                    }

                    if (targetPlayer != null) {
                        item {
                            PlayerPerformanceDeepCard(
                                player = targetPlayer,
                                totalRoundsPlayed = totalRoundsPlayed,
                                isAlly = targetPlayer.teamId.equals(detail.myTeamId, ignoreCase = true),
                                onInspectPlayer = { onInspectPlayer(targetPlayer.puuid, targetPlayer.displayName) },
                            )
                        }
                    }

                    val showWeapons = detail.weaponStats.isNotEmpty() &&
                        (targetPlayer == null || targetPlayer.puuid.equals(viewedPuuid, ignoreCase = true))
                    if (showWeapons) {
                        item {
                            WeaponKillBreakdownCard(
                                playerName = targetPlayer?.displayName ?: "Viewed Player",
                                weapons = detail.weaponStats,
                            )
                        }
                    }

                    if (detail.scoreboard.isNotEmpty()) {
                        item {
                            MatchHighlightMatrixCard(
                                players = sortedScoreboard,
                                myTeamId = detail.myTeamId,
                                viewedPuuid = viewedPuuid,
                                onSelectPlayer = { selectedPerfPuuid = it },
                            )
                        }
                    }
                }

                MatchDetailTab.DUELS -> {
                    if (detail.duels.isEmpty()) {
                        item {
                            EmptyDetailSectionCard(
                                title = "NO HEAD-TO-HEAD DUELS RECORDED",
                                subtitle = "Direct opponent duel stats appear when round kill events are available.",
                            )
                        }
                    } else {
                        item {
                            DuelsSummaryBanner(duels = detail.duels)
                        }
                        itemsIndexed(detail.duels, key = { idx, it -> "duel_${idx}_${it.opponentPuuid}" }) { _, duel ->
                            DuelOpponentRowCard(
                                duel = duel,
                                onInspectOpponent = { onInspectPlayer(duel.opponentPuuid, duel.opponentName) },
                            )
                        }
                    }
                }

                MatchDetailTab.ROUNDS -> {
                    if (detail.rounds.isEmpty()) {
                        item {
                            EmptyDetailSectionCard(
                                title = "NO ROUND TIMELINE AVAILABLE",
                                subtitle = "Economy and round-by-round telemetry are not recorded for this queue.",
                            )
                        }
                    } else {
                        item {
                            RoundsEconSummaryCard(
                                rounds = detail.rounds,
                                myTeamId = detail.myTeamId,
                            )
                        }
                        itemsIndexed(detail.rounds, key = { idx, r -> "rnd_${idx}_${r.roundNum}" }) { idx, r ->
                            RoundEconomyRowCard(
                                round = r,
                                myTeamId = detail.myTeamId,
                                isSelectedInReplay = replayExpanded && !heatmapMode && selectedRoundIdx == idx,
                                onWatchInReplay = {
                                    selectedRoundIdx = idx
                                    selectedEventIdx = 0
                                    heatmapMode = false
                                    isAutoPlaying = false
                                    replayExpanded = true
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchHeroCard(
    detail: MatchDetailSnapshot,
    viewedPlayer: ScoreboardPlayer?,
    resultTag: String,
    resultAccent: Color,
) {
    val dateLabel = remember(detail.startTimeEpochSecs) {
        if (detail.startTimeEpochSecs <= 0L) {
            ""
        } else {
            DateTimeFormatter.ofPattern("MMM d • HH:mm", Locale.US)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(detail.startTimeEpochSecs))
        }
    }

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, resultAccent.copy(alpha = 0.55f), SharpCardShape),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (!detail.mapSplash.isNullOrBlank()) {
                AsyncImage(
                    model = detail.mapSplash,
                    contentDescription = detail.mapName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    alpha = 0.28f,
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                ObsidianBg.copy(alpha = 0.60f),
                                SurfaceCard.copy(alpha = 0.92f),
                                ObsidianBg.copy(alpha = 0.97f),
                            ),
                        ),
                    ),
            )
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TacticalBadge(friendlyQueueLabel(detail.queueId).uppercase(), ValCyan)
                        TacticalBadge(resultTag, resultAccent)
                        detail.myPartyLabel?.takeIf { it.isNotBlank() }?.let { partyLabel ->
                            TacticalBadge(partyLabel, ValPurple)
                        }
                    }
                    Text(
                        text = buildList {
                            if (dateLabel.isNotBlank()) add(dateLabel)
                            add(formatDuration(detail.durationSecs))
                        }.joinToString(" • "),
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = detail.mapName.uppercase(),
                            color = TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                        )
                        if (viewedPlayer != null) {
                            Text(
                                text = "${viewedPlayer.displayName} • ${viewedPlayer.agentName}",
                                color = ValCyan,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${detail.myTeamScore}",
                            color = resultAccent,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            text = " : ",
                            color = TextMuted,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(
                            text = "${detail.enemyTeamScore}",
                            color = TextPrimary,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }

                if (viewedPlayer != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = SurfaceStroke.copy(alpha = 0.8f))
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CompactStatColumn(
                            label = "K/D/A",
                            value = "${viewedPlayer.kills}/${viewedPlayer.deaths}/${viewedPlayer.assists}",
                            color = TextPrimary,
                        )
                        CompactStatColumn("ACS", "${viewedPlayer.acs}", ValCyan)
                        CompactStatColumn("ADR", "${viewedPlayer.adr}", TextPrimary)
                        CompactStatColumn("KAST", "${viewedPlayer.kastPercent.toInt()}%", ValGold)
                        CompactStatColumn(
                            label = "DDΔ",
                            value = formatSignedInt(viewedPlayer.damageDeltaPerRound),
                            color = if (viewedPlayer.damageDeltaPerRound >= 0) ValGreen else ValRed,
                        )
                    }
                }

                if (detail.partyGroups.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = "Detected lobby stacks",
                            tint = TextMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        detail.partyGroups.forEach { pg ->
                            val isAllyGroup = pg.teamId.equals(detail.myTeamId, ignoreCase = true)
                            val c = stackBadgeColor(pg.groupId)
                            TacticalBadge(
                                text = "${if (isAllyGroup) "ALLY" else "ENEMY"} ${pg.label}",
                                accent = c,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleReplayMediaCard(
    detail: MatchDetailSnapshot,
    replayExpanded: Boolean,
    onToggleExpand: (Boolean) -> Unit,
    heatmapMode: Boolean,
    onSelectHeatmapMode: (Boolean) -> Unit,
    selectedRoundIdx: Int,
    onSelectRound: (Int) -> Unit,
    activeRound: RoundReplayData?,
    timelineEvents: List<RoundTimelineEvent>,
    safeEventIdx: Int,
    activeEvent: RoundTimelineEvent?,
    isAutoPlaying: Boolean,
    onToggleAutoPlay: () -> Unit,
    onSelectEvent: (Int) -> Unit,
    replaySpeed: ReplaySpeed,
    onCycleSpeed: () -> Unit,
    heatmapMetric: HeatmapMetric,
    onSelectHeatmapMetric: (HeatmapMetric) -> Unit,
    heatmapHalf: HeatmapHalf,
    onSelectHeatmapHalf: (HeatmapHalf) -> Unit,
    heatmapScope: String,
    onSelectHeatmapScope: (String) -> Unit,
    viewedPuuid: String?,
) {
    val hasReplayData = detail.rounds.isNotEmpty()
    Surface(
        color = Color.Transparent,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .background(GlossyCardBrush, SharpCardShape)
            .border(
                width = 1.dp,
                color = if (replayExpanded) ValCyan.copy(alpha = 0.55f) else SurfaceStroke,
                shape = SharpCardShape,
            ),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            if (!replayExpanded) {
                // Collapsed Media-Player Card: shows compact transport bar with Play Replay / Heatmap triggers
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(InnerCardShape)
                        .clickable(enabled = hasReplayData) { onToggleExpand(true) }
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (hasReplayData) ValCyan.copy(alpha = 0.16f) else SurfaceElevated)
                            .border(1.2.dp, if (hasReplayData) ValCyan else SurfaceStroke, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Open 2D tactical replay",
                            tint = if (hasReplayData) ValCyan else TextMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "2D TACTICAL REPLAY",
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.6.sp,
                        )
                        Text(
                            text = if (hasReplayData) {
                                "${detail.rounds.size} rounds • FOV cones, kills & thermal heatmaps"
                            } else {
                                "Round position telemetry unavailable for this mode"
                            },
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasReplayData) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(SharpChipShape)
                                    .background(ValCyan.copy(alpha = 0.18f))
                                    .border(1.dp, ValCyan, SharpChipShape)
                                    .clickable { onSelectHeatmapMode(false) }
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "Replay",
                                    color = ValCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(SharpChipShape)
                                    .background(ValAmber.copy(alpha = 0.16f))
                                    .border(1.dp, ValAmber.copy(alpha = 0.8f), SharpChipShape)
                                    .clickable { onSelectHeatmapMode(true) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "Heatmap",
                                    color = ValAmber,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = replayExpanded && hasReplayData,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Expanded Media Player Header Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MediaModePill(
                                label = "2D Replay",
                                icon = Icons.Default.PlayArrow,
                                selected = !heatmapMode,
                                accent = ValCyan,
                                onClick = { onSelectHeatmapMode(false) },
                            )
                            MediaModePill(
                                label = "Heatmap",
                                icon = Icons.Default.LocalFireDepartment,
                                selected = heatmapMode,
                                accent = ValAmber,
                                onClick = { onSelectHeatmapMode(true) },
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(SharpChipShape)
                                .background(SurfaceElevated)
                                .border(1.dp, SurfaceStroke, SharpChipShape)
                                .clickable { onToggleExpand(false) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.ExpandLess,
                                contentDescription = "Collapse replay player",
                                tint = TextSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Hide",
                                color = TextSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    ExpandedReplayCanvasAndTimeline(
                        detail = detail,
                        heatmapMode = heatmapMode,
                        selectedRoundIdx = selectedRoundIdx,
                        onSelectRound = onSelectRound,
                        activeRound = activeRound,
                        timelineEvents = timelineEvents,
                        safeEventIdx = safeEventIdx,
                        activeEvent = activeEvent,
                        isAutoPlaying = isAutoPlaying,
                        onToggleAutoPlay = onToggleAutoPlay,
                        onSelectEvent = onSelectEvent,
                        replaySpeed = replaySpeed,
                        onCycleSpeed = onCycleSpeed,
                        heatmapMetric = heatmapMetric,
                        onSelectHeatmapMetric = onSelectHeatmapMetric,
                        heatmapHalf = heatmapHalf,
                        onSelectHeatmapHalf = onSelectHeatmapHalf,
                        heatmapScope = heatmapScope,
                        onSelectHeatmapScope = onSelectHeatmapScope,
                        viewedPuuid = viewedPuuid,
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaModePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(SharpChipShape)
            .background(if (selected) accent.copy(alpha = 0.22f) else SurfaceElevated)
            .border(if (selected) 1.25.dp else 1.dp, if (selected) accent else SurfaceStroke, SharpChipShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) accent else TextSecondary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = if (selected) accent else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

@Composable
private fun ExpandedReplayCanvasAndTimeline(
    detail: MatchDetailSnapshot,
    heatmapMode: Boolean,
    selectedRoundIdx: Int,
    onSelectRound: (Int) -> Unit,
    activeRound: RoundReplayData?,
    timelineEvents: List<RoundTimelineEvent>,
    safeEventIdx: Int,
    activeEvent: RoundTimelineEvent?,
    isAutoPlaying: Boolean,
    onToggleAutoPlay: () -> Unit,
    onSelectEvent: (Int) -> Unit,
    replaySpeed: ReplaySpeed,
    onCycleSpeed: () -> Unit,
    heatmapMetric: HeatmapMetric,
    onSelectHeatmapMetric: (HeatmapMetric) -> Unit,
    heatmapHalf: HeatmapHalf,
    onSelectHeatmapHalf: (HeatmapHalf) -> Unit,
    heatmapScope: String,
    onSelectHeatmapScope: (String) -> Unit,
    viewedPuuid: String?,
) {
    if (!heatmapMode && detail.rounds.isNotEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            detail.rounds.forEachIndexed { idx, r ->
                val wonRound = r.winningTeam.equals(detail.myTeamId, ignoreCase = true)
                val selected = selectedRoundIdx == idx
                val accent = if (wonRound) ValGreen else ValRed
                Box(
                    modifier = Modifier
                        .clip(SharpChipShape)
                        .background(if (selected) accent.copy(alpha = 0.24f) else SurfaceElevated)
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) accent else SurfaceStroke,
                            shape = SharpChipShape,
                        )
                        .clickable { onSelectRound(idx) }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = "R${r.roundNum}",
                        color = if (selected) accent else TextSecondary,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    } else if (heatmapMode) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            HeatmapMetric.entries.forEach { metric ->
                val selected = heatmapMetric == metric
                val accent = when (metric) {
                    HeatmapMetric.KILLS -> ValCyan
                    HeatmapMetric.DEATHS -> ValRed
                    HeatmapMetric.FIRST_BLOODS -> ValGold
                    HeatmapMetric.PLANTS -> ValAmber
                }
                Box(
                    modifier = Modifier
                        .clip(SharpChipShape)
                        .background(if (selected) accent.copy(alpha = 0.24f) else SurfaceElevated)
                        .border(
                            width = if (selected) 1.4.dp else 1.dp,
                            color = if (selected) accent else SurfaceStroke,
                            shape = SharpChipShape,
                        )
                        .clickable { onSelectHeatmapMetric(metric) }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = metric.label,
                        color = if (selected) accent else TextSecondary,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeatmapHalf.entries.forEach { half ->
                val selected = heatmapHalf == half
                Box(
                    modifier = Modifier
                        .clip(SharpChipShape)
                        .background(if (selected) ValPurple.copy(alpha = 0.24f) else SurfaceElevated)
                        .border(
                            width = if (selected) 1.25.dp else 1.dp,
                            color = if (selected) ValPurple else SurfaceStroke,
                            shape = SharpChipShape,
                        )
                        .clickable { onSelectHeatmapHalf(half) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = half.label,
                        color = if (selected) ValPurple else TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                    )
                }
            }
            if (heatmapMetric != HeatmapMetric.PLANTS) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(16.dp)
                        .background(SurfaceStroke),
                )
                val scopes = buildList {
                    add("ALL" to "All Players")
                    add("ALLY" to "Allies")
                    add("ENEMY" to "Enemies")
                    detail.scoreboard
                        .sortedByDescending { it.puuid.equals(viewedPuuid, ignoreCase = true) }
                        .forEach { sp ->
                            val shortLabel = if (sp.puuid.equals(viewedPuuid, ignoreCase = true)) {
                                "You (${sp.agentName})"
                            } else {
                                "${sp.agentName} · ${sp.displayName.substringBefore("#")}"
                            }
                            add(sp.puuid.lowercase() to shortLabel)
                        }
                }
                scopes.forEach { (scopeKey, label) ->
                    val selected = heatmapScope == scopeKey
                    val accent = when (scopeKey) {
                        "ALLY" -> ValCyan
                        "ENEMY" -> ValRed
                        else -> ValGreen
                    }
                    Box(
                        modifier = Modifier
                            .clip(SharpChipShape)
                            .background(if (selected) accent.copy(alpha = 0.22f) else SurfaceElevated)
                            .border(
                                width = if (selected) 1.25.dp else 1.dp,
                                color = if (selected) accent else SurfaceStroke,
                                shape = SharpChipShape,
                            )
                            .clickable { onSelectHeatmapScope(scopeKey) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) accent else TextSecondary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }

    val filteredRounds = remember(detail.rounds, heatmapHalf) {
        detail.rounds.filter { r ->
            when (heatmapHalf) {
                HeatmapHalf.ALL -> true
                HeatmapHalf.FIRST_HALF -> r.roundNum <= 12u
                HeatmapHalf.SECOND_HALF -> r.roundNum > 12u
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(SharpCardShape)
            .background(ObsidianBg)
            .border(1.dp, SurfaceStroke, SharpCardShape),
    ) {
        val mapW = maxWidth
        val mapH = maxHeight

        if (detail.mapMinimapIcon != null) {
            AsyncImage(
                model = detail.mapMinimapIcon,
                contentDescription = "Tactical Minimap",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }

        val activeKill = (activeEvent as? RoundTimelineEvent.Kill)?.kill
        val activeTime = activeEvent?.timeSecs ?: 0.0
        val aliveSnapshots = activeEvent?.playerPositions.orEmpty()
        val priorKills = if (!heatmapMode && activeRound != null) {
            activeRound.kills.filter { k ->
                k.timeInRoundSecs < activeTime - 0.001 &&
                    (activeKill == null || k !== activeKill)
            }
        } else {
            emptyList()
        }

        val heatmapKills = remember(filteredRounds, heatmapMetric, heatmapScope, detail.myTeamId) {
            val raw = if (heatmapMetric == HeatmapMetric.FIRST_BLOODS) {
                filteredRounds.mapNotNull { it.kills.firstOrNull() }
            } else {
                filteredRounds.flatMap { it.kills }
            }
            raw.filter { k ->
                val puuid = if (heatmapMetric == HeatmapMetric.DEATHS) k.victimPuuid else k.killerPuuid
                val team = if (heatmapMetric == HeatmapMetric.DEATHS) k.victimTeam else k.killerTeam
                when {
                    heatmapScope == "ALL" -> true
                    heatmapScope == "ALLY" -> team.equals(detail.myTeamId, ignoreCase = true)
                    heatmapScope == "ENEMY" -> !team.equals(detail.myTeamId, ignoreCase = true)
                    else -> puuid.equals(heatmapScope, ignoreCase = true)
                }
            }
        }
        val heatmapPlants = remember(filteredRounds) {
            filteredRounds.filter { it.plantNormX != null && it.plantNormY != null }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 24f || size.height <= 24f) return@Canvas
            fun safeNorm(v: Double): Float {
                val f = v.toFloat()
                return if (f.isFinite()) f else 0.5f
            }
            val step = size.width / 8f
            for (i in 1..7) {
                drawLine(
                    color = SurfaceStroke.copy(alpha = 0.22f),
                    start = Offset(step * i, 0f),
                    end = Offset(step * i, size.height),
                )
                drawLine(
                    color = SurfaceStroke.copy(alpha = 0.22f),
                    start = Offset(0f, step * i),
                    end = Offset(size.width, step * i),
                )
            }

            if (heatmapMode) {
                if (heatmapMetric == HeatmapMetric.PLANTS) {
                    heatmapPlants.forEach { r ->
                        val px = (safeNorm(r.plantNormX ?: 0.5) * size.width).coerceIn(10f, size.width - 10f)
                        val py = (safeNorm(r.plantNormY ?: 0.5) * size.height).coerceIn(10f, size.height - 10f)
                        val pt = Offset(px, py)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(ValGold.copy(alpha = 0.45f), ValAmber.copy(alpha = 0.14f), Color.Transparent),
                                center = pt,
                                radius = 28.dp.toPx(),
                            ),
                            radius = 28.dp.toPx(),
                            center = pt,
                        )
                        drawCircle(color = ValGold, radius = 4.dp.toPx(), center = pt)
                    }
                } else {
                    heatmapKills.forEach { k ->
                        val kx = (safeNorm(k.killerNormX) * size.width).coerceIn(10f, size.width - 10f)
                        val ky = (safeNorm(k.killerNormY) * size.height).coerceIn(10f, size.height - 10f)
                        val vx = (safeNorm(k.victimNormX) * size.width).coerceIn(10f, size.width - 10f)
                        val vy = (safeNorm(k.victimNormY) * size.height).coerceIn(10f, size.height - 10f)
                        val isDeath = heatmapMetric == HeatmapMetric.DEATHS
                        val hotspot = if (isDeath) Offset(vx, vy) else Offset(kx, ky)
                        val (outerColor, coreColor) = when (heatmapMetric) {
                            HeatmapMetric.DEATHS -> ValRed to ValAmber
                            HeatmapMetric.FIRST_BLOODS -> ValGold to ValAmber
                            else -> if (k.killerTeam.equals(detail.myTeamId, ignoreCase = true)) ValCyan to ValGreen else ValRed to ValAmber
                        }
                        if (heatmapMetric == HeatmapMetric.FIRST_BLOODS) {
                            drawLine(
                                color = outerColor.copy(alpha = 0.35f),
                                start = Offset(kx, ky),
                                end = Offset(vx, vy),
                                strokeWidth = 1.4.dp.toPx(),
                            )
                        }
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(coreColor.copy(alpha = 0.32f), outerColor.copy(alpha = 0.14f), Color.Transparent),
                                center = hotspot,
                                radius = 26.dp.toPx(),
                            ),
                            radius = 26.dp.toPx(),
                            center = hotspot,
                        )
                        drawCircle(color = outerColor.copy(alpha = 0.9f), radius = 3.2.dp.toPx(), center = hotspot)
                    }
                }
            } else if (activeRound != null) {
                val px = activeRound.plantNormX
                val py = activeRound.plantNormY
                val plantTime = activeRound.plantTimeSecs
                val plantVisible = px != null && py != null && (plantTime == null || activeTime >= plantTime - 0.01)
                if (plantVisible && px != null && py != null) {
                    val plantPt = Offset(safeNorm(px) * size.width, safeNorm(py) * size.height)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(ValGold.copy(alpha = 0.55f), Color.Transparent),
                            center = plantPt,
                            radius = 22.dp.toPx(),
                        ),
                        radius = 22.dp.toPx(),
                        center = plantPt,
                    )
                    drawCircle(
                        color = ValGold,
                        radius = 5.dp.toPx(),
                        center = plantPt,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }

                priorKills.forEach { pk ->
                    val vx = (safeNorm(pk.victimNormX) * size.width).coerceIn(12f, size.width - 12f)
                    val vy = (safeNorm(pk.victimNormY) * size.height).coerceIn(12f, size.height - 12f)
                    val victimAlly = pk.victimTeam.equals(detail.myTeamId, ignoreCase = true)
                    val c = (if (victimAlly) ValCyan else ValRed).copy(alpha = 0.42f)
                    val r = 4.5.dp.toPx()
                    drawLine(c, Offset(vx - r, vy - r), Offset(vx + r, vy + r), strokeWidth = 1.6.dp.toPx())
                    drawLine(c, Offset(vx + r, vy - r), Offset(vx - r, vy + r), strokeWidth = 1.6.dp.toPx())
                }

                val coneRadius = 24.dp.toPx()
                aliveSnapshots.forEach { ps ->
                    val cx = (safeNorm(ps.normX) * size.width).coerceIn(12f, size.width - 12f)
                    val cy = (safeNorm(ps.normY) * size.height).coerceIn(12f, size.height - 12f)
                    val isAlly = ps.teamId.equals(detail.myTeamId, ignoreCase = true)
                    val coneColor = (if (isAlly) ValCyan else ValRed).copy(alpha = 0.28f)
                    val angleDeg = ((ps.viewAngleRad.takeIf { it.isFinite() } ?: 0.0) * 180.0 / PI).toFloat()
                    drawArc(
                        color = coneColor,
                        startAngle = angleDeg - 26f,
                        sweepAngle = 52f,
                        useCenter = true,
                        topLeft = Offset(cx - coneRadius, cy - coneRadius),
                        size = Size(coneRadius * 2f, coneRadius * 2f),
                    )
                }

                if (activeKill != null) {
                    val start = Offset(
                        (safeNorm(activeKill.killerNormX) * size.width).coerceIn(12f, size.width - 12f),
                        (safeNorm(activeKill.killerNormY) * size.height).coerceIn(12f, size.height - 12f),
                    )
                    val end = Offset(
                        (safeNorm(activeKill.victimNormX) * size.width).coerceIn(12f, size.width - 12f),
                        (safeNorm(activeKill.victimNormY) * size.height).coerceIn(12f, size.height - 12f),
                    )
                    val killerIsAlly = activeKill.killerTeam.equals(detail.myTeamId, ignoreCase = true)
                    val lineColor = if (killerIsAlly) ValCyan else ValRed

                    drawLine(
                        color = lineColor.copy(alpha = 0.92f),
                        start = start,
                        end = end,
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 7f), 0f),
                    )
                    drawCircle(
                        color = ValGold,
                        radius = 14.dp.toPx(),
                        center = start,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                    val xr = 7.dp.toPx()
                    drawCircle(color = ObsidianBg.copy(alpha = 0.85f), radius = 10.dp.toPx(), center = end)
                    drawLine(ValRed, Offset(end.x - xr, end.y - xr), Offset(end.x + xr, end.y + xr), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(ValRed, Offset(end.x + xr, end.y - xr), Offset(end.x - xr, end.y + xr), strokeWidth = 2.6.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }

        val iconSize = 22.dp
        if (!heatmapMode && mapW >= iconSize && mapH >= iconSize) {
            val halfIcon = iconSize / 2
            val maxX = (mapW - halfIcon).coerceAtLeast(halfIcon)
            val maxY = (mapH - halfIcon).coerceAtLeast(halfIcon)
            if (aliveSnapshots.isNotEmpty()) {
                aliveSnapshots.forEach { ps ->
                    key(ps.puuid) {
                        val isAlly = ps.teamId.equals(detail.myTeamId, ignoreCase = true)
                        val isKiller = activeKill != null && ps.puuid.equals(activeKill.killerPuuid, ignoreCase = true)
                        val ringColor = when {
                            isKiller -> ValGold
                            isAlly -> ValCyan
                            else -> ValRed
                        }
                        val animX by animateFloatAsState(
                            targetValue = ps.normX.toFloat().takeIf { it.isFinite() } ?: 0.5f,
                            animationSpec = tween(durationMillis = replaySpeed.animMs),
                            label = "posX",
                        )
                        val animY by animateFloatAsState(
                            targetValue = ps.normY.toFloat().takeIf { it.isFinite() } ?: 0.5f,
                            animationSpec = tween(durationMillis = replaySpeed.animMs),
                            label = "posY",
                        )
                        val xDp = (mapW * (animX.takeIf { it.isFinite() } ?: 0.5f)).coerceIn(halfIcon, maxX) - halfIcon
                        val yDp = (mapH * (animY.takeIf { it.isFinite() } ?: 0.5f)).coerceIn(halfIcon, maxY) - halfIcon
                        Box(
                            modifier = Modifier
                                .offset(x = xDp, y = yDp)
                                .size(iconSize)
                                .clip(CircleShape)
                                .background(ObsidianBg)
                                .border(if (isKiller) 2.dp else 1.5.dp, ringColor, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (ps.agentIcon != null) {
                                AsyncImage(
                                    model = ps.agentIcon,
                                    contentDescription = ps.displayName,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            } else {
                                Box(modifier = Modifier.size(8.dp).background(ringColor, CircleShape))
                            }
                        }
                    }
                }
            } else if (activeKill != null) {
                val kx = activeKill.killerNormX.toFloat().takeIf { it.isFinite() } ?: 0.5f
                val ky = activeKill.killerNormY.toFloat().takeIf { it.isFinite() } ?: 0.5f
                val kxDp = (mapW * kx).coerceIn(halfIcon, maxX) - halfIcon
                val kyDp = (mapH * ky).coerceIn(halfIcon, maxY) - halfIcon
                Box(
                    modifier = Modifier
                        .offset(x = kxDp, y = kyDp)
                        .size(iconSize)
                        .clip(CircleShape)
                        .background(ObsidianBg)
                        .border(2.dp, ValGold, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (activeKill.killerAgentIcon != null) {
                        AsyncImage(
                            model = activeKill.killerAgentIcon,
                            contentDescription = activeKill.killerName,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }

            if (activeKill != null) {
                val vx = activeKill.victimNormX.toFloat().takeIf { it.isFinite() } ?: 0.5f
                val vy = activeKill.victimNormY.toFloat().takeIf { it.isFinite() } ?: 0.5f
                val vxDp = (mapW * vx).coerceIn(halfIcon, maxX) - halfIcon
                val vyDp = (mapH * vy).coerceIn(halfIcon, maxY) - halfIcon
                Box(
                    modifier = Modifier
                        .offset(x = vxDp, y = vyDp)
                        .size(iconSize)
                        .clip(CircleShape)
                        .background(ObsidianBg)
                        .border(1.8.dp, ValRed, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (activeKill.victimAgentIcon != null) {
                        AsyncImage(
                            model = activeKill.victimAgentIcon,
                            contentDescription = activeKill.victimName,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            alpha = 0.55f,
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Eliminated",
                        tint = ValRed,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }

        if (heatmapMode) {
            val pointCount = if (heatmapMetric == HeatmapMetric.PLANTS) heatmapPlants.size else heatmapKills.size
            val scopeName = when (heatmapScope) {
                "ALL" -> "All Players"
                "ALLY" -> "Allies"
                "ENEMY" -> "Enemies"
                else -> detail.scoreboard.firstOrNull { it.puuid.equals(heatmapScope, ignoreCase = true) }?.agentName ?: "Player"
            }
            val siteSplit = if (heatmapMetric == HeatmapMetric.PLANTS && heatmapPlants.isNotEmpty()) {
                val grouped = heatmapPlants.groupingBy { (it.plantSite ?: "?").uppercase() }.eachCount()
                " • " + grouped.entries.sortedBy { it.key }.joinToString(" / ") { "${it.key}:${it.value}" }
            } else {
                ""
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(ObsidianBg.copy(alpha = 0.86f))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${heatmapMetric.label} • ${if (heatmapMetric == HeatmapMetric.PLANTS) heatmapHalf.label else "$scopeName • ${heatmapHalf.label}"}$siteSplit",
                    color = TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(6.dp))
                TacticalBadge("$pointCount pts", if (heatmapMetric == HeatmapMetric.DEATHS) ValRed else ValCyan)
            }
        } else if (activeEvent != null) {
            val alliesAlive = aliveSnapshots.count { it.teamId.equals(detail.myTeamId, ignoreCase = true) }
            val enemiesAlive = aliveSnapshots.size - alliesAlive
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(ObsidianBg.copy(alpha = 0.84f))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${"%.1f".format(Locale.US, activeEvent.timeSecs)}s • ${activeEvent.summary}",
                    color = TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (aliveSnapshots.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TacticalBadge("${alliesAlive}v${enemiesAlive}", ValCyan)
                }
            }
        }
    }

    if (!heatmapMode && activeRound != null) {
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            ReplayLegendDot("Ally", ValCyan)
            ReplayLegendDot("Enemy", ValRed)
            ReplayLegendDot("Killer", ValGold)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "R${activeRound.roundNum} • ${activeRound.endType}",
                color = TextSecondary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val wonRound = activeRound.winningTeam.equals(detail.myTeamId, ignoreCase = true)
            TacticalBadge(if (wonRound) "WON" else "LOST", if (wonRound) ValGreen else ValRed)
        }

        if (timelineEvents.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TransportSquareButton(
                        enabled = safeEventIdx > 0,
                        accent = TextPrimary,
                        onClick = { onSelectEvent((safeEventIdx - 1).coerceAtLeast(0)) },
                    ) {
                        Icon(
                            Icons.Default.SkipPrevious,
                            contentDescription = "Previous event",
                            tint = if (safeEventIdx > 0) TextPrimary else TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    TransportSquareButton(
                        enabled = true,
                        accent = if (isAutoPlaying) ValRed else ValCyan,
                        highlight = true,
                        onClick = onToggleAutoPlay,
                    ) {
                        Icon(
                            imageVector = if (isAutoPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause timeline",
                            tint = if (isAutoPlaying) ValRed else ValCyan,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    TransportSquareButton(
                        enabled = safeEventIdx < timelineEvents.lastIndex,
                        accent = TextPrimary,
                        onClick = { onSelectEvent((safeEventIdx + 1).coerceAtMost(timelineEvents.lastIndex)) },
                    ) {
                        Icon(
                            Icons.Default.SkipNext,
                            contentDescription = "Next event",
                            tint = if (safeEventIdx < timelineEvents.lastIndex) TextPrimary else TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(SharpChipShape)
                            .background(SurfaceElevated)
                            .border(1.dp, SurfaceStroke, SharpChipShape)
                            .clickable(onClick = onCycleSpeed)
                            .padding(horizontal = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = replaySpeed.label, color = ValGold, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    timelineEvents.forEachIndexed { idx, ev ->
                        val isSelected = idx == safeEventIdx
                        val chipAccent = when (ev) {
                            is RoundTimelineEvent.Plant -> ValGold
                            is RoundTimelineEvent.Defuse -> ValGreen
                            is RoundTimelineEvent.Kill -> when {
                                ev.isFirstBlood -> ValGold
                                ev.kill.killerTeam.equals(detail.myTeamId, ignoreCase = true) -> ValCyan
                                else -> ValRed
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(SharpChipShape)
                                .background(if (isSelected) chipAccent.copy(alpha = 0.25f) else SurfaceElevated)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) chipAccent else SurfaceStroke,
                                    shape = SharpChipShape,
                                )
                                .clickable { onSelectEvent(idx) }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "${ev.shortTag} ${"%.0f".format(Locale.US, ev.timeSecs)}s",
                                color = if (isSelected) chipAccent else TextSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            timelineEvents.forEachIndexed { idx, ev ->
                val isSelected = idx == safeEventIdx
                when (ev) {
                    is RoundTimelineEvent.Kill -> {
                        val k = ev.kill
                        val allyKill = k.killerTeam.equals(detail.myTeamId, ignoreCase = true)
                        val killerColor = if (allyKill) ValCyan else ValRed
                        val victimColor = if (allyKill) ValRed else ValCyan
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(SharpChipShape)
                                .background(if (isSelected) GlossyElevatedBrush else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                                .then(if (isSelected) Modifier.border(1.25.dp, killerColor, SharpChipShape) else Modifier)
                                .clickable { onSelectEvent(idx) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${"%.1f".format(Locale.US, k.timeInRoundSecs)}s",
                                color = if (isSelected) ValGold else TextMuted,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(34.dp),
                            )
                            if (ev.isFirstBlood) {
                                TacticalBadge("FB", ValGold)
                                Spacer(modifier = Modifier.width(4.dp))
                            } else if (ev.isTrade) {
                                TacticalBadge("TRD", ValPurple)
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Text(
                                    text = k.killerName,
                                    color = killerColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                val weaponIconUrl = k.weaponIcon
                                if (!weaponIconUrl.isNullOrBlank()) {
                                    // Valorant killstream weapon silhouettes point left natively;
                                    // mirror them horizontally so the barrel points from killer -> victim.
                                    val mirrorWeapon = shouldMirrorKillFeedWeaponIcon(weaponIconUrl)
                                    Box(
                                        modifier = Modifier
                                            .clip(SharpChipShape)
                                            .background(SurfaceElevated)
                                            .border(0.6.dp, SurfaceStroke, SharpChipShape)
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AsyncImage(
                                            model = weaponIconUrl,
                                            contentDescription = k.weaponName,
                                            modifier = Modifier
                                                .height(14.dp)
                                                .widthIn(min = 16.dp, max = 46.dp)
                                                .then(
                                                    if (mirrorWeapon) Modifier.graphicsLayer { scaleX = -1f } else Modifier,
                                                ),
                                            contentScale = ContentScale.Fit,
                                        )
                                    }
                                } else {
                                    TacticalBadge(k.weaponName, TextSecondary)
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = k.victimName,
                                    color = victimColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                    }

                    is RoundTimelineEvent.Plant, is RoundTimelineEvent.Defuse -> {
                        val accent = if (ev is RoundTimelineEvent.Plant) ValGold else ValGreen
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .clip(SharpChipShape)
                                .background(accent.copy(alpha = if (isSelected) 0.18f else 0.08f))
                                .border(
                                    width = if (isSelected) 1.25.dp else 0.5.dp,
                                    color = if (isSelected) accent else accent.copy(alpha = 0.35f),
                                    shape = SharpChipShape,
                                )
                                .clickable { onSelectEvent(idx) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${"%.1f".format(Locale.US, ev.timeSecs)}s",
                                color = accent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(36.dp),
                            )
                            TacticalBadge(ev.shortTag, accent)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = ev.summary,
                                color = TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "No kill or spike events recorded in Round ${activeRound.roundNum}.",
                color = TextMuted,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun TransportSquareButton(
    enabled: Boolean,
    accent: Color,
    highlight: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(SharpChipShape)
            .background(if (highlight) accent.copy(alpha = 0.2f) else SurfaceElevated)
            .border(1.dp, if (highlight) accent else SurfaceStroke, SharpChipShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun ReplayLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(7.dp).background(color, CircleShape))
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MatchDetailTabStrip(
    activeTab: MatchDetailTab,
    onSelectTab: (MatchDetailTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SharpCardShape)
            .background(SurfaceCard)
            .border(1.dp, SurfaceStroke, SharpCardShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MatchDetailTab.entries.forEach { tab ->
            val selected = tab == activeTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(SharpChipShape)
                    .background(if (selected) ValCyan.copy(alpha = 0.18f) else Color.Transparent)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) ValCyan.copy(alpha = 0.7f) else Color.Transparent,
                        shape = SharpChipShape,
                    )
                    .clickable { onSelectTab(tab) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tab.label,
                    color = if (selected) ValCyan else TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ScoreboardControlsBar(
    layout: ScoreboardLayout,
    isTeamModeSupported: Boolean,
    onSelectLayout: (ScoreboardLayout) -> Unit,
    sort: ScoreboardSort,
    onSelectSort: (ScoreboardSort) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isTeamModeSupported) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "VIEW",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp,
                )
                ScoreboardModeChip(
                    label = "Team-Based",
                    selected = layout == ScoreboardLayout.TEAM_BASED,
                    onClick = { onSelectLayout(ScoreboardLayout.TEAM_BASED) },
                )
                ScoreboardModeChip(
                    label = "Leaderboard",
                    selected = layout == ScoreboardLayout.COMBINED,
                    onClick = { onSelectLayout(ScoreboardLayout.COMBINED) },
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "SORT",
                color = TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
            )
            ScoreboardSort.entries.forEach { s ->
                val selected = s == sort
                Box(
                    modifier = Modifier
                        .clip(SharpChipShape)
                        .background(if (selected) ValGold.copy(alpha = 0.2f) else SurfaceElevated)
                        .border(1.dp, if (selected) ValGold else SurfaceStroke, SharpChipShape)
                        .clickable { onSelectSort(s) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = s.label,
                        color = if (selected) ValGold else TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScoreboardModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(SharpChipShape)
            .background(if (selected) ValCyan.copy(alpha = 0.2f) else SurfaceElevated)
            .border(1.dp, if (selected) ValCyan else SurfaceStroke, SharpChipShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            color = if (selected) ValCyan else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun TeamSectionHeader(
    title: String,
    players: List<ScoreboardPlayer>,
    accent: Color,
    teamScore: Int,
) {
    val sumK = players.sumOf { it.kills }
    val sumD = players.sumOf { it.deaths }
    val sumA = players.sumOf { it.assists }
    val avgAcs = if (players.isNotEmpty()) players.sumOf { it.acs } / players.size else 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SharpChipShape)
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.4f), SharpChipShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = title,
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
            )
            TacticalBadge("$teamScore RDS", accent)
        }
        Text(
            text = "$sumK/$sumD/$sumA • Avg $avgAcs ACS",
            color = TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun MatchScoreboardPlayerCard(
    player: ScoreboardPlayer,
    rankPosition: Int,
    showRankPosition: Boolean,
    isAlly: Boolean,
    isMatchMvp: Boolean,
    isTeamMvp: Boolean,
    isActualSelf: Boolean,
    isViewed: Boolean,
    duelVsViewed: Pair<Int, Int>?,
    onClick: () -> Unit,
) {
    val teamColor = if (isAlly) ValCyan else ValRed
    val stackAccent = player.partyGroupId?.let { stackBadgeColor(it) }
    val cardBorderColor = when {
        isMatchMvp -> ValGold
        isViewed -> ValCyan
        stackAccent != null -> stackAccent.copy(alpha = 0.72f)
        else -> teamColor.copy(alpha = 0.35f)
    }

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isViewed || isMatchMvp) 1.5.dp else 1.dp,
                color = cardBorderColor,
                shape = SharpCardShape,
            )
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showRankPosition) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(SharpChipShape)
                        .background(if (rankPosition == 1) ValGold.copy(alpha = 0.2f) else SurfaceElevated)
                        .border(
                            0.8.dp,
                            if (rankPosition == 1) ValGold else SurfaceStroke,
                            SharpChipShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "$rankPosition",
                        color = if (rankPosition == 1) ValGold else TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }

            if (player.agentIcon != null) {
                AsyncImage(
                    model = player.agentIcon,
                    contentDescription = player.agentName,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(InnerCardShape)
                        .background(SurfaceElevated)
                        .border(1.dp, teamColor.copy(alpha = 0.55f), InnerCardShape),
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = player.displayName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        player.partyGroupLabel?.takeIf { it.isNotBlank() }?.let { partyLabel ->
                            TacticalBadge(partyLabel, stackAccent ?: ValPurple)
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${player.kills}/${player.deaths}/${player.assists} • ${player.acs} ACS",
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        color = teamColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${player.agentName} • ${player.rankName}",
                        color = parseHexColor(player.rankColor, teamColor),
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${player.adr} ADR • ${player.hsPercent.toInt()}% HS",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "KAST ${player.kastPercent.toInt()}%",
                        color = ValGold,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "DDΔ ${formatSignedInt(player.damageDeltaPerRound)}",
                        color = if (player.damageDeltaPerRound >= 0) ValGreen else ValRed,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "FK/FD ${player.firstBloods}/${player.firstDeaths}",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val hasBadges = isMatchMvp || isTeamMvp || isActualSelf || isViewed ||
                    (duelVsViewed != null && (duelVsViewed.first > 0 || duelVsViewed.second > 0)) ||
                    player.aces > 0u || player.clutchesWon > 0u
                if (hasBadges) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isMatchMvp) {
                            TacticalBadge("MATCH MVP", ValGold)
                        } else if (isTeamMvp) {
                            TacticalBadge("TEAM MVP", ValPurple)
                        }
                        if (isActualSelf) {
                            TacticalBadge("YOU", ValCyan)
                        } else if (isViewed) {
                            TacticalBadge("VIEWED", ValCyan)
                        }
                        if (duelVsViewed != null && (duelVsViewed.first > 0 || duelVsViewed.second > 0)) {
                            val duelAccent = when {
                                duelVsViewed.first > duelVsViewed.second -> ValGreen
                                duelVsViewed.first < duelVsViewed.second -> ValRed
                                else -> ValDrawSlate
                            }
                            TacticalBadge("DUEL ${duelVsViewed.first}-${duelVsViewed.second}", duelAccent)
                        }
                        if (player.aces > 0u) TacticalBadge("${player.aces}x ACE", ValGold)
                        if (player.clutchesWon > 0u) TacticalBadge("${player.clutchesWon} CLUTCH", ValPurple)
                    }
                }
            }
        }
    }
}

@Composable
private fun PerformancePlayerPickerRow(
    players: List<ScoreboardPlayer>,
    myTeamId: String,
    selectedPuuid: String?,
    viewedPuuid: String?,
    onSelectPlayer: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        players.forEach { p ->
            val selected = p.puuid.equals(selectedPuuid, ignoreCase = true)
            val isAlly = p.teamId.equals(myTeamId, ignoreCase = true)
            val accent = if (isAlly) ValCyan else ValRed
            val isViewed = p.puuid.equals(viewedPuuid, ignoreCase = true)
            val nameShort = if (isViewed) "You (${p.agentName})" else "${p.agentName} · ${p.displayName.substringBefore("#")}"
            Box(
                modifier = Modifier
                    .clip(SharpChipShape)
                    .background(if (selected) accent.copy(alpha = 0.22f) else SurfaceCard)
                    .border(if (selected) 1.4.dp else 1.dp, if (selected) accent else SurfaceStroke, SharpChipShape)
                    .clickable { onSelectPlayer(p.puuid) }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) {
                Text(
                    text = nameShort,
                    color = if (selected) accent else TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PlayerPerformanceDeepCard(
    player: ScoreboardPlayer,
    totalRoundsPlayed: Int,
    isAlly: Boolean,
    onInspectPlayer: () -> Unit,
) {
    val accent = if (isAlly) ValCyan else ValRed
    val kd = player.kills.toDouble() / player.deaths.coerceAtLeast(1).toDouble()

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.45f), SharpCardShape),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onInspectPlayer),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (player.agentIcon != null) {
                    AsyncImage(
                        model = player.agentIcon,
                        contentDescription = player.agentName,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(InnerCardShape)
                            .background(SurfaceElevated),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = player.displayName,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${player.agentName} • ${player.rankName}",
                        color = parseHexColor(player.rankColor, accent),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TacticalBadge("PROFILE", ValCyan)
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Primary Combat Impact Grid
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PerfStatBox("K/D", String.format(Locale.US, "%.2f", kd), accent, Modifier.weight(1f))
                PerfStatBox("ACS", "${player.acs}", ValCyan, Modifier.weight(1f))
                PerfStatBox("ADR", "${player.adr}", TextPrimary, Modifier.weight(1f))
                PerfStatBox("KAST", "${player.kastPercent.toInt()}%", ValGold, Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PerfStatBox("DDΔ/RD", formatSignedInt(player.damageDeltaPerRound), if (player.damageDeltaPerRound >= 0) ValGreen else ValRed, Modifier.weight(1f))
                PerfStatBox("DMG OUT", "${player.damageDealt}", ValGreen, Modifier.weight(1f))
                PerfStatBox("DMG IN", "${player.damageTaken}", ValRed, Modifier.weight(1f))
                PerfStatBox("FK / FD", "${player.firstBloods}/${player.firstDeaths}", ValGold, Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("MULTIKILLS & OBJECTIVES", color = TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PerfStatBox("2K", "${player.multikills2k}", TextPrimary, Modifier.weight(1f))
                PerfStatBox("3K", "${player.multikills3k}", ValCyan, Modifier.weight(1f))
                PerfStatBox("4K", "${player.multikills4k}", ValPurple, Modifier.weight(1f))
                PerfStatBox("ACE", "${player.aces}", ValGold, Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PerfStatBox("CLUTCH", "${player.clutchesWon}/${player.clutchesAttempts}", ValPurple, Modifier.weight(1f))
                PerfStatBox("PLANTS", "${player.plants}", ValGold, Modifier.weight(1f))
                PerfStatBox("DEFUSES", "${player.defuses}", ValGreen, Modifier.weight(1f))
                PerfStatBox("TOP GUN", if (player.topWeaponKills > 0u) "${player.topWeaponName} (${player.topWeaponKills})" else "-", ValCyan, Modifier.weight(1.3f))
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("ABILITY CASTS", color = TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                val castsPerRound = player.abilityCastsTotal.toDouble() / totalRoundsPlayed.toDouble()
                Text(
                    text = "${player.abilityCastsTotal} total • ${String.format(Locale.US, "%.1f", castsPerRound)}/rd",
                    color = ValCyan,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PerfStatBox("Q", "${player.ability1Casts}", ValCyan, Modifier.weight(1f))
                PerfStatBox("E", "${player.ability2Casts}", ValGreen, Modifier.weight(1f))
                PerfStatBox("C", "${player.grenadeCasts}", ValAmber, Modifier.weight(1f))
                PerfStatBox("X (ULT)", "${player.ultimateCasts}", ValPurple, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun WeaponKillBreakdownCard(
    playerName: String,
    weapons: List<MatchWeaponStat>,
) {
    val maxKills = remember(weapons) { weapons.maxOfOrNull { it.kills.toInt() }?.coerceAtLeast(1) ?: 1 }
    val totalKills = remember(weapons) { weapons.sumOf { it.kills.toInt() }.coerceAtLeast(1) }

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SurfaceStroke, SharpCardShape),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("WEAPON BREAKDOWN", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                Text(playerName.substringBefore("#"), color = ValCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            weapons.forEach { w ->
                val kills = w.kills.toInt()
                val pct = (kills * 100) / totalKills
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            if (!w.weaponIcon.isNullOrBlank()) {
                                AsyncImage(
                                    model = w.weaponIcon,
                                    contentDescription = w.weaponName,
                                    modifier = Modifier
                                        .height(18.dp)
                                        .widthIn(min = 24.dp, max = 56.dp),
                                    contentScale = ContentScale.Fit,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(w.weaponName, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("$kills kills ($pct%)", color = ValGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(
                        progress = { (kills.toFloat() / maxKills.toFloat()).coerceIn(0f, 1f) },
                        color = ValCyan,
                        trackColor = SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(SharpChipShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun MatchHighlightMatrixCard(
    players: List<ScoreboardPlayer>,
    myTeamId: String,
    viewedPuuid: String?,
    onSelectPlayer: (String) -> Unit,
) {
    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SurfaceStroke, SharpCardShape),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("LOBBY IMPACT SUMMARY", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            players.forEach { p ->
                val isAlly = p.teamId.equals(myTeamId, ignoreCase = true)
                val accent = if (isAlly) ValCyan else ValRed
                val isViewed = p.puuid.equals(viewedPuuid, ignoreCase = true)
                val multiCount = p.multikills2k + p.multikills3k + p.multikills4k + p.aces
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SharpChipShape)
                        .background(if (isViewed) ValCyan.copy(alpha = 0.1f) else SurfaceElevated.copy(alpha = 0.7f))
                        .clickable { onSelectPlayer(p.puuid) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${p.agentName} · ${p.displayName.substringBefore("#")}",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "MK $multiCount • Cl ${p.clutchesWon}/${p.clutchesAttempts} • FK ${p.firstBloods}",
                        color = TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun DuelsSummaryBanner(duels: List<PlayerDuelRecord>) {
    val totalKills = duels.sumOf { it.kills }
    val totalDeaths = duels.sumOf { it.deaths }
    val diff = totalKills - totalDeaths
    val accent = when {
        diff > 0 -> ValGreen
        diff < 0 -> ValRed
        else -> ValDrawSlate
    }

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.45f), SharpCardShape),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("NET OPPONENT DUELS", color = TextSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                Text(
                    text = "$totalKills Kills vs $totalDeaths Deaths",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            TacticalBadge(formatSignedInt(diff), accent)
        }
    }
}

@Composable
private fun DuelOpponentRowCard(
    duel: PlayerDuelRecord,
    onInspectOpponent: () -> Unit,
) {
    val diff = duel.kills - duel.deaths
    val accent = when {
        diff > 0 -> ValGreen
        diff < 0 -> ValRed
        else -> ValDrawSlate
    }
    val totalEngagements = (duel.kills + duel.deaths).coerceAtLeast(1)
    val winShare = duel.kills.toFloat() / totalEngagements.toFloat()

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.35f), SharpCardShape)
            .clickable(onClick = onInspectOpponent),
    ) {
        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (duel.opponentAgentIcon != null) {
                    AsyncImage(
                        model = duel.opponentAgentIcon,
                        contentDescription = duel.opponentAgent,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(InnerCardShape)
                            .background(SurfaceElevated),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = duel.opponentName,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        duel.partyLabel?.takeIf { it.isNotBlank() }?.let { partyLabel ->
                            TacticalBadge(partyLabel, ValPurple)
                        }
                    }
                    Text(duel.opponentAgent, color = ValRed, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${duel.kills} - ${duel.deaths}",
                        color = accent,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Text("A: ${duel.assists}", color = TextMuted, fontSize = 10.sp)
                }
            }

            LinearProgressIndicator(
                progress = { winShare.coerceIn(0f, 1f) },
                color = ValGreen,
                trackColor = if (duel.deaths > 0) ValRed.copy(alpha = 0.55f) else SurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(SharpChipShape),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "DMG +${duel.damageDealt} / -${duel.damageTaken}",
                    color = TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "FK ${duel.firstKills} • FD ${duel.firstDeaths}",
                    color = ValGold,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun RoundsEconSummaryCard(
    rounds: List<RoundReplayData>,
    myTeamId: String,
) {
    val wonCount = rounds.count { it.winningTeam.equals(myTeamId, ignoreCase = true) }
    val avgMyLoadout = rounds.map { it.myTeamLoadoutValue }.average().toInt()
    val avgEnemyLoadout = rounds.map { it.enemyTeamLoadoutValue }.average().toInt()

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SurfaceStroke, SharpCardShape),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactStatColumn("ROUNDS WON", "$wonCount/${rounds.size}", ValCyan)
            CompactStatColumn("ALLY AVG BUY", "$avgMyLoadout cr", ValGreen)
            CompactStatColumn("ENEMY AVG BUY", "$avgEnemyLoadout cr", ValRed)
        }
    }
}

@Composable
private fun RoundEconomyRowCard(
    round: RoundReplayData,
    myTeamId: String,
    isSelectedInReplay: Boolean,
    onWatchInReplay: () -> Unit,
) {
    val won = round.winningTeam.equals(myTeamId, ignoreCase = true)
    val accent = if (won) ValGreen else ValRed
    val ceremonyText = round.ceremony.takeIf { it.isNotBlank() && !it.equals("Normal", ignoreCase = true) }
    val totalEcon = (round.myTeamLoadoutValue + round.enemyTeamLoadoutValue).coerceAtLeast(1)
    val allyShare = (round.myTeamLoadoutValue.toFloat() / totalEcon.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelectedInReplay) 1.5.dp else 1.dp,
                color = if (isSelectedInReplay) ValCyan else accent.copy(alpha = 0.42f),
                shape = SharpCardShape,
            ),
    ) {
        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "R${round.roundNum}",
                        color = accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                    )
                    TacticalBadge(if (won) "WON" else "LOST", accent)
                    Text(
                        text = round.endType,
                        color = TextPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ceremonyText != null) {
                        TacticalBadge(ceremonyText.uppercase(), ValGold)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(SharpChipShape)
                        .background(ValCyan.copy(alpha = 0.16f))
                        .border(1.dp, ValCyan.copy(alpha = 0.7f), SharpChipShape)
                        .clickable(onClick = onWatchInReplay)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text("Replay", color = ValCyan, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${round.myTeamBuyType} • ${round.myTeamLoadoutValue} cr",
                    color = ValCyan,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${round.enemyTeamLoadoutValue} cr • ${round.enemyTeamBuyType}",
                    color = ValRed,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            LinearProgressIndicator(
                progress = { allyShare },
                color = ValCyan,
                trackColor = ValRed.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(SharpChipShape),
            )

            val objectiveNote = buildList {
                if (!round.planterName.isNullOrBlank()) {
                    add("Planted ${round.plantSite ?: ""} by ${round.planterName}".trim())
                }
                if (!round.defuserName.isNullOrBlank()) {
                    add("Defused by ${round.defuserName}")
                }
            }.joinToString(" • ")
            if (objectiveNote.isNotBlank()) {
                Text(objectiveNote, color = TextSecondary, fontSize = 10.5.sp)
            }
        }
    }
}

@Composable
private fun EmptyDetailSectionCard(title: String, subtitle: String) {
    Surface(
        color = SurfaceCard,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SurfaceStroke, SharpCardShape),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(6.dp))
            Text(subtitle, color = TextSecondary, fontSize = 11.5.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun CompactStatColumn(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = TextMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun PerfStatBox(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(InnerCardShape)
            .background(SurfaceElevated)
            .border(0.8.dp, SurfaceStroke, InnerCardShape)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(modifier = Modifier.height(2.dp))
        Text(value, color = color, fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatSignedInt(value: Int): String = if (value >= 0) "+$value" else "$value"

/**
 * Returns `true` when [iconUrl] represents a weapon/melee kill-stream silhouette.
 * Valorant API weapon silhouettes face left, so the replay kill feed mirrors them horizontally
 * to point from killer (left) toward victim (right), leaving agent ability icons unflipped.
 */
internal fun shouldMirrorKillFeedWeaponIcon(iconUrl: String?): Boolean {
    val clean = iconUrl?.trim() ?: return false
    if (clean.isEmpty()) return false
    return clean.contains("/weapons/", ignoreCase = true) ||
        clean.contains("killstream", ignoreCase = true)
}

private fun sortScoreboardPlayers(
    players: List<ScoreboardPlayer>,
    sort: ScoreboardSort,
): List<ScoreboardPlayer> = when (sort) {
    ScoreboardSort.ACS -> players.sortedByDescending { it.acs }
    ScoreboardSort.KD -> players.sortedByDescending {
        it.kills.toDouble() / it.deaths.coerceAtLeast(1).toDouble()
    }
    ScoreboardSort.ADR -> players.sortedByDescending { it.adr }
    ScoreboardSort.KAST -> players.sortedByDescending { it.kastPercent }
    ScoreboardSort.DD_DELTA -> players.sortedByDescending { it.damageDeltaPerRound }
    ScoreboardSort.FIRST_KILLS -> players.sortedByDescending { it.firstBloods }
}
