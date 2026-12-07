package com.ardeman.krida.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ardeman.krida.account.SeatAvatar

/**
 * One player's seat, shared by Ludo, ular tangga, Gaple, Battleship and Balok.
 * A white card, the pawn colour on the avatar, a small [mark] on its corner
 * (a score, a square, ships left), and an optional [detail] line. The live seat
 * is outlined in its own colour.
 */
@Composable
fun PlayerSeat(
    name: String,
    color: Color,
    avatar: String?,
    bot: Boolean,
    live: Boolean,
    modifier: Modifier = Modifier,
    mark: String? = null,
    detail: String? = null,
    linkBars: Int? = null,
    dimmed: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    val ink = if (color.luminance() > 0.6f) Theme.inkOnLight else Color.White
    Column(
        modifier
            .alpha(if (dimmed) 0.45f else 1f)
            .clip(shape)
            .background(if (live) Theme.chip else Theme.surface)
            .border(if (live) 2.dp else 1.5.dp, if (live) color else Theme.line, shape)
            .padding(6.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            SeatAvatar(avatar, color, 28.dp, bot = bot)
            if (mark != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .background(Color.White, CircleShape)
                        .padding(1.5.dp)
                        .background(color, CircleShape)
                        .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(mark, style = Theme.font(10, FontWeight.Black, ink), maxLines = 1)
                }
            }
        }
        Text(
            name,
            style = Theme.font(11, FontWeight.Bold, Theme.ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 3.dp),
        )
        if (linkBars != null) LinkDots(linkBars, modifier = Modifier.padding(top = 2.dp))
        if (detail != null) {
            Text(
                detail,
                style = Theme.font(10, FontWeight.SemiBold, Theme.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
