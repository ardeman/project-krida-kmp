package com.ardeman.krida.online

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.account.UsageConsent
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.progress.Progress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.TimeZone
import java.util.UUID

/**
 * Tells the relay about a player without an account, for the owner's user list ("Players without
 * an account" in docs/protocol.md): a random id made here, the phone, and finished matches per
 * game. Signing in removes it from the relay. Same as iOS (`PlayOnline/InstallReport.swift`).
 */
object InstallReport {
    /**
     * On for the release after 1.0.25 (owner, 2026-12-31), which goes out with both stores' data
     * forms and the privacy pages updated (docs/signed-out-data.md). Off: no id is made, nobody is
     * asked and nothing is sent while signed out.
     */
    private const val SIGNED_OUT_REPORTS = true

    private const val PREFS = "install"
    private const val KEY_ID = "id"
    /** Matches from before the last sign-out; they belong to that account. */
    private const val KEY_BEFORE = "before"
    /** The answer where the player must be asked first; not set until then. */
    private const val KEY_CONSENT = "consent"
    /** With nothing new, the relay hears again only after this long. */
    private const val STEP_MS = 10 * 60_000L

    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }
    private var sending = false
    private var again = false
    private var told: Pair<Map<String, Int>, Long>? = null

    /** The phone is somewhere the player must agree first (EU, EEA, UK, Switzerland). */
    private var mustAsk = false
    /** null: not answered yet. */
    private var consent by mutableStateOf<Boolean?>(null)
    private var reopened by mutableStateOf(false)

    /** Settings offers a way to change the answer. */
    val canChange: Boolean get() = SIGNED_OUT_REPORTS && mustAsk && Account.user == null
    /** The question belongs on screen: unanswered, or opened again from Settings. */
    val asking: Boolean get() = canChange && (consent == null || reopened)

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        consent = if (prefs.contains(KEY_CONSENT)) prefs.getBoolean(KEY_CONSENT, false) else null
        val phone = context.getSystemService(TelephonyManager::class.java)
        // The phone's own region, not the language picked in the app.
        val region = Resources.getSystem().configuration.locales[0].country
        mustAsk = UsageConsent.needed(
            listOf(region, phone?.networkCountryIso.orEmpty(), phone?.simCountryIso.orEmpty()),
            TimeZone.getDefault().id,
        )
        sync()
    }

    fun reopen() { reopened = true }

    /** Closing the question without choosing counts as no. */
    fun answer(yes: Boolean) {
        prefs.edit().putBoolean(KEY_CONSENT, yes).apply()
        consent = yes
        reopened = false
        told = null
        sync()
    }

    /** After a launch, a finished match, a sign-in and now and then on the menu; on the main thread. */
    fun sync() {
        if (!::prefs.isInitialized) return
        if (sending) {
            again = true
            return
        }
        val saved = prefs.getString(KEY_ID, null)
        // Signed in, or the player said no: the relay forgets this phone.
        if (Account.sessionToken != null || (mustAsk && consent == false)) {
            if (saved != null) post(buildJsonObject { put("id", saved); put("gone", true) }.toString()) { prefs.edit().remove(KEY_ID).apply() }
            return
        }
        if (!SIGNED_OUT_REPORTS || (mustAsk && consent != true)) return
        val games = ProgressEngine.matchesByGame(Progress.state, before())
        told?.let { (last, at) -> if (saved != null && last == games && SystemClock.elapsedRealtime() - at < STEP_MS) return }
        val id = saved ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_ID, it).apply() }
        val body = buildJsonObject {
            put("id", id)
            putJsonObject("games") { games.forEach { (game, n) -> put(game, n) } }
        }
        post(body.toString()) { told = games to SystemClock.elapsedRealtime() }
    }

    /** The account's matches stay the account's: only later ones count for the signed-out phone. */
    fun signedOut() {
        if (!::prefs.isInitialized) return
        val counts = buildJsonObject { ProgressEngine.matchesByGame(Progress.state).forEach { (game, n) -> put(game, n) } }
        prefs.edit().putString(KEY_BEFORE, counts.toString()).apply()
        told = null
        sync()
    }

    private fun before(): Map<String, Int> =
        prefs.getString(KEY_BEFORE, null)?.let { runCatching { Json.decodeFromString<Map<String, Int>>(it) }.getOrNull() }.orEmpty()

    private fun post(body: String, taken: () -> Unit) {
        sending = true
        val request = Request.Builder().url("${Account.API}/v1/install").header(Account.DEVICE_HEADER, Account.device)
            .post(body.toRequestBody(Account.JSON_TYPE)).build()
        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = done(false)
            override fun onResponse(call: Call, response: Response) = done(response.use { it.code } == 200)

            private fun done(ok: Boolean) {
                main.post {
                    sending = false
                    if (ok) taken()
                    if (again) {
                        again = false
                        sync()
                    }
                }
            }
        })
    }
}
