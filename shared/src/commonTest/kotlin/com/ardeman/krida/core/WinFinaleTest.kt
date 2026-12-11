package com.ardeman.krida.core

import com.ardeman.krida.core.games.WinFinale
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WinFinaleTest {
    private val m = FloatArray(16)

    private fun position(f: WinFinale, slot: Int): FloatArray {
        f.matrix(slot, m)
        return floatArrayOf(m[12], m[13], m[14])
    }

    @Test
    fun twoPlayersGetTheTrophyAndMoreGetThePodium() {
        assertFalse(WinFinale(2).podium)
        assertFalse(WinFinale(1).podium)
        assertTrue(WinFinale(3).podium)
        assertTrue(WinFinale(4).podium)
        assertTrue(WinFinale(4).cubeCount > WinFinale(3).cubeCount)
    }

    @Test
    fun cubesStayHiddenUntilTheBoardBreaks() {
        val f = WinFinale(2)
        f.seek(WinFinale.SLAM_END - 0.01f)
        assertTrue((0 until f.cubeCount).none { f.visible(it) })
        f.seek(WinFinale.SLAM_END + 0.05f)
        assertTrue((0 until f.cubeCount).all { f.visible(it) })
    }

    @Test
    fun rubbleWearsWoodThenTheTrophyColours() {
        val f = WinFinale(2)
        f.seek(WinFinale.SLAM_END + 0.3f)
        val wood = setOf(WinFinale.WOOD, WinFinale.WOOD_DARK, WinFinale.SEED)
        assertTrue((0 until f.cubeCount).all { f.paint(it) in wood })
        f.seek(WinFinale.BUILD_END)
        assertTrue((0 until f.cubeCount).any { f.paint(it) == WinFinale.GOLD })
        assertTrue((0 until f.cubeCount).any { f.paint(it) == WinFinale.PLAYER })
    }

    @Test
    fun trophyStandsCentredWhenBuilt() {
        val f = WinFinale(2)
        f.seek(WinFinale.BUILD_END)
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var sumX = 0f
        for (i in 0 until f.cubeCount) {
            val p = position(f, i)
            minY = minOf(minY, p[1]); maxY = maxOf(maxY, p[1])
            sumX += p[0]
        }
        assertTrue(minY > 0f && minY < WinFinale.UNIT, "base on the ground, was $minY")
        assertTrue(maxY > 5f, "trophy is tall, was $maxY")
        assertTrue(abs(sumX / f.cubeCount) < 0.6f, "centred")
        assertNotNull(f.labelAnchor(0))
        assertNull(f.labelAnchor(1))
    }

    @Test
    fun podiumPutsFirstPlaceHighest() {
        val f = WinFinale(4)
        f.seek(WinFinale.BUILD_END)
        val first = assertNotNull(f.labelAnchor(0))
        val second = assertNotNull(f.labelAnchor(1))
        val fourth = assertNotNull(f.labelAnchor(3))
        assertTrue(first[1] > second[1] && second[1] > fourth[1])
        // Second place stands left of first, as on a real podium.
        assertTrue(second[0] < first[0])
        assertTrue((0 until f.cubeCount).any { f.paint(it) == WinFinale.PLAYER + 3 })
    }

    @Test
    fun sparksBurstAndFade() {
        val f = WinFinale(2)
        val spark = f.cubeCount
        f.seek(0.5f)
        assertFalse(f.visible(spark))
        f.seek(1.1f)
        assertTrue(f.visible(spark))
        f.seek(2.3f)
        assertFalse(f.visible(spark), "first burst is gone")
    }

    @Test
    fun stepRunsToTheEndAndStops() {
        val f = WinFinale(3)
        var frames = 0
        while (f.step(1f / 60f)) frames++
        assertFalse(f.active)
        assertEquals(WinFinale.DURATION, f.time)
        assertTrue(frames in 200..220)
    }
}
