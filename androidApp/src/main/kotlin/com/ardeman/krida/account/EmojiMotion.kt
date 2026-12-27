package com.ardeman.krida.account

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.session.AvatarFiles
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The moving emoji pictures, kept in the cache folder. Each is downloaded from the site the
 * first time it shows, or comes from another phone in a nearby room ([sharing]).
 */
object EmojiMotion {
    private const val RETRY_MS = 15_000L

    private val http by lazy { OkHttpClient() }
    private val main = Handler(Looper.getMainLooper())
    private val locks = ConcurrentHashMap<Int, Any>()
    private val failedAt = ConcurrentHashMap<Int, Long>()

    /** Goes up when a picture is kept, so a badge that shows the still one looks again. */
    var saved by mutableIntStateOf(0)
        private set

    private fun file(cache: File, emoji: Int) = File(File(cache, "emoji"), "${Avatar.EMOJI[emoji]}.webp")

    /** The kept picture, downloaded first when needed; null without internet. Blocks: not on the main thread. */
    fun get(cache: File, emoji: Int): File? = synchronized(locks.getOrPut(emoji) { Any() }) {
        val file = file(cache, emoji)
        if (file.exists()) return file
        val now = SystemClock.elapsedRealtime()
        if (now - (failedAt[emoji] ?: -RETRY_MS) < RETRY_MS) return null
        val url = "${Avatar.MOTION_URL}emoji-${Avatar.EMOJI[emoji]}-anim.webp"
        val data = runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { reply ->
                reply.body?.takeIf { reply.isSuccessful && it.contentLength() <= Avatar.MOTION_MAX_BYTES }?.bytes()
            }
        }.getOrNull()
        if (data != null && keep(cache, emoji, data)) return file
        failedAt[emoji] = now
        null
    }

    /** Keeps [data] when it is the right picture. */
    private fun keep(cache: File, emoji: Int, data: ByteArray): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest(data).take(8).joinToString("") { "%02x".format(it) }
        if (digest != Avatar.motionDigest(emoji)) return false
        val file = file(cache, emoji)
        val kept = runCatching {
            file.parentFile?.mkdirs()
            val part = File.createTempFile("part", null, file.parentFile)
            part.writeBytes(data)
            part.renameTo(file)
        }.getOrDefault(false)
        if (kept) main.post { saved++ }
        return kept
    }

    /** What a nearby room's session passes on to the other phones and keeps from them. */
    fun sharing(cache: File): AvatarFiles = object : AvatarFiles {
        override fun has(emoji: Int) = file(cache, emoji).exists()
        override fun read(emoji: Int) = runCatching { file(cache, emoji).readBytes() }.getOrNull()
        override fun save(emoji: Int, data: ByteArray) { keep(cache, emoji, data) }
    }
}
