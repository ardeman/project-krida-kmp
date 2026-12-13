package com.ardeman.krida.progress

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.core.progress.Progression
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.progress.Plus
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.nearby.NearbyFrame
import com.ardeman.krida.nearby.card
import com.ardeman.krida.ui.Language
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Opens an assigned cup table: host or guest of a private online room. */
data class CupMatchOpen(
    val matchId: String,
    val role: String,
    val code: String,
    val gameId: String,
    val seats: Int,
)

@Composable
fun CupsScreen(
    onBack: () -> Unit,
    /** Opened from the home strip or a reminder: straight to this cup, back leaves Cups. */
    openCupId: String? = null,
    /** A reminder tap or the strip's Check in: check in as soon as the cup loads. */
    autoCheckIn: Boolean = false,
    onOpenMatch: (CupMatchOpen) -> Unit = {},
) {
    var selected by remember { mutableStateOf(openCupId) }
    if (selected != null) {
        val sel = selected!!
        CupDetailScreen(
            id = sel,
            autoCheckIn = autoCheckIn && sel == openCupId,
            onBack = { if (sel == openCupId) onBack() else selected = null },
            onOpenMatch = onOpenMatch,
        )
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
        scrolls = false,
    ) {
        Column(
            // Padding inside the scroll keeps the cards' clay shadows from being clipped.
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 12.dp),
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
    val context = LocalContext.current
    val id = cup.optString("id")
    val kind = cup.optString("kind")
    val status = cup.optString("status")
    val step = cupStep(cup)
    val start = cup.optLong("checkInAt")
    val entryStars = cup.optInt("entryStars")
    val short = kind == "weekly" && step == 0 && Progress.state.stars < entryStars
    val open = step == 0 && (status == "upcoming" || status == "check_in")
    Column(
        Modifier.fillMaxWidth().card().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (kind == "weekly") R.string.cups_weekly else R.string.cups_plus),
                style = Theme.font(12, FontWeight.ExtraBold, Theme.muted),
                modifier = Modifier.weight(1f),
            )
            if (open || step > 0) {
                Box(Modifier.height(22.dp).background(Theme.chip, CircleShape).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(
                            when (step) {
                                2 -> R.string.cups_checked_in
                                1 -> R.string.cups_youre_in_short
                                else -> R.string.cups_step_1_of_3
                            },
                        ),
                        style = Theme.font(11, FontWeight.ExtraBold, if (step > 0) Theme.accent else Theme.muted),
                    )
                }
            }
        }
        Text(stringResource(cupGameTitle(cup.optString("game"))), style = Theme.font(18, FontWeight.ExtraBold, Theme.ink))
        Text(
            if (status == "upcoming" || status == "check_in") cupWhenIn(context, start) else statusLine(cup),
            style = Theme.font(14, FontWeight.Bold, Theme.ink),
        )
        if (open) {
            Text(stringResource(R.string.cups_how, cupWhen(context, start)), style = Theme.font(13, FontWeight.Bold, Theme.muted))
        }
        val prizes = cup.optJSONArray("prizes")
        if (prizes != null && prizes.length() > 0) {
            Text(prizeText(prizes.getJSONObject(0)), style = Theme.font(13, FontWeight.Bold, Theme.accent))
        }
        when {
            short && open -> SecondaryButton(stringResource(R.string.cups_need_stars, entryStars), { onOpen(id) }, Modifier.fillMaxWidth(), height = 44.dp, tint = Theme.muted)
            open -> PrimaryButton(enterLabel(cup), { onOpen(id) }, Modifier.fillMaxWidth(), height = 44.dp)
            else -> SecondaryButton(stringResource(R.string.cups_open_cup), { onOpen(id) }, Modifier.fillMaxWidth(), height = 44.dp, tint = Theme.muted)
        }
    }
}

