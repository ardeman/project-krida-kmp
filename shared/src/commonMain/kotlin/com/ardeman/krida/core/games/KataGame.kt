package com.ardeman.krida.core.games

import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.session.Bot
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.LobbyOptionRules
import com.ardeman.krida.core.session.PrivateStateRules
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Phase ids on [KataState.phase]. */
object KataPhase {
    /** The new category is shown; the host's timer opens the first turn. */
    const val INTRO = "intro"
    const val PLAY = "play"
    const val FINISHED = "finished"
}

/** Why the last round ended ([KataState.ended]). */
object KataEnd {
    /** A player ran out of time or gave up, and lost a life. */
    const val MISS = "miss"
    /** No listed word was left for the next letter; nobody lost a life. */
    const val DEAD_END = "dead_end"
}

/** Refusals of [KataRules.validate]. None costs a life; the player may try again in time. */
object KataRefusal {
    const val EMPTY = "need_word"
    const val LETTER = "wrong_letter"
    const val USED = "word_used"
    /** Listed, but under another category. */
    const val CATEGORY = "wrong_category"
    const val UNKNOWN = "not_listed"
}

@Serializable
data class KataPlayed(val seat: Int, val word: String)

@Serializable
data class KataOptions(
    /** One of [KataLang]. */
    val lang: String = KataLang.BOTH,
) {
    /** For Swift, which does not see Kotlin default arguments. */
    constructor() : this(KataLang.BOTH)
}

@Serializable
data class KataState(
    val players: Int,
    /** Accepted language, one of [KataLang]. */
    val lang: String,
    /** [KataCategory.id] of this round. */
    val category: String,
    /** The word the game opened this round with. */
    val opener: String,
    /** Seat to answer now, or first when the intro closes. */
    val turn: Int,
    val lives: List<Int>,
    val round: Int = 1,
    val phase: String = KataPhase.INTRO,
    /** Words of this round after [opener], in order. */
    val chain: List<KataPlayed> = emptyList(),
    /** Every word of the match by [KataWords.key]. Kept on the host; empty in guests' views. */
    val used: List<String> = emptyList(),
    /** Categories in play order, this round's last. */
    val played: List<String> = emptyList(),
    /** How the previous round ended ([KataEnd]); null in round 1. */
    val ended: String? = null,
    /** Who missed, or who played the word nothing follows. */
    val endedSeat: Int? = null,
    /** A word that would have fit the missed turn. */
    val example: String? = null,
    /** Seats in the order they ran out of lives. */
    val out: List<Int> = emptyList(),
) {
    /** The word to continue from. */
    val word: String get() = chain.lastOrNull()?.word ?: opener

    /** The letter the next word starts with. */
    val letter: String get() = KataWords.key(word).takeLast(1)

    fun isAlive(seat: Int): Boolean = lives.getOrElse(seat) { 0 } > 0

    fun alive(): List<Int> = lives.indices.filter { lives[it] > 0 }

    /** Seats that won once finished: the last one standing, or the most lives if words ran out. */
    fun winners(): List<Int> {
        val best = lives.maxOrNull() ?: return emptyList()
        return if (best <= 0) emptyList() else lives.indices.filter { lives[it] == best }
    }

    /** Finishing place per seat, 1 first; equal lives share a place. */
    fun places(): List<Int> = lives.indices.map { seat ->
        if (isAlive(seat)) 1 + lives.count { it > lives[seat] } else players - out.indexOf(seat)
    }
}

/**
 * Intent: exactly one field is set. [miss] gives the turn up (own timer or by choice); seat 0
 * may also send it for the seat to move, as the host's clock. [advance] is the host's timer
 * closing the intro.
 */
@Serializable
data class KataMove(val word: String? = null, val miss: Boolean = false, val advance: Boolean = false) {
    companion object {
        fun play(word: String) = KataMove(word, false, false)
        fun giveUp() = KataMove(null, true, false)
        fun open() = KataMove(null, false, true)
    }
}

/**
 * Kata Berantai: each word starts with the last letter of the one before and belongs to the
 * round's category. See `docs/kata-berantai.md`. Every round (after a missed turn, or when no
 * listed word is left) brings another category. Words never repeat in a match.
 */
