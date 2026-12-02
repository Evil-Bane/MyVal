package com.myval.app.ui.career

import androidx.compose.animation.core.animateFloatAsState
import java.util.Locale
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.myval.app.ui.MyValUiState
import com.myval.app.ui.components.AccountSwitcherChip
import com.myval.app.ui.components.AuthRequiredCard
import com.myval.app.ui.components.GlossyCardBrush
import com.myval.app.ui.components.InnerCardShape
import com.myval.app.ui.components.LiveNetworkStatusBar
import com.myval.app.ui.components.MyValPullToRefreshBox
import com.myval.app.ui.components.SessionExpiredBanner
import com.myval.app.ui.components.SharpCardShape
import com.myval.app.ui.components.SharpChipShape
import com.myval.app.ui.components.TacticalBadge
import com.myval.app.ui.components.friendlyQueueLabel
import com.myval.app.ui.components.matchResultColor
import com.myval.app.ui.components.parseHexColor
import com.myval.app.ui.components.tactileClickable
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
import java.time.LocalDate
import java.time.ZoneId
import uniffi.myval_ffi.ActRankHistoryItem
import uniffi.myval_ffi.CareerSnapshot
import uniffi.myval_ffi.CompetitiveMatchUpdate
import uniffi.myval_ffi.MapPerformanceStat
import uniffi.myval_ffi.MatchHistoryItem
import uniffi.myval_ffi.MissionProgress

@Composable
fun CareerScreen(
    uiState: MyValUiState,
    onOpenLogin: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenPlayerSearch: () -> Unit,
    onRefreshCareer: () -> Unit,
    onSelectMatch: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCard)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "CAREER",
                    fontWeight = FontWeight.Black,
                    fontSize = 18.sp,
                    letterSpacing = 1.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val session = uiState.session
                if (session != null) {
                    AccountSwitcherChip(
                        riotId = session.riotId,
                        shard = session.shard,
                        accountCount = uiState.savedAccounts.size,
                        onClick = onOpenAccounts,
                    )
                }
            }
            if (uiState.session != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenPlayerSearch) {
                        Icon(
                            Icons.Default.PersonSearch,
                            contentDescription = "Search player",
                            tint = ValCyan,
                        )
                    }
                }
            }
        }

        LiveNetworkStatusBar(
            message = uiState.networkStatusMessage,
            isSlow = uiState.isNetworkSlow,
        )

        if (uiState.session == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                AuthRequiredCard(
                    title = "SIGN IN TO VIEW CAREER & 2D REPLAYS",
                    subtitle = "Connect your Riot Games account to inspect your live RR sparkline, agent win rates, 10-player scoreboards, and interactive 2D minimap kill replays.",
                    onOpenLogin = onOpenLogin,
                    savedAccountCount = uiState.savedAccounts.size,
                    onOpenAccounts = onOpenAccounts,
                )
            }
            return
        }

        val career = uiState.career
        if (career == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (uiState.isSessionExpired) {
                    SessionExpiredBanner(
                        message = uiState.sessionExpiredMessage
                            ?: "Your Riot session expired. Sign in again to load your Career, Rank progression & 2D replays.",
                        onOpenLogin = onOpenLogin,
                        onOpenAccounts = onOpenAccounts.takeIf { uiState.savedAccounts.size > 1 },
                    )
                } else {
                    val err = uiState.careerError
                    if (err != null && !uiState.isLoadingCareer) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "Failed to load Career data",
                                color = TextPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                            )
                            Text(
                                text = err,
                                color = TextSecondary,
                                fontSize = 12.sp,
                            )
                            Button(
                                onClick = onRefreshCareer,
                                colors = ButtonDefaults.buttonColors(containerColor = ValRed),
                            ) {
                                Text("Retry", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        CircularProgressIndicator(color = ValRed)
                    }
                }
            }
            return
        }

        if (uiState.isSessionExpired) {
            SessionExpiredBanner(
                message = uiState.sessionExpiredMessage
                    ?: "Riot session expired — showing cached Career data. Sign in again to refresh.",
                onOpenLogin = onOpenLogin,
                onOpenAccounts = onOpenAccounts.takeIf { uiState.savedAccounts.size > 1 },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else if (uiState.careerError != null && !uiState.isLoadingCareer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ValRed.copy(alpha = 0.14f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = uiState.careerError,
                    color = ValRed,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onRefreshCareer,
                    colors = ButtonDefaults.buttonColors(containerColor = ValRed),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Retry", fontSize = 11.sp)
                }
            }
        }

        MyValPullToRefreshBox(
            isRefreshing = uiState.isLoadingCareer,
            onRefresh = onRefreshCareer,
            accent = ValCyan,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            CareerContent(
                career = career,
                onSelectMatch = onSelectMatch,
            )
        }
    }
}

