package com.ardeman.krida.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R

/** [links] are tried in order: the Play app, then the web. [linksEn] replaces them outside Indonesian. */
private class OtherApp(
    val name: String,
    @DrawableRes val icon: Int,
    @StringRes val detail: Int,
    val links: List<String>,
    val linksEn: List<String> = links,
)

private fun play(id: String) = listOf("market://details?id=$id", "https://play.google.com/store/apps/details?id=$id")

/** An app not on Google Play yet opens its website: swap in [play] when its listing is live. */
private val otherApps = listOf(
    OtherApp("Coba Lagi", R.drawable.app_cobalagi, R.string.more_apps_cobalagi, play("com.ardeman.cobalagi")),
    OtherApp(
        "Bedug", R.drawable.app_bedug, R.string.more_apps_bedug,
        links = listOf("https://bedug.ardeman.com/"), linksEn = listOf("https://bedug.ardeman.com/en/"),
    ),
    OtherApp("Bilah Aksara", R.drawable.app_bilahaksara, R.string.more_apps_bilahaksara, listOf("https://bilahaksara.ardeman.com/")),
)

/** The owner's other apps, last in the menu's play column. Each row opens its store page or website. Same as iOS. */
@Composable
fun MoreAppsCard() {
    val context = LocalContext.current
    val indonesian = LocalConfiguration.current.locales[0].language in setOf("id", "in")
    Column(
        Modifier.fillMaxWidth().clay(RoundedCornerShape(20.dp)).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.more_apps_title),
            Modifier.padding(horizontal = 18.dp),
            style = Theme.font(13, FontWeight.SemiBold, Theme.muted),
        )
        otherApps.forEach { app ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); openFirst(context, if (indonesian) app.links else app.linksEn) }
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(painterResource(app.icon), contentDescription = null, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f)) {
                    Text(app.name, style = Theme.font(16, FontWeight.Bold, Theme.ink))
                    Text(stringResource(app.detail), style = Theme.font(13, FontWeight.Normal, Theme.muted))
                }
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = Theme.accent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private fun openFirst(context: Context, links: List<String>) {
    for (url in links) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            return
        } catch (_: ActivityNotFoundException) {
            // Nothing opens this one (no Play app): try the next.
        }
    }
}
