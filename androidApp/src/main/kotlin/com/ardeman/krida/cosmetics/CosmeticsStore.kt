package com.ardeman.krida.cosmetics

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.CosmeticsState
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.progress.Progress
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Owned / equipped cosmetics. Guests stay on device; signed-in players sync with the relay.
 * Buys spend stars through [Progress].
 */
object CosmeticsStore {
    private const val PREFS = "cosmetics"
    private const val KEY = "snapshot"
    private val JSON = "application/json".toMediaType()

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }

    var state by mutableStateOf(CosmeticsState())
        private set

    fun init(context: Context) {
        app = context.applicationContext
        val raw = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        state = raw?.let { CosmeticsEngine.decode(it) } ?: CosmeticsState()
    }

    fun resolved() = com.ardeman.krida.core.progress.CosmeticsLoadout(
        frame = equipped(Cosmetics.Slot.FRAME),
        title = equipped(Cosmetics.Slot.TITLE),
        emotes = equipped(Cosmetics.Slot.EMOTES),
        dice = equipped(Cosmetics.Slot.DICE),
        congklakBoard = equipped(Cosmetics.Slot.CONGKLAK_BOARD),
        congklakSeeds = equipped(Cosmetics.Slot.CONGKLAK_SEEDS),
        ludoPawns = equipped(Cosmetics.Slot.LUDO_PAWNS),
        ularBoard = equipped(Cosmetics.Slot.ULAR_BOARD),
        gapleTiles = equipped(Cosmetics.Slot.GAPLE_TILES),
        kapalShips = equipped(Cosmetics.Slot.KAPAL_SHIPS),
        balokPieces = equipped(Cosmetics.Slot.BALOK_PIECES),
        werewolfRing = equipped(Cosmetics.Slot.WEREWOLF_RING),
    )

    fun wire(): CosmeticsWire? = resolved().forWire()

    fun owns(id: String): Boolean {
        val item = Cosmetics.def(id)
        if (item?.price == Cosmetics.Price.PLUS) {
            return com.ardeman.krida.progress.PlusStore.benefits
        }
        return CosmeticsEngine.owns(state, id)
    }

    fun equipped(slot: Cosmetics.Slot): String {
        val raw = state.equipped.idFor(slot)
        return if (owns(raw) && Cosmetics.def(raw)?.slot == slot) raw else Cosmetics.defaultFor(slot)
    }

    fun buy(itemId: String): Boolean {
        val purchase = CosmeticsEngine.buy(state, Progress.state.stars, itemId) ?: return false
        if (!Progress.spendStars(purchase.spent)) return false
        commit(purchase.cosmetics)
        val token = Account.sessionToken
        if (token != null) {
            // Relay deducts stars and records ownership so max-merge cannot restore the spend.
            val payload = """{"itemId":"$itemId"}"""
            val req = Request.Builder()
                .url("${Account.API}/v1/cosmetics/buy")
                .header("Authorization", "Bearer $token")
                .post(payload.toRequestBody(JSON))
                .build()
            http.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {}
                override fun onResponse(call: Call, response: Response) {
                    val raw = response.body?.string().orEmpty()
                    response.close()
                    if (!response.isSuccessful) return
                    applyBuyResponse(raw)
                }
            })
        }
        return true
    }

    fun equip(itemId: String) {
        commit(CosmeticsEngine.equipWithPlus(state, itemId, com.ardeman.krida.progress.PlusStore.benefits))
        pushSync()
    }

    fun syncWithAccount() {
        val token = Account.sessionToken ?: return
        val body = CosmeticsEngine.encode(state)
        val req = Request.Builder()
            .url("${Account.API}/v1/cosmetics/sync")
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody(JSON))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                if (!response.isSuccessful) return
                val remote = CosmeticsEngine.decode(raw) ?: return
                main.post { commit(CosmeticsEngine.merge(state, remote)) }
            }
        })
    }

    private fun pushSync() {
        val token = Account.sessionToken ?: return
        val body = CosmeticsEngine.encode(state)
        val req = Request.Builder()
            .url("${Account.API}/v1/cosmetics/sync")
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody(JSON))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
    }

    private fun applyBuyResponse(raw: String) {
        try {
            val obj = org.json.JSONObject(raw)
            val cos = obj.optJSONObject("cosmetics")?.toString()?.let { CosmeticsEngine.decode(it) }
            val stars = obj.optInt("stars", -1)
            main.post {
                if (cos != null) commit(CosmeticsEngine.merge(state, cos))
                if (stars >= 0) Progress.setStarsFromRelay(stars)
            }
        } catch (_: Exception) {
        }
    }

    private fun commit(next: CosmeticsState) {
        state = next
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, CosmeticsEngine.encode(state))
            .apply()
    }
}
