package com.ardeman.krida.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import com.ardeman.krida.R
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Colors and type from the agreed UI mockup (terracotta backdrop, wood, cream cards); same values as
 * iOS Theme.swift. The screen colors follow the system's light or dark theme ([dark], set when
 * the activity is created; a theme change recreates it). Wood, pit, seed and gold are the
 * boards' own colors and stay the same in both themes.
 */
object Theme {
    /** True in the system's dark theme. */
    var dark = false

    private fun pick(light: Long, night: Long) = Color(if (dark) night else light)

    /** The backdrop's glow, top-left: a light terracotta, or a warm brown in the dark theme. */
    val backdropGlow get() = pick(0xFFF7D7B5, 0xFF3A2A1E)
    /** The backdrop's edges and the solid stand-in for it (fades, window background). */
    val backdrop get() = pick(0xFFE39A5C, 0xFF120E0B)

    /**
     * Screen backdrop behind menus and boards: a radial glow from the top-left, so the cream die
     * and the logo stand out. Same gradient as iOS and the website.
     */
    val backdropBrush: Brush
        get() {
            val colors = listOf(backdropGlow, backdrop)
            return object : ShaderBrush() {
                override fun createShader(size: Size) = RadialGradientShader(
                    center = Offset(size.width * 0.35f, size.height * 0.25f),
                    radius = size.maxDimension * 0.9f,
                    colors = colors,
                )
            }
        }
    /** Cards, buttons and dialogs on the backdrop: cream, so the clay's white highlight shows. */
    val surface get() = pick(0xFFFFF7EC, 0xFF2A221C)
    /** A softer card: the menu's game list, rows in a result list. */
    val surfaceSoft get() = pick(0xFFFFFBF5, 0xFF241D17)
    /** The highlighted row in a result list. */
    val highlight get() = pick(0xFFFBEFE3, 0xFF3A2C20)
    /** The chosen segment of a toggle, raised above [track]. */
    val raised get() = pick(0xFFFFFFFF, 0xFF4A3C30)
    val ink get() = pick(0xFF2B1D14, 0xFFF6EADC)
    /** Text on the boards' fixed light colors (tan, gold, seed), the same in both themes. */
    val inkOnLight = Color(0xFF2B1D14)
    val muted get() = pick(0xFF5A4537, 0xFFB7A593)
    val accent get() = pick(0xFFA65A26, 0xFFC9783A)
    val line get() = pick(0xFFE2CFB7, 0xFF3A3027)
    val chip get() = pick(0xFFF6E6D3, 0xFF3A2C20)
    val track get() = pick(0xFFE8D7C1, 0xFF2F2720)
    val border get() = pick(0xFFD9C6AF, 0xFF4A3D31)
    val error get() = pick(0xFFB3261E, 0xFFF2B8B5)
    val wood = Color(0xFF8A5A2E)
    val woodShadow = Color(0xFF6B4320)
    val woodDark = Color(0xFF6E4422)
    val pit = Color(0xFF3F2611)
    val seed = Color(0xFFF3E3C8)
    val tan = Color(0xFFF1D9B8)
    val gold = Color(0xFFF2B84B)
    val onAccent = Color(0xFFFBE7D3)

    /**
     * Nunito, bundled as one Latin-subset variable font (`res/font/nunito.ttf`, OFL). iOS uses
     * SF Rounded, which may not ship on Android; Nunito is the closest open rounded face.
     */
    @OptIn(ExperimentalTextApi::class)
    val fontFamily = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold, FontWeight.Black)
            .map { w -> Font(R.font.nunito, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight))) },
    )

    fun font(size: Int, weight: FontWeight = FontWeight.ExtraBold, color: Color = Color.Unspecified) =
        TextStyle(fontSize = size.sp, fontWeight = weight, color = color, fontFamily = fontFamily)
}

/** Filled terracotta button (Mulai, Buat room, Main lagi). */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    enabled: Boolean = true,
) = KridaButton(text, onClick, modifier, height, enabled, Theme.accent, Color.White, null)

/** Outlined button (Gabung pakai kode, Ke menu). */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    tint: Color = Theme.accent,
    /** Menu footer labels wrap; everywhere else stays one line. */
    maxLines: Int = 1,
) = KridaButton(
    text,
    onClick,
    modifier,
    height,
    true,
    Theme.surface,
    tint,
    if (tint == Theme.accent) BorderStroke(1.5.dp, Theme.accent) else null,
    maxLines,
)

