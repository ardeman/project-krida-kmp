package com.ardeman.krida.core.games

import com.ardeman.krida.core.protocol.ClaimCatalog
import com.ardeman.krida.core.protocol.PenyusupClaims
import com.ardeman.krida.core.session.Bot
import com.ardeman.krida.core.session.ClaimRules
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.PrivateStateRules
import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/** Phase ids on [PenyusupState.phase]. */
object PenyusupPhase {
    /** Everyone looks at their word (or learns they are the impostor). */
    const val LOOK = "look"
    /** Seats give clue chips in turn. */
    const val CLUE = "clue"
    /** One phone passed around: clues are spoken, then the group accuses one seat. */
    const val TALK = "talk"
    const val VOTE = "vote"
    /** Second and last vote, only between [PenyusupState.candidates]. */
    const val REVOTE = "revote"
    /** The caught impostor's last chance to name the word. */
    const val GUESS = "guess"
    /** Round result, before the next round. The last round goes straight to [FINISHED]. */
    const val RESULT = "result"
    const val FINISHED = "finished"
}

@Serializable
data class PenyusupGiven(val seat: Int, val clue: Int)

@Serializable
data class PenyusupState(
    val players: Int,
    /** [PenyusupPack.id] of this round's category. */
    val pack: String,
    /** Secret word index, or [HIDDEN] in the impostor's view until the round ends. */
    val word: Int,
    /** Impostor seat, or [HIDDEN] in other views until the impostor is caught or escapes. */
    val impostor: Int,
    /** Seat that gives the first clue this round. */
    val starter: Int,
    val round: Int = 1,
    val phase: String = PenyusupPhase.LOOK,
    /** Clues in the order they were given. */
    val clues: List<PenyusupGiven> = emptyList(),
    /** Seats done looking, or ready for the next round. */
    val ready: List<Boolean> = emptyList(),
    /** Per seat: null not voted, [ABSTAIN], [VOTE_HIDDEN] (voted, in others' views) or a seat. */
    val votes: List<Int?> = emptyList(),
    /** Tied seats in a second vote. */
    val candidates: List<Int> = emptyList(),
    /** Whether the impostor was caught this round; null until decided. */
    val caught: Boolean? = null,
    /** Word the caught impostor named, [ABSTAIN] for none; null until then. */
    val guess: Int? = null,
    val scores: List<Int> = emptyList(),
    /** Points each seat got this round. */
    val gained: List<Int> = emptyList(),
    /** Packs played so far, this round's included. */
    val played: List<String> = emptyList(),
    /** True when one phone is passed around and clues are spoken. */
    val spoken: Boolean = false,
) {
    val cluesPerSeat: Int get() = if (players <= 4) 2 else 1

    fun usedClues(): List<Int> = clues.map { it.clue }

    fun cluesOf(seat: Int): List<Int> = clues.filter { it.seat == seat }.map { it.clue }

    fun isReady(seat: Int): Boolean = ready.getOrElse(seat) { false }

    fun hasVoted(seat: Int): Boolean = votes.getOrNull(seat) != null

    /** Seats with the most points; several share the win on equal points. */
    fun leaders(): List<Int> {
        val best = scores.maxOrNull() ?: return emptyList()
        return scores.indices.filter { scores[it] == best }
    }

    companion object {
        const val HIDDEN: Int = -1
        const val ABSTAIN: Int = -1
        const val VOTE_HIDDEN: Int = -2
    }
}

/**
 * Intent for the current phase; exactly one field is set. [done] marks a seat ready while
 * looking and after a round; [advance] is the host's timer (seat 0) closing those phases for
 * everyone. [accuse] is the group's pick when one phone is passed around.
 */
@Serializable
data class PenyusupMove(
    val clue: Int? = null,
    val vote: Int? = null,
    val guess: Int? = null,
    val accuse: Int? = null,
    val done: Boolean = false,
    val advance: Boolean = false,
) {
    constructor() : this(null, null, null, null, false, false)
}

/**
 * Everyone but the impostor knows the secret word. See `docs/mockups/penyusup.md`.
 * [spoken] is the one-phone game: no clue chips and no per-seat votes, seat 0 moves for the
 * group. Rooms always play it off.
 */
