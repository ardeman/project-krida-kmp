package com.ardeman.krida.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Where a seat's name plate goes, in screen pixels: over the head, or under the feet in front.
 * [side] is −1 or 1 for the outermost seats, whose plates can move outward.
 */
data class SeatSpot(val x: Float, val y: Float, val below: Boolean, val side: Int)

/** Centres a plate over (or under) a seat, kept inside the scene. */
fun Modifier.atSpot(spot: SeatSpot, aside: Dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val edge = 4.dp.roundToPx()
        // Seven or eight plates only fit when the outer ones step [aside].
        val x = spot.x.toInt() - p.width / 2 + spot.side * aside.roundToPx()
        val y = if (spot.below) spot.y.toInt() + edge else spot.y.toInt() - p.height
        p.place(
            x.coerceIn(edge, maxOf(edge, constraints.maxWidth - p.width - edge)),
            y.coerceIn(edge, maxOf(edge, constraints.maxHeight - p.height - edge)),
        )
    }
}
