package com.ardeman.krida.congklak

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.TextureView
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakSeeds
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.VoxelStage
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** How wide the rendered game view is, in card heights. A narrower card crops to the left
 *  end; a wider card scales the same picture to cover the well. Same as iOS. */
private const val WIDTH_PER_HEIGHT = 4.4f

/** Left-most fraction of that picture that must stay in frame. Tighter than this and a tall
 *  card shows only the store's wooden curve, with no holes. */
private const val MIN_SHOWN = 0.42f

/** Card pictures. The build ships one per game; a missing picture is still drawn on first launch. */
internal object PreviewFiles {
    /** Bump to drop pictures already cached on devices (2: perang kapal ships were clipped). */
    private const val REVISION = 2
    private val cards = listOf("congklak", "ular", "ludo", "perang", "gaple", "balok")

    /** True when every board card was generated into this build. */
    fun cardsReady(context: Context): Boolean = cards.all { asset(context, it) != null }

    fun load(context: Context, key: String, size: IntSize): Bitmap? {
        asset(context, key)?.let { return it }
        val file = file(context, key, size)
        if (!file.exists()) return null
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        return bitmap.takeIf { hasBoard(it) }
    }

    fun asset(context: Context, key: String): Bitmap? {
        val name = when (key) {
            "ular_tangga" -> "ular"
            "perang_kapal" -> "perang"
            else -> key
        }
        return runCatching {
            context.assets.open("card-previews/card-preview-$name.webp").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.takeIf { hasBoard(it) }
    }

    fun save(context: Context, key: String, size: IntSize, bitmap: Bitmap) {
        if (!hasBoard(bitmap)) return
        val file = file(context, key, size)
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A board has sharp neighbouring colours. A flat or gradient frame does not. */
    fun hasBoard(bitmap: Bitmap): Boolean {
        if (bitmap.width < 8 || bitmap.height < 6) return false
        var edges = 0
        val cols = 8
        val rows = 6
        fun at(c: Int, r: Int) = bitmap.getPixel(c * (bitmap.width - 1) / (cols - 1), r * (bitmap.height - 1) / (rows - 1))
        fun jump(a: Int, b: Int): Boolean {
            val dr = abs((a shr 16 and 255) - (b shr 16 and 255))
            val dg = abs((a shr 8 and 255) - (b shr 8 and 255))
            val db = abs((a and 255) - (b and 255))
            return dr + dg + db > 28
        }
        for (r in 0 until rows) for (c in 0 until cols) {
            if (c + 1 < cols && jump(at(c, r), at(c + 1, r))) edges++
            if (r + 1 < rows && jump(at(c, r), at(c, r + 1))) edges++
        }
        return edges >= 3
    }

    private fun file(context: Context, key: String, size: IntSize) =
        File(context.cacheDir, "card-previews-$REVISION/$key-${size.width}x${size.height}.png")
}

/** The last snapshot per game and the size it was rendered at, kept for the next visit to the menu. */
private val cached = HashMap<String, Pair<IntSize, Bitmap>>()

/**
 * The real voxel board as a still picture, for the menu's congklak card: the start position
 * from the near side. A phone-width card shows the left end (your store and the first holes);
 * a wider card scales that picture until the well is covered, and a tall card (tablet) has its own
 * picture from higher up, with the board's whole depth (drawn on an iPad, see
 * `scripts/bake-card-previews.sh`). Drawn once with Filament on a
 * [TextureView], snapshotted, and then shown as an image, so the menu doesn't keep a second
 * renderer running. [onReady] is called once the snapshot is shown.
 */
@Composable
fun BoardPreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) {
    BoxWithConstraints(modifier) {
        val context = LocalContext.current
        val tall = maxWidth < maxHeight * (WIDTH_PER_HEIGHT * MIN_SHOWN)
        val picture = remember(tall) { if (tall) PreviewFiles.asset(context, "congklak-tall") else null }
        if (picture != null) {
            LaunchedEffect(Unit) { onReady() }
            Image(
                picture.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().background(Theme.backdropBrush),
                contentScale = ContentScale.Crop,
                alignment = Alignment.CenterStart,
            )
        } else {
            VoxelPreview("congklak", WIDTH_PER_HEIGHT, Modifier.fillMaxSize(), onReady) { view ->
                BoardRenderer(view).apply {
                    setSeedTargets(CongklakSeeds(CongklakGame.initialState(tembakAfterStore = false).pits).targets())
                }
            }
        }
    }
}

/**
 * A game's voxel scene as a still picture for the menu: [create] builds the renderer on a
 * [TextureView], which is drawn once, snapshotted (cached under [key]) and shown as an image.
 * With [widthPerHeight] the snapshot is that many heights wide. The picture then covers the
 * card: a narrower well keeps the left end, a wider well scales it up and trims top and bottom.
 * Pictures are cropped, never stretched.
 */
@Composable
fun VoxelPreview(
    key: String,
    widthPerHeight: Float?,
    modifier: Modifier = Modifier,
    onReady: () -> Unit = {},
    create: (TextureView) -> VoxelStage,
) {
    BoxWithConstraints(modifier.background(Theme.backdropBrush).clipToBounds().clearAndSetSemantics {}) {
        val w = widthPerHeight?.let { (constraints.maxHeight * it).roundToInt() } ?: constraints.maxWidth
        val size = IntSize(w, constraints.maxHeight)
        if (size.height <= 0 || size.width <= 0) return@BoxWithConstraints
        val widthDp = with(LocalDensity.current) { size.width.toDp() }
        // The live view stays at the snapshot width. The still picture always covers the well,
        // aligned to the left so a narrow card keeps the store end.
        val stage = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(widthDp).fillMaxHeight()
        val context = LocalContext.current
        // The picture made on the first launch. Later visits show it and never start a renderer.
        remember(key, size) {
            if (cached[key]?.first != size) {
                PreviewFiles.load(context, key, size)?.let { cached[key] = size to it }
            }
        }
        val hit = cached[key]?.takeIf { it.first == size }?.second
        // The last good picture, so a rotate doesn't flash the peach while the new size renders.
        var hold by remember(key) { mutableStateOf(cached[key]?.second) }

        if (hit != null) {
            LaunchedEffect(size) { onReady() }
            PreviewPicture(hit, widthPerHeight)
            return@BoxWithConstraints
        }
        Box(Modifier.fillMaxSize()) {
            key(key, size) {
                Snapshot(key, size, stage, widthPerHeight, onReady, create) { shot -> hold = shot }
            }
            hold?.let { shot -> PreviewPicture(shot, widthPerHeight) }
        }
    }
}

/**
 * The still board. [widthPerHeight] is the snapshot's aspect. A tall well must not zoom
 * past [MIN_SHOWN] of that width, or the card shows the store's curve and no seeds.
 */
@Composable
private fun PreviewPicture(bitmap: Bitmap, widthPerHeight: Float?) {
    if (widthPerHeight == null) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.Center)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wellAspect = if (maxHeight.value > 0f) maxWidth / maxHeight else widthPerHeight
        val shownIfCover = wellAspect / widthPerHeight
        if (shownIfCover >= MIN_SHOWN) {
            Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.CenterStart)
        } else {
            val imageW = maxWidth / MIN_SHOWN
            val imageH = imageW / widthPerHeight
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.align(Alignment.TopStart).width(imageW).height(imageH),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** Renders the scene at [size] pixels once, then shows the snapshot in its place. */
@Composable
private fun Snapshot(
    key: String,
    size: IntSize,
    fill: Modifier,
    widthPerHeight: Float?,
    onReady: () -> Unit,
    create: (TextureView) -> VoxelStage,
    onShot: (Bitmap) -> Unit,
) {
    var image by remember { mutableStateOf(cached[key]?.takeIf { it.first == size }?.second) }
    val shown = image
    if (shown != null) {
        LaunchedEffect(Unit) { onReady() }
        PreviewPicture(shown, widthPerHeight)
        return
    }

    // Building the Filament engine blocks the main thread for a moment: let the loading
    // screen reach the screen first.
    var mounted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        withFrameNanos {}
        mounted = true
    }
    if (!mounted) {
        Box(fill.background(Theme.backdropBrush))
        return
    }

    var textureView by remember { mutableStateOf<TextureView?>(null) }
    var renderer by remember { mutableStateOf<VoxelStage?>(null) }
    val context = LocalContext.current
    AndroidView(
        modifier = fill,
        factory = { ctx ->
            TextureView(ctx).also { view ->
                textureView = view
                renderer = create(view).apply { resume() }
            }
        },
        onRelease = { renderer?.destroy(); renderer = null; textureView = null },
    )
    // Covers the live view until the snapshot replaces it: an empty TextureView shows white,
    // and hiding the view itself (alpha 0) stops it from taking new frames.
    Box(Modifier.fillMaxSize().background(Theme.backdropBrush))
    LaunchedEffect(renderer) {
        val board = renderer ?: return@LaunchedEffect
        // A rendered frame takes a moment to reach the texture, and the first one can be
        // dropped: keep asking for frames until the snapshot has the board in it.
        repeat(40) {
            delay(100)
            if (!board.hasDrawn) return@repeat
            val shot = textureView?.bitmap
            if (shot != null && PreviewFiles.hasBoard(shot)) {
                PreviewFiles.save(context, key, size, shot)
                cached[key] = size to shot
                image = shot
                onShot(shot)
                return@LaunchedEffect
            }
            board.invalidate()
        }
    }
}
