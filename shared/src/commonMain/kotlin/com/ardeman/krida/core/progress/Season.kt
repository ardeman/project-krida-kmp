package com.ardeman.krida.core.progress

/**
 * Ranked seasons are UTC calendar quarters. Rating does not reset. At the first ranked
 * request of a new quarter the relay grants [FRAME] and [TITLE] to each account in the
 * global top [TOP] of any game, using ratings as they stand then.
 *
 * The same calendar lives in `relay/src/season.ts`. Keep the two in step.
 */
object Season {
    const val FRAME = "frame_season"
    const val TITLE = "title_top100"
    const val TOP = 100

    /** `2026-Q4` for a UTC instant. */
    fun key(epochMs: Long): String {
        val (year, month) = yearMonth(epochMs)
        return "$year-Q${(month - 1) / 3 + 1}"
    }

    /**
     * Whole days until the next quarter starts, rounding up. 0 once [epochMs] is at or
     * past that instant.
     */
    fun daysLeft(epochMs: Long): Int {
        val end = endsAt(epochMs)
        if (epochMs >= end) return 0
        val day = 86_400_000L
        return ((end - epochMs + day - 1) / day).toInt()
    }

    /** UTC midnight when the quarter that contains [epochMs] ends. */
    fun endsAt(epochMs: Long): Long {
        val (year, month) = yearMonth(epochMs)
        val nextMonth = ((month - 1) / 3 + 1) * 3 + 1
        return if (nextMonth > 12) epochMillis(year + 1, 1, 1) else epochMillis(year, nextMonth, 1)
    }

    private fun yearMonth(epochMs: Long): Pair<Int, Int> {
        val (year, month, _) = civil(floorDiv(epochMs, 86_400_000L))
        return year to month
    }

    /** Howard Hinnant's civil_from_days. [days] is the Unix epoch day. */
    private fun civil(days: Long): Triple<Int, Int, Int> {
        val z = days + 719_468L
        val era = if (z >= 0) z / 146_097 else (z - 146_096) / 146_097
        val doe = (z - era * 146_097).toInt()
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era.toInt() * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = mp + if (mp < 10) 3 else -9
        val year = y + if (month <= 2) 1 else 0
        return Triple(year, month, day)
    }

    /** UTC midnight for a civil date, via Howard Hinnant's days_from_civil. */
    private fun epochMillis(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = if (y >= 0) y / 400 else (y - 399) / 400
        val yoe = y - era * 400
        val mp = if (month > 2) month - 3 else month + 9
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return (era.toLong() * 146_097 + doe - 719_468) * 86_400_000L
    }

    private fun floorDiv(a: Long, b: Long): Long {
        val q = a / b
        val r = a % b
        return if (r != 0L && (a < 0L) != (b < 0L)) q - 1 else q
    }
}
