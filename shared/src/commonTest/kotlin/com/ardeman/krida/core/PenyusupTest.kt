package com.ardeman.krida.core

import com.ardeman.krida.core.games.PenyusupBot
import com.ardeman.krida.core.games.PenyusupGiven
import com.ardeman.krida.core.games.PenyusupMove
import com.ardeman.krida.core.games.PenyusupPacks
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupRules
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.protocol.PenyusupClaims
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PenyusupTest {
    private val rules = PenyusupRules()
    private val random = Random(7)

    private fun PenyusupState.play(seat: Int, move: PenyusupMove, by: PenyusupRules = rules): PenyusupState {
        assertNull(by.validate(this, seat, move), "seat $seat $move in $phase")
        return by.apply(this, seat, move, random)
    }

    /** At the first vote, with a known impostor (seat 1) and word (0). */
    private fun atVote(players: Int, round: Int = 1): PenyusupState {
        var s = rules.initialState(players, random).copy(impostor = 1, word = 0, starter = 0, round = round)
        s = s.play(0, PenyusupMove(advance = true))
        while (s.phase == PenyusupPhase.CLUE) {
            val left = (0 until PenyusupPacks.CLUES).first { it !in s.usedClues() }
            s = s.play(rules.currentTurn(s), PenyusupMove(clue = left))
        }
        assertEquals(PenyusupPhase.VOTE, s.phase)
        return s
    }

    private fun PenyusupState.voteAll(vararg votes: Int): PenyusupState =
        votes.foldIndexed(this) { seat, s, v -> s.play(seat, PenyusupMove(vote = v)) }

    @Test
    fun everyPackIsPlayable() {
        assertEquals(8, PenyusupPacks.ALL.size)
        assertEquals(8, PenyusupPacks.ALL.map { it.id }.toSet().size)
        for (pack in PenyusupPacks.ALL) {
            assertEquals(PenyusupPacks.WORDS, pack.words.size, pack.id)
            assertEquals(PenyusupPacks.CLUES, pack.clues.size, pack.id)
            assertEquals(PenyusupPacks.WORDS, pack.words.toSet().size, pack.id)
            assertEquals(PenyusupPacks.CLUES, pack.clues.map { it.text }.toSet().size, pack.id)
            for (clue in pack.clues) {
                assertTrue(clue.fits.size in 3..10, "${pack.id} ${clue.text.id}")
                assertTrue(clue.fits.all { it in pack.words.indices }, "${pack.id} ${clue.text.id}")
            }
            val sets = pack.words.indices.map { w -> pack.clues.indices.filter { pack.fits(it, w) } }
            sets.forEachIndexed { w, fits ->
                assertTrue(fits.size >= PenyusupPacks.MIN_CLUES_PER_WORD, "${pack.id} ${pack.words[w].id}")
            }
            assertEquals(PenyusupPacks.WORDS, sets.toSet().size, "${pack.id}: two words share all clues")
        }
    }

    @Test
    fun atMostSevenCluesAreUsedBeforeTheLastPlayer() {
        for (n in rules.minPlayers..rules.maxPlayers) {
            val s = rules.initialState(n, random)
            assertTrue(n * s.cluesPerSeat - 1 < PenyusupPacks.MIN_CLUES_PER_WORD)
        }
    }

    @Test
    fun lookEndsWhenAllAreReadyOrTheHostTimerRunsOut() {
        val start = rules.initialState(3, random)
        val one = start.play(0, PenyusupMove(done = true))
        assertEquals(PenyusupPhase.LOOK, one.phase)
        assertEquals("not_ready_move", rules.validate(one, 0, PenyusupMove(done = true)))
        assertEquals("not_ready_move", rules.validate(one, 1, PenyusupMove(advance = true)))
        assertEquals(PenyusupPhase.CLUE, one.play(1, PenyusupMove(done = true)).play(2, PenyusupMove(done = true)).phase)
        assertEquals(PenyusupPhase.CLUE, one.play(0, PenyusupMove(advance = true)).phase)
    }

    @Test
    fun cluesGoRoundFromTheStarterAndCannotRepeat() {
        var s = rules.initialState(3, random).copy(starter = 2).play(0, PenyusupMove(advance = true))
        assertEquals("not_your_turn", rules.validate(s, 0, PenyusupMove(clue = 4)))
        s = s.play(2, PenyusupMove(clue = 4))
        assertEquals("clue_used", rules.validate(s, 0, PenyusupMove(clue = 4)))
        assertEquals("bad_clue", rules.validate(s, 0, PenyusupMove(clue = 16)))
        s = s.play(0, PenyusupMove(clue = 5))
        assertEquals(1, rules.currentTurn(s))
        assertEquals(listOf(PenyusupGiven(2, 4), PenyusupGiven(0, 5)), s.clues)
        assertEquals(6, atVote(3).clues.size)
        assertEquals(8, atVote(4).clues.size)
        assertEquals(5, atVote(5).clues.size)
        assertEquals(8, atVote(8).clues.size)
    }

    @Test
    fun caughtImpostorScoresOnlyWithTheRightWord() {
        // Seat 2 voted wrong; the impostor is seat 1.
        val caught = atVote(4).voteAll(1, 0, 0, 1).also { assertEquals(PenyusupPhase.REVOTE, it.phase) }
            .voteAll(1, 0, 1, 1)
        assertEquals(PenyusupPhase.GUESS, caught.phase)
        assertEquals(listOf(1), rules.actingSeats(caught))
        assertEquals(listOf(1, 0, 1, 1), caught.gained)

        val right = caught.play(1, PenyusupMove(guess = 0))
        assertEquals(PenyusupPhase.RESULT, right.phase)
        assertEquals(listOf(1, 1, 1, 1), right.scores)
        assertEquals(listOf(1, 0, 1, 1), caught.play(1, PenyusupMove(guess = 3)).scores)
        assertEquals(listOf(1, 0, 1, 1), caught.play(1, PenyusupMove(guess = -1)).scores)
    }

    @Test
    fun onlyVotersForTheImpostorScore() {
        assertEquals(listOf(1, 0, 0, 1), atVote(4).voteAll(1, 2, -1, 1).gained)
    }

    @Test
    fun wrongVoteSecondTieAndNoVotesLetTheImpostorEscape() {
        val escaped = listOf(0, 2, 0, 0)
        assertEquals(escaped, atVote(4).voteAll(2, 2, 3, 2).scores)
        assertEquals(escaped, atVote(4).voteAll(-1, -1, -1, -1).scores)

        val tie = atVote(4).voteAll(1, 0, 0, 1)
        assertEquals(listOf(0, 1), tie.candidates)
        assertEquals("bad_target", rules.validate(tie, 0, PenyusupMove(vote = 2)))
        val second = tie.voteAll(1, 0, 0, 1)
        assertEquals(PenyusupPhase.RESULT, second.phase)
        assertEquals(false, second.caught)
        assertEquals(escaped, second.scores)
    }

    @Test
    fun noVoteForYourselfOrTwice() {
        val s = atVote(4)
        assertEquals("bad_target", rules.validate(s, 0, PenyusupMove(vote = 0)))
        assertEquals("bad_target", rules.validate(s, 0, PenyusupMove(vote = 4)))
        assertEquals("not_your_turn", rules.validate(s.play(0, PenyusupMove(vote = 1)), 0, PenyusupMove(vote = 2)))
    }

    @Test
    fun nextRoundKeepsScoresMovesTheStartAndChangesCategory() {
        val result = atVote(4).voteAll(2, 2, 3, 2)
        val next = result.play(0, PenyusupMove(advance = true))
        assertEquals(2, next.round)
        assertEquals(PenyusupPhase.LOOK, next.phase)
        assertEquals(1, next.starter)
        assertEquals(result.scores, next.scores)
        assertEquals(listOf(0, 0, 0, 0), next.gained)
        assertNotEquals(result.pack, next.pack)
        assertTrue(next.clues.isEmpty())
        assertNull(next.caught)
    }

    @Test
    fun thirdRoundEndsTheMatchAndEqualScoresShareIt() {
        val end = atVote(4, round = 3).voteAll(1, 2, 1, 1).play(1, PenyusupMove(guess = 5))
        assertTrue(rules.isFinished(end))
        assertEquals(listOf(0, 2, 3), end.leaders())
        assertEquals("finished", rules.validate(end, 0, PenyusupMove(done = true)))
    }

    @Test
    fun viewsHideTheWordTheImpostorAndVotes() {
        val s = atVote(4).play(0, PenyusupMove(vote = 1))
        val impostor = rules.viewFor(s, 1)
        assertEquals(PenyusupState.HIDDEN, impostor.word)
        assertEquals(1, impostor.impostor)
        val other = rules.viewFor(s, 2)
        assertEquals(0, other.word)
        assertEquals(PenyusupState.HIDDEN, other.impostor)
        assertEquals(listOf(PenyusupState.VOTE_HIDDEN, null, null, null), other.votes)
        assertEquals(1, rules.viewFor(s, 0).votes[0])
        assertNull(rules.viewMove(PenyusupMove(vote = 1), actor = 0, viewer = 2))
        assertNotNull(rules.viewMove(PenyusupMove(clue = 1), actor = 0, viewer = 2))

        // Caught: everyone knows who, but the impostor still must not see the word.
        val guess = atVote(4).voteAll(1, 2, 1, 1)
        assertEquals(PenyusupState.HIDDEN, rules.viewFor(guess, 1).word)
        assertEquals(1, rules.viewFor(guess, 2).impostor)
        assertEquals(0, rules.viewFor(guess.play(1, PenyusupMove(guess = 4)), 1).word)
    }

    @Test
    fun onePhoneGameAccusesAsAGroup() {
        val spoken = PenyusupRules(true)
        val talk = spoken.initialState(5, random).copy(impostor = 0, word = 2)
            .play(0, PenyusupMove(advance = true), spoken)
        assertEquals(PenyusupPhase.TALK, talk.phase)
        assertNull(spoken.timeoutMove(talk, 0, random))
        assertEquals(listOf(2, 0, 0, 0, 0), talk.play(0, PenyusupMove(accuse = 3), spoken).scores)
        assertEquals(listOf(2, 0, 0, 0, 0), talk.play(0, PenyusupMove(accuse = -1), spoken).scores)
        val caught = talk.play(0, PenyusupMove(accuse = 0), spoken)
        assertEquals(listOf(0, 1, 1, 1, 1), caught.scores)
        assertEquals(listOf(1, 1, 1, 1, 1), caught.play(0, PenyusupMove(guess = 2), spoken).scores)

        // The guess belongs to the phone, not to the impostor's seat.
        val other = talk.copy(impostor = 3).play(0, PenyusupMove(accuse = 3), spoken)
        assertEquals(listOf(0), spoken.actingSeats(other))
    }

    @Test
    fun timeoutsAlwaysMoveTheGameOn() {
        for (n in 3..8) {
            var s = rules.initialState(n, random)
            var steps = 0
            while (!rules.isFinished(s)) {
                val seat = rules.actingSeats(s).first { rules.timeoutMove(s, it, random) != null }
                s = s.play(seat, rules.timeoutMove(s, seat, random)!!)
                assertTrue(++steps < 500)
            }
        }
    }

    @Test
    fun botsFinishMatchesAndGiveTrueCluesWhenTheyKnowTheWord() {
        for (level in PenyusupBot.Level.entries) for (n in 3..8) repeat(20) { i ->
            val bot = PenyusupBot(level)
            val r = Random(i)
            var s = rules.initialState(n, r)
            var steps = 0
            while (!rules.isFinished(s)) {
                val seat = rules.currentTurn(s)
                val move = bot.chooseMove(s, seat, r)
                if (move.clue != null && seat != s.impostor) {
                    assertTrue(PenyusupPacks.byId(s.pack)!!.fits(move.clue!!, s.word))
                }
                s = s.play(seat, move)
                assertTrue(++steps < 500)
            }
        }
    }

    @Test
    fun botIgnoresWhatItsSeatCannotSee() {
        val bot = PenyusupBot(PenyusupBot.Level.HARD)
        val s = atVote(5).voteAll(1, 2, 1, 1, 1)
        repeat(12) { word ->
            assertEquals(bot.chooseMove(s, 1, Random(3)), bot.chooseMove(s.copy(word = word), 1, Random(3)))
        }
        val vote = atVote(5)
        assertEquals(bot.chooseMove(vote, 0, Random(3)), bot.chooseMove(vote.copy(impostor = 4), 0, Random(3)))
    }

    /** Same impostor on both sides, so only the voters' level differs. */
    @Test
    fun harderBotsCatchTheImpostorMoreOften() {
        fun caught(level: PenyusupBot.Level): Int {
            val bot = PenyusupBot(level)
            val impostor = PenyusupBot(PenyusupBot.Level.NORMAL)
            val r = Random(11)
            return (1..400).count {
                var s = rules.initialState(4, r)
                while (s.caught == null) {
                    val seat = rules.currentTurn(s)
                    s = s.play(seat, (if (seat == s.impostor) impostor else bot).chooseMove(s, seat, r))
                }
                s.caught == true
            }
        }
        assertTrue(caught(PenyusupBot.Level.HARD) > caught(PenyusupBot.Level.EASY))
    }

    @Test
    fun guestNeverReceivesTheWordAsImpostorAndTalkUsesItsOwnCatalog() {
        for (seed in 1..12) {
            val net = LoopbackNetwork()
            val host = HostSession(rules, net.host, "PNYS", Random(seed), { 0L })
            host.addLocalPlayer("Host", Platform.ANDROID)
            val guest = GuestSession(rules, net.guest("ayu"), "ayu", Platform.IOS, null)
            net.connect("ayu")
            repeat(2) { host.addBot("Bot$it", Platform.ANDROID, PenyusupBot()) }
            host.start()
            val truth = host.state!!
            val seen = guest.state!!
            assertEquals(if (truth.impostor == 1) PenyusupState.HIDDEN else truth.word, seen.word)
            assertEquals(if (truth.impostor == 1) 1 else PenyusupState.HIDDEN, seen.impostor)

            var heard: Triple<Int, String, Int?>? = null
            guest.onClaim = { seat, id, target -> heard = Triple(seat, id, target) }
            assertFalse(host.sendClaim(0, "i_seer"))
            assertFalse(host.sendClaim(0, "odd_clue"))
            assertTrue(host.sendClaim(0, "odd_clue", target = 2))
            assertEquals(Triple(0, "odd_clue", 2), heard)
        }
    }

    @Test
    fun botTalkIsValid() {
        val s = atVote(5)
        repeat(60) { i ->
            val (id, target) = PenyusupBot().chooseClaim(s, i % 5, Random(i)) ?: return@repeat
            assertTrue(PenyusupClaims.valid(id))
            assertEquals(PenyusupClaims.needsTarget(id), target != null)
            assertNotEquals(i % 5, target)
        }
    }
}
