package com.ardeman.krida.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.session.LocalSeats

/** Play card choices shared by every game, stored on this device. Same key and default as iOS. */
object PlaySettings {
    private const val PREFS = "play"
    /** Before every seat could pick: the lone person's colour. Only read. */
    private const val KEY_PERSON_COLOR = "play.personColor"
    private const val KEY_PAWNS = "play.pawnColors"
    private const val KEY_PARTY = "play.partyColors"
    const val PAWN_COLORS = 4
    const val PARTY_COLORS = 8

    private lateinit var app: Context

    /** Colour per seat on this phone in the board games, always all four (see [LocalSeats.pickColor]). */
    var pawnColors by mutableStateOf(LocalSeats.colorOrder(null, PAWN_COLORS))
        private set

    /** The same for the games with up to eight players and no pawns. */
    var partyColors by mutableStateOf(LocalSeats.colorOrder(null, PARTY_COLORS))
        private set

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs
        pawnColors = LocalSeats.colorOrder(p.getString(KEY_PAWNS, null), PAWN_COLORS, p.getInt(KEY_PERSON_COLOR, -1))
        partyColors = LocalSeats.colorOrder(p.getString(KEY_PARTY, null), PARTY_COLORS)
    }

    fun choosePawnColor(seat: Int, color: Int) {
        pawnColors = LocalSeats.pickColor(pawnColors, seat, color)
        prefs.edit().putString(KEY_PAWNS, LocalSeats.encodeColors(pawnColors)).apply()
    }

    fun choosePartyColor(seat: Int, color: Int) {
        partyColors = LocalSeats.pickColor(partyColors, seat, color)
        prefs.edit().putString(KEY_PARTY, LocalSeats.encodeColors(partyColors)).apply()
    }
}
