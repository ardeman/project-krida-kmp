package com.ardeman.krida.progress

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ardeman.krida.MainActivity
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.nearby.card
import com.ardeman.krida.ui.Language
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Revised Cups join flow (docs/mockups/tournaments.md, "Revised join flow"): local times,
// the three steps, reminders scheduled on the phone, and the Cups strip on home.
// iOS's counterpart is `Progress/CupsHome.swift`.

// region Local time

/** Time zone name players know: WIB / WITA / WIT in Indonesia, else the system short name. */
fun cupZoneName(zone: TimeZone = TimeZone.getDefault()): String = when (zone.id) {
    "Asia/Jakarta", "Asia/Pontianak" -> "WIB"
    "Asia/Makassar" -> "WITA"
    "Asia/Jayapura" -> "WIT"
    else -> zone.getDisplayName(zone.inDaylightTime(Date()), TimeZone.SHORT, Locale.US)
        // "GMT+07:00" reads as "GMT+7", as on iOS.
        .replace(Regex("^GMT([+-])0?(\\d+):00$"), "GMT$1$2")
}

private fun isId(context: Context) = Language.current(context) == Language.Lang.ID

private fun cupLocale(context: Context): Locale = if (isId(context)) Locale("in", "ID") else Locale.US

/** "21.00 WIB" (Indonesian) or "21:00 WIB" (English). */
fun cupClock(context: Context, ms: Long): String {
    if (ms <= 0L) return "—"
    val f = SimpleDateFormat(if (isId(context)) "HH.mm" else "HH:mm", cupLocale(context))
    return "${f.format(Date(ms))} ${cupZoneName()}"
}

/** "6 Jan 21.00 WIB" (Indonesian) or "6 Jan 21:00 WIB" (English). */
fun cupDay(context: Context, ms: Long): String =
    "${SimpleDateFormat("d MMM", cupLocale(context)).format(Date(ms))} ${cupClock(context, ms)}"

/** "Sab 21.00 WIB", "Sat 21:00 WIB", or "today 20:00 WIB" / "tomorrow …". */
fun cupWhen(context: Context, ms: Long, now: Long = System.currentTimeMillis()): String {
    if (ms <= 0L) return "—"
    val at = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
    val day = when {
        sameDay(at, today) -> context.getString(R.string.cups_today)
        sameDay(at, tomorrow) -> context.getString(R.string.cups_tomorrow)
        else -> SimpleDateFormat("EEE", cupLocale(context)).format(Date(ms))
    }
    return "$day ${cupClock(context, ms)}"
}

/** "in 2 days" / "in 3h" / "in 25 min"; empty once the time has passed. */
fun cupIn(context: Context, ms: Long, now: Long = System.currentTimeMillis()): String {
    val left = ms - now
    if (left <= 0) return ""
    val minutes = ((left + 59_999) / 60_000).toInt()
    if (minutes < 60) return context.getString(R.string.cups_in_min, minutes)
    val hours = minutes / 60
    if (hours < 24) return context.getString(R.string.cups_in_hours, hours)
    return context.getString(R.string.cups_in_days, (hours + 12) / 24)
}

/** "Sat 21:00 WIB · in 2 days". */
fun cupWhenIn(context: Context, ms: Long, now: Long = System.currentTimeMillis()): String {
    val rel = cupIn(context, ms, now)
    return if (rel.isEmpty()) cupWhen(context, ms, now) else "${cupWhen(context, ms, now)} · $rel"
}

/** "Weekly cup · Ludo" / "Plus cup · Ludo". */
fun cupName(context: Context, cup: JSONObject): String {
    val game = context.getString(cupGameTitle(cup.optString("game")))
    return context.getString(
        if (cup.optString("kind") == "plus") R.string.cups_name_plus else R.string.cups_name_weekly,
        game,
    )
}

/** The cup's game in the app's language. */
fun cupGameTitle(id: String): Int = when (id) {
    "ular_tangga" -> R.string.ular_title
    "ludo" -> R.string.ludo_title
    "perang_kapal" -> R.string.perang_kapal_title
    "gaple" -> R.string.gaple_title
    "werewolf" -> R.string.werewolf_title
    "balok" -> R.string.balok_title
    else -> R.string.congklak_title
}

/** Where the player is: 0 Enter, 1 Check in, 2 Play. */
fun cupStep(cup: JSONObject): Int {
    val me = cup.optJSONObject("me")
    return when {
        me?.optBoolean("checkedIn") == true -> 2
        me?.optBoolean("entered") == true -> 1
        else -> 0
    }
}

