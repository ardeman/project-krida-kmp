package com.ardeman.krida.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.update.WhatsNew
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The signed-in Krida account ("Accounts" in docs/protocol.md): Google sign-in through the
 * browser and the relay, the session token, name and avatar, sign out, account deletion and
 * the friends list. Same endpoints and stored fields as iOS (`Account/Account.swift`).
 */
object Account {
    /**
     * [avatar] is the resolved wire value (mix or Google picture URL), or null when unset.
     * [picture] is the Google profile URL for the picker (Google accounts only).
     */
    data class User(val id: String, val name: String, val provider: String, val avatar: String? = null, val picture: String? = null)

    data class Friend(val id: String, val name: String, val avatar: String? = null)

    /** Why the last add was refused; [Failed] also covers an unreachable relay. */
    enum class FriendError { NotFound, Own, Already, Full, TooMany, Failed }

    /** Why a partner code typed before a purchase was refused (`POST /v1/partner/claim`). */
    enum class PartnerError { Invalid, Closed, Failed }

    /** Why a profile save was refused. */
    enum class ProfileError { BadName, BadAvatar, Failed }

    private const val PREFS = "account"
    private const val KEY_TOKEN = "account.token"
    private const val KEY_USER = "account.user"
    private const val KEY_VERIFIER = "account.verifier"
    internal val API = Krida.RELAY_URL.replaceFirst("ws", "http")
    internal val JSON_TYPE = "application/json".toMediaType()

    internal const val DEVICE_HEADER = "X-Krida-Device"

    private lateinit var app: Context

