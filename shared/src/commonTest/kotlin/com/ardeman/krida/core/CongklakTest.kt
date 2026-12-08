package com.ardeman.krida.core

import com.ardeman.krida.core.games.CongklakBoard
import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakSeeds
import com.ardeman.krida.core.games.CongklakGame.PITS
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakOptions
import com.ardeman.krida.core.games.CongklakRules
import com.ardeman.krida.core.games.CongklakStarter
import com.ardeman.krida.core.games.LobbyOptions
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.games.CongklakState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class CongklakTest {
    private val g = CongklakGame

    /** Board with the given non-zero pits; everything else empty. */
    private fun board(
        turn: Int,
        vararg seeds: Pair<Int, Int>,
        afterStore: Boolean = true,
        storeEndsTurn: Boolean = false,
    ) = CongklakState(
        List(PITS) { i -> seeds.firstOrNull { it.first == i }?.second ?: 0 },
        turn,
        tembakAfterStore = afterStore,
        storeEndsTurn = storeEndsTurn,
    )

    @Test
    fun initialBoard() {
        val s = g.initialState(2, Random(1))
        assertEquals(98, s.pits.sum())
        assertEquals(0, g.score(s, 0))
        assertEquals(0, g.score(s, 1))
        assertEquals(0, g.currentTurn(s))
    }

    @Test
    fun lastSeedInOwnStoreGivesExtraTurn() {
        val p = g.play(g.initialState(2, Random(1)), 0, CongklakMove(0))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), p.path)
        assertTrue(p.extraTurn)
        assertEquals(0, p.state.turn)
        assertEquals(1, g.score(p.state, 0))
        assertFalse(p.state.storeEndsTurn)
    }

    @Test
    fun lastSeedInOwnStoreCanPassTheTurn() {
        val s = g.initialState(2, Random(1)).copy(storeEndsTurn = true)
        val p = g.play(s, 0, CongklakMove(0))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), p.path)
        assertFalse(p.extraTurn)
        assertEquals(1, p.state.turn)
        assertEquals(1, g.score(p.state, 0))
        assertTrue(p.state.storeEndsTurn)
    }

    @Test
    fun emptyOwnHoleCapturesFacingHole() {
        // 10 seeds from pit 6: 7 (own store), 8..14, 0, 1. Pit 1 was empty; 13 now holds 6.
        val s = board(0, 6 to 10, 13 to 5)
        val p = g.play(s, 0, CongklakMove(6))
        assertEquals(listOf(7, 8, 9, 10, 11, 12, 13, 14, 0, 1), p.path)
        assertEquals(13, p.capturedFrom)
        assertEquals(1 + 6 + 1, g.score(p.state, 0))
        assertEquals(0, p.state.pits[1])
        assertEquals(0, p.state.pits[13])
        assertEquals(1, p.state.turn)
    }

    @Test
    fun emptyOwnHoleWithEmptyFacingHoleBanksTheSeed() {
        // 7 seeds from pit 6 end on 13 (now 3): pick up, sow 14, 0, 1. Facing 13 is empty.
        val s = board(0, 6 to 7, 13 to 2)
        val p = g.play(s, 0, CongklakMove(6))
        assertEquals(listOf(7, 8, 9, 10, 11, 12, 13, 14, 0, 1), p.path)
        assertNull(p.capturedFrom)
        assertEquals(0, p.state.pits[1])
        assertEquals(1 + 1, g.score(p.state, 0))
        assertEquals(1, p.state.turn)
    }

    @Test
    fun noTembakBeforePassingOwnStore() {
        // Pit 0 -> 1: empty own hole, but this turn never reached the store. The seed stays.
        val s = board(0, 0 to 1, 13 to 5, 10 to 2)
        val p = g.play(s, 0, CongklakMove(0))
        assertNull(p.capturedFrom)
        assertEquals(1, p.state.pits[1])
        assertEquals(5, p.state.pits[13])
        assertEquals(0, g.score(p.state, 0))
        assertEquals(1, p.state.turn)
        assertTrue(p.state.tembakAfterStore)
    }

    @Test
    fun freeTembakCapturesWithoutPassingStore() {
        // The same move without the Indonesian rule is a tembak.
        val s = board(0, 0 to 1, 13 to 5, 10 to 2, afterStore = false)
        val p = g.play(s, 0, CongklakMove(0))
        assertEquals(13, p.capturedFrom)
        assertEquals(6, g.score(p.state, 0))
        assertEquals(0, p.state.pits[1])
        assertFalse(p.state.tembakAfterStore)
    }

    @Test
    fun rulesStartGamesWithTheChosenTembakRule() {
        assertTrue(CongklakRules(tembakAfterStore = true).initialState(2, Random(1)).tembakAfterStore)
        assertFalse(CongklakRules(tembakAfterStore = false).initialState(2, Random(1)).tembakAfterStore)
        // Older hosts send no field: that decodes as the free rule.
        val old = Codec.json.decodeFromString(CongklakState.serializer(), """{"pits":[${List(PITS) { 0 }.joinToString(",")}],"turn":0}""")
        assertFalse(old.tembakAfterStore)
        assertFalse(old.storeEndsTurn)
    }

    @Test
    fun rulesStartGamesWithTheChosenStoreRule() {
        assertFalse(CongklakRules(true, CongklakStarter.ME).initialState(2, Random(1)).storeEndsTurn)
        val on = CongklakRules(true, CongklakStarter.ME, storeEndsTurn = true)
        assertTrue(on.initialState(2, Random(1)).storeEndsTurn)
        assertEquals(CongklakOptions(tembakAfterStore = true, storeEndsTurn = true), LobbyOptions.congklak(on.lobbyOptions))
        // The extra-turn default is left out of the lobby JSON.
        assertEquals(CongklakOptions(true), LobbyOptions.congklak(CongklakRules(true).lobbyOptions))
    }

    @Test
    fun rulesOpenWithADiceOff() {
        val s = CongklakRules(true, CongklakStarter.OPPONENT).initialState(2, Random(1))
        assertTrue(s.opening)
        assertEquals(0, s.turn)
        var played = s
        var n = 0
        while (played.opening && n++ < 12) {
            played = CongklakGame.apply(played, played.turn, CongklakMove(0), Random(n))
        }
        assertFalse(played.opening)
        assertTrue(played.turn in 0..1)
    }

    @Test
    fun relaySowingSkipsOpponentStore() {
        // pit 5 -> 6 (now 3) -> pick up -> 7, 8, 9: empty on opponent side, turn ends.
        val s = board(0, 5 to 1, 6 to 2, 11 to 1)
        val p = g.play(s, 0, CongklakMove(5))
        assertEquals(listOf(6, 7, 8, 9), p.path)
        assertEquals(1, p.state.turn)

        // Seat 1 sowing from pit 14 skips seat 0's store (7)... and passes its own store 15.
        val t = board(1, 14 to 3, 2 to 1)
        assertEquals(listOf(15, 0, 1), g.play(t, 1, CongklakMove(6)).path)
        val u = board(1, 14 to 9, 2 to 1)
        assertFalse(7 in g.play(u, 1, CongklakMove(6)).path)
    }

    @Test
    fun validation() {
        val s = board(0, 0 to 1, 10 to 2)
        assertEquals("bad_hole", g.validate(s, 0, CongklakMove(7)))
        assertEquals("bad_hole", g.validate(s, 0, CongklakMove(-1)))
        assertEquals("empty_hole", g.validate(s, 0, CongklakMove(3)))
        assertNull(g.validate(s, 0, CongklakMove(0)))
    }

    @Test
    fun gameEndsWhenMoverHasNoSeedsAndOpponentSweeps() {
        // Seat 0 drops its last seed in its store: extra turn, but nothing left to move.
        val s = board(0, 6 to 1, 7 to 40, 10 to 3, 12 to 4, 15 to 50)
        val end = g.play(s, 0, CongklakMove(6)).state
        assertTrue(g.isFinished(end))
        assertEquals(41, g.score(end, 0))
        assertEquals(57, g.score(end, 1))
        assertEquals(1, g.winner(end))
    }

    @Test
    fun storeEndsTurnLeavesTheOpponentToMove() {
        // Same board as the extra-turn finish: with the option, seat 1 still has seeds and plays.
        val s = board(0, 6 to 1, 7 to 40, 10 to 3, 12 to 4, 15 to 50, storeEndsTurn = true)
        val p = g.play(s, 0, CongklakMove(6))
        assertFalse(p.extraTurn)
        assertFalse(g.isFinished(p.state))
        assertEquals(1, p.state.turn)
        assertEquals(41, g.score(p.state, 0))
        assertEquals(3, p.state.pits[10])
        assertTrue(p.state.storeEndsTurn)
    }

    @Test
    fun randomGamesConserveSeedsAndFinish() {
        val json = Json
        repeat(500) { game ->
            val rnd = Random(game)
            var s = g.initialState(2, rnd)
            var moves = 0
            while (!g.isFinished(s)) {
                val seat = g.currentTurn(s)
                val legal = (0 until 7).map(::CongklakMove).filter { g.validate(s, seat, it) == null }
                assertTrue(legal.isNotEmpty(), "game $game: no legal move but not finished")
                s = g.apply(s, seat, legal.random(rnd), rnd)
                assertEquals(98, s.pits.sum(), "game $game move $moves")
                assertTrue(s.pits.all { it >= 0 })
                assertTrue(++moves < 2_000, "game $game did not finish")
            }
            assertEquals(98, g.score(s, 0) + g.score(s, 1))
            val round = json.decodeFromString(g.stateSerializer, json.encodeToString(g.stateSerializer, s))
            assertEquals(s, round)
        }
    }

    @Test
    fun seedAnimationEndsOnTheRulesBoard() {
        repeat(100) { game ->
            val rnd = Random(1000 + game)
            var s = g.initialState(2, rnd)
            val seeds = CongklakSeeds(s.pits)
            while (!g.isFinished(s)) {
                val seat = g.currentTurn(s)
                val move = (0 until 7).map(::CongklakMove).filter { g.validate(s, seat, it) == null }.random(rnd)
                val play = g.play(s, seat, move)
                val steps = CongklakSeeds.steps(s.pits, g.pit(seat, move.hole), play.path)
                assertEquals(play.path.size, steps.count { !it.pickUp })
                val start = s.pits[g.pit(seat, move.hole)]
                seeds.apply(steps.first())
                assertEquals(start, seeds.handCount())
                steps.drop(1).forEach(seeds::apply)
                assertEquals(0, seeds.handCount())
                seeds.settle(play.state.pits)
                assertEquals(play.state.pits, seeds.counts(), "game $game")
                s = play.state
            }
            // Every seed has a place on the board (no seed left at the origin).
            val t = seeds.targets()
            assertTrue((0 until CongklakBoard.SEED_COUNT).all { t[it * 3 + 1] > 0f })
        }
    }

    @Test
    fun startingSeedsAreColoredBySide() {
        val t = CongklakSeeds(g.initialState(2, Random(1)).pits).targets()
        // Seat 0's holes are on the near side (+z), seat 1's across.
        for (seed in 0 until CongklakBoard.SEED_COUNT) {
            assertEquals(if (t[seed * 3 + 2] > 0f) 0 else 1, CongklakBoard.seedVariant(seed), "seed $seed")
        }
    }

    @Test
    fun boardMeshIsWellFormed() {
        val m = CongklakBoard.boardMesh()
        val idx = m.indexArray()
        assertTrue(m.vertexCount in 1..65_535, "${m.vertexCount} vertices")
        assertTrue(idx.all { it in 0 until m.vertexCount })
        assertEquals(m.vertexCount * 3, m.colorArray().size)
        val tris = idx.size / 3
        // Closed: every edge is shared by exactly two triangles, once in each direction.
        val edges = HashMap<Long, Int>()
        for (t in 0 until tris) for (e in 0 until 3) {
            val key = idx[t * 3 + e].toLong() * 1_000_000 + idx[t * 3 + (e + 1) % 3]
            edges[key] = (edges[key] ?: 0) + 1
        }
        val open = edges.keys.count { !edges.containsKey((it % 1_000_000) * 1_000_000 + it / 1_000_000) }
        val doubled = edges.values.count { it != 1 }
        assertEquals(0, open, "open board edges")
        assertEquals(0, doubled, "edges used twice the same way")
        assertTrue(tris in 20_000..70_000, "$tris board triangles")
        assertNotNull(m.rampBase)
    }

    @Test
    fun seedsRestLowInTheirBowls() {
        for (pit in 0 until PITS) for (k in 0 until 7) {
            val y = CongklakBoard.slot(pit, k)[1]
            // Inside the bowl (below the board top), above its deepest point (old pit floor 0.5).
            assertTrue(y < CongklakBoard.boardTop && y > 0.5f, "pit $pit seed $k at y=$y")
        }
    }

    @Test
    fun ringMeshCirclesTheHole() {
        val m = CongklakBoard.ringMesh()
        val pos = m.positionArray()
        assertTrue(m.vertexCount > 0)
        assertTrue(m.indexArray().all { it in 0 until m.vertexCount })
        // Nothing covers the hole itself.
        assertTrue((0 until m.vertexCount).all { v -> pos[v * 3] * pos[v * 3] + pos[v * 3 + 2] * pos[v * 3 + 2] >= 0.45f })
    }

    @Test
    fun timeoutMovePlaysLikeTheEasyBot() {
        val start = CongklakGame.initialState(tembakAfterStore = false)
        repeat(20) { i ->
            val move = assertNotNull(CongklakGame.timeoutMove(start, 0, Random(i)))
            assertNull(CongklakGame.validate(start, 0, move))
            // Same draw as the easy bot with the same Random.
            assertEquals(CongklakBot(CongklakBot.Level.EASY).chooseMove(start, 0, Random(i)), move)
        }
        assertNull(CongklakGame.timeoutMove(start, 1, Random(0)))

        // Only one hole has seeds: that is the move.
        val pits = MutableList(PITS) { 0 }.apply { this[CongklakGame.pit(1, 4)] = 2; this[CongklakGame.pit(0, 0)] = 3 }
        assertEquals(CongklakMove(4), CongklakGame.timeoutMove(CongklakState(pits, turn = 1), 1, Random(7)))

        assertNull(CongklakGame.timeoutMove(start.copy(finished = true), 0, Random(0)))
    }

    @Test
    fun seedsAreSmoothClosedAndFitTheOldCube() {
        repeat(CongklakBoard.SEED_VARIANTS) { v ->
            val mesh = CongklakBoard.seedMesh(v)
            kotlin.test.assertNotNull(mesh.rampBase)
            val idx = mesh.indexArray()
            val tris = idx.size / 3
            kotlin.test.assertTrue(tris in 100..800, "seed $v has $tris triangles")
            val edges = HashMap<Long, Int>()
            for (t in 0 until tris) for (e in 0 until 3) {
                val key = idx[t * 3 + e].toLong() * 1_000_000 + idx[t * 3 + (e + 1) % 3]
                edges[key] = (edges[key] ?: 0) + 1
            }
            for ((key, n) in edges) {
                kotlin.test.assertEquals(1, n)
                kotlin.test.assertTrue(edges.containsKey((key % 1_000_000) * 1_000_000 + key / 1_000_000), "open edge")
            }
            val pos = mesh.positionArray()
            for (c in pos) kotlin.test.assertTrue(kotlin.math.abs(c) <= 0.18f, "vertex outside the seed cube: $c")
        }
    }
}