@Composable
private fun CupDetailScreen(id: String, autoCheckIn: Boolean, onBack: () -> Unit, onOpenMatch: (CupMatchOpen) -> Unit) {
    var cup by remember { mutableStateOf<JSONObject?>(null) }
    var standings by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0L) }
    var openedMatchId by remember { mutableStateOf<String?>(null) }
    var refunded by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    /** Enter, check in or cancel; keeps reminders and the home strip in step. */
    suspend fun act(path: String) {
        busy = true
        val next = withContext(Dispatchers.IO) { postCup(id, path) }
        if (next != null) {
            next.optInt("stars", -1).takeIf { it >= 0 }?.let { Progress.setStarsFromRelay(it) }
            refunded = next.optInt("refunded", 0)
            cup = next
            if (path == "enter") {
                CupReminders.schedule(context, next)
                CupReminders.askAfterEnter(context)
            } else {
                CupReminders.cancel(context, id)
            }
            CupsHome.refresh(context)
        }
        busy = false
    }
    LaunchedEffect(id) {
        cup = withContext(Dispatchers.IO) { loadCup(id) }
        CupReminders.refreshAllowed(context)
        val c = cup
        if (autoCheckIn && c != null && c.optString("status") == "check_in" && cupStep(c) == 1) act("check-in")
    }
    LaunchedEffect(cup?.optString("status"), cup?.optJSONObject("me")?.optBoolean("checkedIn")) {
        val status = cup?.optString("status")
        val checkedIn = cup?.optJSONObject("me")?.optBoolean("checkedIn") == true
        if (status == "check_in") {
            while (true) {
                tick = System.currentTimeMillis()
                delay(1_000)
            }
        }
        if ((status == "live" || status == "ended") && checkedIn) {
            while (true) {
                val next = withContext(Dispatchers.IO) { loadCup(id) }
                if (next != null) cup = next
                standings = withContext(Dispatchers.IO) { loadStandings(id) }
                delay(3_000)
            }
        } else if (status == "live" || status == "ended") {
            standings = withContext(Dispatchers.IO) { loadStandings(id) }
        }
    }
    val c = cup
    LaunchedEffect(c?.optJSONObject("me")?.optJSONObject("match")?.optString("matchId")) {
        val match = c?.optJSONObject("me")?.optJSONObject("match") ?: return@LaunchedEffect
        val matchId = match.optString("matchId")
        val role = match.optString("role")
        val code = match.optString("code")
        if (matchId.isEmpty() || matchId == openedMatchId) return@LaunchedEffect
        if (role == "bye" || code.isEmpty()) return@LaunchedEffect
        openedMatchId = matchId
        onOpenMatch(
            CupMatchOpen(
                matchId = matchId,
                role = role,
                code = code,
                gameId = c.optString("game"),
                seats = match.optInt("seats", 2),
            ),
        )
    }
    NearbyFrame(
        c?.let { cupName(context, it) } ?: stringResource(R.string.cups_title),
        stringResource(R.string.cups_detail_subtitle),
        true,
        stringResource(R.string.congklak_back),
        onBack,
        scrolls = false,
    ) {
        if (c == null) {
            Text(stringResource(R.string.cups_loading), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            return@NearbyFrame
        }
        val me = c.optJSONObject("me")
        val entered = me?.optBoolean("entered") == true
        val checkedIn = me?.optBoolean("checkedIn") == true
        val status = c.optString("status")
        val count = c.optInt("checkedInCount")
        val match = me?.optJSONObject("match")
        Column(
            // Padding inside the scroll keeps the cards' clay shadows from being clipped.
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CupSteps(c)
            val checkInAt = c.optLong("checkInAt")
            val checkInEnd = c.optLong("checkInEnd")
            val spent = c.optInt("entryStars")
            Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.cups_when), style = Theme.font(12, FontWeight.ExtraBold, Theme.muted))
                val now = if (tick > 0L) tick else System.currentTimeMillis()
                when (status) {
                    "upcoming" -> {
                        Text(cupWhenIn(context, checkInAt, now), style = Theme.font(15, FontWeight.Bold, Theme.ink))
                        Text(
                            stringResource(if (entered) R.string.cups_come_back_entered else R.string.cups_come_back),
                            style = Theme.font(13, FontWeight.Bold, Theme.muted),
                        )
                        Text(
                            stringResource(if (CupReminders.remindersOff) R.string.cups_reminders_off else R.string.cups_reminder_on),
                            style = Theme.font(13, FontWeight.Bold, if (entered) Theme.accent else Theme.muted),
                        )
                        if (spent > 0) {
                            Text(
                                stringResource(R.string.cups_cancel_before, cupClock(context, checkInAt), spent),
                                style = Theme.font(12, FontWeight.Bold, Theme.muted),
                            )
                        }
                    }
                    "check_in" -> {
                        if (checkedIn) {
                            Text(stringResource(R.string.cups_youre_checked_in), style = Theme.font(18, FontWeight.ExtraBold, Theme.ink))
                            Text(
                                stringResource(R.string.cups_tables_drawn, cupClock(context, checkInEnd)),
                                style = Theme.font(13, FontWeight.Bold, Theme.muted),
                            )
                        } else {
                            Text(
                                stringResource(R.string.cups_strip_open_closes, cupClock(context, checkInEnd)),
                                style = Theme.font(15, FontWeight.Bold, Theme.ink),
                            )
                        }
                        Text(
                            stringResource(R.string.cups_check_in_left, formatLeft(checkInEnd - now)),
                            style = Theme.font(14, FontWeight.Bold, Theme.accent),
                        )
                        Text(
                            stringResource(R.string.cups_checked_in_count, count),
                            style = Theme.font(14, FontWeight.Bold, Theme.muted),
                        )
                    }
                    else -> Text(statusLine(c), style = Theme.font(15, FontWeight.Bold, Theme.ink))
                }
                val calledOff = c.optBoolean("calledOff")
                if (calledOff) {
                    Text(stringResource(R.string.cups_called_off_title), style = Theme.font(14, FontWeight.Bold, Theme.accent))
                    Text(
                        stringResource(R.string.cups_called_off_why, c.optInt("minPlayers", 4)),
                        style = Theme.font(13, FontWeight.Bold, Theme.muted),
                    )
                    val back = me?.optInt("refunded") ?: 0
                    if (back > 0) {
                        Text(stringResource(R.string.cups_called_off_back, back), style = Theme.font(14, FontWeight.Bold, Theme.ink))
                    }
                } else if (status == "upcoming" || status == "check_in") {
                    Text(
                        stringResource(R.string.cups_min_players, c.optInt("minPlayers", 4)),
                        style = Theme.font(13, FontWeight.Bold, Theme.muted),
                    )
                }
                if (status == "live" && checkedIn && match == null && !calledOff) {
                    Text(stringResource(R.string.cups_finding_table), style = Theme.font(14, FontWeight.Bold, Theme.accent))
                }
                if (match?.optString("role") == "bye") {
                    Text(stringResource(R.string.cups_bye), style = Theme.font(14, FontWeight.Bold, Theme.accent))
                }
                Text(stringResource(R.string.cups_sponsors), style = Theme.font(12, FontWeight.Bold, Theme.muted))
            }
            Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.cups_prizes), style = Theme.font(12, FontWeight.ExtraBold, Theme.muted))
                val prizes = c.optJSONArray("prizes") ?: JSONArray()
                for (i in 0 until prizes.length()) {
                    val p = prizes.getJSONObject(i)
                    Text(
                        "${p.optInt("place")}. ${prizeText(p)}",
                        style = Theme.font(15, FontWeight.Bold, Theme.ink),
                    )
                }
                if (c.optString("kind") == "weekly" && (prizes.optJSONObject(0)?.optInt("points") ?: 0) > 0) {
                    Text(stringResource(R.string.cups_merch_note), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                }
            }
            standings?.let { StandingsCard(it) }
            val action = detailAction(c)
            val canCancel = entered && status != "ended" && status != "live"
            if (canCancel) {
                SecondaryButton(
                    when {
                        status == "upcoming" && spent > 0 -> stringResource(R.string.cups_cancel_refund, spent)
                        status == "upcoming" -> stringResource(R.string.cups_cancel)
                        else -> stringResource(R.string.cups_leave)
                    },
                    {
                        if (busy) return@SecondaryButton
                        scope.launch { act("cancel") }
                    },
                    Modifier.fillMaxWidth(),
                    height = 40.dp,
                )
            }
            if (refunded > 0) {
                Text(stringResource(R.string.cups_refunded, refunded), style = Theme.font(13, FontWeight.Bold, Theme.accent))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    stringResource(R.string.cups_rules),
                    {
                        val idLocale = Language.current(context) == Language.Lang.ID
                        val url = if (idLocale) Krida.CUP_RULES_URL_ID else Krida.CUP_RULES_URL_EN
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    Modifier.weight(1f),
                    height = 48.dp,
                )
                if (match != null && match.optString("role") != "bye" && !match.optString("code").isNullOrEmpty()) {
                    PrimaryButton(
                        stringResource(R.string.cups_open_table),
                        {
                            onOpenMatch(
                                CupMatchOpen(
                                    matchId = match.optString("matchId"),
                                    role = match.optString("role"),
                                    code = match.optString("code"),
                                    gameId = c.optString("game"),
                                    seats = match.optInt("seats", 2),
                                ),
                            )
                        },
                        Modifier.weight(1f),
                        height = 48.dp,
                    )
                } else if (action.kind == DetailKind.Short) {
                    ShortOfStars(action.need, Modifier.weight(2f))
                } else {
                    PrimaryButton(
                        action.label,
                        {
                            if (!action.enabled || busy) return@PrimaryButton
                            when (action.kind) {
                                DetailKind.Enter -> scope.launch { act("enter") }
                                DetailKind.CheckIn -> scope.launch { act("check-in") }
                                else -> {}
                            }
                        },
                        Modifier.weight(1f),
                        enabled = action.enabled && !busy,
                        height = 48.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun StandingsCard(standings: JSONObject) {
    val format = standings.optString("format")
    Column(Modifier.fillMaxWidth().card().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(if (format == "bracket") R.string.cups_bracket else R.string.cups_standings),
            style = Theme.font(12, FontWeight.ExtraBold, Theme.muted),
        )
        if (format == "bracket") {
            val rounds = standings.optJSONArray("rounds") ?: JSONArray()
            for (r in 0 until rounds.length()) {
                val round = rounds.getJSONObject(r)
                val matches = round.optJSONArray("matches") ?: JSONArray()
                for (i in 0 until matches.length()) {
                    val m = matches.getJSONObject(i)
                    val a = m.optJSONObject("a")?.optString("name") ?: "—"
                    val b = m.optJSONObject("b")?.optString("name") ?: "—"
                    val you = m.optBoolean("you")
                    val live = m.optBoolean("live")
                    val voided = m.optBoolean("void")
                    val suffix = when {
                        voided -> " · ${stringResource(R.string.cups_match_void)}"
                        live -> " · ${stringResource(R.string.cups_status_live)}"
                        you -> " · ${stringResource(R.string.cups_you)}"
                        else -> ""
                    }
                    Text(
                        "$a vs $b$suffix",
                        style = Theme.font(14, FontWeight.Bold, if (you || live) Theme.accent else Theme.ink),
                    )
                }
            }
        } else {
            val rows = standings.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until rows.length()) {
                val r = rows.getJSONObject(i)
                val you = r.optBoolean("you")
                Text(
                    "${r.optInt("rank")}. ${r.optString("name")}  ${r.optInt("w")}–${r.optInt("l")}",
                    style = Theme.font(14, FontWeight.Bold, if (you) Theme.accent else Theme.ink),
                )
            }
            if (rows.length() == 0) {
                Text(stringResource(R.string.cups_standings_empty), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            }
        }
        if (standings.optBoolean("prizesAwarded")) {
            Text(stringResource(R.string.cups_prizes_awarded), style = Theme.font(12, FontWeight.Bold, Theme.accent))
        }
    }
}

private enum class DetailKind { Muted, Enter, CheckIn, Short }

private data class DetailAction(val label: String, val enabled: Boolean, val kind: DetailKind, val need: Int = 0)

/** Enter muted with the stars you have, next to the reward ad (decisions: "Cups join flow"). */
@Composable
private fun ShortOfStars(need: Int, modifier: Modifier) {
    val adLeft = (Progression.AD_PER_DAY - Progress.state.dayAdStars).coerceAtLeast(0)
    var adMissing by remember { mutableStateOf(false) }
    LaunchedEffect(adLeft) { if (adLeft > 0) Ads.preloadRewarded() }
    val activity = LocalContext.current as? android.app.Activity
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).background(Theme.chip, RoundedCornerShape(14.dp)).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.cups_need_stars, need), style = Theme.font(15, FontWeight.ExtraBold, Theme.muted))
                Text(stringResource(R.string.cups_you_have, Progress.state.stars), style = Theme.font(12, FontWeight.Bold, Theme.muted))
            }
            if (adLeft > 0) {
                PrimaryButton(
                    stringResource(R.string.progress_watch_ad, Progression.AD_STARS),
                    {
                        if (activity != null) {
                            Ads.rewardedForStars(
                                activity,
                                onReward = { Progress.watchAd(); adMissing = false },
                                onUnavailable = { adMissing = true },
                            )
                        }
                    },
                    Modifier.weight(1f),
                    height = 48.dp,
                )
            } else {
                Text(stringResource(R.string.progress_ad_done), style = Theme.font(12, FontWeight.Bold, Theme.muted), modifier = Modifier.weight(1f))
            }
        }
        if (adMissing) {
            Text(stringResource(R.string.progress_ad_unavailable), style = Theme.font(12, FontWeight.Bold, Theme.muted))
        }
    }
}

