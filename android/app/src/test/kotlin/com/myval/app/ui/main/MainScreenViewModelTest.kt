package com.myval.app.ui.main

import com.myval.app.data.AccountVault
import com.myval.app.data.StoredAccountRecord
import com.myval.app.ui.components.FAIR_PLAY_LOCK_DELAY_SECS
import com.myval.app.ui.components.fairPlayLockRemainingSecs
import com.myval.app.ui.components.formatDuration
import com.myval.app.ui.components.friendlyQueueLabel
import com.myval.app.ui.components.matchResultColor
import com.myval.app.ui.components.matchResultTag
import com.myval.app.ui.components.parseHexColor
import com.myval.app.ui.components.resolveOrderedRecentOutcomes
import com.myval.app.ui.components.stackBadgeColor
import com.myval.app.ui.theme.ValCyan
import com.myval.app.ui.theme.ValDrawSlate
import com.myval.app.ui.theme.ValGreen
import com.myval.app.ui.theme.ValRed
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNotSame
import junit.framework.TestCase.assertTrue
import org.junit.Test

class MainScreenViewModelTest {
    @Test
    fun formatDuration_formatsHoursAndDaysCleanly() {
        assertEquals("00:00:00", formatDuration(0))
        assertEquals("00:00:00", formatDuration(-5))
        assertEquals("01:02:03", formatDuration(3723))
        assertEquals("1d 2h 3m", formatDuration(86400 + 7200 + 180))
    }

    @Test
    fun parseHexColor_handlesValidAndInvalidHex() {
        assertEquals(ValCyan, parseHexColor("invalid", ValCyan))
        val parsed = parseHexColor("#FF4655", ValCyan)
        assertNotSame(ValCyan, parsed)
    }

    @Test
    fun accountVault_holdsMultipleAccountsCleanly() {
        val acc1 = StoredAccountRecord(
            puuid = "p1",
            riotId = "PlayerOne#AP",
            region = "ap",
            shard = "ap",
            expiresAtEpochSecs = 1000L,
            sessionJson = "{}",
        )
        val acc2 = StoredAccountRecord(
            puuid = "p2",
            riotId = "PlayerTwo#AP",
            region = "ap",
            shard = "ap",
            expiresAtEpochSecs = 2000L,
            sessionJson = "{}",
        )
        val vault = AccountVault(activePuuid = "p2", accounts = listOf(acc1, acc2))
        assertEquals(2, vault.accounts.size)
        assertEquals("p2", vault.activePuuid)
    }

    @Test
    fun stackBadgeColor_neverCollidesWithSelfOrEnemyColors() {
        val groupColors = listOf("A", "B", "C", "D", "E").map { stackBadgeColor(it) }
        assertEquals(5, groupColors.toSet().size)
        groupColors.forEach { color ->
            assertFalse("Stack color must not collide with ValCyan (YOU/YOUR TEAM)", color == ValCyan)
            assertFalse("Stack color must not collide with ValRed (ENEMY TEAM)", color == ValRed)
        }
    }

    @Test
    fun fairPlayLockRemainingSecs_enforces15SecondAntiInstalockDelay() {
        assertEquals(15L, FAIR_PLAY_LOCK_DELAY_SECS)
        assertEquals(15, fairPlayLockRemainingSecs(firstSeenElapsedMs = 0L, nowElapsedMs = 5_000L))
        assertEquals(15, fairPlayLockRemainingSecs(firstSeenElapsedMs = 1_000L, nowElapsedMs = 1_000L))
        assertEquals(10, fairPlayLockRemainingSecs(firstSeenElapsedMs = 1_000L, nowElapsedMs = 6_000L))
        assertEquals(1, fairPlayLockRemainingSecs(firstSeenElapsedMs = 1_000L, nowElapsedMs = 15_999L))
        assertEquals(0, fairPlayLockRemainingSecs(firstSeenElapsedMs = 1_000L, nowElapsedMs = 16_000L))
        assertEquals(0, fairPlayLockRemainingSecs(firstSeenElapsedMs = 1_000L, nowElapsedMs = 45_000L))
    }

    @Test
    fun resolveOrderedRecentOutcomes_ordersOldestToNewest() {
        // API gives newest-first: [Win(+1), Draw(0), Loss(-1), Win(+1), Loss(-1), Win(+1 ignored)]
        val apiOutcomes = listOf<Byte>(1, 0, -1, 1, -1, 1)
        val ordered = resolveOrderedRecentOutcomes(outcomes = apiOutcomes)
        // Expected left-to-right Oldest -> Newest across the latest 5: [-1, 1, -1, 0, 1]
        assertEquals(listOf(-1, 1, -1, 0, 1), ordered)

        val fallbackOrdered = resolveOrderedRecentOutcomes(
            outcomes = emptyList(),
            fallbackWins = listOf(true, false, true),
        )
        // Newest-first [Win, Loss, Win] -> Oldest-to-Newest [Win, Loss, Win]; test distinct [true, false, false]
        assertEquals(listOf(1, -1, 1), fallbackOrdered)
        assertEquals(
            listOf(-1, 1, -1),
            resolveOrderedRecentOutcomes(
                outcomes = emptyList(),
                fallbackWins = listOf(false, true, false),
            ),
        )
        assertEquals(
            listOf(1, -1, 1, -1),
            resolveOrderedRecentOutcomes(
                outcomes = emptyList(),
                fallbackWins = listOf(false, true, false, true),
            ),
        )
    }

    @Test
    fun matchResultHelpers_distinguishWinLossAndDraw() {
        assertEquals(ValGreen, matchResultColor(won = true, isDraw = false))
        assertEquals(ValRed, matchResultColor(won = false, isDraw = false))
        assertEquals(ValDrawSlate, matchResultColor(won = false, isDraw = true))
        assertEquals("WIN", matchResultTag(won = true, isDraw = false))
        assertEquals("LOSS", matchResultTag(won = false, isDraw = false))
        assertEquals("DRAW", matchResultTag(won = false, isDraw = true))
        assertEquals("TDM", friendlyQueueLabel("hurm"))
        assertEquals("Competitive", friendlyQueueLabel("competitive"))
    }

    @Test
    fun storedAccountRecord_supportsNeedsReauthAndVaultUa() {
        val fresh = StoredAccountRecord(
            puuid = "p1",
            riotId = "Agent#TAG",
            region = "ap",
            shard = "ap",
            expiresAtEpochSecs = 9999L,
            sessionJson = "{}",
        )
        assertFalse(fresh.needsReauth)
        val expired = fresh.copy(needsReauth = true)
        assertTrue(expired.needsReauth)
        val vault = AccountVault(activePuuid = "p1", accounts = listOf(expired), webUserAgent = "Mozilla/5.0 TestUA")
        assertEquals("Mozilla/5.0 TestUA", vault.webUserAgent)
    }
}
