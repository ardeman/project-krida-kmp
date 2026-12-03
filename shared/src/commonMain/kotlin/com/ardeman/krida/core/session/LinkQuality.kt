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
