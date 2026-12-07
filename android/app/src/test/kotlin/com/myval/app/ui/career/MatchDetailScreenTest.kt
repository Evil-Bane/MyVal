package com.myval.app.ui.career

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchDetailScreenTest {

    @Test
    fun shouldMirrorKillFeedWeaponIcon_mirrorsWeaponSilhouettesOnly() {
        assertTrue(
            shouldMirrorKillFeedWeaponIcon(
                "https://media.valorant-api.com/weapons/9c82e19d-4575-0200-1a81-3eacf00cf872/killstreamicon.png",
            ),
        )
        assertTrue(
            shouldMirrorKillFeedWeaponIcon(
                "https://media.valorant-api.com/weapons/2f59173c-4bed-b6c3-2191-dea9b58be9c7/displayicon.png",
            ),
        )
        assertTrue(
            shouldMirrorKillFeedWeaponIcon(
                "https://cdn.example.com/killstream/vandal.png",
            ),
        )
        assertFalse(
            shouldMirrorKillFeedWeaponIcon(
                "https://media.valorant-api.com/agents/add6443a-41bd-e414-f6ad-e58d267f4e95/abilities/grenade/displayicon.png",
            ),
        )
        assertFalse(shouldMirrorKillFeedWeaponIcon(null))
        assertFalse(shouldMirrorKillFeedWeaponIcon("   "))
    }
}
