package com.ardeman.krida.core.progress

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Device (and relay) snapshot for stars / XP / missions. Platforms serialise this; the
 * engine is pure and applies [ProgressEvent]s.
 */
@Serializable
data class ProgressState(
    val totalXp: Int = 0,
    val stars: Int = 0,
    /** Current streak day 0..7 (0 = none). Day 7 awards the week bonus then resets to 1 next open. */
    val streak: Int = 0,
    /** Last local day (`yyyy-MM-dd`) that counted toward the streak. */
    val streakDayKey: String = "",
    /** Mission day key; when it changes, missions and day counters reset. */
    val dayKey: String = "",
    val missionIds: List<String> = emptyList(),
    /** Progress count per mission id. */
    val missionCounts: Map<String, Int> = emptyMap(),
    val missionClaimed: Set<String> = emptySet(),
    val achievements: Set<String> = emptySet(),
    val lifetimeWins: Map<String, Int> = emptyMap(),
    // Separate outcome counts keep old wins without inventing historical match totals.
    val matchCounts: Map<String, Int> = emptyMap(),
    val lifetimePlayed: Set<String> = emptySet(),
    val dayFinished: Int = 0,
    val dayWins: Int = 0,
    val dayWinsByGame: Map<String, Int> = emptyMap(),
    val daySixes: Int = 0,
    val dayClears: Int = 0,
    val dayCaptures: Int = 0,
    val dayOnlineFinished: Int = 0,
    /** Voluntary "watch an ad for stars" finishes today. Resets with the mission day. */
    val dayAdStars: Int = 0,
    /** True once the player has completed a 7-day streak (achievement). */
    val hadStreak7: Boolean = false,
)

/** What happened in a game or on the menu. */
sealed class ProgressEvent {
    /** Local "you" finished a game. [won] is team-aware for werewolf / gaple partners. */
    data class Finished(val gameId: String, val won: Boolean, val online: Boolean) : ProgressEvent()
    data class RolledSix(val count: Int = 1) : ProgressEvent() {
        constructor() : this(1)
    }
    data class ClearedLines(val count: Int = 1) : ProgressEvent() {
        constructor() : this(1)
    }
    data class Captured(val count: Int = 1) : ProgressEvent() {
        constructor() : this(1)
    }
    /** Reached the home menu on [dayKey]. */
    data class AppOpened(val dayKey: String) : ProgressEvent()
}

data class ProgressDelta(
    val state: ProgressState,
    val xpGained: Int = 0,
    val starsGained: Int = 0,
    /** New level after this apply, if the XP crossed a boundary. */
    val leveledUpTo: Int? = null,
    val missionsReady: List<String> = emptyList(),
    val newAchievements: List<String> = emptyList(),
    val streakStars: Int = 0,
)

/**
 * Pure progression rules. Call [ensureDay] before reading missions; [apply] for events;
 * [claimMission] when the player taps Claim.
 */
object ProgressEngine {
    fun empty(): ProgressState = ProgressState()

    fun eventFinished(gameId: String, won: Boolean, online: Boolean): ProgressEvent =
        ProgressEvent.Finished(gameId, won, online)

    fun eventRolledSix(count: Int): ProgressEvent = ProgressEvent.RolledSix(count)

    fun eventClearedLines(count: Int): ProgressEvent = ProgressEvent.ClearedLines(count)

    fun eventCaptured(count: Int): ProgressEvent = ProgressEvent.Captured(count)

    fun eventAppOpened(dayKey: String): ProgressEvent = ProgressEvent.AppOpened(dayKey)

    fun ensureDay(state: ProgressState, dayKey: String): ProgressState {
        if (state.dayKey == dayKey && state.missionIds.size == 3) return state
        return state.copy(
            dayKey = dayKey,
            missionIds = Missions.pick(dayKey),
            missionCounts = emptyMap(),
            missionClaimed = emptySet(),
            dayFinished = 0,
            dayWins = 0,
            dayWinsByGame = emptyMap(),
            daySixes = 0,
            dayClears = 0,
            dayCaptures = 0,
            dayOnlineFinished = 0,
            dayAdStars = 0,
        )
    }

    fun apply(state: ProgressState, event: ProgressEvent, dayKey: String): ProgressDelta {
        var s = ensureDay(state, dayKey)
        return when (event) {
            is ProgressEvent.AppOpened -> openApp(s, event.dayKey)
            is ProgressEvent.Finished -> finish(s, event)
            is ProgressEvent.RolledSix -> bump(s, sixes = event.count)
            is ProgressEvent.ClearedLines -> bump(s, clears = event.count)
            is ProgressEvent.Captured -> bump(s, captures = event.count)
        }
    }

