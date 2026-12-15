package com.ardeman.krida.progress

import android.content.Context
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.ProgressDelta
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.StarOutbox
import com.ardeman.krida.core.progress.StarOutboxEngine
import com.ardeman.krida.cosmetics.CosmeticsStore
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Keeps a signed-in player's stars and cosmetics in step with the relay, whose balance is
 * final (shared [StarOutboxEngine]). One request at a time, all on the main thread: hand
 * over the phone's progress after signing in, send waiting rewards and purchases oldest
 * first, then sync. A failed request waits for the next reward, sync or return to the app.
 */
object StarSync {
    private const val PREFS = "star_outbox"
    private const val KEY = "outbox"

    private lateinit var app: Context
    private var box = StarOutbox()
    private var busy = false

    /** Asked to run during a request: worth one more try even if that request fails. */
    private var again = false
    private var progressDue = false
    private var cosmeticsDue = false

    /** After [Account.init], before [Progress.init]. */
    fun init(context: Context) {
        app = context.applicationContext
        box = prefs().getString(KEY, null)?.let { StarOutboxEngine.decode(it) } ?: StarOutbox()
    }

    /** Queues a reward already added on this phone. Guests keep theirs on the device. */
    fun grant(key: String, delta: ProgressDelta) {
        val id = Account.user?.id ?: return
        save(StarOutboxEngine.grant(StarOutboxEngine.open(box, id), key, delta.xpGained, delta.starsGained))
        run()
    }

    /** Queues a purchase already made on this phone. */
    fun buy(itemId: String, price: Int) {
        val id = Account.user?.id ?: return
        save(StarOutboxEngine.buy(StarOutboxEngine.open(box, id), itemId, price))
        run()
    }

    /** Sends and fetches everything; call after signing in and when the relay changed something. */
    fun sync() {
        progressDue = true
        cosmeticsDue = true
        run()
    }

    /** The loadout changed. */
    fun syncCosmetics() {
        cosmeticsDue = true
        run()
    }

    /** Tries again what could not be sent; call when the app comes back to the front. */
    fun resume() = run()

    /** Signed out: the phone's balance is the player's own again until the next sign-in. */
    fun signedOut() {
        save(StarOutbox())
        progressDue = false
        cosmeticsDue = false
    }

    /** A balance the relay sent outside the sync, such as a cup refund. */
    fun relayStars(stars: Int) {
        if (stars >= 0) Progress.replace(StarOutboxEngine.withRelayStars(Progress.state, stars, box))
    }

    private fun run() {
        if (busy) {
            again = true
            return
        }
        again = false
        val token = Account.sessionToken ?: return
        val id = Account.user?.id ?: return
        val mine = StarOutboxEngine.open(box, id)
        if (mine != box) save(mine)
        val op = StarOutboxEngine.next(box)
        when {
            !box.linked -> link(token)
            op != null -> post(token, StarOutboxEngine.path(op), StarOutboxEngine.body(op)) { status, body ->
                when (StarOutboxEngine.answer(status)) {
                    StarOutboxEngine.Answer.RETRY -> return@post false
                    StarOutboxEngine.Answer.REFUSED -> {
                        save(StarOutboxEngine.settled(box))
                        if (op.item.isNotEmpty()) CosmeticsStore.replace(StarOutboxEngine.refuse(CosmeticsStore.state, op.item))
                        progressDue = true
                    }
                    StarOutboxEngine.Answer.DONE -> {
                        save(StarOutboxEngine.settled(box))
                        val raw = body.toString()
                        if (op.item.isEmpty()) {
                            ProgressEngine.decode(raw)?.let { Progress.replace(StarOutboxEngine.adopt(Progress.state, it, box)) }
                        } else {
                            StarOutboxEngine.decodeBought(raw)?.let {
                                CosmeticsStore.replace(StarOutboxEngine.adoptCosmetics(CosmeticsStore.state, it.cosmetics, box))
                                relayStars(it.stars)
                            }
                        }
                    }
                }
                true
            }
            progressDue -> post(token, "/v1/progress/sync", StarOutboxEngine.syncBody(Progress.state)) { status, body ->
                val remote = body?.takeIf { status == 200 }?.let { ProgressEngine.decode(it.toString()) } ?: return@post false
                progressDue = false
                Progress.replace(StarOutboxEngine.adopt(Progress.state, remote, box))
                true
            }
            cosmeticsDue -> {
                cosmeticsDue = false // An item equipped while this runs asks again.
                post(token, "/v1/cosmetics/sync", CosmeticsEngine.encode(CosmeticsStore.state)) { status, body ->
                    val remote = body?.takeIf { status == 200 }?.let { CosmeticsEngine.decode(it.toString()) }
                    if (remote == null) {
                        cosmeticsDue = true
                        return@post false
                    }
                    CosmeticsStore.replace(StarOutboxEngine.adoptCosmetics(CosmeticsStore.state, remote, box))
                    true
                }
            }
        }
    }

    /**
     * First contact since signing in (or since the update that brought the outbox): the
     * phone claims its own stars and items, within the relay's limits.
     */
    private fun link(token: String) {
        val included = StarOutboxEngine.size(box)
        val items = CosmeticsEngine.encode(CosmeticsStore.state)
        post(token, "/v1/progress/sync", ProgressEngine.encode(Progress.state)) { status, body ->
            val progress = body?.takeIf { status == 200 }?.let { ProgressEngine.decode(it.toString()) } ?: return@post false
            post(token, "/v1/cosmetics/sync", items) { code, answer ->
                val cosmetics = answer?.takeIf { code == 200 }?.let { CosmeticsEngine.decode(it.toString()) } ?: return@post false
                save(StarOutboxEngine.linked(box, included))
                // Items may have been paid from the balance since: the next sync brings the number.
                Progress.replace(ProgressEngine.merge(Progress.state, progress))
                CosmeticsStore.replace(StarOutboxEngine.adoptCosmetics(CosmeticsStore.state, cosmetics, box))
                progressDue = true
                true
            }
            false // The second request carries on.
        }
    }

    /** [done] returns whether to go on with the next step; it is skipped after a sign-out. */
    private fun post(token: String, path: String, body: String, done: (Int, JsonObject?) -> Boolean) {
        busy = true
        val request = Request.Builder().url("${Account.API}$path")
            .header("Authorization", "Bearer $token")
            .post(body.toRequestBody(Account.JSON_TYPE))
            .build()
        Account.send(request) { status, answer ->
            busy = false
            // `busy` is set again when [done] sent the next request itself.
            if (Account.sessionToken != token || done(status, answer) || (again && !busy)) run()
        }
    }

    private fun save(next: StarOutbox) {
        box = next
        prefs().edit().putString(KEY, StarOutboxEngine.encode(next)).apply()
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
