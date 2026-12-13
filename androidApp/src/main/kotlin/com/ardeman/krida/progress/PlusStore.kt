package com.ardeman.krida.progress

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Plus
import com.ardeman.krida.cosmetics.CosmeticsStore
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

    val benefits: Boolean get() = status.benefits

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
                        CosmeticsStore.syncWithAccount()
                        Progress.syncWithAccount()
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
            )
        } catch (_: Exception) {
            /* ignore */
        }
    }

    private fun apply(next: Plus.Status, end: Long?) {
        status = next
        periodEnd = end
        com.ardeman.krida.ads.Ads.onPlusChanged(benefits)
    }
}
