package com.ardeman.krida.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.ardeman.krida.core.session.LinkQuality

/**
 * Quiet 4-dot link cue under a seat tile in Nearby / Online games. [bars] is how many light
 * up (0–[LinkQuality.BARS]); the rest stay dim. Hidden from accessibility — the seat name
 * already names the player.
 */
@Composable
fun LinkDots(bars: Int, on: Boolean = false, modifier: Modifier = Modifier) {
    val lit = bars.coerceIn(0, LinkQuality.BARS)
    val fill = if (on) Theme.onAccent else Theme.accent
    val empty = if (on) Theme.onAccent.copy(alpha = 0.28f) else Theme.muted.copy(alpha = 0.35f)
    Row(
        modifier.clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(LinkQuality.BARS) { i ->
            Box(
                Modifier
                    .size(4.dp)
                    .background(if (i < lit) fill else empty, CircleShape),
            )
        }
    }
}
