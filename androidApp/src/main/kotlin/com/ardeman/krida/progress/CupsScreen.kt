package com.ardeman.krida.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Plus
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.nearby.NearbyFrame
import com.ardeman.krida.nearby.card
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

@Composable
fun CupsScreen(onBack: () -> Unit, openCupId: String? = null) {
    var selected by remember { mutableStateOf(openCupId) }
    if (selected != null) {
        CupDetailScreen(id = selected!!, onBack = { selected = null })
    } else {
        CupsHubScreen(onBack = onBack, onOpen = { selected = it })
    }
}

@Composable
private fun CupsHubScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    var catalogue by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) {
        catalogue = withContext(Dispatchers.IO) { loadCups() }
    }
    NearbyFrame(
        stringResource(R.string.cups_title),
        stringResource(R.string.cups_subtitle),
        true,
        stringResource(R.string.congklak_back),
        onBack,
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val weekly = catalogue?.optJSONObject("weekly")
            if (weekly != null) {
                CupCard(weekly, onOpen)
            } else {
                Text(stringResource(R.string.cups_loading), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            }
            val plus = catalogue?.optJSONArray("plus")
            if (plus != null && plus.length() > 0) {
                CupCard(plus.getJSONObject(0), onOpen)
            }
        }
    }
}

@Composable
private fun CupCard(cup: JSONObject, onOpen: (String) -> Unit) {
    val id = cup.optString("id")
    val kind = cup.optString("kind")
    Column(
        Modifier.fillMaxWidth().card().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(if (kind == "weekly") R.string.cups_weekly else R.string.cups_plus),
            style = Theme.font(12, FontWeight.ExtraBold, Theme.muted),
        )
        Text(cup.optString("title"), style = Theme.font(18, FontWeight.ExtraBold, Theme.ink))
        Text(statusLine(cup), style = Theme.font(14, FontWeight.Bold, Theme.muted))
        val prizes = cup.optJSONArray("prizes")
        if (prizes != null && prizes.length() > 0) {
            Text(prizes.getJSONObject(0).optString("label"), style = Theme.font(13, FontWeight.Bold, Theme.accent))
        }
        PrimaryButton(enterLabel(cup), { onOpen(id) }, height = 44.dp)
    }
}

@Composable
private fun CupDetailScreen(id: String, onBack: () -> Unit) {
    var cup by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(id) {
        cup = withContext(Dispatchers.IO) { loadCup(id) }
    }
    val c = cup
    NearbyFrame(
        c?.optString("title") ?: stringResource(R.string.cups_title),
        stringResource(R.string.cups_detail_subtitle),
        true,
        stringResource(R.string.congklak_back),
        onBack,
    ) {
        if (c == null) {
            Text(stringResource(R.string.cups_loading), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            return@NearbyFrame
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.cups_schedule), style = Theme.font(12, FontWeight.ExtraBold, Theme.muted))
                Text(
                    stringResource(
                        R.string.cups_check_in_window,
                        formatTime(c.optLong("checkInAt")),
                        formatTime(c.optLong("checkInEnd")),
                    ),
                    style = Theme.font(15, FontWeight.Bold, Theme.ink),
                )
                Text(statusLine(c), style = Theme.font(14, FontWeight.Bold, Theme.muted))
                Text(stringResource(R.string.cups_sponsors), style = Theme.font(12, FontWeight.Bold, Theme.muted))
            }
            Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.cups_prizes), style = Theme.font(12, FontWeight.ExtraBold, Theme.muted))
                val prizes = c.optJSONArray("prizes") ?: JSONArray()
                for (i in 0 until prizes.length()) {
                    val p = prizes.getJSONObject(i)
                    Text(
                        "${p.optInt("place")}. ${p.optString("label")}",
                        style = Theme.font(15, FontWeight.Bold, Theme.ink),
                    )
                }
                if (c.optString("kind") == "plus") {
                    Text(stringResource(R.string.cups_merch_note), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.cups_rules), {}, Modifier.weight(1f), height = 48.dp)
                PrimaryButton(enterActionLabel(c), {}, Modifier.weight(1f), enabled = false, height = 48.dp)
            }
        }
    }
}

@Composable
private fun statusLine(cup: JSONObject): String = when (cup.optString("status")) {
    "check_in" -> stringResource(R.string.cups_status_check_in)
    "live" -> stringResource(R.string.cups_status_live)
    "ended" -> stringResource(R.string.cups_status_ended)
    else -> stringResource(R.string.cups_status_upcoming)
}

@Composable
private fun enterLabel(cup: JSONObject): String {
    val stars = cup.optInt("entryStars")
    return if (stars > 0) stringResource(R.string.cups_enter_stars, stars)
    else stringResource(R.string.cups_enter)
}

@Composable
private fun enterActionLabel(cup: JSONObject): String {
    val signedIn = Account.user != null
    val stars = Progress.state.stars
    val plusOk = PlusStore.status == Plus.Status.ACTIVE || PlusStore.status == Plus.Status.GRACE
    val kind = cup.optString("kind")
    val need = cup.optInt("entryStars")
    return when {
        !signedIn -> stringResource(R.string.cups_sign_in)
        kind == "plus" && !plusOk -> stringResource(R.string.cups_need_plus)
        kind == "weekly" && stars < need -> stringResource(R.string.cups_need_stars, need)
        else -> stringResource(R.string.cups_opens_at_check_in)
    }
}

private fun formatTime(ms: Long): String =
    if (ms <= 0L) "—" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

private val http = OkHttpClient()

private fun loadCups(): JSONObject? = getJson("${Krida.RELAY_URL}/v1/cups")

private fun loadCup(id: String): JSONObject? =
    getJson("${Krida.RELAY_URL}/v1/cups/${java.net.URLEncoder.encode(id, Charsets.UTF_8)}")

private fun getJson(url: String): JSONObject? = try {
    val req = Request.Builder().url(url).get().build()
    http.newCall(req).execute().use { res ->
        if (!res.isSuccessful) return null
        JSONObject(res.body?.string() ?: return null)
    }
} catch (_: Exception) {
    null
}
