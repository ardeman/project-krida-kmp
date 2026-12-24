package com.ardeman.krida.core

import com.ardeman.krida.core.games.PenyusupCue
import com.ardeman.krida.core.games.PenyusupCues
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupRules
import com.ardeman.krida.core.games.PenyusupState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PenyusupCuesTest {
    private val look = PenyusupRules().initialState(4, Random(1)).copy(impostor = 1, starter = 0)
    private val vote = look.copy(phase = PenyusupPhase.VOTE, votes = listOf(1, 0, 1, null))

    private fun cues(before: PenyusupState, after: PenyusupState, me: Int = 0, still: Boolean = false) =
        PenyusupCues.between(before, after, me, still)

    @Test
    fun aRoundOpensWithTheWordLine() {
        val want = listOf(PenyusupCue.DEAL, PenyusupCue.SAY_LOOK)
        assertEquals(want, PenyusupCues.opening(look).map { it.cue })
        assertEquals(want, cues(vote, look.copy(round = 2)).map { it.cue })
        assertTrue(PenyusupCues.opening(vote).isEmpty(), "a rejoin mid-round stays quiet")
    }

    @Test
    fun onlyTheSeatToActHearsTheClueLine() {
        val clue = look.copy(phase = PenyusupPhase.CLUE)
        assertEquals(listOf(PenyusupCue.TURN, PenyusupCue.SAY_CLUE), cues(look, clue, me = 0).map { it.cue })
        assertTrue(cues(look, clue, me = 2).isEmpty())
    }

    @Test
    fun theRevealWaitsForTheMaskAndOnlyTheImpostorIsAskedToGuess() {
        val caught = vote.copy(phase = PenyusupPhase.GUESS, caught = true)
        val seen = cues(vote, caught, me = 0)
        assertEquals(listOf(PenyusupCue.UNMASK, PenyusupCue.SAY_CAUGHT), seen.map { it.cue })
        assertEquals(2_700L, seen.first().atMs)
        assertEquals(PenyusupCue.SAY_GUESS, cues(vote, caught, me = 1).last().cue)
        assertEquals(PenyusupCue.SAY_GUESS, cues(vote, caught, me = -1).last().cue)
        assertEquals(0L, cues(vote, caught, still = true).first().atMs)
    }

    @Test
    fun theLastEscapeIsToldBeforeTheResult() {
        val end = vote.copy(phase = PenyusupPhase.FINISHED, caught = false, scores = listOf(1, 3, 0, 0))
        val win = cues(vote, end, me = 1)
        assertEquals(listOf(PenyusupCue.ESCAPE, PenyusupCue.SAY_ESCAPED, PenyusupCue.SAY_WIN), win.map { it.cue })
        assertEquals(win.sortedBy { it.atMs }, win)
        assertEquals(PenyusupCue.SAY_LOSE, cues(vote, end, me = 0).last().cue)
        assertTrue(cues(vote, end, me = -1).none { it.cue == PenyusupCue.SAY_WIN || it.cue == PenyusupCue.SAY_LOSE })
    }
}
