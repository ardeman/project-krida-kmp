package com.ardeman.krida.core

import com.ardeman.krida.core.games.BalokBoard
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.BalokMove
import com.ardeman.krida.core.games.BalokOptions
import com.ardeman.krida.core.games.BalokRules
import com.ardeman.krida.core.games.BalokShatter
import com.ardeman.krida.core.games.BalokState
import com.ardeman.krida.core.games.LobbyOptions
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BalokTest {
    private val game = BalokGame

    private fun state(
        board: List<Int> = List(BalokGame.CELLS) { -1 },
        tray: List<Int> = listOf(0, 0, 0),
        turn: Int = 0,
        scores: List<Int> = listOf(0, 0),
        out: List<Boolean> = List(scores.size) { false },
    ) = BalokState(board, tray, turn, scores, out)

    @Test
    fun startsEmptyWithThreePieces() {
        val s = game.initialState(4, Random(1))
        assertEquals(64, s.board.size)
        assertTrue(s.board.all { it < 0 })
        assertEquals(3, s.tray.size)
        assertTrue(s.tray.all { it in game.pieces.indices })
        assertEquals(listOf(0, 0, 0, 0), s.scores)
        assertEquals(0, s.turn)
        assertTrue(s.opening)
        assertFalse(s.finished)
        assertEquals(listOf(0), game.pieces[0])
    }

    @Test
    fun diceOffSetsWhoPlacesFirst() {
        var s = game.initialState(3, Random(4))
        var n = 0
        while (s.opening && n++ < 16) s = game.apply(s, s.turn, BalokMove(0, 0, 0), Random(n))
        assertFalse(s.opening)
        assertEquals(3, s.order.size)
        assertEquals(s.order[0], s.turn)
    }

    @Test
    fun placesABlockAndPassesTheTurn() {
        val s = state()
        assertNull(game.validate(s, 0, BalokMove(0, 4, 4)))
        val next = game.apply(s, 0, BalokMove(0, 4, 4), Random(2))
        assertEquals(0, next.board[4 * 8 + 4])
        assertEquals(1, next.scores[0])
        assertEquals(1, next.turn)
        assertEquals(-1, next.tray[0])
        assertTrue(next.lastRows.isEmpty())
        assertEquals("not_turn", game.validate(next, 0, BalokMove(1, 0, 0)))
    }

    @Test
    fun rejectsABlockedCell() {
        val board = List(BalokGame.CELLS) { -1 }.toMutableList()
        board[0] = 1
        val s = state(board = board)
        assertEquals("blocked", game.validate(s, 0, BalokMove(0, 0, 0)))
    }

    @Test
    fun clearsAFullRow() {
        val board = List(BalokGame.CELLS) { -1 }.toMutableList()
        for (col in 1 until 8) board[col] = 1
        val next = game.apply(state(board = board), 0, BalokMove(0, 0, 0), Random(3))
        assertTrue((0 until 8).all { next.board[it] < 0 })
        assertEquals(listOf(0), next.lastRows)
        assertTrue(next.lastCols.isEmpty())
        assertEquals(1 + BalokGame.LINE, next.scores[0])
        assertEquals(1 + BalokGame.LINE, next.lastGain)
        assertEquals(listOf(0), next.lastCells)
    }

    @Test
    fun clearsARowAndAColumnTogether() {
        val board = List(BalokGame.CELLS) { -1 }.toMutableList()
        for (col in 0 until 8) if (col != 3) board[3 * 8 + col] = 0
        for (row in 0 until 8) if (row != 3) board[row * 8 + 3] = 1
        val next = game.apply(state(board = board), 0, BalokMove(0, 3, 3), Random(4))
        assertEquals(listOf(3), next.lastRows)
        assertEquals(listOf(3), next.lastCols)
        assertEquals(1 + BalokGame.LINE * 2, next.scores[0])
        assertTrue((0 until 8).all { next.board[3 * 8 + it] < 0 })
        assertTrue((0 until 8).all { next.board[it * 8 + 3] < 0 })
        assertEquals(-1, next.board[1])
    }

    @Test
    fun clearingALinePassesTheTurnByDefault() {
        val board = List(BalokGame.CELLS) { -1 }.toMutableList()
        for (col in 1 until 8) board[col] = 1
        val next = game.apply(state(board = board), 0, BalokMove(0, 0, 0), Random(3))
        assertFalse(next.clearPlaysAgain)
        assertEquals(1, next.turn)
    }

    @Test
    fun clearingALinePlaysAgainWithTheRule() {
        val board = List(BalokGame.CELLS) { -1 }.toMutableList()
        for (col in 1 until 8) board[col] = 1
        val s = state(board = board).copy(clearPlaysAgain = true)
        val next = game.apply(s, 0, BalokMove(0, 0, 0), Random(3))
        assertEquals(listOf(0), next.lastRows)
        assertEquals(0, next.turn)
        assertTrue(next.clearPlaysAgain)
        assertNull(game.validate(next, 0, BalokMove(1, 4, 4)))
        // A placement that clears nothing still passes the turn.
        val after = game.apply(next, 0, BalokMove(1, 4, 4), Random(4))
        assertEquals(1, after.turn)
        assertTrue(after.clearPlaysAgain)
    }

    @Test
    fun rulesCarryTheOptionToTheStateAndLobby() {
        val on = BalokRules(BalokOptions(clearPlaysAgain = true))
        assertTrue(on.initialState(3, Random(1)).clearPlaysAgain)
        assertFalse(BalokRules(BalokOptions()).initialState(3, Random(1)).clearPlaysAgain)
        assertEquals(BalokOptions(clearPlaysAgain = true), LobbyOptions.balok(on.lobbyOptions))
        var s = on.initialState(2, Random(4))
        var n = 0
        while (s.opening && n++ < 16) s = on.apply(s, s.turn, BalokMove(0, 0, 0), Random(n))
        assertTrue(s.clearPlaysAgain)
    }

    @Test
    fun dealsANewTrayAfterTheThirdPiece() {
        var s = state()
        s = game.apply(s, 0, BalokMove(0, 0, 0), Random(5))
        s = game.apply(s, 1, BalokMove(1, 0, 1), Random(5))
        s = game.apply(s, 0, BalokMove(2, 0, 2), Random(7))
        assertTrue(s.tray.all { it in game.pieces.indices })
        assertEquals(1, s.turn)
    }

    /** Filled so no row or column is already complete, and no straight five fits. */
    private fun checkerboard(): List<Int> = List(BalokGame.CELLS) { cell ->
        val row = cell / BalokGame.SIZE
        val col = cell % BalokGame.SIZE
        if ((row + col) % 2 == 0) -1 else 0
    }

    @Test
    fun higherScoreWinsAfterTheOtherIsOut() {
        val bar = game.pieces.indexOfFirst { it.size == 5 }
        val s = state(board = checkerboard(), tray = listOf(0, bar, bar), scores = listOf(0, 30))
        val next = game.apply(s, 0, BalokMove(0, 0, 0), Random(8))
        assertTrue(next.out[1])
        assertFalse(next.out[0])
        assertTrue(next.finished)
        assertEquals(1, next.winner)
    }

    @Test
    fun tieGoesToTheLastPlayerStillIn() {
        val bar = game.pieces.indexOfFirst { it.size == 5 }
        val s = state(board = checkerboard(), tray = listOf(0, bar, bar), scores = listOf(7, 8))
        val next = game.apply(s, 0, BalokMove(0, 0, 0), Random(9))
        assertEquals(listOf(8, 8), next.scores)
        assertEquals(0, next.winner)
    }

    @Test
    fun botPlaysALegalMove() {
        var s = game.initialState(2, Random(10))
        val random = Random(11)
        var throws = 0
        while (s.opening && throws++ < 20) s = game.apply(s, s.turn, BalokMove(0, 0, 0), random)
        val seat = s.turn
        val move = BalokBot(BalokBot.Level.NORMAL).chooseMove(s, seat, Random(11))
        assertNull(game.validate(s, seat, move))
        assertTrue(move in game.bestMoves(s, seat, open = false))
        val timed = game.timeoutMove(s, seat, Random(12))
        assertNotNull(timed)
        assertNull(game.validate(s, seat, timed))
    }

    @Test
    fun coloredBlockKeepsTheSeatHue() {
        val red = BalokBoard.SEAT_RGB[0]
        val colors = BalokBoard.blockMesh(red).colorArray()
        var maxR = 0f
        var maxG = 0f
        for (v in 0 until colors.size / 3) {
            maxR = maxOf(maxR, colors[v * 3])
            maxG = maxOf(maxG, colors[v * 3 + 1])
        }
        assertTrue(maxR > 0.85f, "red block peaked at $maxR")
        assertTrue(maxR > maxG + 0.4f, "red block looks uncolored (g=$maxG r=$maxR)")
    }

    @Test
    fun roundedBlockIsClosedAndFitsItsCell() {
        val mesh = BalokBoard.blockMesh()
        val idx = mesh.indexArray()
        val tris = idx.size / 3
        assertTrue(tris in 200..1_000, "block has $tris triangles")
        val edges = HashSet<Long>()
        for (t in 0 until tris) for (e in 0 until 3) {
            val a = idx[t * 3 + e].toLong(); val b = idx[t * 3 + (e + 1) % 3].toLong()
            assertTrue(edges.add(a * 1_000_000 + b), "edge used twice")
        }
        for (key in edges) assertTrue((key % 1_000_000) * 1_000_000 + key / 1_000_000 in edges, "open edge")
        val pos = mesh.positionArray()
        val h = BalokBoard.CELL / 2
        for (v in 0 until mesh.vertexCount) {
            assertTrue(kotlin.math.abs(pos[v * 3]) < h && kotlin.math.abs(pos[v * 3 + 2]) < h)
            assertTrue(pos[v * 3 + 1] >= 0f && pos[v * 3 + 1] <= BalokBoard.BLOCK + 1e-4f)
        }
    }

    @Test
    fun shatterCoversARowAndColumnOnce() {
        val shatter = BalokShatter()
        shatter.play(rows = listOf(2), cols = listOf(5))
        assertTrue(shatter.active)
        // 8 + 8 − 1 at the cross.
        assertEquals(15 * BalokShatter.SHARDS_PER_CELL, shatter.shardCount)
        assertTrue(shatter.visible(0))
        val start = shatter.matrix(0).copyOf()
        // Past the short hold, shards begin to fly.
        assertFalse(shatter.step(0.22f))
        assertTrue(shatter.active)
        val mid = shatter.matrix(0)
        assertTrue(start.indices.any { start[it] != mid[it] }, "shards move")
        assertTrue(shatter.step(BalokShatter.DURATION))
        assertFalse(shatter.active)
        assertEquals(0, shatter.shardCount)
        assertFalse(shatter.visible(0))
    }

    @Test
    fun dragCentersThePieceOnTheFinger() {
        val line = game.pieces.indexOfFirst { cells ->
            cells.size == 5 && cells.all { it / game.SIZE == 0 }
        }
        assertTrue(line >= 0)
        val anchor = game.centered(line, fingerRow = 4, fingerCol = 6)
        assertNotNull(anchor)
        assertEquals(4, anchor[0])
        assertEquals(4, anchor[1])
        val square = game.pieces.indexOfFirst { it.size == 9 }
        val box = game.centered(square, 4, 4)
        assertNotNull(box)
        assertEquals(3, box!![0])
        assertEquals(3, box[1])
        assertNull(game.centered(-1, 0, 0))
    }

    @Test
    fun shatterIgnoresEmptyLines() {
        val shatter = BalokShatter()
        shatter.play(rows = emptyList(), cols = emptyList())
        assertFalse(shatter.active)
        assertEquals(0, shatter.shardCount)
    }
}
