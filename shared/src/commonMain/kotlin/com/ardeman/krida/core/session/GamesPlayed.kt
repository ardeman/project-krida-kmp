package com.ardeman.krida.core.session

/**
 * Every game a [HostSession] starts or restarts on this phone, for the "played" counter on
 * the home game cards. Only the host's session reports, so a game with several phones counts
 * once. The app sets [onStarted] once at launch and sends the counts to the relay.
 */
object GamesPlayed {
    /** Called with the game id ([GameRules.id]) on the session's thread. */
    var onStarted: ((String) -> Unit)? = null

    internal fun started(gameId: String) {
        onStarted?.invoke(gameId)
    }

    /**
     * A count shortened for a card: 950, 1.2k, 12k, 1.2M in English; 950, 1,2 rb, 12 rb,
     * 1,2 jt in Indonesian ([indonesian]).
     */
    fun compact(count: Long, indonesian: Boolean): String {
        fun short(n: Long, unit: Long, suffix: String): String {
            val tenths = n * 10 / unit
            val text = if (tenths < 100 && tenths % 10 != 0L) {
                "${tenths / 10}${if (indonesian) "," else "."}${tenths % 10}"
            } else {
                "${tenths / 10}"
            }
            return if (indonesian) "$text $suffix" else "$text$suffix"
        }
        return when {
            count < 1_000 -> "$count"
            count < 1_000_000 -> short(count, 1_000, if (indonesian) "rb" else "k")
            else -> short(count, 1_000_000, if (indonesian) "jt" else "M")
        }
    }
}
