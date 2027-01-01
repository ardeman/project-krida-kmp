package com.ardeman.krida.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.frameOf
import com.ardeman.krida.account.isBot
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.protocol.Points
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** One board tap from [seat] at [spot]. [n] tells two taps apart on this device. */
data class PointEvent(val seat: Int, val spot: Int, val n: Int = next++) {
    private companion object { var next = 1 }
}

/** Appends a tap to a table's recent list, keeping only the last few. */
fun List<PointEvent>.plusPoint(seat: Int, spot: Int): List<PointEvent> =
    (this + PointEvent(seat, spot)).takeLast(Points.MAX_SHOWN)

/**
 * Fading avatars on the board for recent taps. [at] returns the screen pixel of a spot in
 * this overlay's coordinates, or null when that place is not on screen. The overlay never
 * takes taps, so a mark cannot block a move.
 */
@Composable
fun BoardPoints(
    points: List<PointEvent>,
    players: List<PlayerInfo>,
    nameOf: (Int) -> String,
    colorOf: @Composable (Int) -> Color,
    at: (Int) -> Offset?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val size = 28.dp
    val half = with(density) { (size / 2).toPx() }
    // Cameras pan while a mark is up, so re-read each spot every frame.
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(points.isNotEmpty()) {
        if (points.isEmpty()) return@LaunchedEffect
        while (true) withFrameNanos { frame++ }
    }
    Box(modifier.fillMaxSize()) {
        if (frame < 0) return@Box
        for (point in points) {
            val xy = at(point.spot) ?: continue
            key(point.n) {
                var visible by remember { mutableStateOf(true) }
                LaunchedEffect(point.n) {
                    delay(Points.SHOW_MS)
                    visible = false
                }
                if (!visible) continue
                val label = stringResource(R.string.point_here, nameOf(point.seat))
                SeatAvatar(
                    avatar = players.avatarOf(point.seat),
                    color = colorOf(point.seat),
                    size = size,
                    bot = players.isBot(point.seat),
                    frameId = players.frameOf(point.seat),
                    modifier = Modifier
                        .offset { IntOffset((xy.x - half).roundToInt(), (xy.y - half).roundToInt()) }
                        .size(size)
                        .alpha(0.62f)
                        .semantics { contentDescription = label },
                )
            }
        }
    }
}
