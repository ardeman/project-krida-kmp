package com.ardeman.krida.core

import com.ardeman.krida.core.games.DieSketch
import com.ardeman.krida.core.games.UlarTanggaBoard
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DieSketchTest {
    @Test
    fun aThrowEndsWithItsValueFacingTheViewer() {
        for (value in 1..6) for (seed in 0..5) {
            val q = DieSketch.thrown(DieSketch.idle(seed * 0.7f), value, seed, 1f)
            val n = DieSketch.view(DieSketch.rotate(q, UlarTanggaBoard.DIE_FACES[value - 1]))
            for (i in 0..2) assertEquals(DieSketch.FACING[i], n[i], 1e-3f, "value $value seed $seed")
        }
    }

    @Test
    fun aRestingFaceIsSquareToTheScreen() {
        for (value in 1..6) {
            val n = UlarTanggaBoard.DIE_FACES[value - 1]
            val across = if (n[0] != 0f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
            // The face's across axis stays level on screen.
            val v = DieSketch.view(DieSketch.rotate(DieSketch.rest(value), across))
            assertEquals(0f, v[1], 1e-3f, "value $value")
            assertTrue(v[0] > 0.9f, "value $value")
        }
    }

    @Test
    fun aThrowLeavesFromThePoseOnScreen() {
        val from = DieSketch.idle(2.3f)
        val q = DieSketch.thrown(from, 4, 1, 0f)
        val same = (0..3).all { abs(q[it] - from[it]) < 1e-3f } || (0..3).all { abs(q[it] + from[it]) < 1e-3f }
        assertTrue(same)
    }

    @Test
    fun aRestingDieShowsThreeFacesWithTheirPips() {
        val quads = DieSketch.quads(UlarTanggaBoard.dieRest(1))
        // Top 1 (one pip), front 2 (two), right 3 (three): three faces and six pips.
        assertEquals(9, quads.size)
        assertTrue(quads.all { q -> (0 until 8).all { abs(q.points[it]) <= DieSketch.REACH } })
    }

    @Test
    fun theDieHopsOnlyMidThrow() {
        assertEquals(0f, DieSketch.hop(0f), 1e-4f)
        assertEquals(0f, DieSketch.hop(1f), 1e-4f)
        assertTrue(DieSketch.hop(0.2f) > 0f)
    }
}
