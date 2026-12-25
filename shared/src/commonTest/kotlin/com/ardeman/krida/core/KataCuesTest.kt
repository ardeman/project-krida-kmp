package com.ardeman.krida.core

import com.ardeman.krida.core.games.KataCue
import com.ardeman.krida.core.games.KataCues
import com.ardeman.krida.core.games.KataEnd
import com.ardeman.krida.core.games.KataPhase
import com.ardeman.krida.core.games.KataPlayed
import com.ardeman.krida.core.games.KataRules
import com.ardeman.krida.core.games.KataState
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KataCuesTest {
    private val intro = KataRules().initialState(3, Random(1)).copy(turn = 1)
    private val play = intro.copy(phase = KataPhase.PLAY)

    private fun cues(before: KataState, after: KataState, me: Int = 0) = KataCues.between(before, after, me).map { it.cue }

    @Test
    fun aRoundOpensWithItsCategory() {
        val want = listOf(KataCue.DEAL, KataCue.SAY_CATEGORY)
        assertEquals(want, KataCues.opening(intro).map { it.cue })
        assertEquals(want, cues(play.copy(phase = KataPhase.FINISHED), intro))
        assertEquals(want, cues(play, intro.copy(round = 2, ended = KataEnd.DEAD_END, endedSeat = 1)))
        assertTrue(KataCues.opening(play).isEmpty(), "a rejoin mid-round stays quiet")
    }

    @Test
    fun aMissedTurnIsHeardBeforeTheNextCategory() {
        val next = intro.copy(round = 2, ended = KataEnd.MISS, endedSeat = 1, lives = listOf(3, 2, 3))
        assertEquals(listOf(KataCue.LIFE, KataCue.SAY_LIFE, KataCue.SAY_CATEGORY), cues(play, next))
        assertEquals(listOf(KataCue.LIFE, KataCue.SAY_OUT, KataCue.SAY_CATEGORY), cues(play, next.copy(lives = listOf(3, 0, 3))))
        val at = KataCues.between(play, next, 0).map { it.atMs }
        assertEquals(at.sorted(), at)
    }

    @Test
    fun onlyTheSeatToActHearsItsTurn() {
        val mine = listOf(KataCue.TURN, KataCue.SAY_TURN)
        assertEquals(mine, cues(intro, play, me = 1))
        assertTrue(cues(intro, play, me = 0).isEmpty())
        val word = play.copy(chain = listOf(KataPlayed(1, "kuda")), turn = 2)
        assertEquals(listOf(KataCue.LINK) + mine, cues(play, word, me = 2))
        assertEquals(listOf(KataCue.LINK), cues(play, word, me = -1), "one phone passed around")
    }

    @Test
    fun theEndTellsEachPlayerTheirResult() {
        val end = play.copy(phase = KataPhase.FINISHED, ended = KataEnd.MISS, endedSeat = 1, lives = listOf(1, 0, 0))
        assertEquals(listOf(KataCue.LIFE, KataCue.SAY_OUT, KataCue.SAY_WIN), cues(play, end, me = 0))
        assertEquals(KataCue.SAY_LOSE, cues(play, end, me = 1).last())
        assertEquals(listOf(KataCue.LIFE, KataCue.SAY_OUT), cues(play, end, me = -1))
        assertTrue(cues(end, end).isEmpty())
    }
}
