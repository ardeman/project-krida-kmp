package com.ardeman.krida.core

import com.ardeman.krida.core.games.LudoBoard
import com.ardeman.krida.core.games.LudoGame
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LudoBoardTest {
    @Test
    fun trackHasFiftyTwoUniqueCellsMatchingColourStarts() {
        val cells = (0 until LudoGame.TRACK).map { LudoBoard.trackCell(it).toList() }
        assertEquals(LudoGame.TRACK, cells.toSet().size)
        // Classic layout: red bottom, blue left, green right, yellow top.
        assertEquals(listOf(6, 1), LudoBoard.trackCell(LudoGame.STARTS[0]).toList())
        assertEquals(listOf(1, 8), LudoBoard.trackCell(LudoGame.STARTS[1]).toList())
        assertEquals(listOf(13, 6), LudoBoard.trackCell(LudoGame.STARTS[2]).toList())
        assertEquals(listOf(8, 13), LudoBoard.trackCell(LudoGame.STARTS[3]).toList())
        assertEquals(intArrayOf(0, 13, 39, 26).toList(), LudoGame.STARTS.toList())
    }

    @Test
    fun tokenAnchorsSitOnTheBoardTop() {
        for (color in 0 until LudoGame.COLORS) {
            val yard = LudoBoard.tokenAnchor(color, 0, LudoGame.YARD)
            assertEquals(LudoBoard.YARD_SLOT_TOP, yard[1])
            val start = LudoBoard.tokenAnchor(color, 0, 0)
            assertEquals(LudoBoard.TOP, start[1])
            val home = LudoBoard.tokenAnchor(color, 0, LudoGame.FINISH)
            assertEquals(LudoBoard.TOP, home[1])
        }
    }

    @Test
    fun relativeStartMatchesAbsoluteTrackAnchor() {
        for (color in 0 until LudoGame.COLORS) {
            val fromToken = LudoBoard.tokenAnchor(color, 0, 0)
            val fromTrack = LudoBoard.trackAnchor(LudoGame.STARTS[color])
            assertTrue(fromToken.contentEquals(fromTrack))
        }
    }

    @Test
    fun viewYawPutsEachColourYardAtBottomLeft() {
        assertEquals(0, LudoBoard.VIEW_HOME_COLOR)
        assertEquals(0f, LudoBoard.viewYawDegrees(0)) // red
        assertEquals(270f, LudoBoard.viewYawDegrees(1)) // blue
        assertEquals(90f, LudoBoard.viewYawDegrees(2)) // green
        assertEquals(180f, LudoBoard.viewYawDegrees(3)) // yellow
        assertTrue(LudoBoard.cameraEyeFor(0).contentEquals(LudoBoard.cameraEye))
        val blueEye = LudoBoard.cameraEyeFor(1)
        assertEquals(-LudoBoard.cameraEye[2], blueEye[0], absoluteTolerance = 0.01f)
        assertEquals(LudoBoard.cameraEye[1], blueEye[1], absoluteTolerance = 0.01f)
        assertEquals(0f, blueEye[2], absoluteTolerance = 0.01f)
    }

    @Test
    fun starCellsMatchClassicBoard() {
        // Eight steps past each start, on the outer ring of each arm.
        assertEquals(listOf(2, 6), LudoBoard.trackCell(8).toList())
        assertEquals(listOf(6, 12), LudoBoard.trackCell(21).toList())
        assertEquals(listOf(12, 8), LudoBoard.trackCell(34).toList())
        assertEquals(listOf(8, 2), LudoBoard.trackCell(47).toList())
        assertTrue(LudoBoard.boardMesh().vertexCount > 0)
    }

    @Test
    fun pickRingMeshIsBuilt() {
        assertTrue(LudoBoard.ringMesh().vertexCount > 0)
    }

    @Test
    fun homeGateCellsSitOnTheOuterArmEnds() {
        // Cream cells just outside each finish lane (classic arrow marks).
        assertEquals(listOf(7, 0), LudoBoard.trackCell(50).toList()) // red gate
        assertEquals(listOf(0, 7), LudoBoard.trackCell(11).toList()) // blue gate
        assertEquals(listOf(14, 7), LudoBoard.trackCell(37).toList()) // green gate
        assertEquals(listOf(7, 14), LudoBoard.trackCell(24).toList()) // yellow gate
        assertTrue(LudoBoard.boardMesh().vertexCount > 0)
    }

    @Test
    fun flatBoardTrianglesFaceUp() {
        // iOS (RealityKit) culls back faces, so a flat mark wound the wrong way vanishes there.
        val mesh = LudoBoard.boardMesh()
        val pos = mesh.positionArray()
        val idx = mesh.indexArray()
        for (t in idx.indices step 3) {
            val (a, b, c) = Triple(idx[t] * 3, idx[t + 1] * 3, idx[t + 2] * 3)
            val flat = pos[a + 1] == pos[b + 1] && pos[b + 1] == pos[c + 1]
            if (!flat) continue
            val ux = pos[b] - pos[a]; val uz = pos[b + 2] - pos[a + 2]
            val vx = pos[c] - pos[a]; val vz = pos[c + 2] - pos[a + 2]
            val ny = uz * vx - ux * vz
            // Degenerate halves of triangle-as-quad marks have no area; skip them.
            if (kotlin.math.abs(ny) < 1e-6f) continue
            assertTrue(ny > 0, "flat triangle at index $t faces down (y=${pos[a + 1]})")
        }
    }

    @Test
    fun smoothPawnIsClosedOutwardAndKeepsTheOldFootprint() {
        for (color in 0 until 4) {
            val mesh = LudoBoard.pieceMesh(color)
            val pos = mesh.positionArray()
            val idx = mesh.indexArray()
            val tris = idx.size / 3
            assertTrue(tris in 1_000..6_000, "pawn $color has $tris triangles")

            // Closed: every edge is shared by exactly two triangles, once in each direction.
            val edges = HashMap<Long, Int>()
            for (t in 0 until tris) for (e in 0 until 3) {
                val a = idx[t * 3 + e].toLong(); val b = idx[t * 3 + (e + 1) % 3].toLong()
                edges[a * 1_000_000 + b] = (edges[a * 1_000_000 + b] ?: 0) + 1
            }
            for ((key, n) in edges) {
                assertEquals(1, n, "edge $key used $n times")
                assertTrue(edges.containsKey((key % 1_000_000) * 1_000_000 + key / 1_000_000), "open edge $key")
            }

            // Outward winding: positive signed volume.
            var volume = 0.0
            for (t in 0 until tris) {
                val a = idx[t * 3] * 3; val b = idx[t * 3 + 1] * 3; val c = idx[t * 3 + 2] * 3
                volume += (pos[a] * (pos[b + 1] * pos[c + 2] - pos[b + 2] * pos[c + 1]) -
                    pos[a + 1] * (pos[b] * pos[c + 2] - pos[b + 2] * pos[c]) +
                    pos[a + 2] * (pos[b] * pos[c + 1] - pos[b + 1] * pos[c])).toDouble() / 6
            }
            assertTrue(volume > 0.05, "pawn $color volume $volume")

            // Same footprint as the old box pawn, so rings, stacking and picking still fit.
            for (v in 0 until mesh.vertexCount) {
                val x = pos[v * 3]; val y = pos[v * 3 + 1]; val z = pos[v * 3 + 2]
                assertTrue(kotlin.math.abs(x) <= 0.37f && kotlin.math.abs(z) <= 0.37f, "vertex $v outside footprint")
                assertTrue(y >= -0.01f && y <= 1.25f, "vertex $v at height $y")
            }
        }
    }

    @Test
    fun smoothPawnColoursFollowTheRamp() {
        for (color in 0 until 4) {
            val mesh = LudoBoard.pieceMesh(color)
            val base = mesh.rampBase!!
            val rgb = mesh.colorArray()
            val ramp = mesh.rampArray()
            assertEquals(mesh.vertexCount * 2, ramp.size)
            for (v in 0 until mesh.vertexCount) {
                val light = ramp[v * 2]; val glint = ramp[v * 2 + 1]
                assertTrue(light in 0f..VoxelMesh.RAMP_MAX_LIGHT && glint in 0f..VoxelMesh.RAMP_MAX_GLINT)
                for (c in 0 until 3) {
                    assertEquals(minOf(1f, base[c] * light + glint), rgb[v * 3 + c], 1e-5f)
                }
            }
        }
        // Box meshes carry no ramp.
        assertEquals(null, LudoBoard.ringMesh().rampBase)
    }
}
