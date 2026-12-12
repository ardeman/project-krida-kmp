package com.ardeman.krida.core.progress

/**
 * XP, levels and star amounts for phase 2. Pure numbers; platforms store and draw.
 * See docs/mockups/stars.md.
 */
object Progression {
    const val FINISH_XP = 10
    const val WIN_XP_EXTRA = 15
    const val WIN_STARS = 5
    const val MISSION_STARS = 10
    const val STREAK_DAY_STARS = 2
    const val STREAK_WEEK_STARS = 15
    const val ACHIEVEMENT_STARS = 20
    /** Stars for one voluntary rewarded ad. Not granted unless the ad actually plays. */
    const val AD_STARS = 10
    /** How many voluntary star ads a player can finish in one local day. */
    const val AD_PER_DAY = 3
    const val STREAK_LENGTH = 7

    /** XP needed to go from [level] to [level] + 1 (`80 + 20×level`). Level starts at 1. */
    fun xpToNext(level: Int): Int {
        val n = if (level < 1) 1 else level
        return 80 + 20 * n
    }

    /** Total XP required to *reach* [level] from level 1 (level 1 needs 0). */
    fun xpForLevel(level: Int): Int {
        if (level <= 1) return 0
        var sum = 0
        for (n in 1 until level) sum += xpToNext(n)
        return sum
    }

    data class LevelInfo(val level: Int, val into: Int, val need: Int)

    /** Level, XP into that level, and XP needed for the next. */
    fun levelInfo(totalXp: Int): LevelInfo {
        var xp = if (totalXp < 0) 0 else totalXp
        var level = 1
        while (true) {
            val need = xpToNext(level)
            if (xp < need) return LevelInfo(level, xp, need)
            xp -= need
            level += 1
            if (level > 10_000) return LevelInfo(level, 0, xpToNext(level))
        }
    }

    /** XP and win-stars for one finished game. Missions / achievements are separate. */
    fun finishReward(won: Boolean): Pair<Int, Int> {
        val xp = FINISH_XP + if (won) WIN_XP_EXTRA else 0
        val stars = if (won) WIN_STARS else 0
        return xp to stars
    }
}