@Composable
private fun KridaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    height: Dp,
    enabled: Boolean,
    fill: Color,
    content: Color,
    border: BorderStroke?,
    maxLines: Int = 1,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.5f)
            .then(
                if (pressed && enabled) Modifier.clayInset(shape, fill, deep = true)
                else Modifier.clay(shape, fill, Clay.Control, border)
            )
            .clickable(source, indication = null, enabled = enabled, role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() }
            .padding(horizontal = if (maxLines > 1) 10.dp else 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Theme.font(16, color = content),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** Round 44 dp icon button with a light border (back, help, close). */
@Composable
fun CircleIconButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(44.dp)
            .clay(CircleShape, size = Clay.Control)
            .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = Theme.ink, modifier = Modifier.size(22.dp))
    }
}

/** Icon tile used on mode cards: accent glyph on a light chip. */
@Composable
fun RowScope.IconTile(@DrawableRes icon: Int) {
    Box(
        Modifier.size(44.dp).clayInset(RoundedCornerShape(14.dp), Theme.chip),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Theme.accent, modifier = Modifier.size(22.dp))
    }
}

/**
 * What screens keep clear of. Landscape boards hide the system bars (swipe to peek) and keep
 * the display cutout. Portrait shows the status bar, so the HUD also starts below that band
 * (same 59dp floor as the home ears). The HUD's own 14dp padding is already inside this.
 * Always include the cutout and IME.
 */
