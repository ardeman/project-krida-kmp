package com.ardeman.krida.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.provider.Settings
import com.ardeman.krida.R
import com.ardeman.krida.progress.ResultRewards
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.android.awaitFrame

/**
 * Shared end-of-game card chrome: dim backdrop, optional soft confetti, gold border on a win,
 * trophy in a gold circle, title, detail / "new best!", body, history chip, buttons.
 */
@Composable
fun ResultPanel(
    title: String,
    won: Boolean,
    detail: String? = null,
    note: GameRecords.Note? = null,
    draw: Boolean = false,
    /** When set with [mySeat], records XP / stars for this finish (phase 2). */
    gameId: String? = null,
    mySeat: Int? = null,
    online: Boolean = false,
    grantKey: Any? = null,
    places: List<Int>? = null,
    seatCount: Int = 0,
    content: @Composable ColumnScope.() -> Unit,
    buttons: @Composable ColumnScope.() -> Unit,
) {
    val reduce = reduceMotion()
    Box(
        Modifier.fillMaxSize().background(Theme.ink.copy(alpha = 0.45f)).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        if (won && !reduce) SoftConfetti(Modifier.fillMaxSize())
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.width(380.dp)
                .clay(shape, Theme.surface, Clay.Card, if (won) BorderStroke(2.5.dp, Theme.gold) else null)
                .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 20.dp)
                .semantics { isTraversalGroup = true },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(56.dp).background(if (won) Theme.gold.copy(alpha = 0.35f) else Theme.surfaceSoft, CircleShape)
                    .then(if (won) Modifier.border(2.dp, Theme.gold, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (draw) R.drawable.ic_equal else R.drawable.ic_trophy),
                    contentDescription = null,
                    tint = Color(0xFFC98A1B),
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(title, style = Theme.font(26, FontWeight.Black, Theme.ink))
            val detailText = buildString {
                if (!detail.isNullOrBlank()) append(detail)
                if (note?.newBest == true) {
                    if (isNotEmpty()) append(" · ")
                    append(stringResource(R.string.result_new_best))
                }
            }
            if (detailText.isNotEmpty()) {
                Text(detailText, style = Theme.font(15, FontWeight.Bold, Theme.muted))
            }
            content()
            if (gameId != null && grantKey != null) {
                ResultRewards(
                    gameId = gameId,
                    mySeat = mySeat,
                    won = won,
                    online = online,
                    key = grantKey,
                    places = places,
                    seatCount = seatCount,
                    draw = draw,
                )
            }
            historyChip(note, won)
            buttons()
        }
    }
}

@Composable
private fun historyChip(note: GameRecords.Note?, won: Boolean) {
    if (note == null) return
    val text = when {
        !won && note.bestPlace != null && note.bestPlace > 1 ->
            stringResource(R.string.result_best_place, placeLabel(note.bestPlace))
        note.wins > 0 -> stringResource(R.string.result_wins_so_far, note.wins)
        else -> return
    }
    Text(
        text,
        style = Theme.font(13, FontWeight.Bold, Theme.ink),
        modifier = Modifier
            .clay(RoundedCornerShape(12.dp), Theme.chip, Clay.Tile)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun placeLabel(place: Int): String = when (place) {
    1 -> stringResource(R.string.result_place_1)
    2 -> stringResource(R.string.result_place_2)
    3 -> stringResource(R.string.result_place_3)
    else -> stringResource(R.string.result_place_n, place)
}

/** Counts from 0 to [target] in 0.6 s, or jumps when reduce-motion is on. */
@Composable
fun countUp(target: Int, reduce: Boolean = reduceMotion()): Int {
    if (reduce || target <= 0) return target
    val anim = remember(target) { Animatable(0f) }
    LaunchedEffect(target) {
        anim.snapTo(0f)
        anim.animateTo(target.toFloat(), tween(600, easing = LinearEasing))
    }
    return anim.value.toInt()
}

@Composable
fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable
private fun SoftConfetti(modifier: Modifier = Modifier) {
    val bits = remember {
        List(28) { i ->
            val r = Random(i * 97 + 3)
            ConfettiBit(
                x = r.nextFloat(),
                y = r.nextFloat(),
                vx = (r.nextFloat() - 0.5f) * 0.04f,
                vy = 0.02f + r.nextFloat() * 0.03f,
                color = listOf(Theme.gold, Color(0xFFE85D4C), Color(0xFF4A90D9), Color.White)[i % 4],
                size = 4f + r.nextFloat() * 5f,
            )
        }
    }
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            val frame = awaitFrame()
            if (last != 0L) t = (t + ((frame - last) / 1_000_000_000f) * 0.35f) % 1f
            last = frame
        }
    }
    Canvas(modifier) {
        bits.forEach { b ->
            val x = ((b.x + b.vx * t * 40f) % 1f + 1f) % 1f * size.width
            val y = ((b.y + b.vy * t * 40f) % 1f) * size.height
            val wobble = sin((t + b.x) * 6.28f) * 8f
            drawCircle(b.color.copy(alpha = 0.55f), b.size, Offset(x + wobble, y))
        }
    }
}

private data class ConfettiBit(
    val x: Float, val y: Float, val vx: Float, val vy: Float, val color: Color, val size: Float,
)

/** Highlight for the local player's ranking row. */
fun Modifier.resultMine(mine: Boolean): Modifier =
    if (mine) then(
        Modifier
            .background(Theme.highlight, RoundedCornerShape(12.dp))
            .border(1.5.dp, Theme.gold.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) else this
