package com.ardeman.krida.core.progress

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Per-game rating for online, all-human rooms. The relay applies [deltas] only when every
 * signed-in seat reports the same [digest]. See docs/mockups/ranked.md.
 */
object Ranked {
    const val START = 1000
    private const val K = 32

    fun tier(rating: Int): String = when {
        rating >= 1500 -> "master"
        rating >= 1300 -> "gold"
        rating >= 1100 -> "silver"
        else -> "bronze"
    }

    /** Place per seat (1 is best) from a best-first seat order. */
    fun placesFromOrder(order: List<Int>, seats: Int): List<Int> {
        val places = MutableList(seats) { seats }
        order.forEachIndexed { index, seat ->
            if (seat in 0 until seats) places[seat] = index + 1
        }
        return places
    }

    /** One winner, everyone else tied for second. [winner] &lt; 0 means a draw (all 1). */
    fun placesForWinner(seats: Int, winner: Int): List<Int> =
        List(seats) { seat -> if (winner < 0 || seat == winner) 1 else 2 }

    /** Every seat in [winning] shares first; the rest share second. */
    fun placesForTeam(seats: Int, winning: List<Int>): List<Int> {
        val win = winning.toSet()
        return List(seats) { seat -> if (seat in win) 1 else 2 }
    }

    /** Two seats. A draw gives both place 1. */
    fun twoPlayer(mySeat: Int, won: Boolean, draw: Boolean): List<Int> = List(2) { seat ->
        when {
            draw -> 1
            seat == mySeat -> if (won) 1 else 2
            else -> if (won) 2 else 1
        }
    }

    /** Stable across Android and iOS: FNV-1a 32-bit of `game:place,place,…`. */
    fun digest(game: String, places: List<Int>): String {
        val canonical = game + ":" + places.joinToString(",")
        var hash = 2166136261u
        for (ch in canonical) {
            hash = hash xor ch.code.toUInt()
            hash *= 16777619u
        }
        return hash.toString(16).padStart(8, '0')
    }

    /**
     * Integer rating change per seat. Each seat plays every other seat; [K] is split so a
     * two-player game moves about 16 points when ratings are equal.
     */
    fun deltas(ratings: List<Int>, places: List<Int>): List<Int> {
        val n = ratings.size
        if (n < 2 || places.size != n) return List(n) { 0 }
        return ratings.indices.map { i ->
            var sum = 0.0
            for (j in ratings.indices) if (i != j) {
                val score = when {
                    places[i] < places[j] -> 1.0
                    places[i] > places[j] -> 0.0
                    else -> 0.5
                }
                val expected = 1.0 / (1.0 + 10.0.pow((ratings[j] - ratings[i]) / 400.0))
                sum += K.toDouble() / (n - 1) * (score - expected)
            }
            sum.roundToInt()
        }
    }
}
