package com.ardeman.krida.core.games

/**
 * Penyusup with people and computers on one phone: whose hands it is in, and the board anyone may
 * see. The word itself is only shown on request, from the seat's own view.
 */
object PenyusupPass {
    /** The person who uses the phone now, or -1 when it is nobody's. [people] in seat order. */
    fun holder(state: PenyusupState, people: List<Int>): Int = when (state.phase) {
        PenyusupPhase.CLUE, PenyusupPhase.GUESS ->
            StandardRules.penyusup.actingSeats(state).firstOrNull { it in people }
        PenyusupPhase.VOTE, PenyusupPhase.REVOTE -> people.firstOrNull { !state.hasVoted(it) }
        else -> null
    } ?: -1

    /** The person who looks at the word next, or -1 when everybody has. */
    fun looker(state: PenyusupState, people: List<Int>): Int =
        if (state.phase == PenyusupPhase.LOOK) people.firstOrNull { !state.isReady(it) } ?: -1 else -1

    /** [state] without the word, the impostor and the votes still being cast. */
    fun board(state: PenyusupState): PenyusupState {
        if (state.phase == PenyusupPhase.RESULT || state.phase == PenyusupPhase.FINISHED) return state
        return StandardRules.penyusup.viewFor(state, -1).copy(word = PenyusupState.HIDDEN)
    }
}

/** What one person sees while they hold the phone at night. */
data class WerewolfNightCard(
    val seat: Int,
    val role: String,
    /** False: nothing to do tonight, so the pick is only a cover ([targets] all the same). */
    val acts: Boolean,
    /** Seats that can be picked. */
    val targets: List<Int>,
    /** Living fellow wolves, and who each of the people among them already picked (-1: not yet). */
    val mates: List<Int>,
    val matePicks: List<Int>,
    val canHeal: Boolean,
    val canPoison: Boolean,
) {
    /** The witch may leave her potions; everybody else picks a player. */
    val needsPick: Boolean get() = role != WerewolfRole.WITCH || !acts
}

/** A kept night action, to be played when the last person is done. */
data class WerewolfKept(val seat: Int, val move: WerewolfMove)

/**
 * Werewolf with several people on one phone. At night every living person gets the phone in seat
 * order, with or without a night role, and what they pick is kept until the last one is done:
 * played at once, the dawn could come before the last villager had the phone and give them away.
 * Computers must wait for the same moment ([nightOpen]).
 */
class WerewolfPass(private val people: List<Int>) {
    private var day = 0
    private val done = mutableSetOf<Int>()
    private val kept = mutableListOf<WerewolfKept>()

    /** Forget everything: a new game at the same table. */
    fun reset() {
        day = 0
        done.clear()
        kept.clear()
    }

    private fun turnTo(state: WerewolfState) {
        if (state.day == day) return
        reset()
        day = state.day
    }

    /** The person whose turn it is with the phone at night, or -1. */
    fun nightSeat(state: WerewolfState): Int {
        if (state.phase != WerewolfPhase.NIGHT) return -1
        turnTo(state)
        return people.firstOrNull { state.alive[it] && it !in done } ?: -1
    }

    /** People still have to take their turn, so nobody else may act. */
    fun nightOpen(state: WerewolfState): Boolean = nightSeat(state) >= 0

    /** The person who acts in the open (votes, the Hunter's shot, a successor), or -1. */
    fun holder(state: WerewolfState): Int = when (state.phase) {
        WerewolfPhase.VOTE, WerewolfPhase.SHERIFF_ELECT, WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR ->
            WerewolfGame.actingSeats(state).firstOrNull { it in people }
        else -> null
    } ?: -1

    fun card(state: WerewolfState, seat: Int): WerewolfNightCard {
        turnTo(state)
        val role = state.roles[seat]
        val acts = seat in WerewolfGame.nightActors(state)
        val witch = acts && role == WerewolfRole.WITCH
        val mates = if (role == WerewolfRole.WEREWOLF) state.livingWolves() - seat else emptyList()
        return WerewolfNightCard(
            seat = seat,
            role = role,
            acts = acts,
            targets = if (role == WerewolfRole.DOCTOR) state.living() else state.living() - seat,
            mates = mates,
            matePicks = mates.map { mate -> kept.firstOrNull { it.seat == mate }?.move?.target ?: -1 },
            canHeal = witch && state.witchHealLeft,
            canPoison = witch && state.witchPoisonLeft,
        )
    }

    /** What the seer learns about [target]. */
    fun peek(state: WerewolfState, target: Int): String = state.roles[target]

    /**
     * [seat] is done for tonight with [target] (-1: none) and, for the witch, [heal]. Returns the
     * kept moves to play now, in seat order: empty while other people still have to take a turn.
     */
    fun finish(state: WerewolfState, seat: Int, target: Int, heal: Boolean): List<WerewolfKept> {
        if (seat != nightSeat(state)) return emptyList()
        val card = card(state, seat)
        if (card.acts) {
            val move = if (card.role == WerewolfRole.WITCH) {
                WerewolfMove(
                    target = if (card.canPoison && target in card.targets) target else -1,
                    witchHeal = heal && card.canHeal,
                    done = true,
                )
            } else {
                WerewolfMove(target = target)
            }
            kept += WerewolfKept(seat, move)
        }
        done += seat
        return if (nightOpen(state)) emptyList() else kept.toList()
    }

    /** [state] as anyone may see it: no roles of the living, and who voted but not for whom. */
    fun board(state: WerewolfState): WerewolfState {
        val view = WerewolfGame.viewFor(state, -1)
        return if (WerewolfGame.isFinished(state)) view else view.copy(votes = state.votes.map { if (it == null) null else -1 })
    }
}
