package com.ardeman.krida.online

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.nearby.card
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps

/**
 * Asks a player without an account, where the law wants it, before anything about their use is
 * sent (docs/signed-out-data.md). The age comes first: under 16
 * counts as no, and the age itself is neither kept nor sent. Both answers look the same on
 * purpose, and closing means no.
 */
@Composable
fun UsageConsentCard(onAnswer: (Boolean) -> Unit, onPolicy: () -> Unit) {
    var oldEnough by rememberSaveable { mutableStateOf(false) }
    val no = { onAnswer(false) }
    BackHandler(onBack = no)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .closeOnTap(no),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .card()
                .keepTaps()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (oldEnough) R.string.usage_consent_title else R.string.usage_age_title),
                style = Theme.font(22, FontWeight.Black, Theme.ink),
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(if (oldEnough) R.string.usage_consent_detail else R.string.usage_age_detail),
                style = Theme.font(14, FontWeight.Bold, Theme.muted),
                textAlign = TextAlign.Center,
            )
            if (oldEnough) {
                Text(
                    stringResource(R.string.privacy_policy),
                    style = Theme.font(14, FontWeight.Black, Theme.accent),
                    modifier = Modifier.clickable(role = Role.Button, onClick = onPolicy).padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SecondaryButton(
                    stringResource(if (oldEnough) R.string.usage_consent_no else R.string.usage_age_under),
                    onClick = no,
                    Modifier.weight(1f),
                )
                SecondaryButton(
                    stringResource(if (oldEnough) R.string.usage_consent_yes else R.string.usage_age_over),
                    onClick = { if (oldEnough) onAnswer(true) else oldEnough = true },
                    Modifier.weight(1f),
                )
            }
        }
    }
}
