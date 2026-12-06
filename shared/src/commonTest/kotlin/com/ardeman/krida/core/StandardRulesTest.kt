package com.ardeman.krida.core

import com.ardeman.krida.core.games.CongklakStarter
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.games.UlarTanggaOptions
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StandardRulesTest {
    @Test
    fun quickMatchCongklakUsesIndonesianTembakAndRandomStarter() {
        val rules = StandardRules.congklak
        assertTrue(rules.tembakAfterStore)
        assertFalse(rules.storeEndsTurn)
        assertEquals(CongklakStarter.RANDOM, rules.starter)
        val start = rules.initialState(2, Random(1))
        assertTrue(start.tembakAfterStore)
        assertFalse(start.storeEndsTurn)
    }

    @Test
    fun quickMatchUlarTanggaUsesDefaultOptions() {
        val state = StandardRules.ularTangga.initialState(4, Random(1))
        assertEquals(UlarTanggaOptions(), state.options)
        assertTrue(state.options.sixRollsAgain)
    }
}
