package com.ardeman.krida.progress

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.progress.ProgressDelta
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.ProgressEvent
import com.ardeman.krida.core.progress.ProgressState
import com.ardeman.krida.core.progress.Progression
import com.ardeman.krida.online.InstallReport
import java.time.LocalDate
import java.util.UUID

/**
 * Local stars / XP / missions store. Guests stay on device; for signed-in players every
 * reward also goes through [StarSync], and the relay's balance is final.
 */
object Progress {
    private const val PREFS = "progress"
    private const val KEY = "snapshot"

    private lateinit var app: Context

    var state by mutableStateOf(ProgressState())
        private set

    /** Last finish grant on the result card (for Double stars). Cleared with the card. */
    var lastCardStars by mutableStateOf(0)
        private set

    fun init(context: Context) {
        app = context.applicationContext
        val raw = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        state = raw?.let { ProgressEngine.decode(it) } ?: ProgressState()
        openToday()
    }

    fun dayKey(): String = LocalDate.now().toString()

    fun openToday() {
        val day = dayKey()
        val delta = ProgressEngine.apply(state, ProgressEvent.AppOpened(day), day)
        commit(delta.state)
        StarSync.grant("streak:$day", delta)
    }

    fun finish(gameId: String, mySeat: Int?, won: Boolean, online: Boolean): ProgressDelta? {
        if (mySeat == null) return null
        val day = dayKey()
        val delta = ProgressEngine.apply(
            state,
            ProgressEvent.Finished(gameId, won, online),
            day,
        )
        lastCardStars = delta.starsGained
        commit(delta.state)
        StarSync.grant("finish:$gameId:${UUID.randomUUID()}", delta)
        InstallReport.sync()
        return delta
    }

    fun rolledSix(count: Int = 1) {
        val day = dayKey()
        commit(ProgressEngine.apply(state, ProgressEvent.RolledSix(count), day).state)
    }

    fun clearedLines(count: Int = 1) {
        val day = dayKey()
        commit(ProgressEngine.apply(state, ProgressEvent.ClearedLines(count), day).state)
    }

    fun captured(count: Int = 1) {
        val day = dayKey()
        commit(ProgressEngine.apply(state, ProgressEvent.Captured(count), day).state)
    }

    fun claimMission(id: String): ProgressDelta {
        val day = dayKey()
        val delta = ProgressEngine.claimMission(state, id, day)
        commit(delta.state)
        if (delta.starsGained > 0) StarSync.grant("claim:$id:$day", delta)
        return delta
    }

    /** After a voluntary rewarded ad has played. Null when today's cap is used. */
    fun watchAd(): ProgressDelta? {
        val day = dayKey()
        val delta = ProgressEngine.watchAd(state, day) ?: return null
        commit(delta.state)
        StarSync.grant("ad:$day:${delta.state.dayAdStars}", delta)
        return delta
    }

    fun doubleStars(): ProgressDelta? {
        val amount = lastCardStars
        if (amount <= 0) return null
        val delta = ProgressEngine.doubleStars(state, amount)
        lastCardStars = 0
        commit(delta.state)
        StarSync.grant("double:${UUID.randomUUID()}", delta)
        return delta
    }

    fun clearCardGrant() {
        lastCardStars = 0
    }

    fun levelInfo() = Progression.levelInfo(state.totalXp)

    /** Spends stars for a cosmetic buy. False when the balance is too low. */
    fun spendStars(amount: Int): Boolean {
        val next = ProgressEngine.spendStars(state, amount) ?: return false
        commit(next)
        return true
    }

    /** [StarSync] took in the relay's numbers. */
    internal fun replace(next: ProgressState) = commit(next)

    private fun commit(next: ProgressState) {
        state = ProgressEngine.ensureDay(next, dayKey())
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, ProgressEngine.encode(state))
            .apply()
    }
}