@Composable
private fun detailAction(cup: JSONObject): DetailAction {
    val signedIn = Account.user != null
    val stars = Progress.state.stars
    val plusOk = PlusStore.status == Plus.Status.ACTIVE || PlusStore.status == Plus.Status.GRACE
    val kind = cup.optString("kind")
    val need = cup.optInt("entryStars")
    val status = cup.optString("status")
    val me = cup.optJSONObject("me")
    val entered = me?.optBoolean("entered") == true
    val checkedIn = me?.optBoolean("checkedIn") == true
    return when {
        cup.optBoolean("calledOff") -> DetailAction(stringResource(R.string.cups_called_off), false, DetailKind.Muted)
        !signedIn -> DetailAction(stringResource(R.string.cups_sign_in), false, DetailKind.Muted)
        kind == "plus" && !plusOk && !entered ->
            DetailAction(stringResource(R.string.cups_need_plus), false, DetailKind.Muted)
        kind == "weekly" && !entered && stars < need && (status == "upcoming" || status == "check_in") ->
            DetailAction(stringResource(R.string.cups_need_stars, need), false, DetailKind.Short, need)
        entered && checkedIn ->
            DetailAction(stringResource(R.string.cups_checked_in), false, DetailKind.Muted)
        entered && status == "check_in" ->
            DetailAction(stringResource(R.string.cups_check_in), true, DetailKind.CheckIn)
        entered ->
            DetailAction(stringResource(R.string.cups_youre_in_short), false, DetailKind.Muted)
        status == "ended" || status == "live" ->
            DetailAction(stringResource(R.string.cups_status_ended), false, DetailKind.Muted)
        else -> DetailAction(enterLabel(cup), true, DetailKind.Enter)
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

private fun formatLeft(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val m = clamped / 60_000
    val s = (clamped % 60_000) / 1000
    return "%d:%02d".format(m, s)
}

private val http = OkHttpClient()
private val EMPTY_JSON = "".toRequestBody("application/json".toMediaType())

private fun loadCups(): JSONObject? = getJson("${Krida.RELAY_URL}/v1/cups")

private fun loadCup(id: String): JSONObject? =
    getJson("${Krida.RELAY_URL}/v1/cups/${java.net.URLEncoder.encode(id, Charsets.UTF_8)}")

private fun loadStandings(id: String): JSONObject? =
    getJson("${Krida.RELAY_URL}/v1/cups/${java.net.URLEncoder.encode(id, Charsets.UTF_8)}/standings")

private fun postCup(id: String, action: String): JSONObject? {
    val token = Account.sessionToken ?: return null
    val encoded = java.net.URLEncoder.encode(id, Charsets.UTF_8)
    return try {
        val req = Request.Builder()
            .url("${Krida.RELAY_URL}/v1/cups/$encoded/$action")
            .header("Authorization", "Bearer $token")
            .post(EMPTY_JSON)
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            JSONObject(res.body?.string() ?: return null)
        }
    } catch (_: Exception) {
        null
    }
}

private fun getJson(url: String): JSONObject? = try {
    val b = Request.Builder().url(url).get()
    Account.sessionToken?.let { b.header("Authorization", "Bearer $it") }
    http.newCall(b.build()).execute().use { res ->
        if (!res.isSuccessful) return null
        JSONObject(res.body?.string() ?: return null)
    }
} catch (_: Exception) {
    null
}

/**
 * One prize line in the app's language, from the relay's numbers; the relay's English
 * `label` is only a fallback for an older relay.
 */
@Composable
private fun prizeText(p: JSONObject): String {
    val parts = buildList {
        p.optInt("stars").takeIf { it > 0 }?.let { add("$it ★") }
        if (p.optString("item") == "title_cup") add(stringResource(R.string.shop_item_title_cup))
        p.optInt("points").takeIf { it > 0 }?.let { add(stringResource(R.string.cups_prize_points, it)) }
    }
    return if (parts.isEmpty()) p.optString("label") else parts.joinToString(" + ")
}
