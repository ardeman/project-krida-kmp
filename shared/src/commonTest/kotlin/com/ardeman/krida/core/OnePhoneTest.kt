package com.ardeman.krida.core

import com.ardeman.krida.core.games.PenyusupPass
import com.ardeman.krida.core.games.PenyusupMove
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.games.WerewolfBot
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.core.games.WerewolfPass
import com.ardeman.krida.core.games.WerewolfPhase
import com.ardeman.krida.core.games.WerewolfRole
import com.ardeman.krida.core.games.WerewolfMove
import com.ardeman.krida.core.games.WerewolfState
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnePhoneTest {
    private val rules = StandardRules.penyusup

    private fun night(vararg roles: String) = WerewolfGame.initialState(roles.size, Random(1)).copy(roles = roles.toList())

    private val five = night(
        WerewolfRole.WEREWOLF, WerewolfRole.SEER, WerewolfRole.DOCTOR, WerewolfRole.VILLAGER, WerewolfRole.VILLAGER,
    )

    @Test
    fun everyLivingPersonGetsThePhoneAndNightWaitsForTheLast() {
        val pass = WerewolfPass(listOf(0, 1, 2, 3))
        assertEquals(0, pass.nightSeat(five))
        assertTrue(pass.finish(five, 0, 4, false).isEmpty())
        assertTrue(pass.finish(five, 1, 0, false).isEmpty())
        // Every night role has acted, but the villager still has to hold the phone.
        assertTrue(pass.finish(five, 2, 2, false).isEmpty())
        assertTrue(pass.nightOpen(five))
        assertEquals(3, pass.nightSeat(five))
        val moves = pass.finish(five, 3, 0, false)
        assertEquals(listOf(0, 1, 2), moves.map { it.seat })
        assertFalse(pass.nightOpen(five))
        var state = five
        for (m in moves) {
            assertNull(WerewolfGame.validate(state, m.seat, m.move))
            state = WerewolfGame.apply(state, m.seat, m.move, Random(1))
        }
        assertTrue(state.phase != WerewolfPhase.NIGHT)
        assertFalse(state.alive[4])
    }

    @Test
    fun theDeadAreSkippedAndANewNightStartsOver() {
        val pass = WerewolfPass(listOf(0, 1, 2))
        pass.finish(five, 0, 4, false)
        val later = five.copy(day = 2, alive = listOf(false, true, true, true, true))
        assertEquals(1, pass.nightSeat(later))
    }

    @Test
    fun aVillagerPicksLikeEveryoneElse() {
        val pass = WerewolfPass(listOf(3))
        val card = pass.card(five, 3)
        assertFalse(card.acts)
        assertTrue(card.needsPick)
        assertEquals(listOf(0, 1, 2, 4), card.targets)
        // The pick is only a cover: nothing is played.
        assertTrue(pass.finish(five, 3, 0, false).isEmpty())
        assertFalse(pass.nightOpen(five))
    }

    @Test
    fun theSecondWolfSeesTheFirstPick() {
        val state = night(
            WerewolfRole.WEREWOLF, WerewolfRole.WEREWOLF, WerewolfRole.SEER, WerewolfRole.DOCTOR,
            WerewolfRole.HUNTER, WerewolfRole.WITCH, WerewolfRole.VILLAGER, WerewolfRole.VILLAGER,
        )
        val pass = WerewolfPass(listOf(0, 1, 5))
        assertEquals(listOf(-1), pass.card(state, 0).matePicks)
        pass.finish(state, 0, 6, false)
        assertEquals(listOf(6), pass.card(state, 1).matePicks)
        pass.finish(state, 1, 6, false)
        val witch = pass.card(state, 5)
        assertTrue(witch.canHeal && witch.canPoison && !witch.needsPick)
        val moves = pass.finish(state, 5, -1, true)
        assertEquals(WerewolfMove(target = -1, witchHeal = true, done = true), moves.last().move)
        assertNull(WerewolfGame.validate(state, 5, moves.last().move))
    }

    @Test
    fun theOpenBoardGivesNothingAway() {
        val pass = WerewolfPass(listOf(0, 1))
        val voting = five.copy(phase = WerewolfPhase.VOTE, votes = listOf(3, null, 4, null, null), seerPeekTarget = 0, seerPeekRole = WerewolfRole.WEREWOLF)
        val board = pass.board(voting)
        assertTrue(board.roles.all { it.isEmpty() })
        assertNull(board.seerPeekRole)
        assertEquals(listOf(-1, null, -1, null, null), board.votes)
        assertEquals(1, pass.holder(voting))
    }

    @Test
    fun wholeGamesEnd() {
        repeat(60) { seed ->
            val random = Random(seed)
            val people = listOf(0, 1, 2)
            val pass = WerewolfPass(people)
            val bot = WerewolfBot()
            var state: WerewolfState = WerewolfGame.initialState(5 + seed % 4, random)
            var steps = 0
            while (!WerewolfGame.isFinished(state)) {
                assertTrue(steps++ < 2_000, "seed $seed stuck in ${state.phase}")
                val seat = pass.nightSeat(state)
                if (seat >= 0) {
                    for (m in pass.finish(state, seat, pass.card(state, seat).targets.random(random), true)) {
                        assertNull(WerewolfGame.validate(state, m.seat, m.move))
                        state = WerewolfGame.apply(state, m.seat, m.move, random)
                    }
                    continue
                }
                if (state.phase == WerewolfPhase.DISCUSS) {
                    state = WerewolfGame.apply(state, 0, WerewolfMove(advance = true), random)
                    continue
                }
                val holder = pass.holder(state)
                val actor = if (holder >= 0) holder else WerewolfGame.actingSeats(state).first()
                assertTrue(holder >= 0 || actor !in people || state.phase == WerewolfPhase.NIGHT)
                state = WerewolfGame.apply(state, actor, bot.chooseMove(state, actor, random), random)
            }
        }
    }

    @Test
    fun penyusupPhoneGoesToThePeopleOnly() {
        val people = listOf(0, 2)
        var state = rules.initialState(4, Random(3)).copy(impostor = 1, word = 5, starter = 1)
        assertEquals(0, PenyusupPass.looker(state, people))
        state = rules.apply(state, 0, PenyusupMove(done = true), Random(1))
        assertEquals(2, PenyusupPass.looker(state, people))
        val board = PenyusupPass.board(state)
        assertEquals(PenyusupState.HIDDEN, board.word)
        assertEquals(PenyusupState.HIDDEN, board.impostor)
        val clue = state.copy(phase = PenyusupPhase.CLUE)
        assertEquals(-1, PenyusupPass.holder(clue, people))
        assertEquals(2, PenyusupPass.holder(clue.copy(starter = 2), people))
        val vote = state.copy(phase = PenyusupPhase.VOTE, votes = listOf(1, 0, null, null))
        assertEquals(2, PenyusupPass.holder(vote, people))
        assertEquals(PenyusupState.VOTE_HIDDEN, PenyusupPass.board(vote).votes[0])
        assertEquals(-1, PenyusupPass.holder(vote.copy(phase = PenyusupPhase.GUESS), people))
    }

    @Test
    fun seatTilesKeepEnoughPlayers() {
        val seats = LocalSeats.firstSeats(5, 8, LocalSeat.COMPUTER)
        val person = LocalSeats.next(seats, 1, 5)
        assertEquals(LocalSeat.PERSON, person[1])
        assertEquals(LocalSeat.COMPUTER, LocalSeats.next(person, 1, 5)[1])
        val six = LocalSeats.firstSeats(6, 8, LocalSeat.COMPUTER)
        assertEquals(LocalSeat.EMPTY, LocalSeats.next(six, 1, 5)[1])
        assertTrue(LocalSeats.fits(seats, 5))
        assertFalse(LocalSeats.fits(seats, 6))
    }
}
