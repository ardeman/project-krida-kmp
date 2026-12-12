package com.ardeman.krida.progress

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.ProgressDelta
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.ProgressEvent
import com.ardeman.krida.core.progress.ProgressState
import com.ardeman.krida.core.progress.Progression
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

/**
 * Local stars / XP / missions store. Guests stay on device; signed-in players sync with
 * the relay (max-merge on sign-in, then idempotent grants).
 */
object Progress {
    private const val PREFS = "progress"
    private const val KEY = "snapshot"
    private val JSON = "application/json".toMediaType()

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }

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
        pushGrant("finish:$gameId:${UUID.randomUUID()}", delta)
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
        if (delta.starsGained > 0) pushGrant("claim:$id:$day", delta)
        return delta
    }

    /** After a voluntary rewarded ad has played. Null when today's cap is used. */
    fun watchAd(): ProgressDelta? {
        val day = dayKey()
        val delta = ProgressEngine.watchAd(state, day) ?: return null
        commit(delta.state)
        pushGrant("ad:$day:${delta.state.dayAdStars}", delta)
        return delta
    }

    fun doubleStars(): ProgressDelta? {
        val amount = lastCardStars
        if (amount <= 0) return null
        val delta = ProgressEngine.doubleStars(state, amount)
        lastCardStars = 0
        commit(delta.state)
        pushGrant("double:${UUID.randomUUID()}", delta)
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

    /** Authoritative stars after a relay cosmetics buy (may be lower than a max-merge). */
    fun setStarsFromRelay(stars: Int) {
        if (stars < 0) return
        commit(state.copy(stars = stars))
    }

    /** After sign-in: pull remote, max-merge, upload. */
    fun syncWithAccount() {
        val token = Account.sessionToken ?: return
        val body = ProgressEngine.encode(state)
        val req = Request.Builder()
            .url("${Account.API}/v1/progress/sync")
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody(JSON))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                if (!response.isSuccessful) return
                val remote = ProgressEngine.decode(raw) ?: return
                main.post {
                    commit(ProgressEngine.merge(state, remote))
                }
            }
        })
    }

    private fun pushGrant(key: String, delta: ProgressDelta) {
        val token = Account.sessionToken ?: return
        if (delta.xpGained == 0 && delta.starsGained == 0) return
        val payload = """{"key":"$key","xp":${delta.xpGained},"stars":${delta.starsGained}}"""
        val req = Request.Builder()
            .url("${Account.API}/v1/progress/grant")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                if (!response.isSuccessful) return
                val remote = ProgressEngine.decode(raw) ?: return
                main.post { commit(ProgressEngine.merge(state, remote)) }
            }
        })
    }

    private fun commit(next: ProgressState) {
        state = ProgressEngine.ensureDay(next, dayKey())
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, ProgressEngine.encode(state))
            .apply()
    }
}
