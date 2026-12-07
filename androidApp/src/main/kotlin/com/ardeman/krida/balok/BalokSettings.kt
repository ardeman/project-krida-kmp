package com.ardeman.krida.balok

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.core.games.BalokOptions
import com.ardeman.krida.core.games.BalokRules
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats

/**
 * Balok on this phone: the first seat is a person, the other three are a person, a computer
 * or empty. At least two seats stay filled. One rule chip: a cleared line plays again.
 */
object BalokSettings {
    private const val PREFS = "balok"
    private const val KEY_SEATS = "balok.seats"
    private const val KEY_LEVEL = "balok.level"
    private const val KEY_CLEAR_AGAIN = "balok.clearPlaysAgain"
    const val SEATS = 4

    private val DEFAULT = listOf(LocalSeat.PERSON, LocalSeat.COMPUTER, LocalSeat.EMPTY, LocalSeat.EMPTY)

    private lateinit var app: Context

    var seats by mutableStateOf(DEFAULT)
        private set

    var botLevel by mutableStateOf(BalokBot.Level.NORMAL)
        private set

    /** Rule options for every mode started here (and rooms this device hosts). */
    var options by mutableStateOf(BalokOptions())
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs
        seats = sanitize(LocalSeats.decode(p.getString(KEY_SEATS, null), SEATS, DEFAULT))
        options = BalokOptions(clearPlaysAgain = p.getBoolean(KEY_CLEAR_AGAIN, false))
        botLevel = BalokBot.Level.entries.getOrElse(p.getInt(KEY_LEVEL, BalokBot.Level.NORMAL.ordinal)) { BalokBot.Level.NORMAL }
    }

    /** Seats 1–3 cycle person → computer → empty; at least two seats stay filled. */
    fun tapSeat(index: Int) {
        if (index !in 1 until SEATS) return
        val next = LocalSeats.next(seats, index)
        if (next == seats) return
        seats = next
        prefs.edit().putString(KEY_SEATS, LocalSeats.encode(seats)).apply()
    }

    fun chooseLevel(level: BalokBot.Level) {
        botLevel = level
        prefs.edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    fun chooseClearPlaysAgain(value: Boolean) {
        options = options.copy(clearPlaysAgain = value)
        prefs.edit().putBoolean(KEY_CLEAR_AGAIN, value).apply()
    }

    /** Rules for a new host session, with the chosen options. */
    val rules: BalokRules get() = BalokRules(options)

    private fun sanitize(list: List<LocalSeat>): List<LocalSeat> {
        val fixed = list.mapIndexed { i, s -> if (i == 0) LocalSeat.PERSON else s }
        return if (LocalSeats.isValid(fixed)) fixed else DEFAULT
    }
}
