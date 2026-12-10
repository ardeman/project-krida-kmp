package com.ardeman.krida.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import androidx.compose.ui.res.stringResource
import com.ardeman.krida.core.games.DieSketch
import com.ardeman.krida.core.protocol.Krida
import kotlinx.coroutines.delay

/** The last face filled in [rounds], or 0 before anyone has thrown. */
fun latestDiceFace(rounds: List<List<Int>>): Int {
    var face = 0
    for (round in rounds) for (value in round) if (value > 0) face = value
    return face
}

/** Who just threw, and the face. Throws in a round fill from the lowest seat. */
fun lastDiceThrow(rounds: List<List<Int>>): Pair<Int, Int>? {
    val round = rounds.lastOrNull { row -> row.any { it > 0 } } ?: return null
    val seat = round.indexOfLast { it > 0 }
    return if (seat < 0) null else seat to round[seat]
}

private const val REVEAL_MS = 1_600L

/**
 * Keeps the dice card up through the last throw, so every seat — a person on another
 * phone, or a computer — is seen to roll before play starts.
 */
@Composable
fun DiceOffGate(
    opening: Boolean,
    rounds: List<List<Int>>,
    onVisible: (Boolean) -> Unit,
    cover: @Composable (waiting: Boolean) -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(opening, rounds) {
        if (opening) {
            shown = true
            waiting = true
        } else if (shown && rounds.any { row -> row.any { it > 0 } }) {
            waiting = false
            delay(REVEAL_MS)
            shown = false
        }
    }
    SideEffect { onVisible(shown) }
    if (shown) cover(waiting)
}

private const val THROW_SECONDS = 1.1f

/**
 * The opening throw, in place of a wheel. The snakes-and-ladders die tumbles while it waits; tap
 * it and it spins, hops and lands with the host's face toward you. Covers the board so a placement
 * cannot start early.
 */
@Composable
fun DiceOffCover(
    rounds: List<List<Int>>,
    tie: Boolean,
    yours: Boolean,
    name: String,
    /** Who made the latest throw; empty before anyone has thrown. */
    rolledName: String,
    /** False for the moment after the order is set, while the last roll is still on screen. */
    waiting: Boolean,
    enabled: Boolean,
    onThrow: () -> Unit,
) {
    val face = latestDiceFace(rounds)
    // Throws filled so far: seeds the spin, so a repeated face still tumbles differently.
    val spin = rounds.sumOf { row -> row.count { it > 0 } }
    var landed by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    // Seconds since the card opened, ticked every frame while it is on screen.
    var now by remember { mutableFloatStateOf(0f) }
    // When the latest throw started, and the pose it left from; null while the die waits.
    var thrownAt by remember { mutableStateOf<Float?>(null) }
    var from by remember { mutableStateOf(DieSketch.idle(0f)) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now = (it - start) / 1e9f }
    }
    fun progress(): Float? = thrownAt?.takeIf { face > 0 }?.let { ((now - it) / THROW_SECONDS).coerceIn(0f, 1f) }
    fun pose(): FloatArray = progress()?.let { DieSketch.thrown(from, face, spin, it) } ?: DieSketch.idle(now)
    LaunchedEffect(rounds) {
        sent = false
        landed = false
        if (face == 0) {
            thrownAt = null
            return@LaunchedEffect
        }
        // Leave from the pose on screen.
        from = pose()
        thrownAt = now
        delay((THROW_SECONDS * 1000).toLong())
        landed = true
        Sounds.play(Sounds.Effect.Die)
        Sounds.sayDie(face)
    }
    // The next line (a tie, whose throw) and the timer wait until the last throw has landed.
    val settled = face == 0 || landed
    // Asks this seat to throw: the opening call, or "roll again" once a tie's face was spoken.
    LaunchedEffect(rounds, waiting && yours && settled) {
        if (!(waiting && yours && settled)) return@LaunchedEffect
        if (tie) {
            delay(900L)
            Sounds.say(Sounds.Line.RollAgain)
        } else if (face == 0) {
            Sounds.say(Sounds.Line.DiceOff)
        }
    }
    // Same throw timer as ludo and ular tangga: at 0 the phone throws for this seat.
    val canThrow = enabled && waiting && yours && !sent && settled
    val total = (Krida.ROLL_TURN_MS / 1000L).toInt()
    var seconds by remember { mutableIntStateOf(0) }
    fun throwDie() {
        sent = true
        Sounds.play(Sounds.Effect.Tap)
        onThrow()
    }
    LaunchedEffect(rounds, canThrow) {
        if (!canThrow) {
            seconds = 0
            return@LaunchedEffect
        }
        seconds = total
        while (seconds > 0) {
            delay(1000L)
            seconds -= 1
        }
        throwDie()
    }
    val sink = remember { MutableInteractionSource() }
    // The dim lets taps through so the header (back, settings, help) still works; the
    // boards ignore moves while the card is up.
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.clickable(sink, null) {}
                .clip(RoundedCornerShape(20.dp)).background(Theme.surface)
                .border(1.5.dp, Theme.line, RoundedCornerShape(20.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (landed && rolledName.isNotEmpty() && face > 0) {
                Text(
                    stringResource(R.string.ular_dice_off_rolled, rolledName, face),
                    style = Theme.font(16, FontWeight.Bold, Theme.ink),
                    textAlign = TextAlign.Center,
                )
            }
            if (waiting && settled) {
                Text(
                    when {
                        tie && yours -> stringResource(R.string.ular_dice_off_tie_you)
                        tie -> stringResource(R.string.ular_dice_off_tie, name)
                        yours -> stringResource(R.string.ular_dice_off_you)
                        else -> stringResource(R.string.ular_dice_off_of, name)
                    },
                    style = Theme.font(16, FontWeight.Bold, Theme.ink),
                    textAlign = TextAlign.Center,
                )
            }
            CardDie(
                pose(),
                progress()?.let(DieSketch::hop) ?: 0f,
                Modifier.size(104.dp, 116.dp).clickable(enabled = canThrow, onClick = ::throwDie),
            )
            TurnTimer(seconds, total, auto = false, onResume = {}, size = 36.dp)
        }
    }
}

/** The snakes-and-ladders die, drawn flat from [DieSketch]'s quads; [hop] is in die half-edges. */
@Composable
private fun CardDie(rotation: FloatArray, hop: Float, modifier: Modifier) {
    Canvas(modifier) {
        val scale = minOf(size.width, size.height) / (2 * DieSketch.REACH)
        // Rest low in the frame so a hop stays inside it.
        val cx = size.width / 2
        val cy = size.height - DieSketch.REACH * scale - hop * scale
        for (quad in DieSketch.quads(rotation)) {
            val path = Path().apply {
                for (k in 0 until 4) {
                    val x = cx + quad.points[2 * k] * scale
                    val y = cy - quad.points[2 * k + 1] * scale
                    if (k == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            val color = Color(quad.r.coerceIn(0f, 1f), quad.g.coerceIn(0f, 1f), quad.b.coerceIn(0f, 1f))
            drawPath(path, color)
            // A hairline in the same color closes the seams between faces.
            drawPath(path, color, style = Stroke(1f))
        }
    }
}
