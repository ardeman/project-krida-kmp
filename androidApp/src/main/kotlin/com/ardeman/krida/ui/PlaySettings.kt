package com.ardeman.krida.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Play card choices shared by every game, stored on this device. Same key and default as iOS. */
object PlaySettings {
    private const val PREFS = "play"
    private const val KEY_PERSON_COLOR = "play.personColor"

    private lateinit var app: Context

    /** The lone person's pawn colour against computers; -1 until one is picked. */
    var personColor by mutableIntStateOf(-1)
        private set

    fun init(context: Context) {
        app = context.applicationContext
        personColor = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_PERSON_COLOR, -1)
    }

    fun choosePersonColor(color: Int) {
        personColor = color
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_PERSON_COLOR, color).apply()
    }
}
