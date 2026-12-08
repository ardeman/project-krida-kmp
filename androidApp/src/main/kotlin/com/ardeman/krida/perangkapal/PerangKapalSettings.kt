package com.ardeman.krida.perangkapal

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.PerangKapalGame
import com.ardeman.krida.core.games.PerangKapalOptions
import com.ardeman.krida.core.games.PerangKapalRules
import com.ardeman.krida.core.session.LocalSeat

/**
 * Perang kapal on this phone: person vs computer, or two people passing it. One rule chip:
 * a hit lets the same player fire again. Nearby / online rooms also use two seats.
 */
object PerangKapalSettings {
    private const val PREFS = "perang_kapal"
    private const val KEY_HIT_AGAIN = "perang_kapal.hitPlaysAgain"
    const val SEATS = 2

    /** Local lineup to start from: person, then computer (the second seat can be a person). */
    val phoneSeats: List<LocalSeat> = listOf(LocalSeat.PERSON, LocalSeat.COMPUTER)

    private lateinit var app: Context

    /** Rule options for every mode started here (and rooms this device hosts). */
    var options by mutableStateOf(PerangKapalOptions())
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        options = PerangKapalOptions(hitPlaysAgain = prefs.getBoolean(KEY_HIT_AGAIN, false))
    }

    fun chooseHitPlaysAgain(value: Boolean) {
        options = options.copy(hitPlaysAgain = value)
        prefs.edit().putBoolean(KEY_HIT_AGAIN, value).apply()
    }

    /** Rules for a new host session, with the chosen options. */
    val rules: PerangKapalRules get() = PerangKapalRules(options)

    val gameId: String get() = PerangKapalGame.id
}
