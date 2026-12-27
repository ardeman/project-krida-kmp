package com.ardeman.krida.core

import com.ardeman.krida.core.progress.Achievements
import com.ardeman.krida.core.progress.Missions
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.ProgressEvent
import com.ardeman.krida.core.progress.ProgressState
import com.ardeman.krida.core.progress.Progression
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressionTest {
    @Test
    fun xpCurve() {
        assertEquals(100, Progression.xpToNext(1))
        assertEquals(120, Progression.xpToNext(2))
        assertEquals(0, Progression.xpForLevel(1))
        assertEquals(100, Progression.xpForLevel(2))
        val info = Progression.levelInfo(100)
        assertEquals(2, info.level)
        assertEquals(0, info.into)
        assertEquals(120, info.need)
        assertEquals(25 to 5, Progression.finishReward(won = true))
        assertEquals(10 to 0, Progression.finishReward(won = false))
    }

    @Test
    fun missionsPickThreeStable() {
        val a = Missions.pick("2026-12-12")
        val b = Missions.pick("2026-12-12")
        assertEquals(3, a.size)
        assertEquals(a, b)
        val winGames = a.mapNotNull { Missions.def(it) }.count { it.kind == Missions.Kind.WIN_GAME }
        assertTrue(winGames <= 1)
    }

    @Test
    fun finishWinGrantsXpStarsAndMission() {
        var s = ProgressEngine.ensureDay(ProgressState(), "2026-12-12")
        // Force a known mission set.
        s = s.copy(missionIds = listOf("win_any_1", "play_any_1", "roll_six_3"))
        val d = ProgressEngine.apply(s, ProgressEvent.Finished("congklak", won = true, online = false), "2026-12-12")
        assertEquals(25, d.xpGained)
        assertEquals(5 + Progression.ACHIEVEMENT_STARS, d.starsGained) // win + first_congklak
        assertTrue("first_congklak" in d.newAchievements)
        assertTrue("win_any_1" in d.missionsReady)
        assertTrue("play_any_1" in d.missionsReady)
        val claimed = ProgressEngine.claimMission(d.state, "win_any_1", "2026-12-12")
        assertEquals(Progression.MISSION_STARS, claimed.starsGained)
        assertTrue("win_any_1" in claimed.state.missionClaimed)
    }

    @Test
    fun streakSevenThenResets() {
        var s = ProgressState()
        val days = listOf(
            "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04",
            "2026-12-05", "2026-12-06", "2026-12-07",
        )
        var last = ProgressEngine.apply(s, ProgressEvent.AppOpened(days[0]), days[0])
        assertEquals(1, last.state.streak)
        assertEquals(Progression.STREAK_DAY_STARS, last.streakStars)
        for (i in 1 until 6) {
            last = ProgressEngine.apply(last.state, ProgressEvent.AppOpened(days[i]), days[i])
            assertEquals(i + 1, last.state.streak)
            assertEquals(Progression.STREAK_DAY_STARS, last.streakStars)
        }
        last = ProgressEngine.apply(last.state, ProgressEvent.AppOpened(days[6]), days[6])
        assertEquals(7, last.state.streak)
        assertEquals(Progression.STREAK_WEEK_STARS, last.streakStars)
        assertTrue(last.state.hadStreak7)
        assertTrue("streak_7" in last.newAchievements || "streak_7" in last.state.achievements)
        val next = ProgressEngine.apply(last.state, ProgressEvent.AppOpened("2026-12-08"), "2026-12-08")
        assertEquals(1, next.state.streak)
    }

    @Test
    fun previousDay() {
        assertEquals("2026-12-11", ProgressEngine.previousDay("2026-12-12"))
        assertEquals("2025-12-31", ProgressEngine.previousDay("2026-01-01"))
        assertEquals("2024-02-29", ProgressEngine.previousDay("2024-03-01"))
    }

    @Test
    fun mergeTakesMax() {
        val a = ProgressState(totalXp = 50, stars = 10, achievements = setOf("first_congklak"))
        val b = ProgressState(totalXp = 80, stars = 3, achievements = setOf("first_ludo"), lifetimeWins = mapOf("ludo" to 2))
        val m = ProgressEngine.merge(a, b)
        assertEquals(80, m.totalXp)
        assertEquals(10, m.stars)
        assertEquals(setOf("first_congklak", "first_ludo"), m.achievements)
        assertEquals(2, m.lifetimeWins["ludo"])
    }

    @Test
    fun watchAdCapsPerDay() {
        var s = ProgressState(stars = 0, dayKey = "2026-12-12", missionIds = listOf("a", "b", "c"))
        repeat(Progression.AD_PER_DAY) {
            val delta = ProgressEngine.watchAd(s, "2026-12-12")
            assertNotNull(delta)
            s = delta.state
        }
        assertEquals(Progression.AD_STARS * Progression.AD_PER_DAY, s.stars)
        assertEquals(Progression.AD_PER_DAY, s.dayAdStars)
        assertNull(ProgressEngine.watchAd(s, "2026-12-12"))
        val next = ProgressEngine.watchAd(s, "2026-12-13")
        assertNotNull(next)
        assertEquals(1, next.state.dayAdStars)
    }

    @Test
    fun doubleStars() {
        val s = ProgressState(stars = 10)
        val d = ProgressEngine.doubleStars(s, 15)
        assertEquals(25, d.state.stars)
        assertEquals(15, d.starsGained)
    }

    @Test
    fun achievementCatalogSize() {
        // 10 first + 10 wins10 + play_all + streak_7
        assertEquals(22, Achievements.ALL.size)
    }

    @Test
    fun matchesByGameLeavesOutTheOnesBefore() {
        var state = ProgressEngine.empty()
        for ((game, won, online) in listOf(Triple("ludo", true, false), Triple("ludo", false, true), Triple("balok", false, false))) {
            state = ProgressEngine.apply(state, ProgressEvent.Finished(game, won, online), "2026-12-27").state
        }
        assertEquals(mapOf("ludo" to 2, "balok" to 1), ProgressEngine.matchesByGame(state))
        assertEquals(mapOf("ludo" to 1), ProgressEngine.matchesByGame(state, mapOf("ludo" to 1, "balok" to 1)))
    }
}
