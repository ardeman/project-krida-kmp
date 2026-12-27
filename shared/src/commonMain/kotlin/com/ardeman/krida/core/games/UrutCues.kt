package com.ardeman.krida.core.games

import kotlin.math.pow

/** A sound in Urut Angka. Each app maps these to its own files. */
enum class UrutCue {
    /** A card turns over. */
    FLIP,
    /** The right card; play it at [UrutCues.pitch]. */
    RIGHT,
    WRONG,
    TIME_UP,
    HINT,
    /** This player's turn, with the narrator's line. */
    TURN,
    WIN,
    LOSE,
}

object UrutCues {
    /**
     * Wait before the narrator says a card is wrong: the card has turned over by then, and the
     * line still ends before the cards close ([com.ardeman.krida.core.protocol.Krida.URUT_SHOW_MS]).
     */
    const val WRONG_SAY_MS: Long = 350L

    private val STEPS = intArrayOf(0, 2, 4, 7, 9)

    /** Playback rate for finding [number]: one step up a five-note scale each, within an octave. */
    fun pitch(number: Int, cards: Int): Float {
        // Sixteen cards would climb out of the range players support, so the scale starts lower.
        val low = if (cards > 12) -12 else -7
        val i = (number - 1).coerceAtLeast(0)
        val semitones = (low + 12 * (i / STEPS.size) + STEPS[i % STEPS.size]).coerceAtMost(12)
        return 2.0.pow(semitones / 12.0).toFloat()
    }

    /**
     * What sounds when [before] becomes [after]. [mine] tells whether a person at this device
     * plays a seat.
     */
    fun between(before: UrutState, after: UrutState, mine: (Int) -> Boolean): List<UrutCue> = buildList {
        if (after.finished) {
            if (before.finished) return@buildList
            add(UrutCue.FLIP)
            add(UrutCue.RIGHT)
            add(if (mine(after.winner ?: -1)) UrutCue.WIN else UrutCue.LOSE)
            return@buildList
        }
        when {
            after.opening -> return@buildList
            after.phase == UrutPhase.MISS && before.phase == UrutPhase.PLAY ->
                if (after.shown == null) add(UrutCue.TIME_UP) else { add(UrutCue.FLIP); add(UrutCue.WRONG) }
            after.phase == UrutPhase.HINT && before.phase != UrutPhase.HINT -> add(UrutCue.HINT)
            after.phase == UrutPhase.PLAY && after.open.size > before.open.size -> { add(UrutCue.FLIP); add(UrutCue.RIGHT) }
        }
        if (after.phase == UrutPhase.PLAY && before.phase != UrutPhase.PLAY && mine(after.turn)) add(UrutCue.TURN)
    }
}
