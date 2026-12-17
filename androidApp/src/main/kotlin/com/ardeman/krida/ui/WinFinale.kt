package com.ardeman.krida.ui

import android.provider.Settings
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ardeman.krida.R
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.WinFinale
import com.google.android.filament.Camera
import com.google.android.filament.MaterialInstance
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One place in the finale, best first: the winner, then the rest of the ranking. */
data class FinaleEntry(val name: String, val color: Color, val me: Boolean)

/**
 * The finale's clock, shared by the camera push-in on the screen ([finalePush]) and the
 * overlay ([WinFinaleGate]). -1 while no finale plays.
 */
class FinaleClock {
    var time by mutableFloatStateOf(-1f)
}

@Composable
fun rememberFinaleClock(): FinaleClock = remember { FinaleClock() }

/** The camera push-in: put on the game screen's root, around the board. */
fun Modifier.finalePush(clock: FinaleClock): Modifier = graphicsLayer {
    val s = pushScale(clock.time)
    scaleX = s
    scaleY = s
}

private fun pushScale(t: Float): Float {
    if (t < WinFinale.FLASH_END) return 1f
    val u = ((t - WinFinale.FLASH_END) / (WinFinale.PUSH_END - WinFinale.FLASH_END)).coerceIn(0f, 1f)
    val push = 1f + 0.14f * (1f - (1f - u) * (1f - u))
    // A short shake when the gong lands.
    val shake = if (t in WinFinale.PUSH_END..WinFinale.PUSH_END + 0.25f) {
        sin((t - WinFinale.PUSH_END) * 70f) * 0.012f * (1f - (t - WinFinale.PUSH_END) / 0.25f)
    } else 0f
    return push + shake
}

/**
 * Put where the result card shows once a game is over: plays the finale for [entries], then
 * shows [card]. No entries (a draw) goes straight to the card. Leaving the composition (Play
 * again) resets it for the next game. [banner] defaults to "You win!" / "Ayu wins!".
 */
@Composable
fun WinFinaleGate(
    clock: FinaleClock,
    entries: List<FinaleEntry>,
    banner: String? = null,
    /** True when the gate sits inside the node that has [finalePush], so it undoes the zoom. */
    insidePush: Boolean = true,
    card: @Composable () -> Unit,
) {
    var done by remember { mutableStateOf(false) }
    if (done || entries.isEmpty()) {
        card()
        return
    }
    val first = entries.first()
    val text = banner ?: if (first.me) stringResource(R.string.finale_you_win) else stringResource(R.string.finale_wins, first.name)
    WinFinaleOverlay(clock, text, entries, insidePush) {
        done = true
        clock.time = -1f
    }
}

