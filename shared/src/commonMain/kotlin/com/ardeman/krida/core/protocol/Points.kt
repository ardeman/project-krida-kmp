package com.ardeman.krida.core.protocol

/**
 * A tap on the board during a nearby or online game. [spot] is a place the game already
 * names (a card, a pit, a square, a seat); each app draws the sender's avatar there.
 * Older peers drop the unknown `point` type.
 */
object Points {
    /** Highest spot a host will fan out. Games use a small index inside that. */
    const val MAX_SPOT: Int = 255

    /** Minimum gap between two points from the same seat (host-enforced). */
    const val COOLDOWN_MS: Long = 400

    /** How long a received point stays on the board. */
    const val SHOW_MS: Long = 2_200

    /** At most this many points show at once; older ones drop first. */
    const val MAX_SHOWN: Int = 6

    fun valid(spot: Int): Boolean = spot in 0..MAX_SPOT
}
