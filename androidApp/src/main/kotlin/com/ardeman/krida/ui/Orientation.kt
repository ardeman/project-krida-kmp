package com.ardeman.krida.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Manual portrait / landscape when the system rotation lock holds the phone still.
 * Congklak / gaple [forceLandscape] still wins while those boards are open.
 */
object Orientation {
    enum class Pref { Free, Portrait, Landscape }

    /** Last choice from the rotate button; [Free] follows the sensor again. */
    var preferred by mutableStateOf(Pref.Free)
        private set

    /** Wide boards lock landscape; set from the activity each frame. */
    var forceLandscape by mutableStateOf(false)

    /** Flip to the other orientation from the current window shape. */
    fun flip(tallWindow: Boolean) {
        if (forceLandscape) return
        preferred = if (tallWindow) Pref.Landscape else Pref.Portrait
    }

    /** Activity [requestedOrientation] for the current force / preference. */
    fun requested(): Int = when {
        forceLandscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        preferred == Pref.Portrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        preferred == Pref.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    fun apply(activity: Activity) {
        activity.requestedOrientation = requested()
    }
}