// endregion

// region Reminders

/**
 * Local notifications for a cup the player entered: when check-in opens, and 5 minutes
 * before it closes. Scheduled on this phone with AlarmManager (no Firebase, decision "No
 * Firebase"). A tap opens the cup and checks in (`MainActivity`, extra [EXTRA_CUP_ID]).
 */
object CupReminders {
    const val EXTRA_CUP_ID = "krida.cupId"
    private const val CHANNEL = "cups"
    private const val LATE_LEAD_MS = 5 * 60_000L

    /** The player turned notifications off: cup screens say reminders are off. */
    var remindersOff by mutableStateOf(false)
        private set

    /** The app's own card after the first Enter (`CupsAskCard`). */
    var asking by mutableStateOf(false)
        private set

    private const val PREFS = "cups"
    private const val ASKED_KEY = "asked"

    fun allowed(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    /** Off only once it was asked (or turned off in Settings), never before the question. */
    fun refreshAllowed(context: Context) {
        val asked = Build.VERSION.SDK_INT < 33 ||
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ASKED_KEY, false)
        remindersOff = asked && !allowed(context)
    }

    /** After the first Enter: the card once (Android 13+, permission not granted yet). */
    fun askAfterEnter(context: Context) {
        if (allowed(context)) return refreshAllowed(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT < 33 || prefs.getBoolean(ASKED_KEY, false)) return
        prefs.edit().putBoolean(ASKED_KEY, true).apply()
        asking = true
    }

    fun answered(context: Context) {
        asking = false
        refreshAllowed(context)
    }

    private fun intent(context: Context, cupId: String, which: Int, title: String = "", body: String = ""): PendingIntent {
        val i = Intent(context, CupReminderReceiver::class.java)
            .setAction("krida.cup.$which.$cupId")
            .putExtra(EXTRA_CUP_ID, cupId)
            .putExtra("title", title)
            .putExtra("body", body)
            .putExtra("which", which)
        return PendingIntent.getBroadcast(
            context, (cupId.hashCode() * 31) + which, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Idempotent: the same alarms are replaced. */
    fun schedule(context: Context, cup: JSONObject) {
        val cupId = cup.optString("id").ifEmpty { return }
        val start = cup.optLong("checkInAt")
        val end = cup.optLong("checkInEnd")
        val game = context.getString(cupGameTitle(cup.optString("game")))
        val now = System.currentTimeMillis()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val openTitle = context.getString(R.string.cups_notify_open_title, game)
        val items = listOf(
            Triple(start, openTitle, context.getString(R.string.cups_notify_open_body, cupClock(context, end))),
            Triple(end - LATE_LEAD_MS, context.getString(R.string.cups_notify_late_title), openTitle),
        )
        items.forEachIndexed { which, (at, title, body) ->
            if (at <= now + 1_000) return@forEachIndexed
            // Inexact but delivered in Doze; exact alarms need a restricted permission.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(context, cupId, which, title, body))
        }
    }

    fun cancel(context: Context, cupId: String) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        for (which in 0..1) alarms.cancel(intent(context, cupId, which))
    }

    /** Keeps this phone's alarms in step with the relay (another phone, cancel, check-in). */
    fun sync(context: Context, cups: List<JSONObject>) {
        for (cup in cups) {
            val me = cup.optJSONObject("me")
            val status = cup.optString("status")
            val waiting = me?.optBoolean("entered") == true && me.optBoolean("checkedIn") != true
            if (waiting && (status == "upcoming" || status == "check_in")) schedule(context, cup)
            else cancel(context, cup.optString("id"))
        }
    }

    internal fun post(context: Context, cupId: String, title: String, body: String, which: Int) {
        if (!allowed(context)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.cups_notify_channel), NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(
            context, cupId.hashCode(),
            Intent(context, MainActivity::class.java)
                .setAction("krida.cup.open.$cupId")
                .putExtra(EXTRA_CUP_ID, cupId)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_trophy)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // One notification per cup: the late one replaces the open one.
        nm.notify("cup.$cupId", which.coerceAtMost(0), n)
    }
}

/** Fires a cup reminder scheduled by [CupReminders.schedule]. */
class CupReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cupId = intent.getStringExtra(CupReminders.EXTRA_CUP_ID) ?: return
        CupReminders.post(
            context, cupId,
            intent.getStringExtra("title").orEmpty(),
            intent.getStringExtra("body").orEmpty(),
            intent.getIntExtra("which", 0),
        )
    }
}

