package com.ardeman.krida.core

import com.ardeman.krida.core.games.UlarTanggaBoard
import com.ardeman.krida.core.games.UlarTanggaGame
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class UlarTanggaBoardTest {
    @Test
    fun squareOneIsNearLeftAndHundredFarLeft() {
        val one = UlarTanggaBoard.squareAnchor(1)
        val ten = UlarTanggaBoard.squareAnchor(10)
        val hundred = UlarTanggaBoard.squareAnchor(100)
        assertTrue(one[0] < ten[0])
        assertEquals(one[2], ten[2])
        assertTrue(hundred[2] < one[2], "100 is farther from the camera (+z) than 1")
        assertEquals(one[0], hundred[0])
    }

    @Test
    fun sharedSquaresSpreadPieces() {
        val spots = (0 until 4).map { UlarTanggaBoard.pieceSpot(37, it, shared = true).toList() }
        assertEquals(4, spots.toSet().size)
        assertEquals(UlarTanggaBoard.squareAnchor(37).toList(), UlarTanggaBoard.pieceSpot(37, 2, shared = false).toList())
        // The start pad always spreads them, and sits below the near edge under squares 1–2.
        val pad = UlarTanggaBoard.pieceSpot(0, 0, shared = false)
        assertNotEquals(UlarTanggaBoard.pieceSpot(0, 1, shared = false).toList(), pad.toList())
        val one = UlarTanggaBoard.squareAnchor(1)
        assertTrue(pad[2] > one[2] + 2f, "start pad is nearer the camera than square 1")
        assertTrue(abs(pad[0] - (one[0] + 1f)) < 1.5f, "start pad sits under squares 1–2")
        val left = UlarTanggaBoard.pieceSpot(0, 0, shared = false, landscape = true)
        assertTrue(left[0] < one[0] - 2f, "landscape start pad is left of square 1")
        assertTrue(abs(left[2] - one[2]) < 2f, "landscape start pad stays on square 1's row")
    }

    @Test
    fun pathsRunFromStartToEnd() {
        UlarTanggaGame.SNAKES.forEach { (head, tail) ->
            val path = UlarTanggaBoard.snakePath(head)
            assertClose(UlarTanggaBoard.squareAnchor(head), path.first())
            assertClose(UlarTanggaBoard.squareAnchor(tail), path.last())
        }
        UlarTanggaGame.LADDERS.forEach { (foot, top) ->
            val path = UlarTanggaBoard.ladderPath(foot)
            assertClose(UlarTanggaBoard.squareAnchor(foot), path.first())
            assertClose(UlarTanggaBoard.squareAnchor(top), path.last())
        }
    }

    @Test
    fun meshesAreBuilt() {
        assertTrue(UlarTanggaBoard.boardMesh().vertexCount > 1000)
        assertTrue(UlarTanggaBoard.startPadMesh(false).vertexCount > 0)
        assertTrue(UlarTanggaBoard.startPadMesh(true).vertexCount > 0)
        repeat(UlarTanggaBoard.PIECES) { assertTrue(UlarTanggaBoard.pieceMesh(it).vertexCount > 0) }
    }

    @Test
    fun dieRestTurnsEachValueUp() {
        for (value in 1..6) {
            val (x, y, z, w) = UlarTanggaBoard.dieRest(value).toList()
            val n = UlarTanggaBoard.DIE_FACES[value - 1]
            // v' = v + 2w(q × v) + 2 q × (q × v)
            val q = floatArrayOf(x, y, z)
            val t = cross(q, n).map { it * 2 }.toFloatArray()
            val u = cross(q, t)
            val up = FloatArray(3) { n[it] + w * t[it] + u[it] }
            assertClose(floatArrayOf(0f, 1f, 0f), up)
            assertClose(UlarTanggaBoard.DIE_FACES[6 - value].map { -it }.toFloatArray(), n)
        }
        assertTrue(UlarTanggaBoard.dieMesh().vertexCount > 6 * 4 * 2)
        val area = UlarTanggaBoard.dieLanding
        assertTrue(area[0] < area[2] && area[1] < area[3])
        // On the tiles, clear of the frame.
        assertTrue(area[0] - UlarTanggaBoard.DIE / 2 > UlarTanggaBoard.squareAnchor(1)[0] - 1f)
    }

    private fun cross(a: FloatArray, b: FloatArray) =
        floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    private fun assertClose(expected: FloatArray, actual: FloatArray) {
        for (i in 0..2) assertTrue(abs(expected[i] - actual[i]) < 1e-3f, "${expected.toList()} vs ${actual.toList()}")
    }

    @Test
    fun pawnsAreSmoothAndKeepTheOldFootprint() {
        repeat(UlarTanggaBoard.PIECES) { color ->
            val mesh = UlarTanggaBoard.pieceMesh(color)
            assertTrue(mesh.rampBase != null, "pawn $color is not smooth")
            val tris = mesh.indexArray().size / 3
            assertTrue(tris in 1_000..6_000, "pawn $color has $tris triangles")
            val pos = mesh.positionArray()
            for (v in 0 until mesh.vertexCount) {
                // Old box pawn: 0.76 wide and 1.3 tall at scale 1.25.
                assertTrue(kotlin.math.abs(pos[v * 3]) <= 0.475f && kotlin.math.abs(pos[v * 3 + 2]) <= 0.475f)
                assertTrue(pos[v * 3 + 1] in -0.01f..1.625f)
            }
        }
    }

    @Test
    fun snakesAreSmoothClosedMeshesOnePerColour() {
        val meshes = UlarTanggaBoard.snakeMeshes()
        assertTrue(meshes.size >= 5)
        assertEquals(meshes.size, meshes.map { it.rampBase!!.toList() }.toSet().size)
        val tris = meshes.sumOf { it.indexArray().size / 3 }
        assertTrue(tris in 10_000..60_000, "$tris snake triangles")
        for (m in meshes) {
            val idx = m.indexArray()
            val edges = HashMap<Long, Int>()
            for (t in 0 until idx.size / 3) for (e in 0 until 3) {
                val key = idx[t * 3 + e].toLong() * 1_000_000 + idx[t * 3 + (e + 1) % 3]
                edges[key] = (edges[key] ?: 0) + 1
            }
            for ((key, n) in edges) {
                assertEquals(1, n)
                assertTrue(edges.containsKey((key % 1_000_000) * 1_000_000 + key / 1_000_000), "open snake edge")
            }
            assertTrue(m.vertexCount <= 65_535)
        }
    }
}
