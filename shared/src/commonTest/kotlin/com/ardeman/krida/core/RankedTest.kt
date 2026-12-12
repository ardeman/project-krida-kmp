package com.ardeman.krida.core

import com.ardeman.krida.core.progress.Ranked
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RankedTest {
    @Test
    fun digestMatchesTheRelay() {
        assertEquals("86d67a78", Ranked.digest("congklak", listOf(1, 2)))
        assertEquals("0c9d1715", Ranked.digest("ludo", listOf(1, 3, 2, 4)))
    }

    @Test
    fun equalTwoPlayerWinIsSixteen() {
        val delta = Ranked.deltas(listOf(Ranked.START, Ranked.START), listOf(1, 2))
        assertEquals(16, delta[0])
        assertEquals(-16, delta[1])
    }

    @Test
    fun drawDoesNotMoveEqualRatings() {
        assertEquals(listOf(0, 0), Ranked.deltas(listOf(1000, 1000), listOf(1, 1)))
    }

    @Test
    fun placesFromOrder() {
        assertEquals(listOf(2, 1, 3), Ranked.placesFromOrder(listOf(1, 0, 2), 3))
        assertEquals(listOf(1, 2), Ranked.placesForWinner(2, 0))
        assertEquals(listOf(1, 1), Ranked.placesForWinner(2, -1))
        assertEquals(listOf(1, 2, 1, 2), Ranked.placesForTeam(4, listOf(0, 2)))
    }

    @Test
    fun tiers() {
        assertEquals("bronze", Ranked.tier(1000))
        assertEquals("silver", Ranked.tier(1100))
        assertEquals("gold", Ranked.tier(1300))
        assertEquals("master", Ranked.tier(1500))
        assertTrue(Ranked.deltas(listOf(1000), listOf(1)).all { it == 0 })
    }
}
