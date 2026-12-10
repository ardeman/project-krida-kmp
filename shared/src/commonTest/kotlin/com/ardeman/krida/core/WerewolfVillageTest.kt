package com.ardeman.krida.core

import com.ardeman.krida.core.games.WerewolfPhase
import com.ardeman.krida.core.games.WerewolfState
import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.core.games.WerewolfVillageAnimator
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_BADGE
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_BUBBLE
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_EYES
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_GRAVE
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_KINDS
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_VILLAGER
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_ZZZ
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WerewolfVillageTest {
    private fun state(phase: String, alive: List<Boolean> = List(5) { true }, sheriff: Int? = null, votes: List<Int?> = List(5) { null }) =
        WerewolfState(players = alive.size, roles = List(alive.size) { "" }, alive = alive, phase = phase, sheriff = sheriff, votes = votes)

    private fun run(a: WerewolfVillageAnimator, seconds: Float): Boolean {
        var ended = false
        var t = 0f
        while (t < seconds) {
            if (a.step(1f / 60f)) ended = true
            t += 1f / 60f
        }
        return ended
    }

    @Test
    fun seatPosSpreadAroundRing() {
        val n = 6
        val points = (0 until n).map { WerewolfVillage.seatPos(it, n) }
        assertTrue(points[0][2] < -1f)
        assertTrue(points.map { it[0] to it[2] }.toSet().size == n)
    }

    @Test
    fun seatLabelAnchorSitsAboveHome() {
        val n = 5
        for (seat in 0 until n) {
            val home = WerewolfVillage.seatPos(seat, n)
            val label = WerewolfVillage.seatLabelAnchor(seat, n)
            assertEquals(home[0], label[0])
            assertEquals(home[2], label[2])
            assertEquals(WerewolfVillage.LABEL_HEAD_Y, label[1])
            assertTrue(label[1] > home[1])
        }
    }

    @Test
    fun meshesHaveVertices() {
        assertTrue(WerewolfVillage.groundMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.flameMesh().vertexCount > 0)
        for (seat in 0 until 4) assertTrue(WerewolfVillage.villagerMesh(seat).vertexCount > 0)
        assertTrue(WerewolfVillage.badgeMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.graveMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.zzzMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.bubbleMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.moonMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.starsMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.eyesMesh().vertexCount > 0)
        assertTrue(WerewolfVillage.highlightRingMesh().vertexCount > 0)
    }

    @Test
    fun nightLaysVillagersDownWithZzz() {
        val a = WerewolfVillageAnimator()
        a.applyState(state(WerewolfPhase.DISCUSS), 0, -1)
        assertFalse(a.visible(NODE_ZZZ, 1))
        a.applyState(state(WerewolfPhase.NIGHT), 0, -1)
        run(a, 3f)
        assertTrue(a.visible(NODE_ZZZ, 1))
        // Lying on the back: the local up axis (column 1) is nearly horizontal.
        val m = a.matrix(NODE_VILLAGER, 1)
        assertTrue(abs(m[5]) < 0.2f, "up.y=${m[5]}")
    }

    @Test
    fun firstBoardAtNightSleepsAlongTheRing() {
        val a = WerewolfVillageAnimator()
        a.applyState(state(WerewolfPhase.NIGHT), 0, -1)
        // Seat 0 sits on the far side (−Z); asleep along the ring its body runs along X,
        // so the local up axis (column 1, head direction) has almost no Z.
        val m = a.matrix(NODE_VILLAGER, 0)
        assertTrue(abs(m[6]) < 0.2f, "up.z=${m[6]}")
    }

    @Test
    fun dawnBeatTurnsVictimIntoGrave() {
        val a = WerewolfVillageAnimator()
        a.applyState(state(WerewolfPhase.NIGHT), 0, -1)
        val dead = listOf(true, true, false, true, true)
        a.applyState(state(WerewolfPhase.DISCUSS, alive = dead), 0, -1)
        // Pending death: body stays until the sink beat (no snap-to-grave before dawn).
        assertTrue(a.visible(NODE_VILLAGER, 2))
        assertFalse(a.visible(NODE_GRAVE, 2))
        a.playBeat(WerewolfVillageAnimator.BEAT_DAWN, listOf(2))
        assertTrue(a.beating)
        assertTrue(a.visible(NODE_VILLAGER, 2))
        assertTrue(run(a, WerewolfVillage.BEAT_SECONDS + 0.1f))
        assertFalse(a.beating)
        assertFalse(a.visible(NODE_VILLAGER, 2))
        assertTrue(a.visible(NODE_GRAVE, 2))
        assertEquals(1f, a.matrix(NODE_GRAVE, 2)[5], 0.01f)
        // A later dawn with the same seat must not revive the corpse for a second sink.
        a.playBeat(WerewolfVillageAnimator.BEAT_DAWN, listOf(2))
        assertTrue(a.beating)
        assertFalse(a.visible(NODE_VILLAGER, 2))
        assertTrue(a.visible(NODE_GRAVE, 2))
        run(a, WerewolfVillage.BEAT_SECONDS + 0.1f)
    }

    @Test
    fun skipEndsBeat() {
        val a = WerewolfVillageAnimator()
        a.applyState(state(WerewolfPhase.DISCUSS), 0, -1)
        a.playBeat(WerewolfVillageAnimator.BEAT_WIN_TOWN, emptyList())
        assertTrue(a.skipBeat())
        assertFalse(a.skipBeat())
    }

    @Test
    fun claimShowsBubbleAndTurnsHeads() {
        val a = WerewolfVillageAnimator()
        a.applyState(state(WerewolfPhase.DISCUSS), 0, -1)
        val before = a.matrix(NODE_VILLAGER, 3).copyOf()
        a.claim(1, -1)
        run(a, 0.5f)
        assertTrue(a.visible(NODE_BUBBLE, 1))
        assertFalse(a.visible(NODE_BUBBLE, 3))
        val after = a.matrix(NODE_VILLAGER, 3)
        assertTrue(abs(before[8] - after[8]) + abs(before[10] - after[10]) > 0.05f)
        run(a, 3f)
        assertFalse(a.visible(NODE_BUBBLE, 1))
    }

    @Test
    fun sheriffBadgeAndHiddenSeats() {
        val a = WerewolfVillageAnimator()
        a.applyState(state(WerewolfPhase.DISCUSS, sheriff = 4), 0, -1)
        assertTrue(a.visible(NODE_BADGE, 4))
        assertFalse(a.visible(NODE_BADGE, 0))
        for (node in 0 until 5) assertFalse(a.visible(node, 6))
        assertFalse(a.visible(NODE_EYES, 0))
        for (node in 0 until NODE_KINDS) {
            assertTrue(a.matrix(node, 0).all { it.isFinite() })
        }
    }

    @Test
    fun smoothVillagersAndGravesAreClosedAndSmall() {
        val meshes = (0 until WerewolfVillage.MAX_SEATS).map { WerewolfVillage.villagerMesh(it) } +
            WerewolfVillage.villagerMesh(0, dead = true) + WerewolfVillage.graveMesh()
        for (mesh in meshes) {
            val idx = mesh.indexArray()
            val tris = idx.size / 3
            assertTrue(tris in 500..8_000, "mesh has $tris triangles")
            val edges = HashSet<Long>()
            for (t in 0 until tris) for (e in 0 until 3) {
                val a = idx[t * 3 + e].toLong(); val b = idx[t * 3 + (e + 1) % 3].toLong()
                assertTrue(edges.add(a * 1_000_000 + b), "edge used twice")
            }
            for (key in edges) assertTrue((key % 1_000_000) * 1_000_000 + key / 1_000_000 in edges, "open edge")
            assertTrue(mesh.rampBaseArray().size == mesh.vertexCount * 3, "not smooth")
            // Still a chibi of the old size: within 0.5 of its axis, under 1.7 tall.
            val pos = mesh.positionArray()
            for (v in 0 until mesh.vertexCount) {
                assertTrue(kotlin.math.abs(pos[v * 3]) <= 0.5f && kotlin.math.abs(pos[v * 3 + 2]) <= 0.5f)
                assertTrue(pos[v * 3 + 1] >= -0.07f && pos[v * 3 + 1] <= 1.7f)
            }
        }
    }
}
