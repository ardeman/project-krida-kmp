package com.ardeman.krida.core

import com.ardeman.krida.core.games.PenyusupGiven
import com.ardeman.krida.core.games.PenyusupMarket
import com.ardeman.krida.core.games.PenyusupMarketAnimator
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.BEAT_CAUGHT
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.BEAT_ESCAPED
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.BEAT_WIN
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_BUBBLE
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_CARD
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_CONFETTI
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_HIGHLIGHT
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_KINDS
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_MASK
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_PAPER
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_SMOKE
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_SPOT
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_STAR
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_VILLAGER
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PenyusupMarketTest {
    private val base = PenyusupMarket.previewState().copy(word = 0, impostor = 3)

    private fun board(state: PenyusupState = base) =
        PenyusupMarketAnimator().apply { applyState(state, 0, -1) }

    private fun PenyusupMarketAnimator.show(state: PenyusupState) = applyState(state, 0, -1)

    private fun PenyusupMarketAnimator.run(seconds: Float): Boolean {
        var ended = false
        repeat((seconds * 60).toInt()) { if (step(1f / 60f)) ended = true }
        return ended
    }

    private fun PenyusupMarketAnimator.frame(): List<Any> = buildList {
        for (node in 0 until NODE_KINDS) for (i in 0 until PenyusupMarket.MAX_SEATS) {
            add(visible(node, i))
            if (visible(node, i)) add(matrix(node, i).toList())
        }
        add(gloom)
    }

    private val caught = base.copy(phase = PenyusupPhase.GUESS, caught = true)
    private val escaped = base.copy(phase = PenyusupPhase.RESULT, caught = false)

    @Test
    fun mySeatIsInFrontAndSeatsDoNotOverlap() {
        for (n in 3..8) for (me in 0 until n) {
            val spots = (0 until n).map { PenyusupMarket.seatPos(it, n, me) }
            assertEquals(me, spots.indices.maxByOrNull { spots[it][2] })
            for (a in 0 until n) for (b in 0 until a) {
                val dx = spots[a][0] - spots[b][0]
                val dz = spots[a][2] - spots[b][2]
                assertTrue(dx * dx + dz * dz > 1f)
            }
        }
        assertEquals(0f, PenyusupMarket.seatPos(0, 5, -1)[0], 0.001f)
    }

    @Test
    fun meshesHaveVertices() {
        val meshes = with(PenyusupMarket) {
            listOf(
                groundMesh(), lampsMesh(true), lampsMesh(false), wheelMesh(), boxMesh(), cardMesh(), paperMesh(),
                maskMesh(), starMesh(), spotMesh(), highlightMesh(), smokeMesh(),
            ) + (0 until CABINS).map { cabinMesh(it) } + (0 until CONFETTI).map { confettiMesh(it) }
        }
        for (m in meshes) assertTrue(m.vertexCount > 0)
        assertTrue(meshes.sumOf { it.vertexCount } < 60_000)
    }

    /** The full state goes in on purpose: even then nothing may differ before the round is decided. */
    @Test
    fun noMotionDependsOnTheImpostorOrOnVotesBeforeTheResult() {
        fun play(impostor: Int, vote: Int): List<List<Any>> {
            val s = base.copy(impostor = impostor, phase = PenyusupPhase.LOOK, ready = List(5) { false })
            val a = board(s)
            val frames = mutableListOf(a.frame())
            fun next(state: PenyusupState) {
                a.show(state)
                repeat(20) { a.step(0.05f); frames += a.frame() }
            }
            next(s.copy(ready = List(5) { it == 1 }))
            val clue = s.copy(phase = PenyusupPhase.CLUE, ready = List(5) { true })
            next(clue)
            next(clue.copy(clues = listOf(PenyusupGiven(impostor * 0, 4))))
            val voting = clue.copy(phase = PenyusupPhase.VOTE)
            next(voting)
            next(voting.copy(votes = listOf(vote, null, vote, null, null)))
            return frames
        }
        val first = play(0, 1)
        for (impostor in 1 until 5) assertEquals(first, play(impostor, 4))
    }

    @Test
    fun cardsAreUpOnlyWhileLooking() {
        val look = base.copy(phase = PenyusupPhase.LOOK, ready = List(5) { false })
        val a = board(look)
        a.run(1.5f)
        assertTrue((0 until 5).all { a.visible(NODE_CARD, it) })
        a.show(look.copy(ready = List(5) { it == 2 }))
        a.run(1.5f)
        assertFalse(a.visible(NODE_CARD, 2))
        assertTrue(a.visible(NODE_CARD, 1))
        a.show(base)
        a.run(1.5f)
        assertFalse(a.visible(NODE_CARD, 1))
    }

    @Test
    fun aClueMakesTheSpeakerHopAndAQuickTalkShowsDots() {
        val a = board()
        a.show(base.copy(clues = listOf(PenyusupGiven(2, 5))))
        assertEquals(2, a.clueSeat)
        a.run(0.17f)
        assertTrue(a.matrix(NODE_VILLAGER, 2)[13] > 0.2f)
        assertFalse(a.visible(NODE_BUBBLE, 2))
        a.run(3f)
        assertEquals(-1, a.clueSeat)
        a.claim(1, 4)
        a.run(0.3f)
        assertTrue(a.visible(NODE_BUBBLE, 1))
        assertEquals(-1, a.clueSeat)
    }

    @Test
    fun everyVoteThrowsOnePaperTheLastOneIncluded() {
        val voting = base.copy(phase = PenyusupPhase.VOTE)
        val a = board(voting)
        val four = voting.copy(votes = listOf(1, 1, null, 0, 0))
        a.show(four)
        assertEquals(listOf(true, true, false, true, true), (0 until 5).map { a.visible(NODE_PAPER, it) })
        a.run(0.7f)
        assertFalse(a.visible(NODE_PAPER, 0))
        // A tie clears the votes in the same state that takes the last one.
        a.show(voting.copy(phase = PenyusupPhase.REVOTE, candidates = listOf(0, 1)))
        assertEquals(listOf(false, false, true, false, false), (0 until 5).map { a.visible(NODE_PAPER, it) })
    }

    @Test
    fun caughtBeatStopsTheLightOnTheImpostorAndDropsTheMask() {
        val a = board(base.copy(phase = PenyusupPhase.VOTE))
        a.show(caught)
        assertEquals(BEAT_CAUGHT, a.playing)
        a.run(1f)
        assertFalse(a.visible(NODE_MASK, 3))
        assertTrue(a.gloom > 0.9f)
        a.run(1.45f)
        val home = PenyusupMarket.seatPos(3, 5, 0)
        assertEquals(home[0], a.matrix(NODE_SPOT, 0)[12], 0.02f)
        assertEquals(home[2], a.matrix(NODE_SPOT, 0)[14], 0.02f)
        assertTrue(a.visible(NODE_MASK, 3))
        assertTrue(a.run(1.7f))
        assertEquals(-1, a.playing)
        assertEquals(0f, a.gloom)
        assertFalse(a.visible(NODE_MASK, 3))
        assertTrue(a.visible(NODE_HIGHLIGHT, 0))
    }

    @Test
    fun escapedImpostorVanishesUntilTheNextRound() {
        val a = board(base.copy(phase = PenyusupPhase.VOTE))
        a.show(escaped)
        assertEquals(BEAT_ESCAPED, a.playing)
        a.run(1.7f)
        assertTrue(a.visible(NODE_SMOKE, 0))
        a.run(1.4f)
        assertFalse(a.visible(NODE_VILLAGER, 3))
        assertTrue(a.visible(NODE_VILLAGER, 2))
        a.show(base.copy(round = 2, phase = PenyusupPhase.LOOK, ready = List(5) { false }))
        assertTrue(a.visible(NODE_VILLAGER, 3))
    }

    @Test
    fun theWinWaitsForTheEscapeAndLiftsAllLeaders() {
        val a = board(base.copy(phase = PenyusupPhase.VOTE, round = 3))
        a.show(escaped.copy(phase = PenyusupPhase.FINISHED, round = 3, scores = listOf(2, 0, 1, 2, 0)))
        assertEquals(BEAT_ESCAPED, a.playing)
        assertFalse(a.run(3.5f))
        assertEquals(BEAT_WIN, a.playing)
        a.run(0.5f)
        assertEquals(listOf(true, false, false, true, false), (0 until 5).map { a.visible(NODE_STAR, it) })
        assertTrue(a.visible(NODE_CONFETTI, 2))
        assertTrue(a.run(4f))
        assertTrue((0 until 5).all { a.visible(NODE_VILLAGER, it) })
    }

    @Test
    fun skippingOnceLeavesOutLaterBeats() {
        val a = board(base.copy(phase = PenyusupPhase.VOTE))
        a.show(caught)
        assertTrue(a.skipBeat())
        assertFalse(a.skipBeat())
        a.show(caught.copy(phase = PenyusupPhase.FINISHED))
        assertEquals(-1, a.playing)
    }

    @Test
    fun rejoiningPlaysNothingOld() {
        assertEquals(-1, board(escaped).playing)
        assertFalse(board(escaped).visible(NODE_VILLAGER, 3))
        assertEquals(-1, board(base.copy(clues = listOf(PenyusupGiven(1, 2)))).clueSeat)
        assertFalse(board(base.copy(phase = PenyusupPhase.VOTE, votes = List(5) { 1 })).visible(NODE_PAPER, 0))
    }
}
