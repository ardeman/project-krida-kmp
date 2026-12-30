package com.ardeman.krida.progress

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Plus
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

/**
 * Relay-verified Krida Plus status. A Play receipt alone never flips [status] to Active.
 */
object PlusStore {
    private val JSON = "application/json".toMediaType()
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }

    var status by mutableStateOf(Plus.Status.NONE)
        private set

    var periodEnd by mutableStateOf<Long?>(null)
        private set

    /** When the seven free days end (epoch ms), 0 when they aren't running. */
    var trialEnd by mutableStateOf(0L)
        private set

    /** The free days were never used. */
    var trialAvailable by mutableStateOf(false)
        private set

    var startingTrial by mutableStateOf(false)
        private set

    val onTrial: Boolean get() = !status.benefits && benefits

    val benefits: Boolean get() = Plus.on(status, trialEnd, System.currentTimeMillis())

    /** Ends free days that ran out while the app was away. */
    fun checkTrial() {
        if (trialEnd != 0L && trialEnd <= System.currentTimeMillis()) apply(status, periodEnd)
    }

    /** Starts the free days. [onDone] is false when the relay couldn't be reached. */
    fun startTrial(onDone: (Boolean) -> Unit) {
        val token = Account.sessionToken ?: return onDone(false)
        if (startingTrial) return
        startingTrial = true
        val req = Request.Builder()
            .url("${Account.API}/v1/plus/trial")
            .header("Authorization", "Bearer $token")
            .post("{}".toRequestBody(JSON))
            .build()
        fun finish(ok: Boolean, raw: String? = null) = main.post {
            startingTrial = false
            if (Account.sessionToken == token) {
                if (raw != null) {
                    applyJson(raw)
                    StarSync.sync()
                } else if (ok) {
                    syncWithAccount()
                }
            }
            onDone(ok)
        }
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { finish(false) }
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                // 409: used on another device, or Plus came in the meantime. Ask again.
                finish(response.isSuccessful || response.code == 409, raw.takeIf { response.isSuccessful })
            }
        })
    }

    fun syncWithAccount() {
        val token = Account.sessionToken ?: run {
            main.post { apply(Plus.Status.NONE, null) }
            return
        }
        val req = Request.Builder()
            .url("${Account.API}/v1/plus")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                if (!response.isSuccessful) return
                main.post { applyJson(raw) }
            }
        })
    }

    /**
     * Asks the relay to verify a Play purchase token. On success refreshes cosmetics so
     * Plus frame / emotes appear when granted server-side.
     */
    fun verifyPlay(purchaseToken: String, onDone: ((Boolean) -> Unit)? = null) {
        verify("""{"store":"play","purchaseToken":${JSONObject.quote(purchaseToken)}}""", onDone)
    }

    fun verifyApple(originalTransactionId: String, onDone: ((Boolean) -> Unit)? = null) {
        verify(
            """{"store":"apple","originalTransactionId":${JSONObject.quote(originalTransactionId)}}""",
            onDone,
        )
    }

    private fun verify(payload: String, onDone: ((Boolean) -> Unit)?) {
        val token = Account.sessionToken
        if (token == null) {
            onDone?.invoke(false)
            return
        }
        val req = Request.Builder()
            .url("${Account.API}/v1/plus/verify")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(JSON))
            .build()
        http.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                main.post { onDone?.invoke(false) }
            }
            override fun onResponse(call: Call, response: Response) {
                val raw = response.body?.string().orEmpty()
                response.close()
                val ok = response.isSuccessful
                main.post {
                    if (ok) {
                        applyJson(raw)
                        StarSync.sync()
                    }
                    onDone?.invoke(ok)
                }
            }
        })
    }

    private fun applyJson(raw: String) {
        try {
            val o = JSONObject(raw)
            apply(
                Plus.Status.parse(o.optString("status")),
                if (o.has("periodEnd") && !o.isNull("periodEnd")) o.getLong("periodEnd") else null,
                o.optLong("trialEnd"),
                o.optBoolean("trialAvailable"),
            )
        } catch (_: Exception) {
            /* ignore */
        }
    }

    private fun apply(next: Plus.Status, end: Long?, trial: Long = 0, available: Boolean = false) {
        status = next
        periodEnd = end
        trialEnd = trial
        trialAvailable = available
        com.ardeman.krida.ads.Ads.onPlusChanged(benefits)
        Account.plusChanged(benefits)
    }
}