    fun claimMission(state: ProgressState, missionId: String, dayKey: String): ProgressDelta {
        val s = ensureDay(state, dayKey)
        if (missionId !in s.missionIds) return ProgressDelta(s)
        if (missionId in s.missionClaimed) return ProgressDelta(s)
        val def = Missions.def(missionId) ?: return ProgressDelta(s)
        val count = s.missionCounts[missionId] ?: 0
        if (count < def.target) return ProgressDelta(s)
        val next = s.copy(
            stars = s.stars + Progression.MISSION_STARS,
            missionClaimed = s.missionClaimed + missionId,
        )
        return ProgressDelta(next, starsGained = Progression.MISSION_STARS)
    }

    /**
     * Doubles [starsGained] from a finish card (win + any achievement stars that landed
     * with it). Missions claimed separately are not part of the card grant.
     */
    /**
     * One voluntary rewarded-ad grant. Null when today's cap is already used.
     * Call only after the ad has actually played.
     */
    fun watchAd(state: ProgressState, dayKey: String): ProgressDelta? {
        val s = ensureDay(state, dayKey)
        if (s.dayAdStars >= Progression.AD_PER_DAY) return null
        val next = s.copy(
            stars = s.stars + Progression.AD_STARS,
            dayAdStars = s.dayAdStars + 1,
        )
        return ProgressDelta(next, starsGained = Progression.AD_STARS)
    }

    fun doubleStars(state: ProgressState, starsFromCard: Int): ProgressDelta {
        if (starsFromCard <= 0) return ProgressDelta(state)
        return ProgressDelta(
            state.copy(stars = state.stars + starsFromCard),
            starsGained = starsFromCard,
        )
    }

    /** Spends [amount] stars for a cosmetic buy. Null when the balance would go negative. */
    fun spendStars(state: ProgressState, amount: Int): ProgressState? {
        if (amount <= 0) return state
        if (state.stars < amount) return null
        return state.copy(stars = state.stars - amount)
    }

    /** Sets the star balance (relay cosmetics buy). Clamps at 0. */
    fun withStars(state: ProgressState, stars: Int): ProgressState =
        state.copy(stars = stars.coerceAtLeast(0))

    /** Max-merge for first sign-in / reinstall. Prefers [remote] day if day keys differ. */
    fun merge(local: ProgressState, remote: ProgressState): ProgressState {
        val dayKey = if (local.dayKey >= remote.dayKey) local.dayKey else remote.dayKey
        val primary = if (local.dayKey >= remote.dayKey) local else remote
        val secondary = if (primary === local) remote else local
        val missionIds = if (primary.missionIds.size == 3) primary.missionIds else Missions.pick(dayKey)
        fun maxMap(a: Map<String, Int>, b: Map<String, Int>): Map<String, Int> {
            val keys = a.keys + b.keys
            return keys.associateWith { k -> maxOf(a[k] ?: 0, b[k] ?: 0) }
        }
        val sameDay = local.dayKey == remote.dayKey && local.dayKey.isNotEmpty()
        return ProgressState(
            totalXp = maxOf(local.totalXp, remote.totalXp),
            stars = maxOf(local.stars, remote.stars),
            streak = maxOf(local.streak, remote.streak),
            streakDayKey = maxOf(local.streakDayKey, remote.streakDayKey),
            dayKey = dayKey,
            missionIds = missionIds,
            missionCounts = if (sameDay) maxMap(local.missionCounts, remote.missionCounts) else primary.missionCounts,
            missionClaimed = if (sameDay) local.missionClaimed + remote.missionClaimed else primary.missionClaimed,
            achievements = local.achievements + remote.achievements,
            lifetimeWins = maxMap(local.lifetimeWins, remote.lifetimeWins),
            matchCounts = maxMap(local.matchCounts, remote.matchCounts),
            lifetimePlayed = local.lifetimePlayed + remote.lifetimePlayed,
            dayFinished = if (sameDay) maxOf(local.dayFinished, remote.dayFinished) else primary.dayFinished,
            dayWins = if (sameDay) maxOf(local.dayWins, remote.dayWins) else primary.dayWins,
            dayWinsByGame = if (sameDay) maxMap(local.dayWinsByGame, remote.dayWinsByGame) else primary.dayWinsByGame,
            daySixes = if (sameDay) maxOf(local.daySixes, remote.daySixes) else primary.daySixes,
            dayClears = if (sameDay) maxOf(local.dayClears, remote.dayClears) else primary.dayClears,
            dayCaptures = if (sameDay) maxOf(local.dayCaptures, remote.dayCaptures) else primary.dayCaptures,
            dayOnlineFinished = if (sameDay) maxOf(local.dayOnlineFinished, remote.dayOnlineFinished) else primary.dayOnlineFinished,
            dayAdStars = if (sameDay) maxOf(local.dayAdStars, remote.dayAdStars) else primary.dayAdStars,
            hadStreak7 = local.hadStreak7 || remote.hadStreak7 || secondary.hadStreak7,
        )
    }

