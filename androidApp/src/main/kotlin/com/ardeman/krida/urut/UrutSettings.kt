package com.ardeman.krida.urut

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.UrutBot
import com.ardeman.krida.core.games.UrutOptions
import com.ardeman.krida.core.games.UrutRules
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats

/** Urut angka choices on this device: seats on this phone, table size in a room, cards, computer level. */
object UrutSettings {
    private const val PREFS = "urut"
    private const val KEY_SEATS = "urut.seats"
    private const val KEY_ROOM = "urut.room"
    private const val KEY_CARDS = "urut.cards"
    private const val KEY_LEVEL = "urut.level"
    const val MIN_SEATS = 2
    const val MAX_SEATS = UrutRules.MAX_PLAYERS
    const val DEFAULT_SEATS = 4
    /** Bluetooth carries the host and three guests. */
    const val MAX_BLUETOOTH_SEATS = 4

    private val DEFAULT = List(MAX_SEATS) {
        when (it) {
            0 -> LocalSeat.PERSON
            1 -> LocalSeat.COMPUTER
            else -> LocalSeat.EMPTY
        }
    }

    private lateinit var app: Context

    /** On this phone: the first seat is a person, the rest a person, a computer or empty. */
    var seats by mutableStateOf(DEFAULT)
        private set

    /** Seats in a room this device opens. */
    var roomSeats by mutableStateOf(DEFAULT_SEATS)
        private set

    /** The chosen count. A table of five or six plays twelve instead of nine. */
    var cards by mutableStateOf(UrutRules.DEFAULT_CARDS)
        private set

    var botLevel by mutableStateOf(UrutBot.Level.NORMAL)
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs
        seats = LocalSeats.decode(p.getString(KEY_SEATS, null), MAX_SEATS, DEFAULT)
            .takeIf { it.first() == LocalSeat.PERSON } ?: DEFAULT
        roomSeats = p.getInt(KEY_ROOM, DEFAULT_SEATS).coerceIn(MIN_SEATS, MAX_SEATS)
        cards = p.getInt(KEY_CARDS, UrutRules.DEFAULT_CARDS).takeIf { it in UrutRules.CARDS } ?: UrutRules.DEFAULT_CARDS
        botLevel = UrutBot.Level.entries.getOrElse(p.getInt(KEY_LEVEL, UrutBot.Level.NORMAL.ordinal)) { UrutBot.Level.NORMAL }
    }

    fun tapSeat(index: Int) {
        if (index !in 1 until MAX_SEATS) return
        seats = LocalSeats.next(seats, index)
        prefs.edit().putString(KEY_SEATS, LocalSeats.encode(seats)).apply()
    }

    fun chooseRoomSeats(count: Int) {
        roomSeats = count.coerceIn(MIN_SEATS, MAX_SEATS)
        prefs.edit().putInt(KEY_ROOM, roomSeats).apply()
    }

    fun chooseCards(count: Int) {
        cards = count
        prefs.edit().putInt(KEY_CARDS, count).apply()
    }

    fun chooseLevel(level: UrutBot.Level) {
        botLevel = level
        prefs.edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    val rules: UrutRules get() = UrutRules(UrutOptions(cards))

    fun bot(): UrutBot = UrutBot(botLevel)
}