class PenyusupRules(val spoken: Boolean) :
    GameRules<PenyusupState, PenyusupMove>,
    PrivateStateRules<PenyusupState, PenyusupMove>,
    ClaimRules {

    constructor() : this(false)

    override val id = "penyusup"
    override val minPlayers = 3
    override val maxPlayers = 8
    override val stateSerializer: KSerializer<PenyusupState> = PenyusupState.serializer()
    override val moveSerializer: KSerializer<PenyusupMove> = PenyusupMove.serializer()
    override val claims: ClaimCatalog get() = PenyusupClaims

    override fun initialState(players: Int, random: Random): PenyusupState {
        require(players in minPlayers..maxPlayers) { "penyusup is 3–8 players" }
        return deal(players, 1, random.nextInt(players), List(players) { 0 }, emptyList(), random)
    }

    private fun deal(
        players: Int,
        round: Int,
        starter: Int,
        scores: List<Int>,
        played: List<String>,
        random: Random,
    ): PenyusupState {
        val pack = PenyusupPacks.ALL.filter { it.id !in played }.random(random)
        return PenyusupState(
            players = players,
            pack = pack.id,
            word = random.nextInt(pack.words.size),
            impostor = random.nextInt(players),
            starter = starter,
            round = round,
            ready = List(players) { false },
            votes = List(players) { null },
            scores = scores,
            gained = List(players) { 0 },
            played = played + pack.id,
            spoken = spoken,
        )
    }

    override fun currentTurn(state: PenyusupState): Int = actingSeats(state).firstOrNull() ?: 0

    override fun actingSeats(state: PenyusupState): List<Int> = when (state.phase) {
        // Seat 0 stays in so the host timer can [PenyusupMove.advance].
        PenyusupPhase.LOOK, PenyusupPhase.RESULT ->
            ((0 until state.players).filter { !state.isReady(it) } + 0).distinct()
        PenyusupPhase.CLUE -> listOf((state.starter + state.clues.size) % state.players)
        PenyusupPhase.TALK -> listOf(0)
        PenyusupPhase.VOTE, PenyusupPhase.REVOTE ->
            (0 until state.players).filter { !state.hasVoted(it) }
        PenyusupPhase.GUESS -> listOf(if (state.spoken) 0 else state.impostor)
        else -> emptyList()
    }

    override fun validate(state: PenyusupState, seat: Int, move: PenyusupMove): String? {
        if (isFinished(state)) return "finished"
        if (seat !in actingSeats(state)) return "not_your_turn"
        return when (state.phase) {
            PenyusupPhase.LOOK, PenyusupPhase.RESULT -> when {
                move.advance && seat == 0 -> null
                move.done && !state.isReady(seat) -> null
                else -> "not_ready_move"
            }
            PenyusupPhase.CLUE -> {
                val clue = move.clue ?: return "need_clue"
                when (clue) {
                    !in 0 until PenyusupPacks.CLUES -> "bad_clue"
                    in state.usedClues() -> "clue_used"
                    else -> null
                }
            }
            PenyusupPhase.TALK -> {
                val target = move.accuse ?: return "need_target"
                if (target == PenyusupState.ABSTAIN || target in 0 until state.players) null else "bad_target"
            }
            PenyusupPhase.VOTE, PenyusupPhase.REVOTE -> {
                val target = move.vote ?: return "need_target"
                if (target == PenyusupState.ABSTAIN || target in voteTargets(state, seat)) null else "bad_target"
            }
            PenyusupPhase.GUESS -> {
                val word = move.guess ?: return "need_word"
                if (word == PenyusupState.ABSTAIN || word in 0 until PenyusupPacks.WORDS) null else "bad_word"
            }
            else -> "bad_phase"
        }
    }

    /** Seats [seat] may vote for now. */
    fun voteTargets(state: PenyusupState, seat: Int): List<Int> {
        val pool = if (state.phase == PenyusupPhase.REVOTE) state.candidates else (0 until state.players).toList()
        return pool.filter { it != seat }
    }

    override fun apply(state: PenyusupState, seat: Int, move: PenyusupMove, random: Random): PenyusupState =
        when (state.phase) {
            PenyusupPhase.LOOK -> markReady(state, seat, move) {
                it.copy(phase = if (it.spoken) PenyusupPhase.TALK else PenyusupPhase.CLUE)
            }
            PenyusupPhase.RESULT -> markReady(state, seat, move) {
                deal(it.players, it.round + 1, (it.starter + 1) % it.players, it.scores, it.played, random)
            }
            PenyusupPhase.CLUE -> {
                val next = state.copy(clues = state.clues + PenyusupGiven(seat, move.clue!!))
                if (next.clues.size == next.players * next.cluesPerSeat) next.copy(phase = PenyusupPhase.VOTE) else next
            }
            PenyusupPhase.TALK -> decide(state, move.accuse!!)
            PenyusupPhase.VOTE, PenyusupPhase.REVOTE -> applyVote(state, seat, move.vote!!)
            PenyusupPhase.GUESS -> applyGuess(state, move.guess!!)
            else -> state
        }

    private fun markReady(
        state: PenyusupState,
        seat: Int,
        move: PenyusupMove,
        next: (PenyusupState) -> PenyusupState,
    ): PenyusupState {
        val ready = List(state.players) { move.advance || it == seat || state.isReady(it) }
        val marked = state.copy(ready = ready)
        return if (ready.all { it }) next(marked) else marked
    }

    private fun applyVote(state: PenyusupState, seat: Int, target: Int): PenyusupState {
        val s = state.copy(votes = List(state.players) { if (it == seat) target else state.votes.getOrNull(it) })
        if (!(0 until s.players).all { s.hasVoted(it) }) return s
        val counts = s.votes.filterNotNull().filter { it >= 0 }.groupingBy { it }.eachCount()
        val top = counts.values.maxOrNull() ?: return decide(s, PenyusupState.ABSTAIN)
        val tied = counts.filter { it.value == top }.keys.sorted()
        return when {
            tied.size == 1 -> decide(s, tied.first())
            s.phase == PenyusupPhase.VOTE -> s.copy(
                phase = PenyusupPhase.REVOTE,
                candidates = tied,
                votes = List(s.players) { null },
            )
            else -> decide(s, PenyusupState.ABSTAIN)
        }
    }

    /** The group settled on [accused] ([PenyusupState.ABSTAIN]: on nobody). */
    private fun decide(state: PenyusupState, accused: Int): PenyusupState {
        if (accused != state.impostor) {
            return endRound(award(state.copy(caught = false)) { if (it == state.impostor) ESCAPE_POINTS else 0 })
        }
        return award(state.copy(caught = true, phase = PenyusupPhase.GUESS)) {
            val found = if (state.spoken) it != state.impostor else state.votes.getOrNull(it) == state.impostor
            if (found) FOUND_POINTS else 0
        }
    }

    private fun applyGuess(state: PenyusupState, word: Int): PenyusupState =
        endRound(
            award(state.copy(guess = word)) {
                if (it == state.impostor && word == state.word) GUESS_POINTS else 0
            },
        )

    private fun award(state: PenyusupState, points: (Int) -> Int): PenyusupState {
        val add = List(state.players) { points(it) }
        return state.copy(
            scores = List(state.players) { state.scores[it] + add[it] },
            gained = List(state.players) { state.gained[it] + add[it] },
        )
    }

    private fun endRound(state: PenyusupState): PenyusupState = state.copy(
        phase = if (state.round >= ROUNDS) PenyusupPhase.FINISHED else PenyusupPhase.RESULT,
        ready = List(state.players) { false },
    )

    override fun isFinished(state: PenyusupState): Boolean = state.phase == PenyusupPhase.FINISHED

    override fun viewFor(state: PenyusupState, seat: Int): PenyusupState {
        if (state.phase == PenyusupPhase.RESULT || state.phase == PenyusupPhase.FINISHED) return state
        val impostor = seat == state.impostor
        val voting = state.phase == PenyusupPhase.VOTE || state.phase == PenyusupPhase.REVOTE
        return state.copy(
            word = if (impostor) PenyusupState.HIDDEN else state.word,
            impostor = if (impostor || state.phase == PenyusupPhase.GUESS) state.impostor else PenyusupState.HIDDEN,
            votes = if (!voting) state.votes else state.votes.mapIndexed { i, v ->
                if (v == null || i == seat) v else PenyusupState.VOTE_HIDDEN
            },
        )
    }

    override fun viewMove(move: PenyusupMove, actor: Int, viewer: Int): PenyusupMove? =
        if (move.vote != null && actor != viewer) null else move

    /** What the host plays for [seat] when its timer runs out; null when nothing is due. */
    fun timeoutMove(state: PenyusupState, seat: Int, random: Random): PenyusupMove? {
        if (seat !in actingSeats(state)) return null
        return when (state.phase) {
            PenyusupPhase.LOOK, PenyusupPhase.RESULT -> if (state.isReady(seat)) null else PenyusupMove(done = true)
            PenyusupPhase.CLUE ->
                PenyusupMove(clue = (0 until PenyusupPacks.CLUES).filter { it !in state.usedClues() }.random(random))
            PenyusupPhase.VOTE, PenyusupPhase.REVOTE -> PenyusupMove(vote = PenyusupState.ABSTAIN)
            PenyusupPhase.GUESS -> PenyusupMove(guess = PenyusupState.ABSTAIN)
            else -> null // Spoken talk has no timer.
        }
    }

    companion object {
        const val ROUNDS: Int = 3
        const val FOUND_POINTS: Int = 1
        const val ESCAPE_POINTS: Int = 2
        const val GUESS_POINTS: Int = 1
    }
}

