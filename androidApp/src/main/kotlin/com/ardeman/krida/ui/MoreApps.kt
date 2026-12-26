package com.ardeman.krida.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.core.more.AppCategory
import com.ardeman.krida.core.more.MoreApps
import com.ardeman.krida.core.more.OtherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Icons shipped with the app, by the icon file name in the list. Others are downloaded. */
private val bundledIcons = mapOf(
    "coba-lagi.png" to R.drawable.app_cobalagi,
    "bedug.png" to R.drawable.app_bedug,
    "bilah-aksara.png" to R.drawable.app_bilahaksara,
    "catat-saja.png" to R.drawable.app_catatsaja,
)

/** The shared app list: the last good copy on disk, else the bundled one; refreshed once a day. */
private object MoreAppsStore {
    private const val PREFS = "more_apps"
    private const val KEY_LIST = "list"
    private const val KEY_TIME = "fetched_at"
    private const val MAX_LIST_BYTES = 100_000L

    private val http by lazy { OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build() }
    private var tried = false

    var raw by mutableStateOf<String?>(null)
        private set

    fun load(context: Context) {
        if (raw == null) raw = prefs(context).getString(KEY_LIST, null) ?: MoreApps.BUNDLED
    }

    fun iconFile(context: Context, app: OtherApp) = File(File(context.filesDir, "more-apps"), app.iconFile)

    /** At most one try per launch. A failure keeps the current list. */
    suspend fun refresh(context: Context) {
        if (tried) return
        val now = System.currentTimeMillis()
        if (now - prefs(context).getLong(KEY_TIME, 0) in 0 until MoreApps.REFRESH_MS) return
        tried = true
        val list = withContext(Dispatchers.IO) {
            val text = get(MoreApps.URL, MAX_LIST_BYTES)?.decodeToString() ?: return@withContext null
            val apps = MoreApps.parse(text, android = true, indonesian = false).apps
            if (apps.isEmpty()) return@withContext null
            for (app in apps) {
                val file = iconFile(context, app)
                if (app.iconFile in bundledIcons || file.exists()) continue
                val bytes = get(app.icon, MoreApps.MAX_ICON_BYTES.toLong()) ?: continue
                if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) continue
                try {
                    file.parentFile?.mkdirs()
                    file.writeBytes(bytes)
                } catch (_: IOException) {
                    file.delete()
                }
            }
            text
        } ?: return
        prefs(context).edit().putString(KEY_LIST, list).putLong(KEY_TIME, now).apply()
        raw = list
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun get(url: String, max: Long): ByteArray? = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { res ->
            val source = res.body?.source()
            // Asking for one byte more than allowed tells an oversized file from a full one.
            if (!res.isSuccessful || source == null || source.request(max + 1)) null else source.readByteArray()
        }
    } catch (_: Exception) {
        null
    }
}

/** Null hides the row: an app whose icon could not be downloaded waits for the next refresh. */
@Composable
private fun iconPainter(app: OtherApp): Painter? {
    bundledIcons[app.iconFile]?.let { return painterResource(it) }
    val context = LocalContext.current
    return remember(app.iconFile) {
        BitmapFactory.decodeFile(MoreAppsStore.iconFile(context, app).path)?.let { BitmapPainter(it.asImageBitmap()) }
    }
}

/** The owner's other apps, last in the menu's play column. Each row opens its store page or website. Same as iOS. */
@Composable
fun MoreAppsCard() {
    val context = LocalContext.current
    val indonesian = Language.current(context) == Language.Lang.ID
    MoreAppsStore.load(context)
    LaunchedEffect(Unit) { MoreAppsStore.refresh(context.applicationContext) }
    val list = remember(MoreAppsStore.raw, indonesian) {
        MoreApps.parse(MoreAppsStore.raw.orEmpty(), android = true, indonesian = indonesian)
    }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // The picked category can be gone after a refresh.
    val category = picked?.takeIf { id -> list.categories.any { it.id == id } }
    val long = list.apps.size > MoreApps.SCROLL_AFTER
    Column(
        Modifier.fillMaxWidth().clay(RoundedCornerShape(20.dp)).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.more_apps_title),
            Modifier.padding(horizontal = 18.dp),
            style = Theme.font(13, FontWeight.SemiBold, Theme.muted),
        )
        if (list.categories.isNotEmpty()) CategoryFilter(list.categories, category) { picked = it }
        key(category) {
            Column(
                // A fixed height keeps the card still while filtering; the half row shows there is more.
                if (long) Modifier.height(LONG_LIST_HEIGHT).verticalScroll(rememberScrollState()) else Modifier,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                list.apps.forEach { app -> if (category == null || app.category == category) AppRow(app) }
            }
        }
    }
}

/** Three and a half rows: with the title and filter it still fits the menu on a small phone. */
private val LONG_LIST_HEIGHT = 208.dp

/** Same chips as the shop's filter. */
@Composable
private fun CategoryFilter(categories: List<AppCategory>, current: String?, onChange: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val all = stringResource(R.string.shop_filter_all)
        (listOf(null to all) + categories.map { it.id to it.name }).forEach { (id, label) ->
            Text(
                label,
                style = Theme.font(12, FontWeight.ExtraBold, if (current == id) Theme.ink else Theme.muted),
                modifier = Modifier
                    .clayChip(RoundedCornerShape(16.dp), current == id)
                    .selectable(current == id, role = Role.Tab) { Sounds.play(Sounds.Effect.Tap); onChange(id) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun AppRow(app: OtherApp) {
    val context = LocalContext.current
    val icon = iconPainter(app) ?: return
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); open(context, app.link) }
            .padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(icon, contentDescription = null, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(app.name, Modifier.weight(1f, fill = false), style = Theme.font(16, FontWeight.Bold, Theme.ink))
                if (app.status.isNotEmpty()) StatusTag(app.status)
            }
            Text(app.detail, style = Theme.font(13, FontWeight.Normal, Theme.muted))
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = Theme.accent, modifier = Modifier.size(20.dp))
    }
}

/** Where the app stands on this platform: released, in a closed test, on the web… */
@Composable
private fun StatusTag(text: String) = Text(
    text,
    Modifier.background(Theme.chip, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
    style = Theme.font(11, FontWeight.SemiBold, Theme.muted),
    maxLines = 1,
)

private const val PLAY = "https://play.google.com/store/apps/details?"

/** A Play listing opens in the Play app when there is one, else on the web. */
private fun open(context: Context, link: String) {
    val links = if (link.startsWith(PLAY)) listOf("market://details?" + link.removePrefix(PLAY), link) else listOf(link)
    for (url in links) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            return
        } catch (_: ActivityNotFoundException) {
            // Nothing opens this one (no Play app): try the next.
        }
    }
}