    private fun openApp(state: ProgressState, dayKey: String): ProgressDelta {
        var s = ensureDay(state, dayKey)
        if (s.streakDayKey == dayKey) return ProgressDelta(s)
        val yesterday = previousDay(dayKey)
        val continued = s.streakDayKey == yesterday && s.streak in 1..6
        val newStreak = when {
            continued && s.streak == 6 -> 7
            continued -> s.streak + 1
            else -> 1
        }
        var stars = Progression.STREAK_DAY_STARS
        var had7 = s.hadStreak7
        if (newStreak == 7) {
            stars = Progression.STREAK_WEEK_STARS
            had7 = true
        }
        s = s.copy(
            // Day 7 stays visible today; the next calendar day starts a new streak (1..6 only continue).
            streak = newStreak,
            streakDayKey = dayKey,
            stars = s.stars + stars,
            hadStreak7 = had7,
        )
        val ach = unlockAchievements(s)
        s = ach.first
        val achStars = ach.second.size * Progression.ACHIEVEMENT_STARS
        return ProgressDelta(
            s,
            starsGained = stars + achStars,
            newAchievements = ach.second,
            streakStars = stars,
        )
    }

    private fun finish(state: ProgressState, event: ProgressEvent.Finished): ProgressDelta {
        val (xpAdd, starAdd) = Progression.finishReward(event.won)
        val before = Progression.levelInfo(state.totalXp).level
        var s = state.copy(
            totalXp = state.totalXp + xpAdd,
            stars = state.stars + starAdd,
            dayFinished = state.dayFinished + 1,
            dayWins = state.dayWins + if (event.won) 1 else 0,
            dayWinsByGame = if (event.won) {
                state.dayWinsByGame + (event.gameId to (state.dayWinsByGame[event.gameId] ?: 0) + 1)
            } else state.dayWinsByGame,
            dayOnlineFinished = state.dayOnlineFinished + if (event.online) 1 else 0,
            matchCounts = state.matchCounts + (matchKey(event.gameId, event.online, event.won).let {
                it to (state.matchCounts[it] ?: 0) + 1
            }),
            lifetimePlayed = state.lifetimePlayed + event.gameId,
            lifetimeWins = if (event.won) {
                state.lifetimeWins + (event.gameId to (state.lifetimeWins[event.gameId] ?: 0) + 1)
            } else state.lifetimeWins,
        )
        s = refreshMissionCounts(s)
        val ready = s.missionIds.filter { id ->
            val def = Missions.def(id) ?: return@filter false
            (s.missionCounts[id] ?: 0) >= def.target && id !in s.missionClaimed
        }
        val ach = unlockAchievements(s)
        s = ach.first
        val after = Progression.levelInfo(s.totalXp).level
        val starFromAch = ach.second.size * Progression.ACHIEVEMENT_STARS
        return ProgressDelta(
            s,
            xpGained = xpAdd,
            starsGained = starAdd + starFromAch,
            leveledUpTo = if (after > before) after else null,
            missionsReady = ready,
            newAchievements = ach.second,
        )
    }

    private fun bump(
        state: ProgressState,
        sixes: Int = 0,
        clears: Int = 0,
        captures: Int = 0,
    ): ProgressDelta {
        var s = state.copy(
            daySixes = state.daySixes + sixes,
            dayClears = state.dayClears + clears,
            dayCaptures = state.dayCaptures + captures,
        )
        s = refreshMissionCounts(s)
        val ready = s.missionIds.filter { id ->
            val def = Missions.def(id) ?: return@filter false
            (s.missionCounts[id] ?: 0) >= def.target && id !in s.missionClaimed
        }
        return ProgressDelta(s, missionsReady = ready)
    }

