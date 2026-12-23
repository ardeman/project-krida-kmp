package com.ardeman.krida.penyusup

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.PenyusupBot

/** Penyusup choices on this device: table size (3–8), one phone passed around, computer level. */
object PenyusupSettings {
    private const val PREFS = "penyusup"
    private const val KEY_SEATS = "penyusup.seats"
    private const val KEY_LEVEL = "penyusup.level"
    private const val KEY_PASS = "penyusup.pass"
    const val MIN_SEATS = 3
    const val MAX_SEATS = 8
    const val DEFAULT_SEATS = 5
    /** Bluetooth carries the host and three guests. */
    const val MAX_BLUETOOTH_SEATS = 4

    private lateinit var app: Context

    var targetSeats by mutableStateOf(DEFAULT_SEATS)
        private set

    var botLevel by mutableStateOf(PenyusupBot.Level.NORMAL)
        private set

    /** On this phone: people pass it around (true) or you play computers (false). */
    var passPhone by mutableStateOf(true)
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs
        targetSeats = p.getInt(KEY_SEATS, DEFAULT_SEATS).coerceIn(MIN_SEATS, MAX_SEATS)
        botLevel = PenyusupBot.Level.entries.getOrElse(p.getInt(KEY_LEVEL, PenyusupBot.Level.NORMAL.ordinal)) {
            PenyusupBot.Level.NORMAL
        }
        passPhone = p.getBoolean(KEY_PASS, true)
    }

    fun chooseSeats(seats: Int) {
        targetSeats = seats.coerceIn(MIN_SEATS, MAX_SEATS)
        prefs.edit().putInt(KEY_SEATS, targetSeats).apply()
    }

    fun chooseLevel(level: PenyusupBot.Level) {
        botLevel = level
        prefs.edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    fun choosePassPhone(on: Boolean) {
        passPhone = on
        prefs.edit().putBoolean(KEY_PASS, on).apply()
    }

    fun bot(): PenyusupBot = PenyusupBot(botLevel)
}
