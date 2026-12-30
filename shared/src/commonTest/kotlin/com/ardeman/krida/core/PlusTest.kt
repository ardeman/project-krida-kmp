package com.ardeman.krida.core

import com.ardeman.krida.core.progress.*
import kotlin.test.Test
import kotlin.test.assertEquals

class PlusTest {
    @Test
    fun monthlyProductMatchesTheApprovedPaywall() {
        assertEquals("krida_plus_monthly", Plus.PRODUCT_ID)
        assertEquals(100, Plus.MONTHLY_STARS)
        assertEquals("krida_plus_yearly", Plus.YEARLY_PRODUCT_ID)
    }

    @Test
    fun statsExcludeLegacyWinsAndSurviveMerge() {
        var state = ProgressState(lifetimeWins = mapOf("ludo" to 7))
        for ((won, online) in listOf(true to true, false to false, true to false)) {
            state = ProgressEngine.apply(state, ProgressEvent.Finished("ludo", won, online), "2026-12-14").state
        }
        val stats = ProgressEngine.matchStats(ProgressEngine.merge(state, state), "ludo")
        assertEquals(3, stats.played)
        assertEquals(67, stats.winRate)
        assertEquals(1, stats.onlineWins)
        assertEquals(1, stats.localWins)
        assertEquals(9, state.lifetimeWins["ludo"])
    }

    @Test
    fun exclusiveDiceRequireBenefits() {
        for (id in listOf("dice_ocean", "dice_orchid")) {
            val state = CosmeticsState()
            assertEquals(state, CosmeticsEngine.equipWithPlus(state, id, false))
            assertEquals(id, CosmeticsEngine.equipWithPlus(state, id, true).equipped.dice)
            assertEquals(false, CosmeticsEngine.canBuy(state, 999, id))
        }
    }

    @Test
    fun freeDaysTurnPlusOnUntilTheyEnd() {
        assertEquals(true, Plus.on(Plus.Status.NONE, trialEnd = 200, now = 199))
        assertEquals(false, Plus.on(Plus.Status.NONE, trialEnd = 200, now = 200))
        assertEquals(false, Plus.on(Plus.Status.EXPIRED, trialEnd = 0, now = 1))
        assertEquals(true, Plus.on(Plus.Status.GRACE, trialEnd = 0, now = 1))
    }

    @Test
    fun statusParseAndBenefits() {
        assertEquals(Plus.Status.ACTIVE, Plus.Status.parse("active"))
        assertEquals(Plus.Status.GRACE, Plus.Status.parse("grace"))
        assertEquals(Plus.Status.NONE, Plus.Status.parse(null))
        assertEquals(true, Plus.Status.ACTIVE.benefits)
        assertEquals(true, Plus.Status.GRACE.benefits)
        assertEquals(false, Plus.Status.EXPIRED.benefits)
    }
}
