package com.ardeman.krida.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/** For a dialog's scrim: a tap outside the card closes it, and never reaches the screen below. */
@Composable
fun Modifier.closeOnTap(onDismiss: () -> Unit): Modifier {
    val dismiss by rememberUpdatedState(onDismiss)
    return pointerInput(Unit) { detectTapGestures { dismiss() } }
}

/** For the card on a [closeOnTap] scrim: a tap on the card itself doesn't close it. */
fun Modifier.keepTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }
