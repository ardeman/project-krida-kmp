package com.ardeman.krida.online

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.protocol.Krida
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * People connected to online rooms and games played, per game id, for the home game cards
 * ("Players online and games played" in docs/protocol.md). Same endpoint as iOS
 * (`PlayOnline/PlayersOnline.swift`).
 */
object PlayersOnline {
    /** Game id to people online; empty until the first answer or when the relay is out of reach. */
    var counts by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /** Game id to games played on every phone so far; empty like [counts]. */
    var played by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }
    private val url = Krida.RELAY_URL.replaceFirst("ws", "http") + "/v1/stats"

    fun refresh() {
        http.newCall(Request.Builder().url(url).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit

            override fun onResponse(call: Call, response: Response) {
                val body = response.use { if (it.isSuccessful) it.body?.string() else null } ?: return
                val stats = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return
                val online = runCatching { stats["games"]!!.jsonObject }.getOrNull()
                    ?.mapNotNull { (game, n) -> n.jsonPrimitive.intOrNull?.let { game to it } }?.toMap().orEmpty()
                val total = runCatching { stats["played"]!!.jsonObject }.getOrNull()
                    ?.mapNotNull { (game, n) -> n.jsonPrimitive.longOrNull?.let { game to it } }?.toMap().orEmpty()
                main.post {
                    counts = online
                    played = total
                }
            }
        })
    }
}
