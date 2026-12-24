package com.ardeman.krida.core.games

/** A sound effect or a narrator line in Penyusup. Each app maps these to its own files. */
enum class PenyusupCue(val spoken: Boolean) {
    DEAL(false),
    TURN(false),
    CLUE(false),
    VOTE(false),
    UNMASK(false),
    ESCAPE(false),
    SAY_LOOK(true),
    SAY_CLUE(true),
    SAY_WHO(true),
    SAY_REVOTE(true),
    SAY_CAUGHT(true),
    SAY_ESCAPED(true),
    SAY_GUESS(true),
    SAY_WIN(true),
    SAY_LOSE(true),
}

/** [cue] plays [atMs] after the state arrived. */
data class PenyusupTimedCue(val cue: PenyusupCue, val atMs: Long)

/**
 * What to play when a new state arrives, the same on both platforms. The reveal waits for the
 * motion in [PenyusupMarketAnimator], so the sound never gives the result away early.
 */
object PenyusupCues {
    /** The mask pops, and the impostor vanishes, in the animator's beats. */
    private const val MASK_MS = 2_700L
    private const val VANISH_MS = 1_500L
    /** Room for a line before the next one, which would cut it off. */
    private const val LINE_MS = 2_000L

    /** The first state of a table: nothing came before it. */
    fun opening(state: PenyusupState): List<PenyusupTimedCue> =
        if (state.phase == PenyusupPhase.LOOK) look() else emptyList()

    /**
     * [me] is this phone's seat, −1 when one phone is passed around. [still] when the motions
     * are off (reduced motion, or skipped this match). In time order.
     */
    fun between(before: PenyusupState, after: PenyusupState, me: Int, still: Boolean): List<PenyusupTimedCue> = buildList {
        fun add(cue: PenyusupCue, at: Long = 0L) = add(PenyusupTimedCue(cue, at))
        val opened = after.phase != before.phase
        if (after.round != before.round || (opened && after.phase == PenyusupPhase.LOOK)) {
            addAll(look())
            return@buildList
        }
        var next = 300L
        val caught = after.caught
        if (caught != null && before.caught == null) {
            val at = if (still) 0L else if (caught) MASK_MS else VANISH_MS
            add(if (caught) PenyusupCue.UNMASK else PenyusupCue.ESCAPE, at)
            add(if (caught) PenyusupCue.SAY_CAUGHT else PenyusupCue.SAY_ESCAPED, at + 300L)
            next = at + 300L + LINE_MS
            if (after.phase == PenyusupPhase.GUESS && (me < 0 || me == after.impostor)) add(PenyusupCue.SAY_GUESS, next)
        } else if (after.votes.count { it != null } > before.votes.count { it != null }) {
            add(PenyusupCue.VOTE)
        } else if (after.clues.size > before.clues.size) {
            add(PenyusupCue.CLUE)
        }
        if (opened && after.phase == PenyusupPhase.FINISHED && me >= 0) {
            add(if (me in after.leaders()) PenyusupCue.SAY_WIN else PenyusupCue.SAY_LOSE, next)
        }
        when {
            opened && after.phase == PenyusupPhase.TALK -> add(PenyusupCue.SAY_CLUE)
            opened && after.phase == PenyusupPhase.VOTE -> add(PenyusupCue.SAY_WHO)
            opened && after.phase == PenyusupPhase.REVOTE -> {
                add(PenyusupCue.VOTE)
                add(PenyusupCue.SAY_REVOTE)
            }
            myClue(after, me) && !myClue(before, me) -> {
                add(PenyusupCue.TURN)
                add(PenyusupCue.SAY_CLUE, 300L)
            }
        }
    }

    private fun look() = listOf(PenyusupTimedCue(PenyusupCue.DEAL, 0L), PenyusupTimedCue(PenyusupCue.SAY_LOOK, 400L))

    private fun myClue(state: PenyusupState, me: Int) =
        me >= 0 && state.phase == PenyusupPhase.CLUE && me in StandardRules.penyusup.actingSeats(state)
}
