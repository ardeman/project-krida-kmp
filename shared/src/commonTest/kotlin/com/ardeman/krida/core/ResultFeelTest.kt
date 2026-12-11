package com.ardeman.krida.core

import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.BalokState
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.games.LudoGame
import com.ardeman.krida.core.games.LudoState
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.core.games.UlarTanggaGame
import com.ardeman.krida.core.games.UlarTanggaState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ResultFeelTest {
    @Test
    fun congklakSoCloseWithinSix() {
        val pits = MutableList(16) { 0 }
        pits[CongklakGame.store(0)] = 52
        pits[CongklakGame.store(1)] = 46
        val state = CongklakState(pits = pits, turn = 0, finished = true)
        assertTrue(ResultFeel.congklakSoClose(state, 1))
        assertFalse(ResultFeel.congklakSoClose(state, 0))
        assertEquals(6, ResultFeel.congklakMargin(state, 0))
    }

    @Test
    fun congklakNotSoCloseWhenFar() {
        val pits = MutableList(16) { 0 }
        pits[CongklakGame.store(0)] = 60
        pits[CongklakGame.store(1)] = 38
        val state = CongklakState(pits = pits, turn = 0, finished = true)
        assertFalse(ResultFeel.congklakSoClose(state, 1))
    }

    @Test
    fun ludoSoCloseSecondWithThreeHome() {
        val tokens = listOf(
            List(4) { LudoGame.FINISH },
            listOf(LudoGame.FINISH, LudoGame.FINISH, LudoGame.FINISH, 10),
        )
        val state = LudoState(
            tokens = tokens,
            turn = 0,
            finishOrder = listOf(0),
            finished = true,
            colors = listOf(0, 1),
        )
        assertEquals(2, ResultFeel.ludoPlace(state, 1))
        assertTrue(ResultFeel.ludoSoClose(state, 1))
        assertFalse(ResultFeel.ludoSoClose(state, 0))
    }

    @Test
    fun ularSoCloseNearHundred() {
        val state = UlarTanggaState(
            positions = listOf(100, 92),
            turn = 0,
            finishOrder = listOf(0),
            finished = true,
        )
        assertTrue(ResultFeel.ularSoClose(state, 1))
        assertFalse(ResultFeel.ularSoClose(state, 0))
    }

    @Test
    fun balokSoCloseWithinTwenty() {
        val state = BalokState(
            board = List(BalokGame.CELLS) { -1 },
            tray = List(BalokGame.TRAY) { -1 },
            scores = listOf(80, 65),
            out = listOf(true, true),
            finished = true,
            winner = 0,
        )
        assertTrue(ResultFeel.balokSoClose(state, 1))
        assertFalse(ResultFeel.balokSoClose(state, 0))
    }
}
