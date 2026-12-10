package com.ardeman.krida.core

import com.ardeman.krida.core.session.BotNames
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BotNamesTest {
    @Test
    fun pickReturnsDistinctNamesFromPool() {
        val names = BotNames.pick(8, emptyList(), Random(1))
        assertEquals(8, names.size)
        assertEquals(names.toSet().size, names.size)
        assertTrue(names.all { it in BotNames.NAMES })
    }

    @Test
    fun nextSkipsTakenNames() {
        val taken = BotNames.NAMES.take(3)
        val name = BotNames.next(taken, Random(2))
        assertTrue(name !in taken)
        assertTrue(name in BotNames.NAMES)
    }

    @Test
    fun nextSuffixesWhenPoolExhausted() {
        val name = BotNames.next(BotNames.NAMES.toList(), Random(3))
        assertTrue(name !in BotNames.NAMES)
        assertTrue(BotNames.NAMES.any { name.startsWith("$it ") })
    }

    @Test
    fun pickAvoidsAlreadyTaken() {
        val taken = listOf("You", "Budi")
        val names = BotNames.pick(4, taken, Random(4))
        assertTrue(names.none { it in taken })
        assertEquals(names.toSet().size, names.size)
    }

    @Test
    fun differentSeedsVary() {
        val a = BotNames.pick(5, emptyList(), Random(10))
        val b = BotNames.pick(5, emptyList(), Random(99))
        assertNotEquals(a, b)
    }
}
