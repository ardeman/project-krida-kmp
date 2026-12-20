package com.ardeman.krida.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R

/** True when this install is the debug app (`com.ardeman.krida.debug`). */
fun isDebugInstall(packageName: String) = packageName.endsWith(".debug")

/**
 * Faint DEBUG label on the menu die of a debug install. It does not take layout
 * space beyond the die, does not take taps, and sits on the die rather than on a control.
 */
@Composable
fun DebugMark(modifier: Modifier = Modifier) {
    if (!isDebugInstall(LocalContext.current.packageName)) return
    val label = stringResource(R.string.debug_badge_a11y)
    Text(
        stringResource(R.string.debug_badge),
        style = Theme.font(8, color = Color.White),
        modifier = modifier
            .alpha(0.78f)
            .background(Theme.ink.copy(alpha = 0.42f), RoundedCornerShape(3.dp))
            .padding(horizontal = 3.dp, vertical = 1.dp)
            .semantics { contentDescription = label },
    )
}
