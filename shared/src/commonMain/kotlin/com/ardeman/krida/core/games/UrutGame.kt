package com.ardeman.krida.core.games

import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.session.Bot
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.LobbyOptionRules
import com.ardeman.krida.core.session.PrivateStateRules
import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Phase ids on [UrutState.phase]. */
object UrutPhase {
    /** The dice-off that sets [UrutState.order]. */
    const val OPENING = "opening"
    const val PLAY = "play"
    /** The turn is lost; [UrutState.shown] is the wrong card, or null when time ran out. */
    const val MISS = "miss"
    /** Nobody showed a new card for a whole round, so [UrutState.shown] is one nobody had seen. */
    const val HINT = "hint"
    const val FINISHED = "finished"
}

@Serializable
data class UrutOptions(
    /** One of [UrutRules.CARDS]. Nine is only for two to four players; more play twelve. */
    val cards: Int = UrutRules.DEFAULT_CARDS,
) {
    /** For Swift, which does not see Kotlin default arguments. */
    constructor() : this(UrutRules.DEFAULT_CARDS)
}

@Serializable
data class UrutState(
    val players: Int,
    /** The number on each card, by place on the table. 0 in a view for a card that is face down. */
    val numbers: List<Int>,
    /** Places opened this turn, in order: number 1 first. */
    val open: List<Int> = emptyList(),
    /** Seat to play. During [UrutPhase.MISS] still the seat that missed. */
    val turn: Int = 0,
    val phase: String = UrutPhase.OPENING,
    /** The card shown to everyone for a moment in [UrutPhase.MISS] and [UrutPhase.HINT]. */
    val shown: Int? = null,
    /** Furthest number each seat reached in one turn. */
    val best: List<Int>,
    /** Places everyone has seen at some time. Kept on the host; empty in views. */
    val seen: List<Int> = emptyList(),
    /** This turn showed a card nobody had seen. */
    val fresh: Boolean = false,
    /** Turns in a row that ended without a new card. */
    val dry: Int = 0,
    /** Turns taken, this one included. */
    val turns: Int = 1,
    val winner: Int? = null,
    /** Rounds of the dice-off. A 0 is a seat that does not throw that round, or has not yet. */
    val openingRolls: List<List<Int>> = emptyList(),
    /** Seats in play order after the dice-off. */
    val order: List<Int> = emptyList(),
) {
    val cards: Int get() = numbers.size

    /** The number to find now. */
    val target: Int get() = open.size + 1

    val opening: Boolean get() = phase == UrutPhase.OPENING
    val finished: Boolean get() = phase == UrutPhase.FINISHED

    /** The number at [place] while its card is face up, otherwise 0. */
    fun faceUp(place: Int): Int = if (finished || place in open || place == shown) numbers[place] else 0

    /** The seat after [turn]. */
    val next: Int get() {
        val ring = if (order.size == players) order else List(players) { it }
        return ring[(ring.indexOf(turn) + 1) % ring.size]
    }

    /** Finishing place per seat, 1 first: the winner, then by [best]. Equal numbers share a place. */
    fun places(): List<Int> = best.indices.map { seat ->
        when {
            seat == winner -> 1
            else -> 1 + best.indices.count { it != seat && (it == winner || best[it] > best[seat]) }
        }
    }
}

/**
 * Intent. While the order is thrown any move is the throw. Otherwise exactly one field is set:
 * [card] opens the card at that place. [miss] ends the turn when time runs out; seat 0 may also
 * send it for the seat to move, as the host's clock. [auto] lets the host pick a card for this
 * seat as the easy computer would. [advance] is the host's timer closing the cards again.
 */
@Serializable
data class UrutMove(
    val card: Int? = null,
    val miss: Boolean = false,
    val auto: Boolean = false,
    val advance: Boolean = false,
) {
    companion object {
        fun roll() = UrutMove(null, false, false, false)
        fun open(card: Int) = UrutMove(card, false, false, false)
        fun timeUp() = UrutMove(null, true, false, false)
        fun auto() = UrutMove(null, false, true, false)
        fun advance() = UrutMove(null, false, false, true)
    }
}

/**
 * Urut Angka: numbered cards lie face down. Open 1, 2, 3 and so on in one turn; a wrong card
 * closes them all and passes the turn. Whoever opens every card wins. The cards never move.
 * See `docs/mockups/urut-angka.md`.
 */
