package com.ardeman.krida.core

import com.ardeman.krida.core.games.KataBot
import com.ardeman.krida.core.games.KataEnd
import com.ardeman.krida.core.games.KataLang
import com.ardeman.krida.core.games.KataMove
import com.ardeman.krida.core.games.KataOptions
import com.ardeman.krida.core.games.KataPhase
import com.ardeman.krida.core.games.KataRefusal
import com.ardeman.krida.core.games.KataRules
import com.ardeman.krida.core.games.KataState
import com.ardeman.krida.core.games.KataWords
import com.ardeman.krida.core.games.LobbyOptions
import com.ardeman.krida.core.protocol.InvalidReason
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KataTest {
    private val rules = KataRules(KataOptions(KataLang.ID))
    private val rng = Random(5)

    private fun KataState.play(seat: Int, move: KataMove, by: KataRules = rules): KataState {
        assertNull(by.validate(this, seat, move), "$move by $seat in $phase")
        return by.apply(this, seat, move, rng)
    }

    /** Animals, "kucing" on the table, seat [turn] to answer with a G word. */
    private fun animals(players: Int = 3, turn: Int = 1, lives: Int = 3) = KataState(
        players = players, lang = KataLang.ID, category = "animals", opener = "kucing", turn = turn,
        lives = List(players) { lives }, phase = KataPhase.PLAY,
        used = listOf("kucing"), played = listOf("animals"),
    )

    @Test
    fun wordListsAreCleanAndLargeEnough() {
        assertEquals(KataWords.ALL.size, KataWords.ALL.map { it.id }.toSet().size)
        for (c in KataWords.ALL) for (list in listOf(c.indonesian, c.english)) {
            val keys = list.map(KataWords::key)
            assertEquals(emptyList(), keys.groupBy { it }.filter { it.value.size > 1 }.keys.toList(), "repeats in ${c.id}")
            assertTrue(keys.all { it.length >= 2 }, c.id)
            assertTrue(list.all { w -> w.all { it in 'a'..'z' || it == ' ' || it == '-' } }, c.id)
            assertTrue(list.all { it.length <= KataWords.MAX_WORD_LENGTH }, c.id)
            assertTrue(keys.size >= 100, "${c.id} has ${keys.size}")
        }
    }

    /** Most words must lead somewhere, or rounds would end without anybody missing. */
    @Test
    fun fewWordsAreDeadEnds() {
        for (lang in KataLang.ALL) for (c in KataWords.ALL) {
            val keys = c.words(lang).keys
            val dead = keys.count { k -> keys.none { it != k && it.first() == k.last() } }
            assertTrue(dead * 100 <= keys.size * 8, "$lang ${c.id}: $dead of ${keys.size}")
        }
    }

    @Test
    fun spellingIsForgiving() {
        assertEquals("nasigoreng", KataWords.key(" Nasi-Goreng "))
        assertEquals("eclair", KataWords.key("Éclair"))
        assertEquals("", KataWords.key("123 !?"))
        assertTrue(KataWords.key("a".repeat(500)).length <= KataWords.MAX_WORD_LENGTH)
    }

    @Test
    fun wordMustFitLetterCategoryAndBeNew() {
        val s = animals()
        fun refused(word: String?) = rules.validate(s, 1, KataMove(word, false, false))
        assertEquals(KataRefusal.EMPTY, refused(null))
        assertEquals(KataRefusal.EMPTY, refused(" ?"))
        assertEquals(KataRefusal.LETTER, refused("harimau"))
        assertEquals(KataRefusal.CATEGORY, refused("gitar"))
        assertEquals(KataRefusal.UNKNOWN, refused("gzzz"))
        assertEquals(KataRefusal.UNKNOWN, refused("goose"), "English in an Indonesian room")
        assertNull(refused("Gajah"))
        assertEquals("not_your_turn", rules.validate(s, 2, KataMove.play("gajah")))
        assertEquals("not_your_turn", rules.validate(s, 0, KataMove.play("gajah")), "the host's clock can't play words")

        val next = s.play(1, KataMove.play("GAJAH"))
        assertEquals("gajah", next.word)
        assertEquals("h", next.letter)
        assertEquals(2, next.turn)
        assertEquals(listOf(3, 3, 3), next.lives)
        val back = next.copy(chain = next.chain + next.chain.last().copy(word = "kucing"), turn = 0)
        assertEquals(KataRefusal.USED, rules.validate(back, 0, KataMove.play("gajah")))
    }

    @Test
    fun bothLanguagesMayMix() {
        val s = animals().copy(lang = KataLang.BOTH)
        assertNull(rules.validate(s, 1, KataMove.play("goose")))
        assertNull(rules.validate(s, 1, KataMove.play("gajah")))
    }

    @Test
    fun aMissCostsALifeAndBringsAnotherCategory() {
        val s = animals().play(1, KataMove.giveUp())
        assertEquals(listOf(3, 2, 3), s.lives)
        assertEquals(KataEnd.MISS, s.ended)
        assertEquals(1, s.endedSeat)
        assertEquals("g", KataWords.key(s.example!!).take(1))
        assertEquals(KataPhase.INTRO, s.phase)
        assertNotEquals("animals", s.category)
        assertEquals(2, s.turn, "the player after the miss starts")
        assertEquals("not_open", rules.validate(s, 2, KataMove.play("gajah")))
        assertEquals("not_open", rules.validate(s, 2, KataMove.open()))
        assertEquals(KataPhase.PLAY, s.play(0, KataMove.open()).phase)
    }

    @Test
    fun hostClockEndsALateTurnButOthersCannot() {
        val s = animals(turn = 2)
        assertEquals("not_your_turn", rules.validate(s, 1, KataMove.giveUp()))
        assertEquals(listOf(3, 3, 2), s.play(0, KataMove.giveUp()).lives)
    }

    @Test
    fun playersWithoutLivesAreSkippedAndTheLastOneWins() {
        var s = animals(lives = 1).play(1, KataMove.giveUp())
        assertEquals(listOf(1), s.out)
        assertEquals(2, s.turn)
        s = s.play(0, KataMove.open()).play(2, KataMove.giveUp())
        assertTrue(rules.isFinished(s))
        assertEquals(listOf(0), s.winners())
        assertEquals(listOf(1, 3, 2), s.places())
        assertEquals("finished", rules.validate(s, 0, KataMove.giveUp()))
    }

    @Test
    fun aWordNothingFollowsEndsTheRoundWithoutALoss() {
        val all = KataWords.byId("animals")!!.words(KataLang.ID).keys
        // Every H word is gone, so "gajah" leaves nothing to play.
        val s = animals().copy(used = all.filter { it.startsWith("h") } + "kucing").play(1, KataMove.play("gajah"))
        assertEquals(listOf(3, 3, 3), s.lives)
        assertEquals(KataEnd.DEAD_END, s.ended)
        assertEquals(1, s.endedSeat)
        assertNull(s.example)
        assertEquals(2, s.turn)
        assertNotEquals("animals", s.category)
    }

    @Test
    fun matchEndsOnLivesWhenEveryWordIsUsed() {
        val used = KataWords.ALL.flatMap { it.words(KataLang.ID).keys }.toSet() - "gajah"
        val s = animals().copy(used = used.toList(), lives = listOf(2, 3, 3)).play(1, KataMove.play("gajah"))
        assertTrue(rules.isFinished(s))
        assertEquals(listOf(1, 2), s.winners())
        assertEquals(listOf(3, 1, 1), s.places())
    }

    @Test
    fun livesFollowTheTableSize() {
        assertEquals(List(4) { 3 }, rules.initialState(4, rng).lives)
        assertEquals(List(5) { 2 }, rules.initialState(5, rng).lives)
        assertFailsWith<IllegalArgumentException> { rules.initialState(1, rng) }
        assertFailsWith<IllegalArgumentException> { rules.initialState(9, rng) }
    }

    @Test
    fun everyTurnHasAnAnswerAndComputersFinishEveryTable() {
        for (lang in KataLang.ALL) for (players in 2..8) for (level in KataBot.Level.entries) {
            val r = Random(players * 31 + level.ordinal)
            val by = KataRules(KataOptions(lang))
            var s = by.initialState(players, r)
            val bot = KataBot(level)
            var steps = 0
            while (!by.isFinished(s)) {
                if (s.phase == KataPhase.INTRO) {
                    assertTrue(s.chain.isEmpty())
                    s = by.apply(s, 0, KataMove.open(), r)
                    continue
                }
                assertTrue(by.answers(s).isNotEmpty(), "nobody is asked for a word that does not exist")
                val move = bot.chooseMove(s, s.turn, r)
                assertNull(by.validate(s, s.turn, move))
                s = by.apply(s, s.turn, move, r)
                assertTrue(++steps < 6_000)
            }
            assertEquals(s.used.size, s.used.toSet().size, "no word repeats in a match")
            assertTrue(s.played.zipWithNext().all { (a, b) -> a != b }, "a new round is a new category")
            val first = s.played.take(KataWords.ALL.size)
            assertEquals(first.size, first.toSet().size)
            assertTrue(s.winners().isNotEmpty())
        }
    }

    @Test
    fun betterComputersMissLess() {
        fun misses(level: KataBot.Level): Int {
            val r = Random(9)
            return (1..600).count { KataBot(level).chooseMove(animals(), 1, r).miss }
        }
        assertTrue(misses(KataBot.Level.EASY) > misses(KataBot.Level.NORMAL))
        assertTrue(misses(KataBot.Level.NORMAL) > misses(KataBot.Level.HARD))
    }

    @Test
    fun hostAndGuestPlayOverTheWire() {
        val net = LoopbackNetwork()
        val host = HostSession(rules, net.host, "KATA", Random(2), { 0L })
        host.addLocalPlayer("Host", Platform.ANDROID)
        // The guest does not know the host's language until the lobby and state arrive.
        val guest = GuestSession(KataRules(), net.guest("ayu"), "ayu", Platform.IOS, null)
        net.connect("ayu")
        assertEquals(KataLang.ID, LobbyOptions.kataBerantai(guest.lobbyOptions)?.lang)
        host.start()
        assertEquals(KataLang.ID, guest.state!!.lang)
        assertTrue(guest.state!!.used.isEmpty(), "used words stay on the host")

        val refused = mutableListOf<String>()
        guest.onInvalid = { refused += it }
        guest.sendMove(KataMove.open())
        assertEquals(listOf(InvalidReason.NOT_YOUR_TURN), refused, "only the host closes the intro")
        assertNull(host.submitLocal(0, KataMove.open()))
        if (host.state!!.turn == 0) host.submitLocal(0, KataMove.play(rules.answers(host.state!!).first { w ->
            // Any word that keeps the round open.
            rules.apply(host.state!!, 0, KataMove.play(w), Random(1)).phase == KataPhase.PLAY
        }))
        refused.clear()
        val before = guest.stateSeq
        guest.sendMove(KataMove.play("qqqq"))
        assertEquals(1, refused.size)
        assertEquals(before, guest.stateSeq, "a refused word is not shown to anyone")

        val word = rules.answers(host.state!!).first()
        guest.sendMove(KataMove.play(word.uppercase()))
        assertEquals(before + 1, guest.stateSeq)
        assertEquals(1, guest.lastSeat)

        // Guest and host swap turns; the host's clock can end the guest's turn.
        while (host.state!!.turn != 1 || host.state!!.phase != KataPhase.PLAY) {
            if (host.state!!.phase == KataPhase.INTRO) host.submitLocal(0, KataMove.open())
            else host.submitLocal(0, KataMove.play(rules.answers(host.state!!).first()))
        }
        val lives = host.state!!.lives[1]
        assertNull(host.submitLocal(0, KataMove.giveUp()))
        assertEquals(lives - 1, guest.state!!.lives[1])
        assertFalse(guest.finished)
    }
}
