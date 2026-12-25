package com.ardeman.krida.core.games

/** A sound effect or a narrator line in Kata Berantai. Each app maps these to its own files. */
enum class KataCue {
    DEAL,
    TURN,
    LINK,
    LIFE,
    SAY_TURN,
    SAY_LIFE,
    SAY_OUT,
    /** Names the round's category, [KataState.category]. */
    SAY_CATEGORY,
    SAY_WIN,
    SAY_LOSE,
}

/** [cue] plays [atMs] after the state arrived. */
data class KataTimedCue(val cue: KataCue, val atMs: Long)

/** What to play when a new state arrives, the same on both platforms. */
object KataCues {
    /** Room for the missed-turn line before the next one, which would cut it off. */
    private const val AFTER_MISS_MS = 2_000L
    /** The longest category line runs a little past the intro. */
    private const val AFTER_INTRO_MS = 600L

    /** The first state of a table. A rejoin in the middle of a round stays quiet. */
    fun opening(state: KataState): List<KataTimedCue> =
        if (state.phase == KataPhase.INTRO) round() else emptyList()

    /** [me] is this phone's seat, −1 when one phone is passed around. In time order. */
    fun between(before: KataState, after: KataState, me: Int): List<KataTimedCue> = buildList {
        fun add(cue: KataCue, at: Long = 0L) = add(KataTimedCue(cue, at))
        val over = after.phase == KataPhase.FINISHED
        val wasOver = before.phase == KataPhase.FINISHED
        val myTurn = me >= 0 && after.phase == KataPhase.PLAY && after.turn == me
        when {
            over && wasOver -> Unit
            wasOver -> addAll(opening(after))
            over || after.round != before.round -> {
                val missed = after.ended == KataEnd.MISS
                if (missed) {
                    val lives = after.endedSeat?.let { after.lives.getOrNull(it) } ?: 0
                    add(KataCue.LIFE)
                    add(if (lives > 0) KataCue.SAY_LIFE else KataCue.SAY_OUT, 300L)
                }
                val next = if (missed) AFTER_MISS_MS else 300L
                if (!over) {
                    if (missed) add(KataCue.SAY_CATEGORY, next) else addAll(round())
                } else if (me >= 0) {
                    add(if (me in after.winners()) KataCue.SAY_WIN else KataCue.SAY_LOSE, next)
                }
            }
            after.chain.size > before.chain.size -> {
                add(KataCue.LINK)
                if (myTurn) {
                    add(KataCue.TURN, 200L)
                    add(KataCue.SAY_TURN, 400L)
                }
            }
            before.phase == KataPhase.INTRO && myTurn -> {
                add(KataCue.TURN)
                add(KataCue.SAY_TURN, AFTER_INTRO_MS)
            }
        }
    }

    private fun round() = listOf(KataTimedCue(KataCue.DEAL, 0L), KataTimedCue(KataCue.SAY_CATEGORY, 400L))
}