/** Plays from its own seat's view only, so it never uses the hidden word or impostor. */
class PenyusupBot(val level: Level) : Bot<PenyusupState, PenyusupMove> {
    enum class Level { EASY, NORMAL, HARD }

    constructor() : this(Level.NORMAL)

    private val rules = PenyusupRules()

    override fun chooseMove(state: PenyusupState, seat: Int, random: Random): PenyusupMove {
        val view = rules.viewFor(state, seat)
        return when (view.phase) {
            PenyusupPhase.CLUE -> PenyusupMove(clue = clue(view, seat, random))
            PenyusupPhase.VOTE, PenyusupPhase.REVOTE -> PenyusupMove(vote = suspect(view, seat, random))
            PenyusupPhase.GUESS -> PenyusupMove(guess = likelyWord(view, random))
            // Already ready: only seat 0 is asked again, and it may close the phase.
            else -> if (view.isReady(seat)) PenyusupMove(advance = true) else PenyusupMove(done = true)
        }
    }

    private fun clue(view: PenyusupState, seat: Int, random: Random): Int {
        val pack = PenyusupPacks.byId(view.pack)!!
        val left = pack.clues.indices.filter { it !in view.usedClues() }
        if (view.impostor == seat) {
            if (level == Level.EASY) return left.random(random)
            val weights = wordWeights(view)
            // The clue that fits the most likely words; chance breaks equal scores.
            return left.shuffled(random).maxByOrNull { c -> pack.clues[c].fits.sumOf { weights[it] } }!!
        }
        val honest = left.filter { pack.fits(it, view.word) }.ifEmpty { left }
        if (level != Level.HARD) return honest.random(random)
        // Broad clues give the impostor less to work with.
        return honest.shuffled(random).take(3).maxByOrNull { pack.clues[it].fits.size }!!
    }