class UrutRules(val options: UrutOptions) :
    GameRules<UrutState, UrutMove>,
    PrivateStateRules<UrutState, UrutMove>,
    LobbyOptionRules {

    constructor() : this(UrutOptions())

    override val id = ID
    override val minPlayers = 2
    override val maxPlayers = MAX_PLAYERS
    override val stateSerializer: KSerializer<UrutState> = UrutState.serializer()
    override val moveSerializer: KSerializer<UrutMove> = UrutMove.serializer()
    override val lobbyOptions = Codec.json.encodeToJsonElement(UrutOptions.serializer(), options)

    override fun initialState(players: Int, random: Random): UrutState {
        require(players in minPlayers..maxPlayers) { "urut angka is 2–6 players" }
        return UrutState(
            players = players,
            numbers = (1..cardsFor(options.cards, players)).shuffled(random),
            best = List(players) { 0 },
            openingRolls = DiceOff.fresh(players),
        )
    }

    override fun currentTurn(state: UrutState): Int = state.turn

    /** Seat 0 is the host's clock: it closes shown cards and ends a late turn. */
    override fun actingSeats(state: UrutState): List<Int> = when (state.phase) {
        UrutPhase.OPENING -> listOf(state.turn)
        UrutPhase.PLAY -> listOf(state.turn, 0).distinct()
        UrutPhase.MISS, UrutPhase.HINT -> listOf(0)
        else -> emptyList()
    }

    override fun validate(state: UrutState, seat: Int, move: UrutMove): String? = when (state.phase) {
        UrutPhase.OPENING -> if (seat == state.turn) null else "not_your_turn"
        UrutPhase.PLAY -> when {
            move.advance -> "not_shown"
            move.miss -> if (seat == state.turn || seat == 0) null else "not_your_turn"
            seat != state.turn -> "not_your_turn"
            move.auto -> null
            move.card == null || move.card !in state.numbers.indices -> "bad_card"
            move.card in state.open -> "already_open"
            else -> null
        }
        UrutPhase.MISS, UrutPhase.HINT -> if (seat == 0 && move.advance) null else "not_open"
        else -> "finished"
    }

    override fun apply(state: UrutState, seat: Int, move: UrutMove, random: Random): UrutState = when (state.phase) {
        UrutPhase.OPENING -> roll(state, seat, random.nextInt(1, 7))
        UrutPhase.PLAY -> when {
            move.miss -> state.copy(phase = UrutPhase.MISS, shown = null)
            move.auto -> flip(state, UrutBot(UrutBot.Level.EASY).pick(state, random))
            else -> flip(state, move.card!!)
        }
        UrutPhase.MISS -> close(state, random)
        else -> state.copy(phase = UrutPhase.PLAY, shown = null)
    }

    private fun roll(state: UrutState, seat: Int, face: Int): UrutState {
        val step = DiceOff.roll(state.openingRolls, state.players, seat, face)
        return state.copy(
            openingRolls = step.rounds,
            turn = step.turn,
            order = step.order,
            phase = if (step.opening) UrutPhase.OPENING else UrutPhase.PLAY,
        )
    }

    private fun flip(state: UrutState, card: Int): UrutState {
        val now = state.copy(
            fresh = state.fresh || card !in state.seen,
            seen = if (card in state.seen) state.seen else state.seen + card,
        )
        if (state.numbers[card] != state.target) return now.copy(phase = UrutPhase.MISS, shown = card)
        val open = state.open + card
        val done = open.size == state.cards
        return now.copy(
            open = open,
            best = state.best.mapIndexed { i, n -> if (i == state.turn) maxOf(n, open.size) else n },
            phase = if (done) UrutPhase.FINISHED else UrutPhase.PLAY,
            winner = if (done) state.turn else null,
        )
    }

    /** Every card closes and the next seat plays, after a hint when nobody has shown anything new. */
    private fun close(state: UrutState, random: Random): UrutState {
        val dry = if (state.fresh) 0 else state.dry + 1
        val next = state.copy(
            open = emptyList(),
            shown = null,
            fresh = false,
            dry = dry,
            turn = state.next,
            turns = state.turns + 1,
            phase = UrutPhase.PLAY,
        )
        if (dry < state.players) return next
        val card = state.numbers.indices.filter { it !in state.seen }.randomOrNull(random)
            ?: return next.copy(dry = 0)
        return next.copy(dry = 0, seen = state.seen + card, shown = card, phase = UrutPhase.HINT)
    }

    override fun isFinished(state: UrutState): Boolean = state.finished

    /** Face-down cards carry no number, those shown before included: remembering them is the game. */
    override fun viewFor(state: UrutState, seat: Int): UrutState =
        state.copy(numbers = state.numbers.indices.map(state::faceUp), seen = emptyList())

    override fun viewMove(move: UrutMove, actor: Int, viewer: Int): UrutMove = move

    companion object {
        const val ID: String = "urut_angka"
        const val MAX_PLAYERS: Int = 6
        const val DEFAULT_CARDS: Int = 12

        /** Nine cards are uneven between the seats of a bigger table (see the mockup's balance check). */
        const val MAX_PLAYERS_NINE: Int = 4

        val CARDS: List<Int> = listOf(9, 12, 16)

        /** The card count played for a chosen [cards] at a table of [players]. */
        fun cardsFor(cards: Int, players: Int): Int = when {
            cards !in CARDS -> DEFAULT_CARDS
            cards == 9 && players > MAX_PLAYERS_NINE -> DEFAULT_CARDS
            else -> cards
        }
    }
}

/**
 * Remembers only cards that were shown on the table, and forgets on purpose: each time it needs
 * a card it has seen, [Level.recall] is the chance that it still knows the place.
 */
class UrutBot(val level: Level) : Bot<UrutState, UrutMove> {
    enum class Level(val recall: Double) { EASY(0.80), NORMAL(0.90), HARD(0.97) }

    constructor() : this(Level.NORMAL)

    override fun chooseMove(state: UrutState, seat: Int, random: Random): UrutMove =
        if (state.opening) UrutMove.roll() else UrutMove.open(pick(state, random))

    internal fun pick(state: UrutState, random: Random): Int {
        val closed = state.numbers.indices.filter { it !in state.open }
        val known = closed.firstOrNull { it in state.seen && state.numbers[it] == state.target }
        val remembers = random.nextDouble() < level.recall
        if (remembers && known != null) return known
        // Not seen yet: a card nobody has seen. Forgotten: any closed card.
        val unseen = closed.filter { it !in state.seen }
        return (if (remembers && unseen.isNotEmpty()) unseen else closed).random(random)
    }
}
