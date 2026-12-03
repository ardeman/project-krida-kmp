package com.ardeman.krida.core

import com.ardeman.krida.core.games.WerewolfVillage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WerewolfVillageTest {
    @Test
    fun seatPosSpreadAroundRing() {
        val n = 6
        val points = (0 until n).map { WerewolfVillage.seatPos(it, n) }
        assertEquals(n, points.size)
        // Distinct slots; first seat sits toward −Z (camera front).
        assertTrue(points[0][2] < -1f)
        assertTrue(points.map { it[0] to it[2] }.toSet().size == n)
    }

    @Test
    fun meshesHaveVertices() {
        assertTrue(WerewolfVillage.groundMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.villagerMesh(0).vertexCount > 0)
        assertTrue(WerewolfVillage.villagerMesh(1, dead = true).vertexCount > 0)
        assertTrue(WerewolfVillage.badgeMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.moonMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.highlightRingMesh().vertexCount > 0)
    }

    @Test
    fun huddlePullsInward() {
        val open = WerewolfVillage.seatPos(0, 5, 1f)
        val tight = WerewolfVillage.seatPos(0, 5, WerewolfVillage.HUDDLE)
        val openR = open[0] * open[0] + open[2] * open[2]
        val tightR = tight[0] * tight[0] + tight[2] * tight[2]
        assertTrue(tightR < openR)
    }
}
