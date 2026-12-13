package com.ardeman.krida.progress

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Ranked
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

/** Active cup table: posts consensus results when the match ends. */
object CupMatchRoom {
    data class Outcome(val status: String, val winnerId: String? = null)

    var matchId: String? = null
        private set
    var gameId: String? = null
        private set
    var active: Boolean = false
        private set
    var outcome by mutableStateOf<Outcome?>(null)
        private set

    private val http by lazy { OkHttpClient() }
    private val json = "application/json".toMediaType()

    fun arm(matchId: String, gameId: String) {
        this.matchId = matchId
        this.gameId = gameId
        active = true
        outcome = null
    }

    fun clear() {
        matchId = null
        gameId = null
        active = false
        outcome = null
    }

    fun report(mySeat: Int, places: List<Int>) {
        val id = matchId
        val game = gameId
        val token = Account.sessionToken
        if (!active || id == null || game == null || token == null || places.size < 2 || mySeat !in places.indices) return
        val digest = Ranked.digest(game, places)
        val body = JSONObject()
            .put("digest", digest)
            .put("mySeat", mySeat)
            .put("humans", places.size)
            .put("places", org.json.JSONArray(places))
            .toString()
        val encoded = java.net.URLEncoder.encode(id, Charsets.UTF_8)
        val req = Request.Builder()
            .url("${Account.API}/v1/cups/matches/$encoded/report")
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody(json))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                if (!response.isSuccessful) return
                val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: return
                val next = Outcome(
                    status = parsed.optString("status"),
                    winnerId = parsed.optString("winnerId").ifEmpty { null },
                )
                Handler(Looper.getMainLooper()).post { outcome = next }
            }
        })
    }
}
