package com.ardeman.krida.penyusup

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats
import com.ardeman.krida.core.games.PenyusupBot

/** Penyusup choices on this device: seats on this phone, table size in a room (3–8), computer level. */
object PenyusupSettings {
    private const val PREFS = "penyusup"
    private const val KEY_SEATS = "penyusup.seats"
    private const val KEY_LEVEL = "penyusup.level"
    /** Before the seat tiles: everyone passes the phone (true) or plays computers. Only read. */
    private const val KEY_PASS = "penyusup.pass"
    const val MIN_SEATS = 3
    const val MAX_SEATS = 8
    const val DEFAULT_SEATS = 5
    /** Bluetooth carries the host and three guests. */
    const val MAX_BLUETOOTH_SEATS = 4

    private const val KEY_TILES = "penyusup.tiles"

    private lateinit var app: Context

    /** On this phone: the first seat is a person, the rest a person, a computer or empty. */
    var seats by mutableStateOf(LocalSeats.firstSeats(DEFAULT_SEATS, MAX_SEATS, LocalSeat.COMPUTER))
        private set

    var targetSeats by mutableStateOf(DEFAULT_SEATS)
        private set

    var botLevel by mutableStateOf(PenyusupBot.Level.NORMAL)
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs
        targetSeats = p.getInt(KEY_SEATS, DEFAULT_SEATS).coerceIn(MIN_SEATS, MAX_SEATS)
        botLevel = PenyusupBot.Level.entries.getOrElse(p.getInt(KEY_LEVEL, PenyusupBot.Level.NORMAL.ordinal)) {
            PenyusupBot.Level.NORMAL
        }
        val others = if (p.getBoolean(KEY_PASS, true)) LocalSeat.PERSON else LocalSeat.COMPUTER
        val before = LocalSeats.firstSeats(targetSeats, MAX_SEATS, others)
        seats = LocalSeats.decode(p.getString(KEY_TILES, null), MAX_SEATS, before)
            .takeIf { LocalSeats.fits(it, MIN_SEATS) } ?: before
    }

    fun chooseSeats(seats: Int) {
        targetSeats = seats.coerceIn(MIN_SEATS, MAX_SEATS)
        prefs.edit().putInt(KEY_SEATS, targetSeats).apply()
    }

    fun chooseLevel(level: PenyusupBot.Level) {
        botLevel = level
        prefs.edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    fun tapSeat(index: Int) {
        if (index !in 1 until MAX_SEATS) return
        seats = LocalSeats.next(seats, index, MIN_SEATS)
        prefs.edit().putString(KEY_TILES, LocalSeats.encode(seats)).apply()
    }

    fun bot(): PenyusupBot = PenyusupBot(botLevel)
}
