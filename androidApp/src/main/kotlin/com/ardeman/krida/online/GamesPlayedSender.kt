package com.ardeman.krida.online

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.session.GamesPlayed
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

/**
 * Sends the games this phone hosted to the relay for the "played" counter ("Players online
 * and games played" in docs/protocol.md). Starts are kept on the phone until the relay takes
 * them, so offline games count once the phone is back online. Only game ids and counts are
 * sent. Debug builds and emulators count nothing: those are tests. Same as iOS
 * (`PlayOnline/GamesPlayedSender.swift`).
 */
object GamesPlayedSender {
    private const val PREFS = "games_played"
    /** Same as PLAYED_MAX_PER_GAME in relay/src/stats.ts. */
    private const val MAX_PER_GAME = 50

    private lateinit var prefs: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }
    private val url = Krida.RELAY_URL.replaceFirst("ws", "http") + "/v1/played"
    private var sending = false

    fun init(context: Context) {
        if (isTest(context)) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        GamesPlayed.onStarted = { game ->
            prefs.edit().putInt(game, prefs.getInt(game, 0) + 1).apply()
            send()
        }
        send()
    }

    private fun isTest(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 ||
            Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish" || Build.PRODUCT.startsWith("sdk_")

    /** Sends what is waiting; called on the main thread. */
    fun send() {
        if (sending || !::prefs.isInitialized) return
        val batch = prefs.all.mapNotNull { (game, n) -> (n as? Int)?.takeIf { it > 0 }?.let { game to minOf(it, MAX_PER_GAME) } }.toMap()
        if (batch.isEmpty()) return
        sending = true
        val body = buildJsonObject { putJsonObject("games") { batch.forEach { (game, n) -> put(game, n) } } }.toString()
        val request = Request.Builder().url(url).post(body.toRequestBody(Account.JSON_TYPE)).build()
        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                main.post { sending = false }
            }

            override fun onResponse(call: Call, response: Response) {
                val code = response.use { it.code }
                main.post {
                    sending = false
                    when (code) {
                        200 -> {
                            taken(batch)
                            send()
                        }
                        // The relay does not know these games (an older relay or a test game): drop them.
                        400 -> taken(batch)
                    }
                }
            }
        })
    }

    private fun taken(batch: Map<String, Int>) {
        val edit = prefs.edit()
        batch.forEach { (game, n) ->
            val left = prefs.getInt(game, 0) - n
            if (left > 0) edit.putInt(game, left) else edit.remove(game)
        }
        edit.apply()
    }
}
