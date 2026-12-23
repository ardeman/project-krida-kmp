package com.ardeman.krida.perangkapal

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.PerangKapalBot
import com.ardeman.krida.core.games.PerangKapalGame
import com.ardeman.krida.core.games.PerangKapalOptions
import com.ardeman.krida.core.games.PerangKapalRules
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats

/**
 * Perang kapal on this phone: person vs computer, or two people passing it. One rule chip:
 * a hit lets the same player fire again. Nearby / online rooms also use two seats.
 */
object PerangKapalSettings {
    private const val PREFS = "perang_kapal"
    private const val KEY_HIT_AGAIN = "perang_kapal.hitPlaysAgain"
    private const val KEY_SEATS = "perang_kapal.seats"
    private const val KEY_LEVEL = "perang_kapal.level"
    const val SEATS = 2

    private val DEFAULT_SEATS = listOf(LocalSeat.PERSON, LocalSeat.COMPUTER)

    private lateinit var app: Context

    /** Rule options for every mode started here (and rooms this device hosts). */
    var options by mutableStateOf(PerangKapalOptions())
        private set

    /** Seats on this phone: the first is always a person, the second the computer or a person. */
    var seats by mutableStateOf(DEFAULT_SEATS)
        private set

    var botLevel by mutableStateOf(PerangKapalBot.Level.NORMAL)
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        options = PerangKapalOptions(hitPlaysAgain = prefs.getBoolean(KEY_HIT_AGAIN, false))
        seats = LocalSeats.decode(prefs.getString(KEY_SEATS, null), SEATS, DEFAULT_SEATS)
        botLevel = PerangKapalBot.Level.entries.getOrElse(prefs.getInt(KEY_LEVEL, PerangKapalBot.Level.NORMAL.ordinal)) { PerangKapalBot.Level.NORMAL }
    }

    /** A tap on seat tile [index]: person or computer, never empty. */
    fun tapSeat(index: Int) {
        seats = LocalSeats.next(seats, index, allowEmpty = false)
        prefs.edit().putString(KEY_SEATS, LocalSeats.encode(seats)).apply()
    }

    fun chooseLevel(level: PerangKapalBot.Level) {
        botLevel = level
        prefs.edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    fun chooseHitPlaysAgain(value: Boolean) {
        options = options.copy(hitPlaysAgain = value)
        prefs.edit().putBoolean(KEY_HIT_AGAIN, value).apply()
    }

    /** Rules for a new host session, with the chosen options. */
    val rules: PerangKapalRules get() = PerangKapalRules(options)

    val gameId: String get() = PerangKapalGame.id
}
