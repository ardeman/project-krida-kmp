package com.ardeman.krida.progress

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.protocol.Krida
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

/** The online room currently in play, and the last ranked report for its result card. */
object RankedRoom {
    data class Outcome(val status: String, val rating: Int = 0, val delta: Int = 0, val tier: String = "")

    var code: String? = null
        private set
    var active: Boolean = false
        private set
    var outcome by mutableStateOf<Outcome?>(null)
        private set

    private val http by lazy { OkHttpClient() }
    private val json = "application/json".toMediaType()

    fun arm(roomCode: String, ranked: Boolean) {
        code = roomCode
        active = ranked
        outcome = null
    }

    fun clear() {
        code = null
        active = false
        outcome = null
    }

    /** Posts this seat's finish once. Ignored unless the room was ranked and the player is signed in. */
    fun report(game: String, mySeat: Int, places: List<Int>) {
        val room = code
        val token = Account.sessionToken
        if (!active || room == null || token == null || places.size < 2 || mySeat !in places.indices) return
        val digest = Ranked.digest(game, places)
        val body = JSONObject()
            .put("roomId", room)
            .put("game", game)
            .put("digest", digest)
            .put("mySeat", mySeat)
            .put("humans", places.size)
            .put("places", org.json.JSONArray(places))
            .toString()
        val req = Request.Builder()
            .url("${Krida.RELAY_URL}/v1/ranked/report")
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
                    rating = parsed.optInt("rating"),
                    delta = parsed.optInt("delta"),
                    tier = parsed.optString("tier"),
                )
                Handler(Looper.getMainLooper()).post { outcome = next }
            }
        })
    }
}