class KataRules(val options: KataOptions) :
    GameRules<KataState, KataMove>,
    PrivateStateRules<KataState, KataMove>,
    LobbyOptionRules {

    constructor() : this(KataOptions())

    override val id = "kata_berantai"
    override val minPlayers = 2
    override val maxPlayers = 8
    override val stateSerializer: KSerializer<KataState> = KataState.serializer()
    override val moveSerializer: KSerializer<KataMove> = KataMove.serializer()
    override val lobbyOptions = Codec.json.encodeToJsonElement(KataOptions.serializer(), options)

    override fun initialState(players: Int, random: Random): KataState {
        require(players in minPlayers..maxPlayers) { "kata berantai is 2–8 players" }
        val first = random.nextInt(players)
        val empty = KataState(
            players = players,
            lang = options.lang,
            category = "",
            opener = "",
            turn = first,
            lives = List(players) { startLives(players) },
            round = 0,
        )
        return openRound(empty, first, random)
    }

    override fun currentTurn(state: KataState): Int = state.turn

    /** Seat 0 is always included: the host's clock closes the intro and ends a late turn. */
    override fun actingSeats(state: KataState): List<Int> = when (state.phase) {
        KataPhase.INTRO -> listOf(0)
        KataPhase.PLAY -> listOf(state.turn, 0).distinct()
        else -> emptyList()
    }

    override fun validate(state: KataState, seat: Int, move: KataMove): String? = when (state.phase) {
        KataPhase.INTRO -> if (seat == 0 && move.advance) null else "not_open"
        KataPhase.PLAY -> when {
            move.miss -> if (seat == state.turn || seat == 0) null else "not_your_turn"
            seat != state.turn -> "not_your_turn"
            else -> refusal(state, move.word)
        }
        else -> "finished"
    }

    private fun refusal(state: KataState, word: String?): String? {
        val key = KataWords.key(word ?: "")
        return when {
            key.isEmpty() -> KataRefusal.EMPTY
            !key.startsWith(state.letter) -> KataRefusal.LETTER
            key in state.used -> KataRefusal.USED
            key in words(state) -> null
            KataWords.ALL.any { key in it.words(state.lang) } -> KataRefusal.CATEGORY
            else -> KataRefusal.UNKNOWN
        }
    }

    override fun apply(state: KataState, seat: Int, move: KataMove, random: Random): KataState = when {
        state.phase == KataPhase.INTRO -> state.copy(phase = KataPhase.PLAY)
        move.miss -> miss(state, random)
        else -> accept(state, KataWords.key(move.word!!), random)
    }

    private fun accept(state: KataState, key: String, random: Random): KataState {
        val next = state.copy(
            chain = state.chain + KataPlayed(state.turn, words(state).getValue(key)),
            used = state.used + key,
            turn = after(state, state.turn),
        )
        if (answers(next).isNotEmpty()) return next
        return openRound(
            next.copy(ended = KataEnd.DEAD_END, endedSeat = state.turn, example = null),
            next.turn,
            random,
        )
    }

    private fun miss(state: KataState, random: Random): KataState {
        val seat = state.turn
        val lives = state.lives.mapIndexed { i, n -> if (i == seat) n - 1 else n }
        val next = state.copy(
            lives = lives,
            out = if (lives[seat] == 0) state.out + seat else state.out,
            ended = KataEnd.MISS,
            endedSeat = seat,
            example = answers(state).randomOrNull(random),
        )
        if (next.alive().size == 1) return next.copy(phase = KataPhase.FINISHED)
        return openRound(next, after(next, seat), random)
    }

    /** Draws a new category and opening word; ends the match when no category can go on. */
    private fun openRound(state: KataState, first: Int, random: Random): KataState {
        val last = state.played.lastOrNull()
        // Each category once before any comes back, and never twice in a row.
        val cycle = state.played.takeLast(state.played.size % KataWords.ALL.size).toSet()
        val others = KataWords.ALL.filter { it.id != last }
        val order = others.filter { it.id !in cycle }.shuffled(random) + others.filter { it.id in cycle }.shuffled(random)
        val used = state.used.toSet()
        for (least in listOf(OPENER_ANSWERS, 1)) {
            for (category in order) {
                val left = category.words(state.lang).filterKeys { it !in used }
                val starts = left.keys.groupingBy { it.first() }.eachCount()
                val openers = left.keys.filter { key ->
                    (starts[key.last()] ?: 0) - (if (key.first() == key.last()) 1 else 0) >= least
                }
                if (openers.isEmpty()) continue
                val key = openers.random(random)
                return state.copy(
                    category = category.id,
                    opener = left.getValue(key),
                    turn = first,
                    round = state.round + 1,
                    phase = KataPhase.INTRO,
                    chain = emptyList(),
                    used = state.used + key,
                    played = state.played + category.id,
                )
            }
        }
        return state.copy(phase = KataPhase.FINISHED)
    }

    private fun words(state: KataState): Map<String, String> =
        KataWords.byId(state.category)?.words(state.lang) ?: emptyMap()

    /** Listed words that may be played now. Needs the host's state: guests don't get [KataState.used]. */
    fun answers(state: KataState): List<String> {
        val used = state.used.toSet()
        return words(state).filterKeys { it.startsWith(state.letter) && it !in used }.values.toList()
    }

    private fun after(state: KataState, seat: Int): Int =
        (1..state.players).map { (seat + it) % state.players }.first { state.isAlive(it) }

    override fun isFinished(state: KataState): Boolean = state.phase == KataPhase.FINISHED

    /** Nothing is secret; the used words are left out because they only grow the message. */
    override fun viewFor(state: KataState, seat: Int): KataState = state.copy(used = emptyList())

    override fun viewMove(move: KataMove, actor: Int, viewer: Int): KataMove = move

    companion object {
        /** An opening word has at least this many answers while the lists allow it. */
        const val OPENER_ANSWERS: Int = 3

        /** Three lives, or two at a table of five or more so a match stays short. */
        fun startLives(players: Int): Int = if (players <= 4) 3 else 2
    }
}

/**
 * Knows the same list but does not always think of a word: the fewer answers are left, the
 * likelier it gives up.
 */
class KataBot(val level: Level) : Bot<KataState, KataMove> {
    enum class Level { EASY, NORMAL, HARD }

    constructor() : this(Level.NORMAL)

    override fun chooseMove(state: KataState, seat: Int, random: Random): KataMove {
        val answers = RULES.answers(state)
        val recall = when (level) {
            Level.EASY -> 0.10
            Level.NORMAL -> 0.20
            Level.HARD -> 0.45
        }
        val found = random.nextDouble() < 1 - (1 - recall).pow(answers.size)
        return if (found) KataMove.play(answers.random(random)) else KataMove.giveUp()
    }

    private companion object {
        val RULES = KataRules()
    }
}