@Composable
private fun WinFinaleOverlay(clock: FinaleClock, banner: String, entries: List<FinaleEntry>, insidePush: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val finale = remember { WinFinale(entries.size) }
    var renderer by remember { mutableStateOf<FinaleRenderer?>(null) }
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val mine = entries.first().me

    // Frames can pause while a seat drops (the board is rebuilt). The timeout still opens the
    // result card, which has the way out. Shared by the first tap listener, which outlives
    // recomposition.
    val ended = remember { booleanArrayOf(false) }
    fun finish() {
        if (ended[0]) return
        ended[0] = true
        onDone()
    }
    LaunchedEffect(Unit) {
        if (reduceMotion) {
            finale.seek(WinFinale.BUILD_END)
            clock.time = WinFinale.BUILD_END
            renderer?.sync()
            Sounds.play(Sounds.Effect.Flourish)
            kotlinx.coroutines.delay(1800)
            finish()
            return@LaunchedEffect
        }
        val cues = BooleanArray(4)
        fun cue(i: Int, at: Float, t: Float, play: () -> Unit) {
            if (!cues[i] && t >= at) { cues[i] = true; play() }
        }
        var last = 0L
        var t = 0f
        clock.time = 0f
        haptic(view, strong = mine)
        try {
            withTimeout((WinFinale.DURATION * 1000f).toLong() + 500L) {
                while (t < WinFinale.DURATION) {
                    androidx.compose.runtime.withFrameNanos { now ->
                        if (last != 0L) t += ((now - last) / 1e9f).coerceAtMost(0.05f)
                        last = now
                    }
                    finale.seek(t)
                    clock.time = t
                    renderer?.sync()
                    cue(0, WinFinale.PUSH_END, t) { Sounds.play(Sounds.Effect.Gong); haptic(view, strong = true) }
                    cue(1, WinFinale.SLAM_END, t) { Sounds.play(Sounds.Effect.Kendang); Sounds.play(Sounds.Effect.Shatter) }
                    cue(2, WinFinale.BUILD_END - 0.15f, t) { Sounds.play(Sounds.Effect.Flourish); haptic(view, strong = mine) }
                }
            }
        } catch (_: TimeoutCancellationException) {
        }
        finish()
    }

    val t = clock.time.coerceAtLeast(0f)
    val counter = if (insidePush) 1f / pushScale(clock.time) else 1f
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .graphicsLayer { scaleX = counter; scaleY = counter }
            .pointerInput(Unit) { detectTapGestures { finish() } },
    ) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val cover = ((t - WinFinale.SLAM_END) / 0.3f).coerceIn(0f, 1f)
        if (reduceMotion || cover > 0f) {
            Box(Modifier.fillMaxSize().alpha(if (reduceMotion) 1f else cover).background(Theme.backdropBrush))
        }
        val rays = if (reduceMotion) 1f else ((t - WinFinale.BREAK_END + 0.2f) / 0.5f).coerceIn(0f, 1f)
        if (rays > 0f) Rays(t, rays)

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).also { tv ->
                    renderer = FinaleRenderer(tv, finale, entries.map { it.color }).apply {
                        sync()
                        resume()
                    }
                    tv.tag = renderer
                }
            },
            onRelease = { tv ->
                val own = tv.tag as? FinaleRenderer
                own?.destroy()
                if (renderer === own) renderer = null
            },
        )

        if (!reduceMotion) {
            Flash(t)
            Shockwave(t)
            Letterbox(t, hPx)
        }
        Banner(banner, t, hPx, reduceMotion)
        Labels(finale, renderer, entries, t, reduceMotion, wPx, hPx)
    }
}

@Composable
private fun Rays(t: Float, alpha: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width / 2f, size.height * 0.45f)
        val r = size.maxDimension
        val spin = t * 0.25f
        for (i in 0 until 12) {
            val a = (2 * PI / 12 * i).toFloat() + spin
            val path = Path().apply {
                moveTo(c.x, c.y)
                lineTo(c.x + cos(a) * r, c.y + sin(a) * r)
                lineTo(c.x + cos(a + 0.13f) * r, c.y + sin(a + 0.13f) * r)
                close()
            }
            drawPath(path, Theme.gold.copy(alpha = 0.14f * alpha))
        }
    }
}

@Composable
private fun Flash(t: Float) {
    val first = if (t < WinFinale.FLASH_END) 0.6f * (1f - t / WinFinale.FLASH_END) else 0f
    val gong = (t - WinFinale.PUSH_END).let { if (it in 0f..0.18f) 0.3f * (1f - it / 0.18f) else 0f }
    val a = maxOf(first, gong)
    if (a > 0f) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = a)))
}

@Composable
private fun Shockwave(t: Float) {
    val age = t - WinFinale.PUSH_END
    if (age < 0f || age > 0.8f) return
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width / 2f, size.height / 2f)
        for (i in 0 until 3) {
            val a = age - i * 0.09f
            if (a <= 0f) continue
            val radius = 60.dp.toPx() + a * size.maxDimension * 0.9f
            val fade = (1f - age / 0.8f).coerceIn(0f, 1f)
            drawCircle(Theme.gold.copy(alpha = 0.75f * fade), radius, c, style = Stroke((5 - i).dp.toPx()))
        }
    }
}

