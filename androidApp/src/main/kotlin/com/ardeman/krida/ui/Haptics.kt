package com.ardeman.krida.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * In-play vibration. Honours [Sounds.vibrationOn] (Getar). Uses view feedback so no
 * VIBRATE permission is needed. Finale cues also go through here.
 */
object Haptics {
    fun light(view: View?) = play(view, soft = true)

    fun medium(view: View?) = play(view, soft = false)

    /** Soft double tap — e.g. one of your tokens was captured. */
    fun softDouble(view: View?) {
        val v = view ?: return
        if (!Sounds.vibrationOn) return
        play(v, soft = true)
        v.postDelayed({ play(v, soft = true) }, 55L)
    }

    private fun play(view: View?, soft: Boolean) {
        val v = view ?: return
        if (!Sounds.vibrationOn) return
        val kind = when {
            soft -> HapticFeedbackConstants.CLOCK_TICK
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> HapticFeedbackConstants.CONFIRM
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        v.performHapticFeedback(kind)
    }
}