/**
 * The app's own question before Android's (13+): what the notifications are for, Not now /
 * Allow. Shown once, after the first Enter on a cup.
 */
@Composable
fun CupsAskCard(onAllow: () -> Unit) {
    if (!CupReminders.asking) return
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).closeOnTap { CupReminders.answered(context) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 420.dp).card().keepTaps().padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(48.dp).background(Theme.chip, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_trophy), null, Modifier.size(24.dp), tint = Theme.accent)
            }
            Text(stringResource(R.string.cups_ask_title), style = Theme.font(22, FontWeight.Black, Theme.ink), textAlign = TextAlign.Center)
            Text(stringResource(R.string.cups_ask_body), style = Theme.font(14, FontWeight.Bold, Theme.muted), textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    stringResource(R.string.invite_not_now),
                    { CupReminders.answered(context) },
                    Modifier.weight(1f),
                    tint = Theme.muted,
                )
                PrimaryButton(stringResource(R.string.cups_ask_allow), onAllow, Modifier.weight(1f))
            }
        }
    }
}

// endregion

// region Home strip

/** The catalogue for the home strip, refreshed while the menu shows. */
object CupsHome {
    var cups by mutableStateOf<List<JSONObject>>(emptyList())
        private set

    private val http = OkHttpClient()

    suspend fun refresh(context: Context) {
        val json = withContext(Dispatchers.IO) {
            try {
                val b = Request.Builder().url("${Krida.RELAY_URL}/v1/cups").get()
                Account.sessionToken?.let { b.header("Authorization", "Bearer $it") }
                http.newCall(b.build()).execute().use { res ->
                    if (!res.isSuccessful) null else res.body?.string()?.let(::JSONObject)
                }
            } catch (_: Exception) {
                null
            }
        } ?: return
        val list = buildList {
            json.optJSONObject("weekly")?.let(::add)
            json.optJSONArray("plus")?.let { a -> for (i in 0 until a.length()) add(a.getJSONObject(i)) }
        }
        cups = list
        syncRefunds(list)
        CupReminders.refreshAllowed(context)
        if (Account.sessionToken != null) CupReminders.sync(context, list)
    }

    /**
     * The one cup the strip shows: yours in play or check-in first, then yours upcoming,
     * then the weekly cup while it can still be entered.
     */
    private val refundsSynced = mutableSetOf<String>()

    /** A called-off cup gave stars back on the relay: pull them in once. */
    fun syncRefunds(list: List<JSONObject>) {
        val fresh = list.filter {
            it.optBoolean("calledOff") && (it.optJSONObject("me")?.optInt("refunded") ?: 0) > 0 &&
                refundsSynced.add(it.optString("id"))
        }
        if (fresh.isNotEmpty()) StarSync.sync()
    }

    val featured: JSONObject?
        get() {
            fun mine(c: JSONObject) = c.optJSONObject("me")?.optBoolean("entered") == true
            return cups.firstOrNull { mine(it) && it.optString("status") in setOf("check_in", "live") }
                ?: cups.firstOrNull { mine(it) && it.optString("status") == "upcoming" }
                ?: cups.firstOrNull()?.takeIf { it.optString("status") in setOf("upcoming", "check_in") }
        }
}

