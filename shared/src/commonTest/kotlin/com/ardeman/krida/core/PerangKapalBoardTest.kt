package com.ardeman.krida.core

import com.ardeman.krida.core.games.PerangKapalBoard
import com.ardeman.krida.core.games.PerangKapalGame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PerangKapalBoardTest {
    @Test
    fun cellZeroIsBottomLeft() {
        val c = PerangKapalBoard.cellCenter(0)
        assertTrue(c[0] < 0)
        assertTrue(c[2] > 0)
    }

    @Test
    fun gridMeshHasVertices() {
        val mesh = PerangKapalBoard.gridMesh()
        assertTrue(mesh.vertexCount > 100)
        val radar = PerangKapalBoard.gridMesh(PerangKapalBoard.RADAR_OFFSET_X)
        assertTrue(radar.vertexCount > 100)
    }

    @Test
    fun shipAndPegMeshes() {
        // Every ship stays inside the cells it covers and under the deck height pegs stand on
        // (thin masts may go higher).
        for (kind in 0 until PerangKapalGame.KINDS) {
            assertTrue(PerangKapalBoard.shipMesh(kind, horizontal = true).vertexCount > 0)
            assertTrue(PerangKapalBoard.shipMesh(kind, horizontal = false).vertexCount > 0)
            val parts = PerangKapalBoard.shipParts(kind)
            assertEquals(0, parts.size % 9)
            for (i in parts.indices step 9) {
                assertTrue(parts[i] >= 0f && parts[i + 1] <= PerangKapalBoard.shipLength(kind) + 1e-4f)
                assertTrue(parts[i + 2] >= -PerangKapalBoard.CELL / 2 && parts[i + 3] <= PerangKapalBoard.CELL / 2)
                assertTrue(parts[i] < parts[i + 1] && parts[i + 2] < parts[i + 3] && parts[i + 4] < parts[i + 5])
            }
        }
        // Landscape: the small ocean sits left of the radar without touching it.
        val radar = PerangKapalBoard.bounds(PerangKapalBoard.RADAR_OFFSET_X)
        val radarLeft = radar.minOf { it[0] }
        assertTrue(PerangKapalBoard.miniBounds(false).maxOf { it[0] } < radarLeft)
        // Portrait: your fleet sits under the radar, clear of its near edge, centred on it.
        val below = PerangKapalBoard.miniBounds(true)
        assertTrue(below.minOf { it[2] } > radar.maxOf { it[2] })
        val midX = (below.minOf { it[0] } + below.maxOf { it[0] }) / 2f
        assertTrue(kotlin.math.abs(midX - PerangKapalBoard.RADAR_OFFSET_X) < 0.01f)
        assertTrue(PerangKapalBoard.pegMesh(0, hit = true).vertexCount > 0)
        assertTrue(PerangKapalBoard.pegMesh(1, hit = false).vertexCount > 0)
        assertTrue(PerangKapalBoard.ringMesh(5).vertexCount > 0)
        assertEquals(PerangKapalGame.SIZE * PerangKapalGame.SIZE, PerangKapalGame.CELLS)
    }

    @Test
    fun smoothShipsAndPegsAreClosedAndStayOnTheirCells() {
        val c = PerangKapalBoard.cellCenter(0)
        var fleet = 0
        for (kind in 0 until PerangKapalGame.KINDS) for (horizontal in listOf(true, false)) {
            val mesh = PerangKapalBoard.shipMesh(kind, horizontal)
            assertClosed(mesh, "ship $kind")
            if (horizontal) fleet += mesh.indexArray().size / 3
            // Inside the cells the ship covers, with the bow on cell 0.
            val cells = PerangKapalGame.FLEET[kind]
            val pos = mesh.positionArray()
            for (v in 0 until mesh.vertexCount) {
                val along = if (horizontal) pos[v * 3] - c[0] else c[2] - pos[v * 3 + 2]
                val across = if (horizontal) pos[v * 3 + 2] - c[2] else pos[v * 3] - c[0]
                assertTrue(along >= -PerangKapalBoard.CELL / 2 && along <= (cells - 0.5f) * PerangKapalBoard.CELL, "ship $kind vertex along $along")
                assertTrue(kotlin.math.abs(across) <= PerangKapalBoard.CELL / 2, "ship $kind vertex across $across")
                assertTrue(pos[v * 3 + 1] <= PerangKapalBoard.TOP + 0.7f, "ship $kind too tall")
            }
        }
        assertTrue(fleet < 60_000, "fleet has $fleet triangles")
        for (hit in listOf(true, false)) {
            val peg = PerangKapalBoard.pegMesh(0, hit)
            assertClosed(peg, "peg $hit")
            assertTrue(peg.indexArray().size / 3 < 1_200, "peg has ${peg.indexArray().size / 3} triangles")
            val pos = peg.positionArray()
            for (v in 0 until peg.vertexCount) {
                assertTrue(kotlin.math.abs(pos[v * 3] - c[0]) < PerangKapalBoard.CELL / 2)
                assertTrue(kotlin.math.abs(pos[v * 3 + 2] - c[2]) < PerangKapalBoard.CELL / 2)
            }
        }
    }

    @Test
    fun flatShipPicturesStayInsideTheShip() {
        for (kind in 0 until PerangKapalGame.KINDS) {
            val l = PerangKapalBoard.shipLength(kind)
            val o = PerangKapalBoard.shipOutline(kind)
            assertTrue(o.size >= 40 && o.size % 2 == 0)
            for (i in o.indices step 2) {
                assertTrue(o[i] >= -1e-4f && o[i] <= l + 1e-4f, "ship $kind outline u ${o[i]}")
                assertTrue(kotlin.math.abs(o[i + 1]) <= PerangKapalBoard.CELL / 2, "ship $kind outline v ${o[i + 1]}")
            }
            val top = PerangKapalBoard.shipTopParts(kind)
            assertEquals(0, top.size % 8)
            assertTrue(top.isNotEmpty())
            for (i in top.indices step 8) {
                assertTrue(top[i + 4] > 0f && top[i + 4] <= (top[i + 1] - top[i]) / 2 + 1e-4f)
            }
            assertEquals(3, PerangKapalBoard.shipHullColor(kind).size)
        }
    }

    private fun assertClosed(mesh: com.ardeman.krida.core.voxel.VoxelMesh, name: String) {
        val idx = mesh.indexArray()
        val tris = idx.size / 3
        assertTrue(tris > 100, "$name has $tris triangles")
        val edges = HashSet<Long>()
        for (t in 0 until tris) for (e in 0 until 3) {
            val a = idx[t * 3 + e].toLong(); val b = idx[t * 3 + (e + 1) % 3].toLong()
            assertTrue(edges.add(a * 10_000_000 + b), "$name edge used twice")
        }
        for (key in edges) assertTrue((key % 10_000_000) * 10_000_000 + key / 10_000_000 in edges, "$name open edge")
        assertTrue(mesh.rampArray().size == mesh.vertexCount * 2, "$name has no ramp")
    }

    @Test
    fun cellAtInvertsCellCenter() {
        val origin = PerangKapalBoard.RADAR_OFFSET_X
        for (cell in 0 until PerangKapalGame.CELLS) {
            val c = PerangKapalBoard.cellCenter(cell, origin)
            assertEquals(cell, PerangKapalBoard.cellAt(c[0], c[2], origin))
            // Near a corner, still inside the cell.
            val e = PerangKapalBoard.CELL * 0.45f
            assertEquals(cell, PerangKapalBoard.cellAt(c[0] - e, c[2] + e, origin))
            assertEquals(cell, PerangKapalBoard.cellAt(c[0] + e, c[2] - e, origin))
        }
    }

    @Test
    fun cellAtSnapsJustOutsideAndIgnoresFarAway() {
        val c = PerangKapalBoard.cellCenter(0, 0f)
        val cell = PerangKapalBoard.CELL
        assertEquals(0, PerangKapalBoard.cellAt(c[0] - cell * 0.7f, c[2] + cell * 0.7f, 0f))
        assertNull(PerangKapalBoard.cellAt(c[0] - cell, c[2], 0f))
        assertNull(PerangKapalBoard.cellAt(0f, 0f, PerangKapalBoard.RADAR_OFFSET_X * 3))
    }
}