val gameInsets: WindowInsets
    @Composable get() {
        val cutout = WindowInsets.displayCutout
        val ime = WindowInsets.ime
        if (!LocalTallWindow.current) return cutout.union(ime)
        val density = LocalDensity.current
        val topPx = maxOf(
            cutout.getTop(density),
            WindowInsets.statusBars.getTop(density),
            with(density) { 59.dp.roundToPx() },
        )
        // Screens add 14dp themselves; only the rest of the band is an inset.
        val extraTop = with(density) { (topPx.toDp() - 14.dp).coerceAtLeast(0.dp) }
        return WindowInsets(top = extraTop)
            .union(cutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .union(ime)
    }

/** True inside a [LandscapeStage] that is turned a quarter turn (see there). */
val LocalStageTurned = staticCompositionLocalOf { false }

/**
 * True when the window is taller than it is wide and the stage is not faking landscape.
 * Screens stack cards / HUD instead of using the two-column landscape layout.
 */
val LocalTallWindow = staticCompositionLocalOf { false }

/** The phone design's landscape size, in dp (the same 874×402 as iOS). */
private const val DESIGN_WIDTH = 874f
private const val DESIGN_HEIGHT = 402f
/** Portrait phone design size (swap of landscape). */
private const val PORTRAIT_WIDTH = 402f
private const val PORTRAIT_HEIGHT = 874f

/** Frame side inset: tighter in portrait so home / lobby cards use the stage width. */
fun frameSide(tall: Boolean) = if (tall) 16.dp else 24.dp

/**
 * Portrait home / NearbyFrame: brand row sits on peach **below** the status / cutout band
 * so time and signal stay free; landscape boards keep the status bar hidden.
 */
object PortraitEars {
    val iconSize = 44.dp
    val dieHeight = 36.dp
    /**
     * Optical match for the game-card title (Congklak is 20sp black; wordmark letters only
     * fill ~72% of the SVG viewBox, so the crop is taller).
     */
    val lettersHeight = 32.dp
    /** Small gap between the status / cutout band and the brand row. */
    val rowGap = 4.dp

    /** Top of the brand row: just under the status / cutout band (not level with the clock). */
    fun topPadding(band: Dp): Dp = band + rowGap

    /** Height of the ear row: die + Krida letters + crown, all on one line. */
    fun rowHeight(): Dp = maxOf(iconSize, dieHeight, lettersHeight)

    /** Bottom of the inline die / Krida / crown row (peach), so the brown card clears it. */
    fun brandBlockBottom(band: Dp): Dp = topPadding(band) + rowHeight()
}

/** The tallest landscape stage allowed, as height / width. */
private const val MAX_HEIGHT_RATIO = 3f / 4f
/** The most the phone design is grown on big screens. */
private const val MAX_SCALE = 1.5f
private const val MIN_SCALE = 0.85f

/**
 * Hosts every screen and scales the phone design to the window.
 *
 * - Wide / square: landscape design (874×402), centered; taller than 4:3 gets cream bars.
 * - Tall and [forceLandscape] false: portrait design (402×874), no rotation — menus and
 *   upright games use a stacked layout ([LocalTallWindow]).
 * - Tall and [forceLandscape] true (congklak / gaple): turns the layout a quarter turn, as
 *   before. Needed when Android 16 ignores a landscape lock on large / foldable screens.
 *
 * A turned stage keeps clear of the window's cutout itself, so [gameInsets] are consumed
 * inside it (they would land on the wrong sides). A SurfaceView can't be turned with the
 * layout; screens check [LocalStageTurned] and use a TextureView then.
 */
@Composable
fun LandscapeStage(forceLandscape: Boolean = false, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Theme.backdropBrush)) {
        val tall = maxHeight > maxWidth
        val turned = tall && forceLandscape
        Box(
            Modifier.fillMaxSize().then(if (turned) Modifier.windowInsetsPadding(gameInsets) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val outerW = constraints.maxWidth
                val outerH = constraints.maxHeight
                val density = LocalDensity.current
                val (w, h, scale, tallLayout) = when {
                    turned -> {
                        val stageW = outerH
                        val stageH = minOf(outerW, (stageW * MAX_HEIGHT_RATIO).toInt())
                        val s = (minOf(stageW / density.density / DESIGN_WIDTH, stageH / density.density / DESIGN_HEIGHT))
                            .coerceIn(MIN_SCALE, MAX_SCALE)
                        StageMetrics(stageW, stageH, s, tallLayout = false)
                    }
                    tall -> {
                        val s = (minOf(outerW / density.density / PORTRAIT_WIDTH, outerH / density.density / PORTRAIT_HEIGHT))
                            .coerceIn(MIN_SCALE, MAX_SCALE)
                        StageMetrics(outerW, outerH, s, tallLayout = true)
                    }
                    else -> {
                        val stageW = outerW
                        val stageH = minOf(outerH, (stageW * MAX_HEIGHT_RATIO).toInt())
                        val s = (minOf(stageW / density.density / DESIGN_WIDTH, stageH / density.density / DESIGN_HEIGHT))
                            .coerceIn(MIN_SCALE, MAX_SCALE)
                        StageMetrics(stageW, stageH, s, tallLayout = false)
                    }
                }
                Box(
                    Modifier
                        .layout { measurable, _ ->
                            val placeable = measurable.measure(Constraints.fixed(w, h))
                            layout(outerW, outerH) { placeable.place((outerW - w) / 2, (outerH - h) / 2) }
                        }
                        .graphicsLayer { rotationZ = if (turned) 90f else 0f },
                ) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density * scale, density.fontScale),
                        LocalStageTurned provides turned,
                        LocalTallWindow provides tallLayout,
                    ) { content() }
                }
            }
        }
    }
}

private data class StageMetrics(val w: Int, val h: Int, val scale: Float, val tallLayout: Boolean)

/** Segmented picker on a track: the chosen option is a raised white chip. */
@Composable
internal fun <T> Segmented(
    options: List<Pair<T, String>>,
    current: T,
    label: String,
    onChange: (T) -> Unit,
    icons: List<Int>? = null,
    fill: Boolean = false,
) {
    Row(
        Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier).clayInset(RoundedCornerShape(12.dp)).padding(3.dp).semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, (value, text) ->
            val on = value == current
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.then(if (fill) Modifier.weight(1f) else Modifier).height(38.dp)
                    .then(if (on) Modifier.clay(shape, Theme.raised, Clay.Tile) else Modifier.clip(shape))
                    .clickable(role = Role.Tab) { onChange(value) }
                    .semantics { selected = on }
                    .padding(horizontal = if (fill) 6.dp else 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    icons?.getOrNull(i)?.let {
                        Icon(painterResource(it), contentDescription = null, tint = if (on) Theme.accent else Theme.muted, modifier = Modifier.size(16.dp))
                    }
                    // Shrinks a label that is a little too wide, like iOS; it would lose its last word.
                    BasicText(
                        text,
                        style = Theme.font(14, color = if (on) Theme.ink else Theme.muted),
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 10.5.sp, maxFontSize = 14.sp, stepSize = 0.25.sp),
                    )
                }
            }
        }
    }
}
