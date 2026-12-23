package com.ardeman.krida.congklak

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakRules
import com.ardeman.krida.core.games.CongklakStarter
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats

/** Congklak options stored on this device. Same key and default as iOS. */
object CongklakSettings {
    private const val PREFS = "congklak"
    private const val KEY_TEMBAK_AFTER_STORE = "congklak.tembakAfterStore"
    private const val KEY_STORE_ENDS_TURN = "congklak.storeEndsTurn"
    private const val KEY_STARTER = "congklak.starter"
    private const val KEY_SEATS = "congklak.seats"
    private const val KEY_LEVEL = "congklak.level"
    private const val SEATS = 2

    private val DEFAULT_SEATS = listOf(LocalSeat.PERSON, LocalSeat.PERSON)

    private lateinit var app: Context

    /**
     * The tembak rule for every mode started here (and rooms this device hosts): "Lewat
     * lumbung" (the Indonesian rule, default: only after this turn has passed your own
     * store) or "Bebas".
     */
    var tembakAfterStore by mutableStateOf(true)
        private set

    /**
     * What the last seed in your own store does: false keeps the extra turn (default);
     * true passes the turn to the next player.
     */
    var storeEndsTurn by mutableStateOf(false)
        private set

    /** Who moves first in every mode started here: me, the opponent, or random (default). */
    var starter by mutableStateOf(CongklakStarter.RANDOM)
        private set

    /** Seats on this phone: the first is always a person, the second a person or the computer. */
    var seats by mutableStateOf(DEFAULT_SEATS)
        private set

    var botLevel by mutableStateOf(CongklakBot.Level.NORMAL)
        private set

    fun init(context: Context) {
        app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        tembakAfterStore = prefs.getBoolean(KEY_TEMBAK_AFTER_STORE, true)
        storeEndsTurn = prefs.getBoolean(KEY_STORE_ENDS_TURN, false)
        // Stored as "me" / "opponent" / "random", the same values as iOS.
        starter = CongklakStarter.entries.firstOrNull { it.name.lowercase() == prefs.getString(KEY_STARTER, null) }
            ?: CongklakStarter.RANDOM
        seats = LocalSeats.decode(prefs.getString(KEY_SEATS, null), SEATS, DEFAULT_SEATS)
        botLevel = CongklakBot.Level.entries.getOrElse(prefs.getInt(KEY_LEVEL, CongklakBot.Level.NORMAL.ordinal)) { CongklakBot.Level.NORMAL }
    }

    /** A tap on seat tile [index]: person or computer, never empty. */
    fun tapSeat(index: Int) {
        seats = LocalSeats.next(seats, index, allowEmpty = false)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SEATS, LocalSeats.encode(seats)).apply()
    }

    fun chooseLevel(level: CongklakBot.Level) {
        botLevel = level
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LEVEL, level.ordinal).apply()
    }

    fun chooseTembakAfterStore(value: Boolean) {
        tembakAfterStore = value
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_TEMBAK_AFTER_STORE, value).apply()
    }

    fun chooseStoreEndsTurn(value: Boolean) {
        storeEndsTurn = value
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_STORE_ENDS_TURN, value).apply()
    }

    fun chooseStarter(value: CongklakStarter) {
        starter = value
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_STARTER, value.name.lowercase()).apply()
    }

    /** Rules for a new host session, with the chosen tembak rule, store rule and starter. */
    val rules: CongklakRules get() = CongklakRules(tembakAfterStore, starter, storeEndsTurn)
}
