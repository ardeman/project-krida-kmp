package com.ardeman.krida.account

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.ui.Theme
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Circular avatar: an emoji on a colour, a Google picture (only from the allowed host), or
 * the neutral person icon. An animated emoji moves only at [ANIMATED_MIN] and up.
 */
@Composable
fun AvatarBadge(
    avatar: String?,
    accountId: String? = null,
    picture: String? = null,
    size: Dp,
    modifier: Modifier = Modifier,
    ring: Boolean = false,
) {
    when (val shown = Avatar.resolve(avatar, accountId, picture)) {
        is Avatar.Resolved.Picture -> EmojiAvatar(shown.emoji, size, modifier, ring)
        is Avatar.Resolved.Google -> GoogleAvatar(shown.url, size, modifier, ring)
        Avatar.Resolved.Neutral -> NeutralAvatar(size, modifier, ring)
    }
}

/** Below this an emoji stands still: the movement can't be read on the small seat marks. */
private val ANIMATED_MIN = 24.dp

/** Wire avatar for [seat], including computers (they get [Avatar.botMix] when seated). */
fun List<PlayerInfo>.avatarOf(seat: Int): String? = firstOrNull { it.seat == seat }?.avatar

/** Equipped frame id for [seat], or null when default / absent. */
fun List<PlayerInfo>.frameOf(seat: Int): String? =
    firstOrNull { it.seat == seat }?.cosmetics?.frame?.takeUnless { it == "frame_default" }

fun List<PlayerInfo>.isBot(seat: Int): Boolean = firstOrNull { it.seat == seat }?.bot == true

/**
 * Resolved cosmetics for [seat]. Bots stay default. Wire cosmetics win when present;
 * otherwise a human seat on this phone uses the local [CosmeticsStore] (this-phone /
 * pass-and-play without a hello payload).
 */
fun List<PlayerInfo>.loadoutOf(seat: Int): com.ardeman.krida.core.progress.CosmeticsLoadout {
    val player = firstOrNull { it.seat == seat }
    if (player?.bot == true) return com.ardeman.krida.core.progress.CosmeticsLoadout()
    val wire = player?.cosmetics
    if (wire != null) {
        return com.ardeman.krida.core.progress.CosmeticsEngine.resolvePeer(wire)
    }
    return com.ardeman.krida.cosmetics.CosmeticsStore.resolved()
}

fun List<PlayerInfo>.ludoPawnsOf(seat: Int): String = loadoutOf(seat).ludoPawns

fun List<PlayerInfo>.balokPiecesOf(seat: Int): String = loadoutOf(seat).balokPieces

/** Pieces id per seat index 0..n-1 (at least 4 for a full Balok table). */
fun List<PlayerInfo>.balokPiecesList(n: Int = maxOf(4, maxOfOrNull { it.seat }?.plus(1) ?: 0)): List<String> =
    List(n) { balokPiecesOf(it) }

/**
 * In-game seat marker: the player's avatar inside a ring of the seat [color], or the plain
 * colour dot when the seat has no avatar (signed out, pass-and-play). Computers use [BotFace].
 */
@Composable
fun SeatAvatar(
    avatar: String?,
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    bot: Boolean = false,
    /** Cosmetics frame id; null / default = seat colour ring only. */
    frameId: String? = null,
) {
    val frameRgb = frameId?.let { com.ardeman.krida.core.progress.Cosmetics.frameRgb(it) }
        ?.let { Color(it[0], it[1], it[2]) }
    val ringColor = frameRgb ?: color
    if (bot) {
        val ring = if (size < 24.dp) 2.dp else 3.dp
        Box(modifier.size(size).background(ringColor, CircleShape).padding(ring), contentAlignment = Alignment.Center) {
            BotFace(avatar, size - ring * 2)
        }
    } else if (avatar == null) {
        Box(modifier.size(size).clip(CircleShape).background(ringColor))
    } else {
        val ring = if (size < 24.dp) 2.dp else 3.dp
        Box(modifier.size(size).background(ringColor, CircleShape).padding(ring), contentAlignment = Alignment.Center) {
            AvatarBadge(avatar, size = size - ring * 2)
        }
    }
}

/** Computer face: auto [Avatar.botMix] colours with the desktop icon (not a human shape). */
@Composable
fun BotFace(avatar: String?, size: Dp, modifier: Modifier = Modifier) {
    val mix = Avatar.parseMix(avatar) ?: Avatar.botMix(0)
    val bg = Color(mix.backgroundArgb)
    val fg = Color(mix.symbolArgb)
    Box(
        modifier.size(size).clip(CircleShape).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_computer),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

@Composable
private fun EmojiAvatar(emoji: Avatar.Emoji, size: Dp, modifier: Modifier, ring: Boolean) {
    Box(
        modifier
            .size(size)
            .then(if (ring) Modifier.border(3.dp, Theme.accent, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(Color(emoji.backgroundArgb)),
        contentAlignment = Alignment.Center,
    ) {
        EmojiPicture(emoji, size * 0.68f, moving = emoji.animated && size >= ANIMATED_MIN)
    }
}

@Composable
private fun GoogleAvatar(url: String, size: Dp, modifier: Modifier, ring: Boolean) {
    var bitmap by remember(url) { mutableStateOf(GooglePictures.get(url)) }
    DisposableEffect(url) {
        if (bitmap != null) return@DisposableEffect onDispose { }
        GooglePictures.load(url) { bitmap = it }
        onDispose { }
    }
    Box(
        modifier
            .size(size)
            .then(if (ring) Modifier.border(3.dp, Theme.accent, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(Theme.chip),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size), contentScale = ContentScale.Crop)
        } else {
            Icon(painterResource(R.drawable.ic_person), contentDescription = null, tint = Theme.muted, modifier = Modifier.size(size * 0.53f))
        }
    }
}

@Composable
private fun NeutralAvatar(size: Dp, modifier: Modifier, ring: Boolean) {
    Box(
        modifier
            .size(size)
            .then(if (ring) Modifier.border(3.dp, Theme.accent, CircleShape) else Modifier)
            .clip(CircleShape)
            .background(Theme.chip),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_person), contentDescription = null, tint = Theme.muted, modifier = Modifier.size(size * 0.53f))
    }
}

/** Small in-memory cache of Google profile pictures; loads only allowed URLs. */
private object GooglePictures {
    private val main = Handler(Looper.getMainLooper())
    private val http by lazy { OkHttpClient() }
    private val cache = ConcurrentHashMap<String, Bitmap>()
    private val waiting = ConcurrentHashMap<String, MutableList<(Bitmap?) -> Unit>>()

    fun get(url: String): Bitmap? = cache[url]

    fun load(url: String, done: (Bitmap?) -> Unit) {
        if (!Avatar.isGooglePictureUrl(url)) {
            done(null)
            return
        }
        cache[url]?.let { done(it); return }
        val queue = waiting.getOrPut(url) { mutableListOf() }
        queue += done
        if (queue.size > 1) return
        http.newCall(Request.Builder().url(url).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                finish(url, null)
            }

            override fun onResponse(call: Call, response: Response) {
                val bytes = response.use { if (it.isSuccessful) it.body?.bytes() else null }
                val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                if (bmp != null) cache[url] = bmp
                // Bound the cache so a long friends list cannot keep every photo forever.
                if (cache.size > 40) cache.keys.take(10).forEach { cache.remove(it) }
                finish(url, bmp)
            }
        })
    }

    private fun finish(url: String, bitmap: Bitmap?) = main.post {
        waiting.remove(url)?.forEach { it(bitmap) }
    }
}
