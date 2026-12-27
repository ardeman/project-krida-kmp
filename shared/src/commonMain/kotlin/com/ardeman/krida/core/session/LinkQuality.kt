package com.ardeman.krida.core.session

/**
 * Quiet 4-dot link cue on seat tiles in Nearby / Online games. Maps a measured round-trip
 * (protocol `ping`/`pong`) to how many dots light up. Unknown, local-only and bot seats stay
 * at 0 (dim). Thresholds favour a calm bar for typical BLE and relay latency.
 */
object LinkQuality {
    const val BARS: Int = 4

    /** Drop a stale sample after this long without a fresh pong. */
    const val STALE_MS: Long = 5_000L

    /** Online every ping is a billed relay message, so they go out this far apart. */
    const val RELAY_PING_MS: Long = 10_000L

    /** [STALE_MS] for online rooms: one lost ping does not dim the dots. */
    const val RELAY_STALE_MS: Long = 25_000L

    /** Whether to ping now. A clock that was set back pings again instead of waiting. */
    internal fun pingDue(relayed: Boolean, lastAt: Long?, now: Long): Boolean =
        !relayed || lastAt == null || now - lastAt !in 0 until RELAY_PING_MS

    internal fun staleMs(relayed: Boolean): Long = if (relayed) RELAY_STALE_MS else STALE_MS

    /** How many of the four dots to fill for [rttMs], or 0 when null / unknown. */
    fun barsFromRttMs(rttMs: Long?): Int {
        if (rttMs == null || rttMs < 0L) return 0
        return when {
            rttMs <= 100L -> 4
            rttMs <= 200L -> 3
            rttMs <= 400L -> 2
            rttMs <= 800L -> 1
            else -> 0
        }
    }
}
