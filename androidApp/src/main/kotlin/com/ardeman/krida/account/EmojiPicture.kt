package com.ardeman.krida.account

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.ui.reduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A Noto emoji. [moving] plays its animation while it is on screen, the app is in front and the
 * phone allows motion; otherwise, before Android 9, and until [EmojiMotion] has the moving
 * picture, the still one from the assets shows.
 */
@Composable
fun EmojiPicture(emoji: Avatar.Emoji, size: Dp, moving: Boolean) {
    val assets = LocalContext.current.assets
    var visible by remember { mutableStateOf(true) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val modifier = Modifier.size(size).onGloballyPositioned { visible = !it.boundsInWindow().isEmpty }
    val plays = moving && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !reduceMotion()
    if (plays && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        MovingEmoji(emoji, assets, running = visible && lifecycle.isAtLeast(Lifecycle.State.RESUMED), modifier)
    } else {
        StillEmoji(emoji, assets, modifier)
    }
}

@Composable
private fun StillEmoji(emoji: Avatar.Emoji, assets: AssetManager, modifier: Modifier) {
    val picture = remember(emoji.emoji) { StillEmojis.get(assets, emoji.stillFile) } ?: return
    Image(picture.asImageBitmap(), contentDescription = null, modifier = modifier)
}

@RequiresApi(Build.VERSION_CODES.P)
@Composable
private fun MovingEmoji(emoji: Avatar.Emoji, assets: AssetManager, running: Boolean, modifier: Modifier) {
    var drawable by remember(emoji.emoji) { mutableStateOf<AnimatedImageDrawable?>(null) }
    var frame by remember { mutableIntStateOf(0) }
    val cache = LocalContext.current.cacheDir
    // Tries again when a picture arrives from another phone, and on each return to the screen.
    val arrived = if (drawable == null) EmojiMotion.saved else 0
    LaunchedEffect(emoji.emoji, running, arrived) {
        if (!running || drawable != null) return@LaunchedEffect
        drawable = withContext(Dispatchers.IO) {
            EmojiMotion.get(cache, emoji.emoji)?.let { file ->
                runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) as? AnimatedImageDrawable }.getOrNull()
            }
        }
    }
    val shown = drawable ?: return StillEmoji(emoji, assets, modifier)
    DisposableEffect(shown, running) {
        val main = Handler(Looper.getMainLooper())
        shown.callback = object : Drawable.Callback {
            override fun invalidateDrawable(who: Drawable) { frame++ }
            override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) {
                main.postDelayed(what, (time - SystemClock.uptimeMillis()).coerceAtLeast(0))
            }
            override fun unscheduleDrawable(who: Drawable, what: Runnable) = main.removeCallbacks(what)
        }
        if (running) shown.start()
        onDispose {
            shown.stop()
            shown.callback = null
            main.removeCallbacksAndMessages(null)
        }
    }
    Canvas(modifier) {
        frame // Read so each new frame draws again.
        drawIntoCanvas {
            shown.setBounds(0, 0, this.size.width.toInt(), this.size.height.toInt())
            shown.draw(it.nativeCanvas)
        }
    }
}

/** The still pictures drawn lately; each is about 64 KB decoded. */
private object StillEmojis {
    private val cache = LruCache<String, Bitmap>(64)

    fun get(assets: AssetManager, file: String): Bitmap? = cache.get(file) ?: runCatching {
        assets.open("emoji/$file.webp").use { BitmapFactory.decodeStream(it) }
    }.getOrNull()?.also { cache.put(file, it) }
}
