package com.ardeman.krida.ui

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import androidx.compose.ui.res.stringResource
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

/**
 * The opening throw, in place of a wheel: tap the die, it tumbles, then shows the host's face.
 * Covers the board so a placement cannot start early.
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
    var angle by remember { mutableStateOf(0.0) }
    var landed by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(rounds) {
        sent = false
        landed = false
        if (face == 0) {
            angle = 0.0
            return@LaunchedEffect
        }
        repeat(18) {
            angle = it / 18.0 * Math.PI * 2
            delay(28)
        }
        angle = 0.0
        landed = true
        Sounds.sayDie(face)
    }
    val sink = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))
            .clickable(sink, null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(20.dp)).background(Theme.surface)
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
            if (waiting) {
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
            SpinningDie(
                angle,
                Modifier.size(88.dp).clickable(enabled = enabled && waiting && yours && !sent, onClick = {
                    sent = true
                    Sounds.play(Sounds.Effect.Tap)
                    onThrow()
                }),
            )
            if (landed && face > 0) {
                Text("$face", style = Theme.font(28, FontWeight.Black, Theme.ink))
            }
        }
    }
}