    private fun suspect(view: PenyusupState, seat: Int, random: Random): Int {
        val targets = rules.voteTargets(view, seat)
        if (targets.isEmpty()) return PenyusupState.ABSTAIN
        val pack = PenyusupPacks.byId(view.pack)!!
        val word = if (view.word >= 0) view.word else likelyWord(view, random)
        val noise = when (level) {
            Level.EASY -> 6.0
            Level.NORMAL -> 1.5
            Level.HARD -> 0.5
        }
        return targets.maxByOrNull { target ->
            view.cluesOf(target).sumOf { c ->
                (if (pack.fits(c, word)) 0.0 else 3.0) + pack.clues[c].fits.size / PenyusupPacks.WORDS.toDouble()
            } + random.nextDouble() * noise
        }!!
    }

    private fun likelyWord(view: PenyusupState, random: Random): Int {
        val weights = wordWeights(view)
        if (level != Level.EASY) return weights.indices.shuffled(random).maxByOrNull { weights[it] }!!
        var pick = random.nextDouble() * weights.sum()
        for (i in weights.indices) {
            pick -= weights[i]
            if (pick <= 0) return i
        }
        return weights.lastIndex
    }

    /** How well each word fits the clues so far; a clue that doesn't fit may still be a bluff. */
    private fun wordWeights(view: PenyusupState): List<Double> {
        val pack = PenyusupPacks.byId(view.pack)!!
        return pack.words.indices.map { word ->
            view.usedClues().fold(1.0) { w, c -> if (pack.fits(c, word)) w else w * 0.1 }
        }
    }

    /**
     * Quick talk for [seat] while voting, or null to stay quiet this beat. The host app calls
     * this on a timer, apart from [chooseMove].
     */
    fun chooseClaim(state: PenyusupState, seat: Int, random: Random): Pair<String, Int?>? {
        if (state.phase != PenyusupPhase.VOTE || random.nextFloat() > 0.4f) return null
        val view = rules.viewFor(state, seat)
        val id = PenyusupClaims.ALL.random(random).id
        if (!PenyusupClaims.needsTarget(id)) return id to null
        val suspect = suspect(view, seat, random)
        if (id != "trust") return id to suspect
        return id to (rules.voteTargets(view, seat).filter { it != suspect }.randomOrNull(random) ?: return null)
    }
}
