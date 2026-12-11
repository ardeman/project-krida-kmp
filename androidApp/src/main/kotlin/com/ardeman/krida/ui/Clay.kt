package com.ardeman.krida.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * Claymorphism, the same recipe as the website (`web/src/styles/global.css`): a cream slab with
 * a warm rim, a light glow above-left, a soft shade below-right, and an inner highlight and
 * shade so it reads as a puffy lump. [Clay.Card] is the web's size; small controls use less.
 */
enum class Clay(val drop: Float, val glow: Float, val blur: Float) {
    /** Cards, dialogs, panels. */
    Card(1f, 1f, 1f),
    /** Buttons, pills, seats, chips. */
    Control(0.45f, 0.5f, 0.55f),
    /** A small seat tile on a busy board. */
    Tile(0.3f, 0.35f, 0.4f),
}

/**
 * A Compose shadow radius for a CSS blur. Compose hands the radius to `BlurMaskFilter`, which
 * blurs about twice as wide as SwiftUI's `shadow(radius:)` with iOS's halved values; this
 * keeps both platforms the same (tighter than the web's soft glow).
 */
private fun blur(css: Float) = (css * 0.43f).dp

/** Room around a [Clay.Control] slab inside a popup, which clips to its content. */
val ClayMargin = 10.dp

private val claySoft get() = if (Theme.dark) Color(0x8C5A4030) else Color(0xD9FFF7EC)
private val clayDrop get() = if (Theme.dark) Color(0x8C000000) else Color(0x385A3012)
private val clayInsetHi get() = if (Theme.dark) Color(0x14FFD6AA) else Color(0xBFFFFFFF)
private val clayInsetLo get() = if (Theme.dark) Color(0x73000000) else Color(0x2E8F552A)

/** The rim: light at the top-left, warm brown at the bottom-right. */
val clayRim: Brush
    get() = Brush.linearGradient(
        if (Theme.dark) listOf(Color(0x33FFD6AA), Color(0x8C000000)) else listOf(Color(0xF2FFFCF6), Color(0x618F552A)),
        start = Offset.Zero,
        end = Offset.Infinite,
    )

/**
 * A raised clay slab in [shape]. Clips what follows, like the flat card did. On a dark or
 * accent [fill] the inner light and shade adjust so the lump still shows. [border] replaces
 * the rim (a live seat in its colour, a chosen option in accent).
 */
fun Modifier.clay(
    shape: Shape,
    fill: Color = Theme.surface,
    size: Clay = Clay.Card,
    border: BorderStroke? = null,
): Modifier {
    val strong = fill == Theme.accent
    val hi = if (strong) Color(0x59FFFFFF) else clayInsetHi
    val lo = if (strong) Color(0x40000000) else clayInsetLo
    return this
        .clayShadows(shape, fill, size)
        .clip(shape)
        .background(fill)
        .innerShadow(shape, Shadow(radius = blur(3f), color = hi, offset = DpOffset(2.dp, 2.dp)))
        .innerShadow(shape, Shadow(radius = blur((8 * size.blur).coerceAtLeast(4f)), color = lo, offset = DpOffset(-3.dp, -4.dp)))
        .then(if (border != null) Modifier.border(border, shape) else Modifier.border(1.5.dp, if (strong) SolidAccentRim else clayRim, shape))
}

/**
 * The shade below-right and the glow above-left. Drawn with the framework shadow layer, not
 * Compose's `dropShadow`: that one renders into a bitmap too small for the blur, so the soft
 * edge ends in a square corner. Hardware canvases draw path shadows from API 28; on 26–27
 * the slab simply has no outer shadow.
 */
private fun Modifier.clayShadows(shape: Shape, fill: Color, size: Clay): Modifier {
    val drop = clayDrop.toArgb()
    val soft = claySoft.toArgb()
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(this@drawWithCache.size, layoutDirection, this@drawWithCache)) }.asAndroidPath()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = fill.toArgb() }
        val dropBlur = blur(18 * size.blur).toPx()
        val softBlur = blur(14 * size.blur).toPx()
        val dropX = (7 * size.drop).dp.toPx()
        val dropY = (10 * size.drop).dp.toPx()
        val softXY = (-5 * size.glow).dp.toPx()
        onDrawBehind {
            drawIntoCanvas { canvas ->
                paint.setShadowLayer(softBlur, softXY, softXY, soft)
                canvas.nativeCanvas.drawPath(path, paint)
                paint.setShadowLayer(dropBlur, dropX, dropY, drop)
                canvas.nativeCanvas.drawPath(path, paint)
            }
        }
    }
}

private val SolidAccentRim: Brush
    get() = Brush.linearGradient(listOf(Color(0x40FFFFFF), Color(0x33000000)), start = Offset.Zero, end = Offset.Infinite)

/** A toggle chip: raised when off, pressed in with an accent edge when [on]. Clips what follows. */
fun Modifier.clayChip(shape: Shape, on: Boolean): Modifier =
    if (on) clayInset(shape, Theme.chip).border(1.5.dp, Theme.accent, shape) else clay(shape, size = Clay.Tile)

/**
 * Pressed into the clay: a track behind a segmented picker, a pressed button, an input well.
 * Clips what follows.
 */
fun Modifier.clayInset(shape: Shape, fill: Color = Theme.track, deep: Boolean = false): Modifier = this
    .clip(shape)
    .background(fill)
    .innerShadow(shape, Shadow(radius = blur(if (deep) 6f else 5f), color = clayInsetLo, offset = DpOffset(if (deep) 3.dp else 2.dp, if (deep) 3.dp else 2.dp)))
    .innerShadow(shape, Shadow(radius = blur(3f), color = clayInsetHi, offset = DpOffset((-1).dp, (-1).dp)))