    private fun refreshMissionCounts(state: ProgressState): ProgressState {
        val counts = state.missionIds.associateWith { id ->
            val def = Missions.def(id) ?: return@associateWith 0
            when (def.kind) {
                Missions.Kind.PLAY_ANY -> state.dayFinished
                Missions.Kind.WIN_ANY -> state.dayWins
                Missions.Kind.WIN_GAME -> state.dayWinsByGame[def.gameId] ?: 0
                Missions.Kind.ROLL_SIX -> state.daySixes
                Missions.Kind.CLEAR_LINE -> state.dayClears
                Missions.Kind.CAPTURE -> state.dayCaptures
                Missions.Kind.PLAY_ONLINE -> state.dayOnlineFinished
            }.coerceAtMost(def.target)
        }
        return state.copy(missionCounts = counts)
    }

    private fun unlockAchievements(state: ProgressState): Pair<ProgressState, List<String>> {
        val neu = mutableListOf<String>()
        var stars = state.stars
        val have = state.achievements.toMutableSet()
        for (def in Achievements.ALL) {
            if (def.id in have) continue
            val ok = when (def.kind) {
                Achievements.Kind.FIRST_WIN -> (state.lifetimeWins[def.gameId] ?: 0) >= 1
                Achievements.Kind.WINS_10 -> (state.lifetimeWins[def.gameId] ?: 0) >= 10
                Achievements.Kind.PLAY_ALL -> Achievements.gameIds.all { it in state.lifetimePlayed }
                Achievements.Kind.STREAK_7 -> state.hadStreak7 || state.streak >= 7
            }
            if (ok) {
                have += def.id
                neu += def.id
                stars += Progression.ACHIEVEMENT_STARS
            }
        }
        return state.copy(achievements = have, stars = stars) to neu
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(state: ProgressState): String = json.encodeToString(state)

    fun decode(raw: String): ProgressState? = try {
        json.decodeFromString(ProgressState.serializer(), raw)
    } catch (_: Exception) {
        null
    }

    /** Plain helpers for Swift (maps/sets bridge awkwardly). */
    fun missionIds(state: ProgressState): List<String> = state.missionIds

    fun missionCount(state: ProgressState, id: String): Int = state.missionCounts[id] ?: 0

    fun missionClaimed(state: ProgressState, id: String): Boolean = id in state.missionClaimed

    fun hasAchievement(state: ProgressState, id: String): Boolean = id in state.achievements

    private fun matchKey(game: String, online: Boolean, won: Boolean) =
        "$game:${if (online) "online" else "local"}:${if (won) "win" else "other"}"

    data class MatchStats(val played: Int, val wins: Int, val online: Int, val onlineWins: Int) {
        val local: Int get() = played - online
        val localWins: Int get() = wins - onlineWins
        val winRate: Int get() = if (played == 0) 0 else ((100L * wins + played / 2) / played).toInt()
    }

    fun matchStats(state: ProgressState, game: String): MatchStats {
        fun count(online: Boolean, won: Boolean) = state.matchCounts[matchKey(game, online, won)] ?: 0
        val onlineWins = count(true, true)
        val online = onlineWins + count(true, false)
        val localWins = count(false, true)
        return MatchStats(online + localWins + count(false, false), onlineWins + localWins, online, onlineWins)
    }

    /** Finished matches per game, online and local together, less those already in [before]. */
    fun matchesByGame(state: ProgressState, before: Map<String, Int> = emptyMap()): Map<String, Int> =
        state.matchCounts.entries.groupBy({ it.key.substringBefore(':') }, { it.value })
            .mapValues { (game, counts) -> counts.sum() - (before[game] ?: 0) }
            .filterValues { it > 0 }

    fun lifetimeWin(state: ProgressState, gameId: String): Int = state.lifetimeWins[gameId] ?: 0

    fun lifetimePlayedCount(state: ProgressState): Int = state.lifetimePlayed.size

    fun achievementIds(): List<String> = Achievements.ALL.map { it.id }

    /** Previous calendar day for `yyyy-MM-dd` (no timezone; digit math only). */
    fun previousDay(dayKey: String): String {
        val parts = dayKey.split("-")
        if (parts.size != 3) return ""
        val y = parts[0].toIntOrNull() ?: return ""
        val m = parts[1].toIntOrNull() ?: return ""
        val d = parts[2].toIntOrNull() ?: return ""
        val months = intArrayOf(0, 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        fun leap(yy: Int) = yy % 4 == 0 && (yy % 100 != 0 || yy % 400 == 0)
        if (leap(y)) months[2] = 29
        var dd = d - 1
        var mm = m
        var yy = y
        if (dd < 1) {
            mm -= 1
            if (mm < 1) {
                mm = 12
                yy -= 1
                months[2] = if (leap(yy)) 29 else 28
            }
            dd = months[mm]
        }
        return "${yy.toString().padStart(4, '0')}-${mm.toString().padStart(2, '0')}-${dd.toString().padStart(2, '0')}"
    }
}