@Composable
private fun Letterbox(t: Float, hPx: Float) {
    val inU = (t / WinFinale.FLASH_END).coerceIn(0f, 1f)
    val outU = ((t - WinFinale.BUILD_END) / 0.3f).coerceIn(0f, 1f)
    val k = inU * (1f - outU)
    if (k <= 0f) return
    val bar = with(LocalDensity.current) { (hPx * 0.1f * k).toDp() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(bar).background(Color.Black.copy(alpha = 0.92f)).align(Alignment.TopCenter))
        Box(Modifier.fillMaxWidth().height(bar).background(Color.Black.copy(alpha = 0.92f)).align(Alignment.BottomCenter))
        Box(Modifier.fillMaxWidth().padding(top = bar).height(2.dp).background(Theme.gold.copy(alpha = 0.8f)).align(Alignment.TopCenter))
        Box(Modifier.fillMaxWidth().padding(bottom = bar).height(2.dp).background(Theme.gold.copy(alpha = 0.8f)).align(Alignment.BottomCenter))
    }
}

@Composable
private fun Banner(text: String, t: Float, hPx: Float, still: Boolean) {
    if (!still && t < WinFinale.PUSH_END) return
    val pop = if (still) 1f else easeOutBack(((t - WinFinale.PUSH_END) / 0.35f).coerceIn(0f, 1f))
    val rise = if (still) 1f else ((t - WinFinale.BREAK_END) / (WinFinale.BUILD_END - WinFinale.BREAK_END)).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
    val scale = (0.4f + 0.6f * pop) * (1f - 0.25f * rise)
    // Centre of the screen during the slam, then up to the top while the trophy builds.
    val y = hPx * (0.5f - 0.37f * rise)
    Box(
        Modifier.fillMaxSize().wrapContentSize(Alignment.TopCenter)
            .layout { m, c ->
                val p = m.measure(c)
                layout(p.width, p.height) { p.place(0, (y - p.height / 2f).toInt()) }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        Box(
            Modifier
                .background(Theme.gold.copy(alpha = 0.45f), RoundedCornerShape(40.dp))
                .padding(6.dp),
        ) {
            Text(
                text,
                style = Theme.font(30, FontWeight.Black, Theme.ink),
                modifier = Modifier
                    .clay(RoundedCornerShape(34.dp), border = BorderStroke(2.dp, Theme.gold))
                    .padding(horizontal = 34.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun Labels(
    finale: WinFinale,
    renderer: FinaleRenderer?,
    entries: List<FinaleEntry>,
    t: Float,
    still: Boolean,
    wPx: Float,
    hPx: Float,
) {
    val a = if (still) 1f else ((t - WinFinale.BUILD_END + 0.2f) / 0.3f).coerceIn(0f, 1f)
    if (a <= 0f || renderer == null) return
    val you = stringResource(R.string.bot_you)
    val champion = if (entries[0].me) stringResource(R.string.finale_champion_you) else stringResource(R.string.finale_champion, entries[0].name)
    val count = if (finale.podium) entries.size else 1
    for (place in 0 until count) {
        val p = renderer.anchor(place) ?: continue
        if (p.x !in 0f..wPx || p.y !in 0f..hPx) continue
        val entry = entries[place]
        val text = when {
            !finale.podium -> champion
            entry.me -> you
            else -> entry.name
        }
        Box(
            Modifier.fillMaxSize().wrapContentSize(Alignment.TopStart)
                .layout { m, c ->
                    val pl = m.measure(c)
                    layout(pl.width, pl.height) {
                        val dy = if (finale.podium) -pl.height else 0
                        pl.place(IntOffset((p.x - pl.width / 2f).toInt(), (p.y + dy).toInt()))
                    }
                }
                .alpha(a),
        ) {
            Box(
                Modifier.clay(
                    RoundedCornerShape(20.dp), size = Clay.Control,
                    border = if (place == 0) BorderStroke(2.dp, Theme.gold) else null,
                ).padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(entry.color, CircleShape))
                    androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                    Text(text, style = Theme.font(if (place == 0) 16 else 14, FontWeight.Black, Theme.ink), maxLines = 1)
                }
            }
        }
    }
}

private fun easeOutBack(x: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val u = x - 1f
    return 1f + c3 * u * u * u + c1 * u * u
}

private fun haptic(view: android.view.View, strong: Boolean) {
    if (strong) Haptics.medium(view) else Haptics.light(view)
}

private object FinaleGlb {
    fun cube(i: Int) = "c$i"

    fun build(slots: Int): java.nio.ByteBuffer {
        val glb = GlbWriter()
        val mesh = glb.mesh(WinFinale.cubeMesh())
        for (i in 0 until slots) glb.node(cube(i), mesh)
        return glb.build()
    }
}

/**
 * Draws [WinFinale]'s cubes: one white cube per slot, tinted with its paint. The overlay
 * drives the time and calls [sync] each frame. Main thread only.
 */
private class FinaleRenderer(
    textureView: TextureView,
    private val finale: WinFinale,
    players: List<Color>,
) : VoxelStage(textureView, FinaleGlb.build(finale.slotCount)) {
    private val cubes = IntArray(finale.slotCount) { entity(FinaleGlb.cube(it)) }
    private val on = BooleanArray(finale.slotCount)
    private val painted = IntArray(finale.slotCount) { -1 }
    private val matrix = FloatArray(16)
    private val paints: List<MaterialInstance>

    init {
        val rm = engine.renderableManager
        val source = rm.getMaterialInstanceAt(rm.getInstance(cubes[0]), 0)
        val rgb = WinFinale.PAINT_RGB + List(4) { i ->
            val c = players.getOrElse(i) { players.lastOrNull() ?: Theme.gold }
            floatArrayOf(c.red, c.green, c.blue)
        }
        paints = rgb.map { c ->
            source.material.createInstance().also {
                it.setParameter(
                    "baseColorFactor",
                    GlbWriter.srgbToLinear(c[0]), GlbWriter.srgbToLinear(c[1]), GlbWriter.srgbToLinear(c[2]), 1f,
                )
            }
        }
        cubes.forEach { show(it, false) }
    }

    fun sync() {
        val rm = engine.renderableManager
        for (i in cubes.indices) {
            val visible = finale.visible(i)
            if (visible != on[i]) {
                on[i] = visible
                show(cubes[i], visible)
            }
            if (!visible) continue
            val p = finale.paint(i)
            if (p != painted[i]) {
                painted[i] = p
                rm.setMaterialInstanceAt(rm.getInstance(cubes[i]), 0, paints[p])
            }
            finale.matrix(i, matrix)
            setTransform(cubes[i], matrix)
        }
        invalidate()
    }

    /** Screen point (px, top-left origin) for [place]'s label. */
    fun anchor(place: Int): Offset? {
        val w = finale.labelAnchor(place) ?: return null
        if (width <= 1) return null
        val p = project(w[0], w[1], w[2])
        return Offset(p[0], p[1])
    }

    override fun onDestroy() {
        paints.forEach(engine::destroyMaterialInstance)
    }

    override fun onResize() {
        val e = WinFinale.EYE
        val c = WinFinale.TARGET
        camera.lookAt(e[0].toDouble(), e[1].toDouble(), e[2].toDouble(), c[0].toDouble(), c[1].toDouble(), c[2].toDouble(), 0.0, 1.0, 0.0)
        val dx = e[0] - c[0]
        val dy = e[1] - c[1]
        val dz = e[2] - c[2]
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        val aspect = width.toFloat() / height.coerceAtLeast(1)
        val half = maxOf(WinFinale.FIT_HALF_HEIGHT, WinFinale.FIT_HALF_WIDTH / aspect)
        val fov = Math.toDegrees(2.0 * atan((half / d).toDouble()))
        camera.setProjection(fov, aspect.toDouble(), 0.1, 80.0, Camera.Fov.VERTICAL)
    }
}
