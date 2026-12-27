package com.ardeman.krida.core

import com.ardeman.krida.core.games.LobbyOptions
import com.ardeman.krida.core.games.UrutBoard
import com.ardeman.krida.core.games.UrutBot
import com.ardeman.krida.core.games.UrutCue
import com.ardeman.krida.core.games.UrutCues
import com.ardeman.krida.core.games.UrutFlips
import com.ardeman.krida.core.games.UrutMove
import com.ardeman.krida.core.games.UrutOptions
import com.ardeman.krida.core.games.UrutPhase
import com.ardeman.krida.core.games.UrutRules
import com.ardeman.krida.core.games.UrutState
import com.ardeman.krida.core.protocol.Codec
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UrutTest {
    private val rules = UrutRules()
    private val random = Random(7)

    /** Card n lies at place n − 1; seat 0 plays first. */
    private fun ready(players: Int = 3, cards: Int = 12) = UrutState(
        players = players, numbers = (1..cards).toList(), phase = UrutPhase.PLAY,
        best = List(players) { 0 }, order = List(players) { it },
    )

    private fun UrutState.move(seat: Int, move: UrutMove): UrutState {
        assertNull(rules.validate(this, seat, move))
        return rules.apply(this, seat, move, random)
    }

    private fun UrutState.open(vararg cards: Int) = cards.fold(this) { s, c -> s.move(s.turn, UrutMove.open(c)) }
    private fun UrutState.close() = move(0, UrutMove.advance())

    @Test
    fun dealsEveryNumberOnceAndLimitsNineCards() {
        for (cards in UrutRules.CARDS) for (players in 2..6) {
            val s = UrutRules(UrutOptions(cards)).initialState(players, random)
            val want = if (cards == 9 && players > 4) 12 else cards
            assertEquals((1..want).toList(), s.numbers.sorted())
            assertTrue(s.opening)
        }
        assertEquals(12, UrutRules.cardsFor(500, 2), "an unknown count from another version")
    }

    @Test
    fun diceOffSetsTheOrder() {
        var s = rules.initialState(4, random)
        var throws = 0
        while (s.opening) {
            assertNotNull(rules.validate(s, (s.turn + 1) % 4, UrutMove.roll()))
            s = s.move(s.turn, UrutMove.roll())
            assertTrue(++throws < 100)
        }
        assertEquals(UrutPhase.PLAY, s.phase)
        assertEquals(listOf(0, 1, 2, 3), s.order.sorted())
        assertEquals(s.order[0], s.turn)
        assertEquals(s.order[1], s.next)
    }

    @Test
    fun rightCardsStayOpenAndTheSamePlayerGoesOn() {
        val s = ready().open(0, 1, 2)
        assertEquals(listOf(0, 1, 2), s.open)
        assertEquals(4, s.target)
        assertEquals(0, s.turn)
        assertEquals(listOf(3, 0, 0), s.best)
        assertEquals("already_open", rules.validate(s, 0, UrutMove.open(1)))
        assertEquals("bad_card", rules.validate(s, 0, UrutMove.open(12)))
        assertEquals("not_your_turn", rules.validate(s, 1, UrutMove.open(3)))
    }

    @Test
    fun aWrongCardIsShownThenEverythingCloses() {
        val wrong = ready().open(0, 1, 7)
        assertEquals(UrutPhase.MISS, wrong.phase)
        assertEquals(8, wrong.faceUp(7))
        assertEquals(0, wrong.turn, "the turn moves once the cards close")
        assertEquals("not_open", rules.validate(wrong, 0, UrutMove.open(2)))
        assertEquals("not_open", rules.validate(wrong, 1, UrutMove.advance()))
        val next = wrong.close()
        assertEquals(UrutPhase.PLAY, next.phase)
        assertEquals(1, next.turn)
        assertEquals(1, next.target)
        assertEquals(listOf(2, 0, 0), next.best)
        assertTrue(next.numbers.indices.all { next.faceUp(it) == 0 })
        assertEquals(wrong.numbers, next.numbers, "no card moves")
    }

    @Test
    fun timeRunningOutIsAMissThatShowsNothing() {
        val s = ready().open(0)
        assertEquals("not_your_turn", rules.validate(s, 2, UrutMove.timeUp()))
        val late = s.move(0, UrutMove.timeUp())
        assertEquals(UrutPhase.MISS, late.phase)
        assertNull(late.shown)
        assertEquals(1, late.close().turn)
        // The host's clock ends another phone's turn too.
        assertEquals(UrutPhase.MISS, late.close().move(0, UrutMove.timeUp()).phase)
    }

    @Test
    fun openingEveryCardWins() {
        val s = ready().copy(best = listOf(0, 5, 5)).open(*(0 until 12).toList().toIntArray())
        assertTrue(rules.isFinished(s))
        assertEquals(0, s.winner)
        assertEquals(listOf(1, 2, 2), s.places())
        assertEquals("finished", rules.validate(s, 0, UrutMove.open(0)))
    }

    @Test
    fun aRoundWithoutANewCardShowsOneNobodyHasSeen() {
        var s = ready(players = 2).open(5).close()
        assertEquals(0, s.dry)
        s = s.open(5).close()
        assertEquals(1, s.dry)
        s = s.open(5).close()
        assertEquals(UrutPhase.HINT, s.phase)
        val hint = assertNotNull(s.shown)
        assertTrue(hint != 5)
        assertTrue(hint in s.seen)
        assertTrue(s.faceUp(hint) > 0)
        val turn = s.turn
        s = s.close()
        assertEquals(UrutPhase.PLAY, s.phase)
        assertEquals(turn, s.turn, "the hint does not use up a turn")
        assertEquals(0, s.dry)
    }

    @Test
    fun noHintOnceEveryCardHasBeenSeen() {
        val s = ready(players = 2).copy(seen = (0 until 12).toList(), dry = 1).open(5).close()
        assertEquals(UrutPhase.PLAY, s.phase)
        assertEquals(0, s.dry)
    }

    @Test
    fun viewsHideEveryFaceDownNumber() {
        val s = ready().open(0, 7)
        val view = rules.viewFor(s, 1)
        assertEquals(listOf(1, 0, 0, 0, 0, 0, 0, 8, 0, 0, 0, 0), view.numbers)
        assertTrue(view.seen.isEmpty())
        val closed = rules.viewFor(s.close(), 1)
        assertTrue(closed.numbers.all { it == 0 }, "a card seen before is hidden again")
        assertEquals(12, closed.cards)
        // A view survives the wire, and the finished game shows everything.
        val json = Codec.json.encodeToString(UrutState.serializer(), view)
        assertEquals(view, Codec.json.decodeFromString(UrutState.serializer(), json))
        val over = ready().open(*(0 until 12).toList().toIntArray())
        assertEquals(over.numbers, rules.viewFor(over, 2).numbers)
    }

    @Test
    fun computersFinishAndNeverUseAnUnseenNumber() {
        for (level in UrutBot.Level.entries) for (cards in UrutRules.CARDS) for (players in listOf(2, 6)) {
            repeat(20) { seed ->
                val r = Random(seed)
                val game = UrutRules(UrutOptions(cards))
                val bot = UrutBot(level)
                var s = game.initialState(players, r)
                var steps = 0
                while (!s.finished) {
                    val clock = s.phase == UrutPhase.MISS || s.phase == UrutPhase.HINT
                    val seat = if (clock) 0 else s.turn
                    val move = if (clock) UrutMove.advance() else bot.chooseMove(s, seat, r)
                    assertNull(game.validate(s, seat, move))
                    s = game.apply(s, seat, move, r)
                    assertTrue(++steps < 20_000, "$level $cards cards, $players players")
                }
            }
        }
        // With the numbers of unseen cards scrambled, the same dice give the same choice.
        val s = ready().copy(seen = listOf(3, 4), open = listOf(0))
        val hidden = s.copy(numbers = s.numbers.mapIndexed { i, n -> if (i in s.seen || i in s.open) n else 0 })
        repeat(50) { assertEquals(UrutBot().chooseMove(s, 0, Random(it)), UrutBot().chooseMove(hidden, 0, Random(it))) }
    }

    @Test
    fun autoPlaysThroughTheHost() {
        val s = ready().move(0, UrutMove.auto())
        assertTrue(s.open.size == 1 || s.phase == UrutPhase.MISS)
        assertEquals("not_your_turn", rules.validate(ready(), 1, UrutMove.auto()))
    }

    @Test
    fun lobbyShowsTheCardCount() {
        assertEquals(16, LobbyOptions.urutAngka(UrutRules(UrutOptions(16)).lobbyOptions)?.cards)
    }

    @Test
    fun tapAreasSitOnTheCardsAndFlipsLand() {
        for (cards in UrutRules.CARDS) for (wide in listOf(true, false)) {
            val grid = UrutBoard.grid(cards, wide)
            assertEquals(cards, grid.cols * grid.rows)
            for (place in 0 until cards) {
                val c = UrutBoard.center(grid, place)
                val r = grid.rect(place)
                assertEquals(c[0] / grid.width + 0.5f, r[0] + r[2] / 2, 0.001f)
                assertEquals(c[2] / grid.depth + 0.5f, r[1] + r[3] / 2, 0.001f)
            }
        }
        val flips = UrutFlips(UrutBoard.grid(9, true))
        flips.show(listOf(0, 4), snap = false)
        assertEquals(4, flips.number(1))
        assertTrue(flips.matrix(1)[5] < -0.99f, "starts on its face")
        repeat(60) { flips.step(1 / 60f) }
        assertTrue(flips.settled(1))
        assertTrue(flips.matrix(1)[5] > 0.99f)
        flips.show(emptyList(), snap = false)
        repeat(60) { flips.step(1 / 60f) }
        assertEquals(0, flips.number(1))
        assertFalse(flips.step(0.1f))
        for (n in 1..16) assertTrue(UrutBoard.digitsMesh(n).vertexCount > 0)
    }

    @Test
    fun cuesFollowTheTable() {
        val mine = { seat: Int -> seat == 1 }
        val play = ready()
        assertEquals(listOf(UrutCue.FLIP, UrutCue.RIGHT), UrutCues.between(play, play.open(0), mine))
        val wrong = play.open(4)
        assertEquals(listOf(UrutCue.FLIP, UrutCue.WRONG), UrutCues.between(play, wrong, mine))
        assertEquals(listOf(UrutCue.TURN), UrutCues.between(wrong, wrong.close(), mine))
        assertEquals(listOf(UrutCue.TIME_UP), UrutCues.between(play, play.move(0, UrutMove.timeUp()), mine))
        for (cards in UrutRules.CARDS) {
            val notes = (1..cards).map { UrutCues.pitch(it, cards) }
            assertEquals(notes.sorted(), notes)
            assertTrue(notes.all { it in 0.5f..2f })
        }
    }
}
