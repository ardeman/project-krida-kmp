package com.ardeman.krida.kata

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.KataBot
import com.ardeman.krida.core.games.KataLang
import com.ardeman.krida.core.games.KataOptions
import com.ardeman.krida.core.games.KataRules

/** Kata berantai choices on this device: table size (2–8), language, one phone passed around, computer level. */
object KataSettings {
    private const val PREFS = "kata"
    private const val KEY_SEATS = "kata.seats"
    private const val KEY_LEVEL = "kata.level"
    private const val KEY_PASS = "kata.pass"
    private const val KEY_LANG = "kata.lang"
    const val MIN_SEATS = 2
    const val MAX_SEATS = 8
    const val DEFAULT_SEATS = 4
    /** Bluetooth carries the host and three guests. */
    const val MAX_BLUETOOTH_SEATS = 4

    private lateinit var app: Context

    var targetSeats by mutableStateOf(DEFAULT_SEATS)
        private set

    var botLevel by mutableStateOf(KataBot.Level.NORMAL)
        private set

    /** On this phone: people pass it around (true) or you play computers (false). */
    var passPhone by mutableStateOf(false)
        private set

    /** Accepted words ([KataLang]) in rooms and games started here; the phone's language until chosen. */
    var lang by mutableStateOf(KataLang.ID)
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs
        targetSeats = p.getInt(KEY_SEATS, DEFAULT_SEATS).coerceIn(MIN_SEATS, MAX_SEATS)
        botLevel = KataBot.Level.entries.getOrElse(p.getInt(KEY_LEVEL, KataBot.Level.NORMAL.ordinal)) {
            KataBot.Level.NORMAL
        }
        lang = p.getString(KEY_LANG, null)?.takeIf { it in KataLang.ALL } ?: phoneLang(context)
        passPhone = p.getBoolean(KEY_PASS, false)
    }

    fun chooseSeats(seats: Int) {
        targetSeats = seats.coerceIn(MIN_SEATS, MAX_SEATS)
        prefs.edit().putInt(KEY_SEATS, targetSeats).apply()
    }

    fun chooseLevel(level: KataBot.Level) {
        botLevel = level
        prefs.edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    fun choosePassPhone(on: Boolean) {
        passPhone = on
        prefs.edit().putBoolean(KEY_PASS, on).apply()
    }

    fun chooseLang(value: String) {
        lang = value
        prefs.edit().putString(KEY_LANG, value).apply()
    }

    private fun phoneLang(context: Context): String {
        val language = context.resources.configuration.locales[0].language
        return if (language == "in" || language == "id") KataLang.ID else KataLang.EN
    }

    val rules: KataRules get() = KataRules(KataOptions(lang))

    fun bot(): KataBot = KataBot(botLevel)
}
