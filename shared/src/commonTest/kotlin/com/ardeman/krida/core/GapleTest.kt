package com.ardeman.krida.core

import com.ardeman.krida.core.games.GapleBot
import com.ardeman.krida.core.games.GapleGame
import com.ardeman.krida.core.games.GapleMove
import com.ardeman.krida.core.games.GapleOptions
import com.ardeman.krida.core.games.GaplePlaced
import com.ardeman.krida.core.games.GapleRules
import com.ardeman.krida.core.games.GapleState
import com.ardeman.krida.core.games.GapleTile
import com.ardeman.krida.core.games.LobbyOptions
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GapleTest {
    private val game = GapleGame

    private fun t(a: Int, b: Int) = GapleTile(minOf(a, b), maxOf(a, b))

    /** A mid-round state with chosen hands and line, seat [turn] to move. */
    private fun state(
        hands: List<List<GapleTile>>,
        line: List<GaplePlaced>,
        turn: Int = 0,
        partners: Boolean = false,
        scores: List<Int> = List(hands.size) { 0 },
        aside: List<GapleTile> = emptyList(),
        draw: Boolean = false,
        match: Boolean = false,
    ) = GapleState(
        players = hands.size,
        hands = hands,
        handCounts = hands.map { it.size },
        line = line,
        turn = turn,
        scores = scores,
        partners = partners,
        passedOn = List(hands.size) { emptyList() },
        aside = aside,
        options = GapleOptions(draw = draw, match = match),
    )

    @Test
    fun setHas28Tiles() {
        assertEquals(28, GapleGame.SET.size)
        assertEquals(28, GapleGame.SET.toSet().size)
    }

    @Test
    fun dealsSevenEachAndSetsTheRestAside() {
        for (n in 2..4) {
            val s = game.initialState(n, Random(n))
            assertTrue(s.hands.all { it.size == 7 })
            assertEquals(28 - 7 * n, s.aside.size)
            assertEquals(28, (s.hands.flatten() + s.aside).toSet().size)
        }
    }

    @Test
    fun balakEnamOpensWithFourPlayers() {
        repeat(10) { seed ->
            val s = game.initialState(4, Random(seed))
            assertEquals(t(6, 6), s.mustPlay)
            assertTrue(t(6, 6) in s.hands[s.turn])
            val other = s.hands[s.turn].first { it != t(6, 6) }
            assertEquals("must_play", game.validate(s, s.turn, GapleMove(other)))
            assertNull(game.validate(s, s.turn, GapleMove(t(6, 6))))
        }
    }

    @Test
    fun highestDoubleOpensWhenSixSixIsAside() {
        val seed = (0 until 500).first { t(6, 6) in game.initialState(2, Random(it)).aside }
        val s = game.initialState(2, Random(seed))
        val top = s.hands.flatten().filter { it.isDouble }.maxBy { it.a }
        assertEquals(top, s.mustPlay)
        assertTrue(top in s.hands[s.turn])
    }

    @Test
    fun autoEndSkipsTheChoiceOnlyWhenItChangesNothing() {
        val hands = listOf(listOf(t(6, 5), t(4, 2), t(2, 3)), listOf(t(1, 1)))
        // After a 6|6 opener both ends are 6: a 6 tile goes straight on.
        val double = state(hands = hands, line = listOf(GaplePlaced(6, 6)))
        assertEquals(listOf(GapleGame.LEFT, GapleGame.RIGHT), game.endsFor(double, t(6, 5)))
        assertEquals(GapleGame.RIGHT, game.autoEnd(double, t(6, 5)))
        assertNull(game.validate(double, 0, GapleMove(t(6, 5), GapleGame.RIGHT)))
        // Different ends: one fit plays there, a fit on both still asks.
        val open = state(hands = hands, line = listOf(GaplePlaced(2, 6), GaplePlaced(6, 3)))
        assertEquals(GapleGame.LEFT, game.autoEnd(open, t(4, 2)))
        assertNull(game.autoEnd(open, t(2, 3)))
        // First tile of a round has no end.
        assertNull(game.autoEnd(state(hands = hands, line = emptyList()), t(6, 5)))
    }

    @Test
    fun playsOnTheMatchingEndAndTurnsTheTile() {
        val s = state(
            hands = listOf(listOf(t(4, 2), t(5, 5)), listOf(t(1, 1), t(0, 0))),
            line = listOf(GaplePlaced(2, 6), GaplePlaced(6, 3)),
        )
        assertEquals(listOf(GapleGame.LEFT), game.endsFor(s, t(4, 2)))
        assertNull(game.validate(s, 0, GapleMove(t(4, 2))))
        assertEquals("no_fit", game.validate(s, 0, GapleMove(t(5, 5))))
        val next = game.apply(s, 0, GapleMove(t(4, 2)), Random(0))
        assertEquals(GaplePlaced(4, 2), next.line.first())
        assertEquals(1, next.origin)
        assertEquals(4, next.leftEnd)
    }

    @Test
    fun tileFittingBothEndsNeedsAnEnd() {
        val s = state(
            hands = listOf(listOf(t(2, 3), t(0, 0)), listOf(t(1, 1), t(5, 5))),
            line = listOf(GaplePlaced(2, 6), GaplePlaced(6, 3)),
        )
        assertEquals("pick_end", game.validate(s, 0, GapleMove(t(2, 3))))
        val right = game.apply(s, 0, GapleMove(t(2, 3), GapleGame.RIGHT), Random(0))
        assertEquals(GaplePlaced(3, 2), right.line.last())
        assertEquals(2, right.rightEnd)
    }

    @Test
    fun seatsWithNoFitPassAutomatically() {
        // Seat 0 plays [6|1]; seat 1 holds nothing with 1 or 6, seat 2 does.
        val s = state(
            hands = listOf(listOf(t(6, 1), t(0, 0)), listOf(t(2, 3), t(4, 4)), listOf(t(1, 5), t(3, 3))),
            line = listOf(GaplePlaced(6, 6)),
        )
        val next = game.apply(s, 0, GapleMove(t(6, 1), GapleGame.RIGHT), Random(0))
        assertEquals(2, next.turn)
        assertEquals(listOf(1), next.lastPasses)
        assertEquals(listOf(6, 1), next.passedOn[1])
        assertEquals("not_your_turn", game.validate(next, 1, GapleMove(t(2, 3))))
    }

    @Test
    fun withDrawTheStuckSeatDrawsUntilATileFits() {
        // Seat 1 has no 1 or 6; the pile's first two miss, the third [1|4] fits.
        val s = state(
            hands = listOf(listOf(t(6, 1), t(0, 0)), listOf(t(2, 3)), listOf(t(1, 5))),
            line = listOf(GaplePlaced(6, 6)),
            aside = listOf(t(2, 2), t(3, 4), t(1, 4), t(5, 5)),
            draw = true,
        )
        val next = game.apply(s, 0, GapleMove(t(6, 1), GapleGame.RIGHT), Random(0))
        assertEquals(1, next.turn)
        assertEquals(emptyList(), next.lastPasses)
        assertEquals(listOf(0, 3, 0), next.lastDraws)
        assertEquals(listOf(t(1, 4), t(2, 2), t(2, 3), t(3, 4)), next.hands[1])
        assertEquals(listOf(t(5, 5)), next.aside)
        assertEquals(listOf(1, 4, 1), next.handCounts)
    }

    @Test
    fun withDrawAnEmptyPileMeansAPass() {
        // Seat 1 draws the last tile, which misses, so it passes and seat 2 plays.
        val s = state(
            hands = listOf(listOf(t(6, 1), t(0, 0)), listOf(t(2, 3)), listOf(t(1, 5))),
            line = listOf(GaplePlaced(6, 6)),
            aside = listOf(t(2, 2)),
            draw = true,
        )
        val next = game.apply(s, 0, GapleMove(t(6, 1), GapleGame.RIGHT), Random(0))
        assertEquals(2, next.turn)
        assertEquals(listOf(1), next.lastPasses)
        assertEquals(listOf(0, 1, 0), next.lastDraws)
        assertTrue(next.aside.isEmpty())
    }

    @Test
    fun withDrawTheRoundIsNotGapleWhileThePileHasAFit() {
        // The line blocks every hand, but seat 1 draws [0|2] from the pile.
        val s = state(
            hands = listOf(listOf(t(6, 0), t(5, 5)), listOf(t(2, 1)), listOf(t(4, 3))),
            line = listOf(GaplePlaced(6, 6)),
            aside = listOf(t(0, 2)),
            draw = true,
        )
        val next = game.apply(s, 0, GapleMove(t(6, 0), GapleGame.RIGHT), Random(0))
        assertEquals(false, next.roundOver)
        assertEquals(1, next.turn)
        // Without the rule the same line ends the round.
        val off = game.apply(s.copy(options = GapleOptions()), 0, GapleMove(t(6, 0), GapleGame.RIGHT), Random(0))
        assertEquals("gaple", off.roundEnd)
    }

    @Test
    fun emptyHandIsDominoAndScoresOtherHands() {
        val s = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4), t(1, 0)), listOf(t(3, 3))),
            line = listOf(GaplePlaced(6, 6)),
        )
        val end = game.apply(s, 0, GapleMove(t(6, 2), GapleGame.RIGHT), Random(0))
        assertTrue(end.roundOver)
        assertEquals("domino", end.roundEnd)
        assertEquals(0, end.roundWinner)
        // [6|6] leaves the same number on both ends, so [6|2] fits both and the score doubles.
        assertTrue(end.roundDoubled)
        assertEquals(listOf(32, 0, 0), end.roundPoints)
        assertEquals(listOf(32, 0, 0), end.scores)
        assertTrue(end.finished)
        assertEquals(0, end.winner)
    }

    @Test
    fun goingOutOnOneEndDoesNotDouble() {
        // Ends 6 and 3. [6|2] fits only the left end.
        val s = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4), t(1, 0))),
            line = listOf(GaplePlaced(6, 3)),
        )
        val end = game.apply(s, 0, GapleMove(t(6, 2), GapleGame.LEFT), Random(0))
        assertEquals("domino", end.roundEnd)
        assertFalse(end.roundDoubled)
        assertEquals(listOf(10, 0), end.roundPoints)
    }

    @Test
    fun goingOutOnEitherEndDoublesTheLeftoverPips() {
        // Ends 6 and 3. [6|3] fits both, so 10 leftover pips become 20.
        val s = state(
            hands = listOf(listOf(t(6, 3)), listOf(t(5, 4), t(1, 0))),
            line = listOf(GaplePlaced(6, 3)),
        )
        val end = game.apply(s, 0, GapleMove(t(6, 3), GapleGame.LEFT), Random(0))
        assertEquals("domino", end.roundEnd)
        assertTrue(end.roundDoubled)
        assertEquals(listOf(20, 0), end.roundPoints)
        assertEquals(listOf(20, 0), end.scores)
    }

    @Test
    fun blockedLineIsGapleAndLowestPipsWin() {
        // After [6|0] the ends are 0 and 6 — nobody holds a 0 or a 6.
        val s = state(
            hands = listOf(listOf(t(6, 0), t(5, 5)), listOf(t(2, 1)), listOf(t(4, 3))),
            line = listOf(GaplePlaced(6, 6)),
        )
        val end = game.apply(s, 0, GapleMove(t(6, 0), GapleGame.RIGHT), Random(0))
        assertEquals("gaple", end.roundEnd)
        assertEquals(1, end.roundWinner)
        assertTrue(end.finished)
        assertEquals(1, end.winner)
        assertEquals(listOf(10, 3, 7), end.roundPips)
        assertEquals(listOf(0, 17, 0), end.roundPoints)
        assertFalse(end.roundDoubled)
    }

    @Test
    fun gapleTieGoesToTheFirstSeatAfterTheLastPlacer() {
        // Seat 1 places last; seats 0 and 2 tie on 3 pips, seat 2 comes first after seat 1.
        val s = state(
            hands = listOf(listOf(t(2, 1)), listOf(t(6, 0), t(5, 5)), listOf(t(1, 2))),
            line = listOf(GaplePlaced(6, 6)),
            turn = 1,
        )
        val end = game.apply(s, 1, GapleMove(t(6, 0), GapleGame.RIGHT), Random(0))
        assertEquals("gaple", end.roundEnd)
        assertEquals(2, end.roundWinner)
    }

    @Test
    fun partnersScoreBothTeamsPips() {
        val s = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4)), listOf(t(3, 3)), listOf(t(1, 0))),
            line = listOf(GaplePlaced(6, 3)),
            partners = true,
        )
        val end = game.apply(s, 0, GapleMove(t(6, 2), GapleGame.LEFT), Random(0))
        assertFalse(end.roundDoubled)
        // Team A still holds 6; team B holds 9 + 1. The winner scores 16, not only team B.
        assertEquals(listOf(16, 0, 16, 0), end.roundPoints)
        assertEquals(listOf(16, 0, 16, 0), end.scores)
        assertEquals(listOf(16, 0), game.totals(end))
    }

    @Test
    fun partnersDoubleBothTeamsPips() {
        val s = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4)), listOf(t(3, 3)), listOf(t(1, 0))),
            line = listOf(GaplePlaced(6, 6)),
            partners = true,
        )
        val end = game.apply(s, 0, GapleMove(t(6, 2), GapleGame.RIGHT), Random(0))
        assertTrue(end.roundDoubled)
        assertEquals(listOf(32, 0, 32, 0), end.roundPoints)
        assertEquals(listOf(32, 0, 32, 0), end.scores)
        assertEquals(listOf(32, 0), game.totals(end))
    }

    @Test
    fun partnersOnlyWithFourSeats() {
        assertTrue(game.initialState(4, GapleOptions(partners = true), Random(1)).partners)
        assertFalse(game.initialState(3, GapleOptions(partners = true), Random(1)).partners)
    }

    @Test
    fun oneHandEndsTheGame() {
        // A stored total from an older match does not keep the game going, and does not
        // steal the win from the player who went out.
        val s = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4))),
            line = listOf(GaplePlaced(6, 6)),
            scores = listOf(0, 99),
        )
        val end = game.apply(s, 0, GapleMove(t(6, 2), GapleGame.RIGHT), Random(0))
        assertTrue(end.finished)
        assertEquals(0, end.winner)
        assertEquals("finished", game.validate(end, 0, GapleMove(next = true)))
    }

    @Test
    fun matchKeepsDealingUntil250AndTheWinnerOpensTheNextHand() {
        val short = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4))),
            line = listOf(GaplePlaced(6, 6)),
            scores = listOf(0, 240),
            match = true,
        )
        val hand = game.apply(short, 0, GapleMove(t(6, 2), GapleGame.RIGHT), Random(0))
        assertTrue(hand.roundOver)
        assertFalse(hand.finished)
        assertNull(hand.winner)
        assertEquals(0, hand.roundWinner)
        assertEquals(listOf(18, 240), hand.scores)
        assertNull(game.validate(hand, 0, GapleMove(next = true)))
        val next = game.apply(hand, 0, GapleMove(next = true), Random(3))
        assertEquals(2, next.round)
        assertEquals(0, next.turn)
        assertNull(next.mustPlay)
        assertEquals(hand.scores, next.scores)

        val last = state(
            hands = listOf(listOf(t(6, 2)), listOf(t(5, 4))),
            line = listOf(GaplePlaced(6, 6)),
            scores = listOf(241, 240),
            match = true,
        )
        val end = game.apply(last, 0, GapleMove(t(6, 2), GapleGame.RIGHT), Random(0))
        assertTrue(end.finished)
        assertEquals(0, end.winner)
        assertEquals(listOf(259, 240), end.scores)
        assertEquals("finished", game.validate(end, 0, GapleMove(next = true)))
    }

    @Test
    fun omittedMatchMeansOneHand() {
        assertFalse(GapleOptions().match)
        assertFalse(LobbyOptions.gaple(GapleRules(GapleOptions(partners = true)).lobbyOptions)!!.match)
    }

    @Test
    fun nextRoundIsHostOnlyWhenTheHandHasNotFinishedTheGame() {
        val s = state(
            hands = listOf(listOf(t(5, 5)), listOf(t(6, 2)), listOf(t(3, 1))),
            line = listOf(GaplePlaced(6, 6)),
            turn = 1,
        )
        val end = game.apply(s, 1, GapleMove(t(6, 2), GapleGame.RIGHT), Random(0))
        assertTrue(end.finished)
        // Older games could sit between hands. That state still deals, host only.
        val between = end.copy(finished = false, winner = null)
        assertEquals("round_over", game.validate(between, 1, GapleMove(t(5, 5))))
        assertEquals("not_host", game.validate(between, 1, GapleMove(next = true)))
        assertNull(game.validate(between, 0, GapleMove(next = true)))
        val next = game.apply(between, 0, GapleMove(next = true), Random(3))
        assertEquals(2, next.round)
        assertEquals(1, next.turn)
        assertNull(next.mustPlay)
        assertTrue(next.line.isEmpty())
        assertEquals(end.scores, next.scores)
        assertTrue(next.hands.all { it.size == 7 })
    }

    @Test
    fun viewHidesOtherHandsUntilTheRoundEnds() {
        val s = game.initialState(3, Random(5))
        val view = game.viewFor(s, 1)
        assertEquals(s.hands[1], view.hands[1])
        assertTrue(view.hands[0].isEmpty() && view.hands[2].isEmpty())
        assertTrue(view.aside.isEmpty())
        assertEquals(listOf(7, 7, 7), view.handCounts)
        val over = s.copy(roundOver = true)
        assertEquals(s.hands, game.viewFor(over, 1).hands)
        assertTrue(game.viewFor(over, 1).aside.isEmpty())
    }

    @Test
    fun normalBotPlaysTheHeaviestTile() {
        val s = state(
            hands = listOf(listOf(t(6, 1), t(6, 5), t(0, 0)), listOf(t(2, 2))),
            line = listOf(GaplePlaced(6, 6)),
        )
        val move = GapleBot(GapleBot.Level.NORMAL).chooseMove(s, 0, Random(0))
        assertEquals(t(6, 5), move.tile)
    }

    @Test
    fun hardBotBlocksAnEndTheNextSeatPassedOn() {
        // Either tile fits; [6|3] leaves a 3, which seat 1 has passed on.
        val s = state(
            hands = listOf(listOf(t(6, 3), t(6, 4)), listOf(t(1, 1))),
            line = listOf(GaplePlaced(6, 6)),
        ).let { it.copy(passedOn = listOf(emptyList(), listOf(3))) }
        val move = GapleBot(GapleBot.Level.HARD).chooseMove(s, 0, Random(0))
        assertEquals(t(6, 3), move.tile)
    }

    @Test
    fun botsFinishAMatchForEverySeatCount() {
        for (n in 2..4) for (level in GapleBot.Level.entries) for (draw in listOf(false, true)) {
            val bot = GapleBot(level)
            val random = Random(n * 10 + level.ordinal)
            var s = game.initialState(n, GapleOptions(partners = n == 4, draw = draw), random)
            var guard = 0
            while (!s.finished && guard++ < 5_000) {
                val seat = game.currentTurn(s)
                val move = bot.chooseMove(s, seat, random)
                assertNull(game.validate(s, seat, move), "n=$n $level")
                s = game.apply(s, seat, move, random)
                // Tiles are never lost or duplicated within a round.
                if (!s.roundOver) assertEquals(28, (s.hands.flatten() + s.aside).size + s.line.size)
            }
            assertTrue(s.finished, "n=$n $level")
            assertEquals(1, s.round)
            assertNotNull(s.winner)
        }
    }

    @Test
    fun guestsReceiveOnlyTheirOwnHand() {
        val net = LoopbackNetwork()
        val host = HostSession(GapleRules(GapleOptions(partners = true)), net.host, "GAPL", Random(9), { 0L })
        host.addLocalPlayer("Host", Platform.ANDROID)
        val guest = GuestSession(GapleGame, net.guest("ayu"), "ayu", Platform.IOS, null).also { net.connect("ayu") }
        host.addBot("Bot 3", Platform.ANDROID, GapleBot())
        host.addBot("Bot 4", Platform.ANDROID, GapleBot())
        assertEquals(GapleOptions(partners = true), LobbyOptions.gaple(guest.lobbyOptions))
        host.start()
        val seen = assertNotNull(guest.state)
        val truth = host.state!!
        assertEquals(truth.hands[1], seen.hands[1])
        assertTrue(seen.hands.filterIndexed { i, _ -> i != 1 }.all { it.isEmpty() })
        assertTrue(seen.aside.isEmpty())
        assertTrue(seen.partners)
    }

    @Test
    fun timeoutPlaysLikeTheEasyBotAndDealsAtRoundEnd() {
        val s = state(
            hands = listOf(listOf(t(2, 3), t(6, 1), t(5, 5)), listOf(t(2, 2))),
            line = listOf(GaplePlaced(2, 6), GaplePlaced(6, 3)),
        )
        repeat(20) { i ->
            val move = assertNotNull(game.timeoutMove(s, 0, Random(i)))
            assertNull(game.validate(s, 0, move))
            // Same draw as the easy bot with the same Random.
            assertEquals(GapleBot(GapleBot.Level.EASY).chooseMove(s, 0, Random(i)), move)
        }
        assertNull(game.timeoutMove(s, 1, Random(0)))
        val opening = game.initialState(4, Random(2))
        assertEquals(opening.mustPlay, game.timeoutMove(opening, opening.turn, Random(0))?.tile)
        val over = s.copy(roundOver = true)
        assertEquals(GapleMove(next = true), game.timeoutMove(over, 0, Random(0)))
        assertNull(game.timeoutMove(over, 1, Random(0)))
    }

    @Test
    fun standardRulesHaveNoPartnersAndPlayTo250() {
        assertFalse(StandardRules.gaple.options.partners)
        assertTrue(StandardRules.gaple.options.match)
    }

    @Test
    fun botsFinishAMatchTo250() {
        val bot = GapleBot(GapleBot.Level.NORMAL)
        val random = Random(11)
        var s = game.initialState(2, GapleOptions(match = true), random)
        var guard = 0
        while (!s.finished && guard++ < 20_000) {
            val seat = game.currentTurn(s)
            val move = bot.chooseMove(s, seat, random)
            assertNull(game.validate(s, seat, move))
            s = game.apply(s, seat, move, random)
        }
        assertTrue(s.finished)
        assertTrue(s.round > 1)
        assertTrue(s.scores.max() >= GapleGame.MATCH)
        assertNotNull(s.winner)
    }
}