/** One line under the home header: the cup, its local time and the next step. */
@Composable
fun CupsStrip(onOpen: (cupId: String, checkIn: Boolean) -> Unit, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Account.sessionToken, CupReminders.remindersOff) {
        while (true) {
            CupsHome.refresh(context)
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    val cup = CupsHome.featured ?: return
    val id = cup.optString("id")
    val status = cup.optString("status")
    val me = cup.optJSONObject("me")
    val entered = me?.optBoolean("entered") == true
    val checkedIn = me?.optBoolean("checkedIn") == true
    val match = me?.optJSONObject("match")
    val start = cup.optLong("checkInAt")
    val end = cup.optLong("checkInEnd")
    val name = cupName(context, cup)
    val signedIn = Account.user != null

    var title = name
    val detail: String
    var button: String? = null
    var hot = false
    var checkIn = false
    when {
        !signedIn -> {
            detail = stringResource(R.string.cups_strip_check_in, cupWhenIn(context, start, now))
            button = stringResource(R.string.cups_sign_in)
        }
        !entered -> {
            detail = if (status == "check_in") stringResource(R.string.cups_strip_open_closes, cupClock(context, end))
            else stringResource(R.string.cups_strip_check_in, cupWhenIn(context, start, now))
            button = stringResource(R.string.cups_enter)
        }
        cup.optBoolean("calledOff") -> {
            title = stringResource(R.string.cups_called_off_title)
            val back = me?.optInt("refunded") ?: 0
            detail = if (back > 0) stringResource(R.string.cups_called_off_back, back)
            else stringResource(R.string.cups_called_off)
        }
        status == "upcoming" -> {
            title = stringResource(R.string.cups_strip_youre_in, name)
            detail = if (CupReminders.remindersOff) stringResource(R.string.cups_reminders_off)
            else stringResource(R.string.cups_strip_remind, cupWhen(context, start, now))
        }
        status == "check_in" && !checkedIn -> {
            title = stringResource(R.string.cups_strip_open, name)
            detail = stringResource(R.string.cups_strip_closes, cupClock(context, end))
            button = stringResource(R.string.cups_check_in)
            hot = true
            checkIn = true
        }
        status == "check_in" -> {
            title = stringResource(R.string.cups_strip_checked_in, cupClock(context, end))
            detail = stringResource(R.string.cups_strip_keep_open)
        }
        match != null && match.optString("role") != "bye" && match.optString("code").isNotEmpty() -> {
            title = stringResource(R.string.cups_strip_round_ready, match.optInt("round", 1))
            detail = stringResource(R.string.cups_strip_tap_join)
            hot = true
        }
        else -> {
            title = stringResource(R.string.cups_strip_live, name)
            detail = stringResource(R.string.cups_standings)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    val ink = if (hot) Color.White else Theme.ink
    Row(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .background(if (hot) Theme.accent else Theme.surface, shape)
            .then(if (hot) Modifier else Modifier.border(1.dp, Theme.line, shape))
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                Sounds.play(Sounds.Effect.Tap)
                if (!signedIn) onSignIn() else onOpen(id, checkIn)
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(30.dp).background(Theme.gold, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_trophy), null, Modifier.size(16.dp), tint = Color(0xFF2B1D14))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Theme.font(14, FontWeight.ExtraBold, ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = Theme.font(12, FontWeight.Bold, if (hot) Color.White.copy(alpha = 0.85f) else Theme.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (button != null) {
            Box(
                Modifier.height(30.dp).background(if (hot) Theme.surface else Theme.accent, CircleShape).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(button, style = Theme.font(13, FontWeight.ExtraBold, if (hot) Theme.accent else Color.White), maxLines = 1)
            }
        } else {
            Icon(
                painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp),
                tint = if (hot) Color.White else Theme.muted,
            )
        }
    }
}

/** ① Enter ② Check in ③ Play, the current step filled and done ones ticked. */
@Composable
fun CupSteps(cup: JSONObject) {
    val context = LocalContext.current
    val step = cupStep(cup)
    val start = cup.optLong("checkInAt")
    val end = cup.optLong("checkInEnd")
    val entry = cup.optInt("entryStars")
    val enterLine = if (entry > 0) "$entry ★" else stringResource(R.string.plus_title)
    // Times without the zone here: the When card below spells it out.
    val zone = " ${cupZoneName()}"
    val checkLine = "${cupWhen(context, start).removeSuffix(zone)}–${cupClock(context, end).removeSuffix(zone)}"
    val playLine = stringResource(R.string.cups_step_from, cupClock(context, end).removeSuffix(zone))
    Row(
        Modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CupStep(0, stringResource(R.string.cups_enter), enterLine, step, Modifier.weight(1f))
        StepConnector()
        CupStep(1, stringResource(R.string.cups_check_in), checkLine, step, Modifier.weight(1.3f))
        StepConnector()
        CupStep(2, stringResource(R.string.cups_step_play), playLine, step, Modifier.weight(1f))
    }
}

@Composable
private fun StepConnector() {
    Spacer(Modifier.width(14.dp).height(3.dp).background(Theme.line, CircleShape))
}

@Composable
private fun CupStep(index: Int, title: String, line: String, step: Int, modifier: Modifier) {
    val done = index < step
    val current = index == step
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size(26.dp).background(if (done || current) Theme.accent else Theme.chip, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), tint = Color.White)
            } else {
                Text("${index + 1}", style = Theme.font(13, FontWeight.ExtraBold, if (current) Color.White else Theme.muted))
            }
        }
        Column(Modifier.sizeIn(minWidth = 0.dp)) {
            Text(title, style = Theme.font(13, FontWeight.ExtraBold, if (current) Theme.ink else Theme.muted), maxLines = 1)
            Text(line, style = Theme.font(11, FontWeight.Bold, Theme.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// endregion