    /** This phone for the owner's user list: "android;model;os;app" (docs/protocol.md). */
    internal val device: String by lazy {
        val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        val name = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
        // OkHttp refuses a header with anything but printable ASCII, and ";" parts the fields.
        listOf("android", name, Build.VERSION.RELEASE.orEmpty(), WhatsNew.marketingVersion(app))
            .joinToString(";") { part -> part.filter { it in ' '..'~' && it != ';' }.trim().take(60) }
    }

    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }
    private var token: String? = null

    /** The session token, for [Invites]; null when signed out. */
    internal val sessionToken: String? get() = token

    /** The signed-in player; null when signed out. */
    var user by mutableStateOf<User?>(null)
        private set

    /** Weekly cup merchandise points from `GET /v1/me`. */
    var prizePoints by mutableStateOf(0)
        private set

    /** A request is running: the screen shows the loading indicator and disables its buttons. */
    var busy by mutableStateOf(false)
        private set

    /** The last sign-in, sign-out or deletion failed; cleared by the next attempt. */
    var failed by mutableStateOf(false)
        private set

    /** This account's friend code; null until the list has loaded. */
    var friendCode by mutableStateOf<String?>(null)
        private set

    var friends by mutableStateOf<List<Friend>>(emptyList())
        private set

    /** The code being typed on the account screen; a friend link fills it in. */
    var partnerCode by mutableStateOf("")
    var friendDraft by mutableStateOf("")

    /** From `GET /v1/me`: this account can still take a partner code before its first purchase. */
    var partnerOpen by mutableStateOf(false)
        private set

    /** The partner code typed on a first-purchase screen. */
    var purchaseCode by mutableStateOf("")
    var purchaseCodeError by mutableStateOf<PartnerError?>(null)

    /** A partner code is being attached before a purchase. */
    var claiming by mutableStateOf(false)
        private set

    /** An add is running. */
    var addingFriend by mutableStateOf(false)
        private set

    var friendError by mutableStateOf<FriendError?>(null)

    var profileError by mutableStateOf<ProfileError?>(null)

    /** A profile save is running. */
    var savingProfile by mutableStateOf(false)
        private set

    fun init(context: Context) {
        app = context.applicationContext
        token = prefs().getString(KEY_TOKEN, null)
        user = token?.let { decodeUser(prefs().getString(KEY_USER, null)) }
        // A session ended elsewhere (deleted account) signs this phone out; offline keeps it.
        val saved = token ?: return
        send(Request.Builder().url("$API/v1/me").header("Authorization", "Bearer $saved").header(DEVICE_HEADER, device).build()) { code, body ->
            if (token != saved) return@send
            if (code == 401) {
                clear()
            } else if (code == 200) {
                body?.get("user")?.let { store(saved, it.jsonObject, fetchMe = false) }
                prizePoints = body?.get("prizePoints")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                partnerOpen = body?.get("partnerOpen")?.jsonPrimitive?.booleanOrNull == true
            }
        }
    }

    /** Opens Google's sign-in page in the browser; [handleLink] finishes it. */
    fun signInWithGoogle(context: Context) {
        failed = false
        val verifier = randomToken()
        prefs().edit().putString(KEY_VERIFIER, verifier).apply()
        val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        try {
            val debug = if (context.packageName.endsWith(".debug")) "&app=debug" else ""
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$API/v1/auth/google/start?challenge=$challenge&partner=${Uri.encode(partnerCode)}$debug")))
        } catch (e: ActivityNotFoundException) {
            failed = true
        }
    }

    /** Finishes a sign-in from "krida://auth?code=…" or "krida-debug://auth?code=…". True when [link] was an account link. */
    fun handleLink(link: Uri?): Boolean {
        if ((link?.scheme != "krida" && link?.scheme != "krida-debug") || link.host != "auth") return false
        val code = link.getQueryParameter("code")
        val verifier = prefs().getString(KEY_VERIFIER, null)
        prefs().edit().remove(KEY_VERIFIER).apply()
        if (code == null || verifier == null) {
            // Backing out of Google's page is not an error worth a message.
            failed = link.getQueryParameter("error") != "cancelled"
            return true
        }
        failed = false
        busy = true
        val payload = buildJsonObject { put("code", code); put("verifier", verifier) }.toString()
        send(Request.Builder().url("$API/v1/auth/exchange").post(payload.toRequestBody(JSON_TYPE)).build()) { status, body ->
            busy = false
            val session = body?.get("token")?.jsonPrimitive?.content
            val signedIn = body?.get("user")?.jsonObject
            if (status == 200 && session != null && signedIn != null) store(session, signedIn) else failed = true
        }
        return true
    }

    /**
     * Fills in the code from "https://krida.ardeman.com/f/K7M2XQ4D" or
     * "krida://friend?code=K7M2XQ4D". True when [link] was a friend link.
     */
    fun handleFriendLink(link: Uri?): Boolean {
        val raw = when {
            link?.scheme == "krida" && link.host == "friend" -> link.getQueryParameter("code")
            link?.scheme == "https" && link.host == "krida.ardeman.com" && link.pathSegments.firstOrNull() == "f" -> link.pathSegments.getOrNull(1)
            else -> return false
        }
        friendDraft = cleanFriendCode(raw ?: "")
        friendError = null
        return true
    }

    /** Upper-case letters and digits only, at most the code's length. */
    fun cleanFriendCode(text: String) = text.uppercase().filter(Char::isLetterOrDigit).take(Krida.FRIEND_CODE_LENGTH)

    /** Name for a room seat: the account name when signed in, otherwise [fallback]. */
    fun seatName(fallback: String): String = user?.name?.takeIf { it.isNotEmpty() } ?: fallback

    /**
     * Avatar for a room seat: the chosen mix or Google picture URL, or a default mix from
     * the account id when still unset. Null when signed out.
     */
    fun seatAvatar(): String? {
        val u = user ?: return null
        return u.avatar ?: Avatar.defaultMix(u.id).encode()
    }

    /** Fetches the friend code and the list; the screen calls it when it opens. */
    fun loadFriends() {
        val saved = token ?: return
        send(Request.Builder().url("$API/v1/friends").header("Authorization", "Bearer $saved").build()) { status, body ->
            if (token != saved || status != 200 || body == null) return@send
            try {
                friendCode = body.getValue("code").jsonPrimitive.content
                friends = body.getValue("friends").jsonArray.map { friend(it.jsonObject) }
            } catch (e: Exception) {
                // An answer this build can't read leaves the list as it was.
            }
        }
    }

    /** Adds the player with [friendDraft] as a friend; instant and mutual. */
    fun addFriend() {
        val saved = token ?: return
        if (addingFriend || friendDraft.length != Krida.FRIEND_CODE_LENGTH) return
        friendError = null
        addingFriend = true
        val payload = buildJsonObject { put("code", friendDraft) }.toString()
        send(Request.Builder().url("$API/v1/friends").header("Authorization", "Bearer $saved").post(payload.toRequestBody(JSON_TYPE)).build()) { status, body ->
            if (token != saved) return@send
            addingFriend = false
            val added = try { body?.get("friend")?.jsonObject?.let(::friend) } catch (e: Exception) { null }
            if (status == 200 && added != null) {
                friends = (friends.filter { it.id != added.id } + added).sortedBy { it.name.lowercase() }
                friendDraft = ""
            } else {
                friendError = when (body?.get("error")?.jsonPrimitive?.content) {
                    "code_not_found" -> FriendError.NotFound
                    "own_code" -> FriendError.Own
                    "already_friends" -> FriendError.Already
                    "friends_full" -> FriendError.Full
                    "too_many_tries" -> FriendError.TooMany
                    else -> FriendError.Failed
                }
            }
        }
    }

    /** Ends the friendship for both players. */
    fun removeFriend(id: String) {
        val saved = token ?: return
        val before = friends
        friendError = null
        friends = friends.filter { it.id != id }
        send(Request.Builder().url("$API/v1/friends/$id").header("Authorization", "Bearer $saved").delete().build()) { status, _ ->
            if (token != saved || status == 204) return@send
            friends = before
            friendError = FriendError.Failed
        }
    }

    private fun friend(o: JsonObject) = Friend(
        o.getValue("id").jsonPrimitive.content,
        o.getValue("name").jsonPrimitive.content,
        o["avatar"]?.jsonPrimitive?.content,
    )

    /**
     * Saves [name] and [avatar] together (`PATCH /v1/me`). [avatar] is a mix string or
     * [com.ardeman.krida.core.account.Avatar.GOOGLE]. [done] is true when the relay accepted it.
     */
    /** Plus began or ended: the relay answers with the matching avatar from now on, so show it here too. */
    fun plusChanged(benefits: Boolean) {
        val me = user ?: return
        val shown = Avatar.withPlus(me.avatar, me.id, benefits)
        if (shown != me.avatar) user = me.copy(avatar = shown)
    }

    /** Saves the name and, unless null, a newly picked [avatar]. */
    fun saveProfile(name: String, avatar: String?, done: (Boolean) -> Unit = {}) {
        val saved = token ?: return done(false)
        if (savingProfile) return
        profileError = null
        savingProfile = true
        val payload = buildJsonObject { put("name", name); if (avatar != null) put("avatar", avatar) }.toString()
        send(Request.Builder().url("$API/v1/me").header("Authorization", "Bearer $saved").patch(payload.toRequestBody(JSON_TYPE)).build()) { status, body ->
            if (token != saved) return@send
            savingProfile = false
            val updated = try { body?.get("user")?.jsonObject } catch (e: Exception) { null }
            if (status == 200 && updated != null) {
                store(saved, updated)
                done(true)
            } else {
                profileError = when (body?.get("error")?.jsonPrimitive?.content) {
                    "bad_name" -> ProfileError.BadName
                    "bad_avatar" -> ProfileError.BadAvatar
                    else -> ProfileError.Failed
                }
                done(false)
            }
        }
    }

    fun signOut() {
        val saved = token ?: return
        failed = false
        // Best effort: the phone forgets the session even when the relay can't be reached.
        send(Request.Builder().url("$API/v1/auth/signout").header("Authorization", "Bearer $saved").post("".toRequestBody(null)).build()) { _, _ -> }
        clear()
    }

    /** Deletes the account on the relay, then signs out here. */
    fun delete() {
        val saved = token ?: return
        failed = false
        busy = true
        send(Request.Builder().url("$API/v1/me").header("Authorization", "Bearer $saved").delete().build()) { status, _ ->
            busy = false
            // 401: the account is already gone.
            if (status == 204 || status == 401) clear() else failed = true
        }
    }

    /** Typing in the purchase screen's partner field. */
    fun typePurchaseCode(value: String) {
        purchaseCode = value.uppercase().filter { it in 'A'..'Z' || it.isDigit() || it == '-' }.take(9)
        purchaseCodeError = null
    }

    /**
     * Runs [buy] after attaching the typed partner code. An empty field, or no open
     * account, buys straight away; a refused code stays on screen and does not buy, so
     * the player can fix or clear it.
     */
    fun claimThenBuy(buy: () -> Unit) {
        val code = purchaseCode.trim()
        val session = token
        if (code.isEmpty() || session == null || !partnerOpen) return buy()
        if (claiming) return
        claiming = true
        purchaseCodeError = null
        val payload = buildJsonObject { put("partner", code) }.toString()
        send(Request.Builder().url("$API/v1/partner/claim").header("Authorization", "Bearer $session")
            .post(payload.toRequestBody(JSON_TYPE)).build()) { status, _ ->
            claiming = false
            if (token != session) return@send
            when (status) {
                200 -> {
                    partnerOpen = false
                    purchaseCode = ""
                    buy()
                }
                400 -> purchaseCodeError = PartnerError.Invalid
                409 -> purchaseCodeError = PartnerError.Closed
                else -> purchaseCodeError = PartnerError.Failed
            }
        }
    }

    private fun fetchPartnerOpen(session: String) {
        send(Request.Builder().url("$API/v1/me").header("Authorization", "Bearer $session").header(DEVICE_HEADER, device).build()) { status, body ->
            if (token == session && status == 200) {
                partnerOpen = body?.get("partnerOpen")?.jsonPrimitive?.booleanOrNull == true
            }
        }
    }

    internal fun reportRemoveAds(purchaseToken: String) {
        val payload = buildJsonObject { put("store", "play"); put("receipt", purchaseToken) }.toString()
        send(Request.Builder().url("$API/v1/remove-ads")
            .post(payload.toRequestBody(JSON_TYPE)).build()) { _, _ -> }
        val session = token ?: return
        send(Request.Builder().url("$API/v1/partner/remove-ads")
            .header("Authorization", "Bearer $session").post(payload.toRequestBody(JSON_TYPE)).build()) { _, _ -> }
    }

    private fun store(session: String, signedIn: JsonObject, fetchMe: Boolean = true) {
        val decoded = decodeUser(signedIn.toString()) ?: return
        val fresh = token != session
        token = session
        user = decoded
        partnerCode = ""
        if (fetchMe && fresh) fetchPartnerOpen(session)
        com.ardeman.krida.ads.Ads.refresh()
        prefs().edit().putString(KEY_TOKEN, session).putString(KEY_USER, signedIn.toString()).apply()
        com.ardeman.krida.progress.StarSync.sync()
        com.ardeman.krida.progress.PlusStore.syncWithAccount()
        com.ardeman.krida.online.InstallReport.sync()
    }

    private fun clear() {
        token = null
        user = null
        prizePoints = 0
        partnerOpen = false
        purchaseCode = ""
        purchaseCodeError = null
        friendCode = null
        friends = emptyList()
        addingFriend = false
        friendError = null
        profileError = null
        savingProfile = false
        prefs().edit().remove(KEY_TOKEN).remove(KEY_USER).apply()
        com.ardeman.krida.progress.StarSync.signedOut()
        com.ardeman.krida.online.InstallReport.signedOut()
        com.ardeman.krida.progress.PlusStore.syncWithAccount()
    }

    private fun decodeUser(text: String?): User? = try {
        val o = Json.parseToJsonElement(text ?: "").jsonObject
        User(
            o.getValue("id").jsonPrimitive.content,
            o.getValue("name").jsonPrimitive.content,
            o.getValue("provider").jsonPrimitive.content,
            o["avatar"]?.jsonPrimitive?.content,
            o["picture"]?.jsonPrimitive?.content,
        )
    } catch (e: Exception) {
        null
    }

    /** Runs [request]; [done] gets the status (0 when the relay wasn't reached) and JSON body on the main thread. */
    internal fun send(request: Request, done: (Int, JsonObject?) -> Unit) {
        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                main.post { done(0, null) }
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.use { r ->
                    try { Json.parseToJsonElement(r.body?.string() ?: "").jsonObject } catch (e: Exception) { null }
                }
                main.post { done(response.code, body) }
            }
        })
    }

    private fun randomToken() = base64Url(ByteArray(32).also(SecureRandom()::nextBytes))

    private fun base64Url(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
