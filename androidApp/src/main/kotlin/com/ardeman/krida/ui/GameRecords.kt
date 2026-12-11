package com.ardeman.krida.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Device-only personal bests and win counts for the result card. Guests keep them local;
 * phase 1 does not sync to the relay.
 */
object GameRecords {
    private const val PREFS = "game_records"

    data class Note(
        /** Beat the stored high score for this game. */
        val newBest: Boolean,
        val wins: Int,
        /** Best finishing place on this device (1 = first), if any. */
        val bestPlace: Int?,
    )

    /**
     * Updates the ledger for [gameId] after a finished game. Skip when [mySeat] is null
     * (pass-and-play has no single "you"). [place] is 1-based; [score] is a higher-is-better
     * metric when the game has one (seeds, points, hit rate).
     */
    fun finish(
        context: Context,
        gameId: String,
        mySeat: Int?,
        place: Int?,
        score: Int?,
        won: Boolean,
    ): Note? {
        if (mySeat == null) return null
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val winsKey = "$gameId.wins"
        val placeKey = "$gameId.best_place"
        val scoreKey = "$gameId.best_score"
        var wins = prefs.getInt(winsKey, 0)
        var bestPlace = prefs.getInt(placeKey, 0).takeIf { it > 0 }
        var bestScore = if (prefs.contains(scoreKey)) prefs.getInt(scoreKey, 0) else null
        var newBest = false
        val edit = prefs.edit()
        if (won) {
            wins += 1
            edit.putInt(winsKey, wins)
        }
        if (place != null && place > 0 && (bestPlace == null || place < bestPlace)) {
            bestPlace = place
            edit.putInt(placeKey, place)
            if (place == 1) newBest = true
        }
        if (score != null && (bestScore == null || score > bestScore)) {
            bestScore = score
            edit.putInt(scoreKey, score)
            newBest = true
        }
        edit.apply()
        return Note(newBest = newBest, wins = wins, bestPlace = bestPlace)
    }
}

/** Records this finish once per composition key (the finished game). */
@Composable
fun rememberGameNote(
    gameId: String,
    mySeat: Int?,
    place: Int?,
    score: Int?,
    won: Boolean,
    key: Any,
): GameRecords.Note? {
    val context = LocalContext.current
    return remember(key) {
        GameRecords.finish(context, gameId, mySeat, place, score, won)
    }
}
