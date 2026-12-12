package com.ardeman.krida.core

import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.CosmeticsState
import com.ardeman.krida.core.progress.Season
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Vectors are duplicated in `relay/scripts/test-season.mjs`.
 * 2026-01-01T00:00:00Z is 1767225600000. 2026 is not a leap year.
 */
class SeasonTest {
    private val jan2026 = 1_767_225_600_000L
    private val day = 86_400_000L

    @Test
    fun quartersFollowUtcCalendar() {
        assertEquals("1970-Q1", Season.key(0))
        assertEquals(90, Season.daysLeft(0))
        assertEquals(90 * day, Season.endsAt(0))

        assertEquals("2026-Q1", Season.key(jan2026))
        assertEquals("2026-Q1", Season.key(jan2026 + 89 * day))
        assertEquals("2026-Q2", Season.key(jan2026 + 90 * day))
        assertEquals("2026-Q4", Season.key(jan2026 + 345 * day))
        assertEquals(20, Season.daysLeft(jan2026 + 345 * day))
        assertEquals(jan2026 + 365 * day, Season.endsAt(jan2026 + 345 * day))

        val end = Season.endsAt(jan2026)
        assertEquals(jan2026 + 90 * day, end)
        assertEquals(1, Season.daysLeft(end - 1))
        assertEquals("2026-Q2", Season.key(end))
        assertEquals(91, Season.daysLeft(end))
    }

    @Test
    fun leapDayStaysInFirstQuarter() {
        val jan2024 = 1_704_067_200_000L
        assertEquals("2024-Q1", Season.key(jan2024 + 59 * day))
        assertEquals("2024-Q2", Season.key(jan2024 + 91 * day))
    }

    @Test
    fun seasonRewardsAreEarnedNotBought() {
        val empty = CosmeticsEngine.empty()
        assertTrue(CosmeticsEngine.owns(empty, "title_none"))
        assertEquals("title_none", CosmeticsEngine.equippedId(empty, Cosmetics.Slot.TITLE))
        assertFalse(CosmeticsEngine.canBuy(empty, 10_000, Season.FRAME))
        assertFalse(CosmeticsEngine.canBuy(empty, 10_000, Season.TITLE))
        assertNull(CosmeticsEngine.buy(empty, 10_000, Season.FRAME))
        assertNotNull(Cosmetics.frameRgb(Season.FRAME))

        val owned = CosmeticsState(owned = Cosmetics.defaults() + Season.FRAME + Season.TITLE)
        val equipped = CosmeticsEngine.equip(CosmeticsEngine.equip(owned, Season.FRAME), Season.TITLE)
        assertEquals(Season.FRAME, CosmeticsEngine.equippedId(equipped, Cosmetics.Slot.FRAME))
        assertEquals(Season.TITLE, CosmeticsEngine.equippedId(equipped, Cosmetics.Slot.TITLE))
        val wire = CosmeticsEngine.resolved(equipped).forWire()
        assertNotNull(wire)
        assertEquals(Season.FRAME, wire.frame)
        assertEquals(Season.TITLE, wire.title)

        val merged = CosmeticsEngine.merge(empty, owned)
        assertTrue(CosmeticsEngine.owns(merged, Season.FRAME))
        assertTrue(CosmeticsEngine.owns(merged, Season.TITLE))
    }
}