private fun formatHoursMinutes(totalSecs: Long): String {
    if (totalSecs <= 0L) return "0m"
    val hours = totalSecs / 3600L
    val mins = (totalSecs % 3600L) / 60L
    return if (hours > 0L) "${hours}h ${mins}m" else "${mins}m"
}

@Composable
private fun CareerContent(
    career: CareerSnapshot,
    onSelectMatch: (String) -> Unit,
) {
    val rankColor = parseHexColor(career.currentRank.colorHex, ValCyan)
    val peakColor = parseHexColor(career.peakRank.colorHex, ValGold)
    val rawTargetProgress = if (career.currentRank.tier >= 24) {
        (career.currentRank.rr.coerceIn(0, 500)) / 500f
    } else if (career.currentRank.tier >= 3) {
        (career.currentRank.rr.coerceIn(0, 100)) / 100f
    } else {
        0f
    }
    val animatedRrProgress by animateFloatAsState(
        targetValue = rawTargetProgress,
        animationSpec = tween(750),
        label = "rrProgress",
    )

    var selectedQueue by remember(career.puuid) { mutableStateOf("ALL") }
    val availableQueues = remember(career.recentMatches) {
        career.recentMatches
            .map { it.queueId.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    val activeQueue = if (selectedQueue == "ALL" || selectedQueue in availableQueues) selectedQueue else "ALL"
    val filteredMatches = remember(career.recentMatches, activeQueue) {
        if (activeQueue == "ALL") {
            career.recentMatches
        } else {
            career.recentMatches.filter { it.queueId.trim().equals(activeQueue, ignoreCase = true) }
        }
    }

    val playtimeStats = remember(career.recentMatches) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val weekStart = today.minusDays(6)
        var todaySecs = 0L
        var todayGames = 0
        var weekSecs = 0L
        var weekGames = 0
        for (m in career.recentMatches) {
            if (m.startTimeEpochSecs <= 0L) continue
            val d = Instant.ofEpochSecond(m.startTimeEpochSecs).atZone(zone).toLocalDate()
            if (d == today) {
                todaySecs += m.durationSecs
                todayGames += 1
            }
            if (!d.isBefore(weekStart)) {
                weekSecs += m.durationSecs
                weekGames += 1
            }
        }
        listOf(
            "Today" to "${formatHoursMinutes(todaySecs)} ($todayGames ${if (todayGames == 1) "game" else "games"})",
            "This Week" to "${formatHoursMinutes(weekSecs)} ($weekGames ${if (weekGames == 1) "game" else "games"})",
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Dual Circular Rank & Peak Hero Card
        item {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, rankColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.horizontalGradient(
                                listOf(rankColor.copy(alpha = 0.14f), peakColor.copy(alpha = 0.08f), SurfaceCard),
                            ),
                        )
                        .padding(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        // Left: Current Act Progress Ring
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "Current Act",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = career.currentActName.ifBlank { "Competitive" },
                                color = rankColor,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (career.currentActEndLabel.isNotBlank()) {
                                Text(
                                    text = career.currentActEndLabel,
                                    color = TextMuted,
                                    fontSize = 9.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(90.dp),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokePx = 6.dp.toPx()
                                    drawArc(
                                        color = SurfaceElevated,
                                        startAngle = 0f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                    )
                                    if (animatedRrProgress > 0f) {
                                        drawArc(
                                            color = rankColor,
                                            startAngle = -90f,
                                            sweepAngle = 360f * animatedRrProgress,
                                            useCenter = false,
                                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                        )
                                    }
                                }
                                if (career.currentRank.iconUrl != null) {
                                    AsyncImage(
                                        model = career.currentRank.iconUrl,
                                        contentDescription = career.currentRank.tierName,
                                        modifier = Modifier.size(48.dp),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = career.currentRank.tierName,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                color = rankColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            val rrLabel = when {
                                career.currentRank.tier >= 24 || career.currentRank.rr > 100 -> "${career.currentRank.rr} RR"
                                career.currentRank.tier >= 3 -> "${career.currentRank.rr} / 100 RR"
                                else -> "Placement"
                            }
                            Text(
                                text = rrLabel,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        // Right: Peak Rank Full Ring
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "Your Peak Rank",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = career.peakRankActName.ifBlank { "All-Time Peak" },
                                color = peakColor,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Prev: ${career.previousActRank.tierName}",
                                color = TextMuted,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(90.dp),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokePx = 6.dp.toPx()
                                    drawArc(
                                        color = peakColor.copy(alpha = 0.88f),
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                    )
                                }
                                if (career.peakRank.iconUrl != null) {
                                    AsyncImage(
                                        model = career.peakRank.iconUrl,
                                        contentDescription = career.peakRank.tierName,
                                        modifier = Modifier.size(48.dp),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = career.peakRank.tierName,
                                fontWeight = FontWeight.Black,
                                fontSize = 14.sp,
                                color = peakColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            val lastDelta = career.rrTrend.firstOrNull()?.rrDelta
                            if (lastDelta != null) {
                                val sign = if (lastDelta >= 0) "+" else ""
                                Text(
                                    text = "Last: $sign$lastDelta RR",
                                    color = if (lastDelta >= 0) ValGreen else ValRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            } else {
                                Text(
                                    text = career.currentStreakLabel,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(thickness = 0.6.dp, color = SurfaceStroke.copy(alpha = 0.7f))
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val sign = if (career.netRrLast10 >= 0) "+" else ""
                        CareerMetricPill(
                            label = "NET RR (10G)",
                            value = "$sign${career.netRrLast10} RR",
                            color = if (career.netRrLast10 >= 0) ValGreen else ValRed,
                        )
                        CareerMetricPill(
                            label = "WIN RATE",
                            value = "${career.winRateLast10}%",
                            color = ValCyan,
                        )
                        CareerMetricPill(
                            label = "BATTLEPASS",
                            value = "Tier ${career.contract.currentLevel}/${career.contract.maxLevel}",
                            color = ValGold,
                        )
                    }
                }
            }
        }

        // Active Riot Account Penalties / Restrictions Card
        if (career.penalties.isNotEmpty()) {
            item {
                Surface(
                    color = ValAmber.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ValAmber.copy(alpha = 0.55f), RoundedCornerShape(10.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = ValAmber,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "ACTIVE PENALTIES (${career.penalties.size})",
                                color = ValAmber,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                letterSpacing = 0.8.sp,
                            )
                        }
                        career.penalties.forEach { p ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ObsidianBg.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = "Reason: ${p.reason}",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                )
                                p.expiresAt?.let { exp ->
                                    Text(
                                        text = "Expires: $exp",
                                        color = TextSecondary,
                                        fontSize = 11.sp,
                                    )
                                }
                                p.gamesRemaining?.let { games ->
                                    Text(
                                        text = "Games Remaining: $games",
                                        color = ValRed,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Playtime Summary Card (Today & This Week)
        if (career.recentMatches.isNotEmpty()) {
            item {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SurfaceStroke, RoundedCornerShape(10.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "PLAYTIME",
                                color = TextSecondary,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                letterSpacing = 1.sp,
                            )
                            Text(
                                text = "Last ${career.recentMatches.size} matches",
                                color = TextMuted,
                                fontSize = 10.5.sp,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            playtimeStats.forEach { (label, valText) ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(SurfaceElevated, RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = TextMuted,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = valText,
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active Missions Card
        if (career.missions.isNotEmpty()) {
            item {
                ActiveMissionsCard(missions = career.missions)
            }
        }

        // 2. RR Sparkline Canvas Card
        if (career.rrTrend.isNotEmpty()) {
            item {
                RrSparklineCard(updates = career.rrTrend)
            }
        }

        // 3. Agent Performance Breakdown
        if (career.agentStats.isNotEmpty()) {
            item {
                Text(
                    text = "AGENT PERFORMANCE",
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp,
                    letterSpacing = 1.sp,
                    color = TextSecondary,
                )
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(career.agentStats, key = { idx, it -> "agent_${idx}_${it.agentName}" }) { _, ag ->
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .width(224.dp)
                                .border(1.dp, SurfaceStroke, RoundedCornerShape(10.dp)),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (ag.agentIcon != null) {
                                    AsyncImage(
                                        model = ag.agentIcon,
                                        contentDescription = ag.agentName,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(SurfaceElevated),
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = ag.agentName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${ag.matchesPlayed}G",
                                            color = TextMuted,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = "${"%.1f".format(Locale.US, ag.winRatePercent)}% WR • ${"%.2f".format(Locale.US, ag.kdRatio)} KD",
                                        color = ValCyan,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${ag.avgAcs.toInt()} ACS • ${"%.1f".format(Locale.US, ag.hsPercent)}% HS",
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Map Win-Rates & Act Rank History
        if (career.mapStats.isNotEmpty()) {
            item {
                MapPerformanceSection(maps = career.mapStats)
            }
        }
        if (career.actHistory.isNotEmpty()) {
            item {
                ActHistorySection(acts = career.actHistory)
            }
        }

        // 5. Recent Matches Header + Queue Filter Chips
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "RECENT MATCHES (${filteredMatches.size})",
                    fontWeight = FontWeight.Black,
                    fontSize = 13.sp,
                    letterSpacing = 1.sp,
                    color = TextSecondary,
                )
                if (availableQueues.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "q-all") {
                            FilterChip(
                                selected = activeQueue == "ALL",
                                onClick = { selectedQueue = "ALL" },
                                label = { Text("All", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ValCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = ValCyan,
                                ),
                            )
                        }
                        items(availableQueues, key = { "q-$it" }) { q ->
                            FilterChip(
                                selected = activeQueue == q,
                                onClick = { selectedQueue = q },
                                label = { Text(friendlyQueueLabel(q), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ValRed.copy(alpha = 0.2f),
                                    selectedLabelColor = ValRed,
                                ),
                            )
                        }
                    }
                }
            }
        }

        itemsIndexed(filteredMatches, key = { idx, it -> "match_${idx}_${it.matchId}" }) { _, item ->
            MatchHistoryRowCard(
                match = item,
                onClick = { onSelectMatch(item.matchId) },
            )
        }
    }
}

@Composable
private fun ActiveMissionsCard(missions: List<MissionProgress>) {
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SurfaceStroke, RoundedCornerShape(10.dp)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "ACTIVE MISSIONS",
                    color = TextSecondary,
                    fontWeight = FontWeight.Black,
                    fontSize = 12.sp,
                    letterSpacing = 1.sp,
                )
                val doneCount = missions.count { it.completed }
                Text(
                    text = "$doneCount/${missions.size} completed",
                    color = if (doneCount == missions.size) ValGreen else TextMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            missions.forEach { mission ->
                val target = mission.targetProgress.coerceAtLeast(1)
                val progressFrac = (mission.currentProgress.toFloat() / target.toFloat()).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceElevated, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = mission.title,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (mission.xpGrant > 0) {
                                Text(
                                    text = "+${mission.xpGrant} XP",
                                    color = ValCyan,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier
                                        .background(ValCyan.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                            if (mission.completed) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Completed",
                                    tint = ValGreen,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Text(
                                    text = "${mission.currentProgress} / ${mission.targetProgress}",
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { if (mission.completed) 1f else progressFrac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        color = if (mission.completed) ValGreen else ValCyan,
                        trackColor = ObsidianBg,
                    )
                }
            }
        }
    }
}

@Composable
private fun CareerMetricPill(label: String, value: String, color: Color) {
    Column {
        Text(label, color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(value, color = color, fontSize = 15.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
internal fun RrSparklineCard(updates: List<CompetitiveMatchUpdate>) {
    val chronological = remember(updates) { updates.reversed() }
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, SurfaceStroke, RoundedCornerShape(10.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Timeline, contentDescription = null, tint = ValCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("RR HISTORY", fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.sp)
                }
                Text("${chronological.size} Comp Matches", color = TextMuted, fontSize = 11.sp)
            }

            Spacer(modifier = Modifier.height(10.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp),
            ) {
                if (chronological.isEmpty() || size.width <= 24f || size.height <= 20f) return@Canvas
                val minRr = (chronological.minOf { it.rrAfter } - 10).coerceAtLeast(0)
                val rawMaxRr = chronological.maxOf { it.rrAfter }
                val maxRr = if (rawMaxRr > 100) rawMaxRr + 15 else (rawMaxRr + 10).coerceAtMost(100)
                val range = (maxRr - minRr).coerceAtLeast(10).toFloat()

                val points = chronological.mapIndexed { idx, u ->
                    val x = if (chronological.size == 1) {
                        size.width / 2f
                    } else {
                        (idx.toFloat() / (chronological.size - 1)) * (size.width - 24f) + 12f
                    }
                    val normY = 1f - ((u.rrAfter - minRr).toFloat() / range)
                    Offset(x, (normY * (size.height - 20f)) + 10f)
                }

                val linePath = Path().apply {
                    points.forEachIndexed { index, pt ->
                        if (index == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(points.last().x, size.height)
                    lineTo(points.first().x, size.height)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        listOf(ValCyan.copy(alpha = 0.28f), Color.Transparent),
                    ),
                )
                drawPath(
                    path = linePath,
                    color = ValCyan,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
                points.forEachIndexed { idx, pt ->
                    val u = chronological[idx]
                    drawCircle(
                        color = matchResultColor(won = u.won, isDraw = u.isDraw),
                        radius = 4.5.dp.toPx(),
                        center = pt,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(updates, key = { idx, u -> "rr-$idx-${u.matchId}" }) { _, u ->
                    val sign = if (u.rrDelta >= 0) "+" else ""
                    val accent = matchResultColor(won = u.won, isDraw = u.isDraw)
                    TacticalBadge(
                        text = "${u.mapName}: $sign${u.rrDelta} RR",
                        accent = accent,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MatchHistoryRowCard(
    match: MatchHistoryItem,
    onClick: () -> Unit,
) {
    val accent = matchResultColor(won = match.won, isDraw = match.isDraw)
    Surface(
        color = Color.Transparent,
        shape = SharpCardShape,
        modifier = Modifier
            .fillMaxWidth()
            .background(GlossyCardBrush, SharpCardShape)
            .border(1.dp, accent.copy(alpha = 0.45f), SharpCardShape)
            .tactileClickable(pressedScale = 0.97f, onClick = onClick),
    ) {
        Box {
            if (match.mapSplash != null) {
                AsyncImage(
                    model = match.mapSplash,
                    contentDescription = match.mapName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                ObsidianBg.copy(alpha = 0.95f),
                                ObsidianBg.copy(alpha = 0.80f),
                            ),
                        ),
                    )
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(50.dp)
                        .background(accent),
                )
                Spacer(modifier = Modifier.width(9.dp))
                if (match.myAgentIcon != null) {
                    AsyncImage(
                        model = match.myAgentIcon,
                        contentDescription = match.myAgentName,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(SharpChipShape)
                            .background(SurfaceElevated)
                            .border(1.dp, SurfaceStroke, SharpChipShape),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = "${match.mapName.uppercase()} • ${match.myTeamRounds}-${match.enemyTeamRounds}",
                            fontWeight = FontWeight.Black,
                            fontSize = 13.5.sp,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (match.isDraw) {
                            TacticalBadge("DRAW", ValDrawSlate)
                        }
                        match.partyLabel?.takeIf { it.isNotBlank() }?.let { partyLabel ->
                            TacticalBadge(partyLabel, ValPurple)
                        }
                        match.rrDelta?.let { delta ->
                            val sign = if (delta >= 0) "+" else ""
                            TacticalBadge("$sign$delta RR", accent)
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    val ddSign = if (match.damageDeltaPerRound >= 0) "+" else ""
                    Text(
                        text = "${match.myKills}/${match.myDeaths}/${match.myAssists} KDA • ${match.myAcs} ACS • ${match.kastPercent.toInt()}% KAST • $ddSign${match.damageDeltaPerRound} DDΔ",
                        color = TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Open Match Report",
                    tint = ValCyan,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Shared horizontal Map Win-Rates section for Career & Player Profile screens. */
@Composable
internal fun MapPerformanceSection(maps: List<MapPerformanceStat>) {
    if (maps.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "MAP WIN-RATES",
            fontWeight = FontWeight.Black,
            fontSize = 12.5.sp,
            letterSpacing = 1.sp,
            color = TextSecondary,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(maps, key = { idx, it -> "map_${idx}_${it.mapName}" }) { _, m ->
                val wrAccent = when {
                    m.winRatePercent >= 55.0 -> ValGreen
                    m.winRatePercent < 45.0 -> ValRed
                    else -> ValCyan
                }
                Surface(
                    color = SurfaceCard,
                    shape = SharpCardShape,
                    modifier = Modifier
                        .width(196.dp)
                        .border(1.dp, SurfaceStroke, SharpCardShape),
                ) {
                    Box {
                        if (!m.mapSplash.isNullOrBlank()) {
                            AsyncImage(
                                model = m.mapSplash,
                                contentDescription = m.mapName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                                alpha = 0.25f,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ObsidianBg.copy(alpha = 0.72f))
                                .padding(11.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = m.mapName.uppercase(),
                                    color = TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${m.wins}W/${m.matchesPlayed}G",
                                    color = TextMuted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${"%.0f".format(Locale.US, m.winRatePercent)}% WR • ${"%.2f".format(Locale.US, m.kdRatio)} KD",
                                color = wrAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                            )
                            Text(
                                text = "${m.avgAcs.toInt()} ACS • ${m.kastPercent.toInt()}% KAST",
                                color = TextSecondary,
                                fontSize = 10.5.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Shared horizontal Act Rank History strip for Career & Player Profile screens. */
@Composable
internal fun ActHistorySection(acts: List<ActRankHistoryItem>) {
    if (acts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "ACT RANK HISTORY",
            fontWeight = FontWeight.Black,
            fontSize = 12.5.sp,
            letterSpacing = 1.sp,
            color = TextSecondary,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(acts, key = { idx, a -> "act-$idx-${a.seasonName}" }) { _, a ->
                val tierColor = parseHexColor(a.tierColor, ValGold)
                Surface(
                    color = SurfaceCard,
                    shape = SharpCardShape,
                    modifier = Modifier
                        .width(172.dp)
                        .border(1.dp, tierColor.copy(alpha = 0.45f), SharpCardShape),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!a.tierIcon.isNullOrBlank()) {
                            AsyncImage(
                                model = a.tierIcon,
                                contentDescription = a.tierName,
                                modifier = Modifier.size(34.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = a.seasonName,
                                color = TextMuted,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = a.tierName,
                                color = tierColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = buildString {
                                append("${a.wins}W / ${a.gamesPlayed}G")
                                if (a.leaderboardRank != null) append(" • #${a.leaderboardRank}")
                            }
                            Text(
                                text = meta,
                                color = TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
