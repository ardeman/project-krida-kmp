package com.ardeman.krida.core.games

/**
 * Who goes first, thrown one seat at a time. Everyone throws in the first round. Seats whose
 * throws so far are equal throw again, until every seat differs. Higher throws go earlier.
 * The same draw as snakes and ladders; a game without its own die uses it only for the order.
 */
object DiceOff {
    fun fresh(players: Int): List<List<Int>> = listOf(List(players) { 0 })

    /**
     * Seats that throw in the round after [rounds] (every round complete). Everyone first,
     * then the seats still tied. Empty when the order is settled.
     */
    fun throwers(rounds: List<List<Int>>, players: Int): List<Int> {
        if (rounds.isEmpty()) return (0 until players).toList()
        return (0 until players).groupBy { seat -> rounds.map { it[seat] } }.values
            .filter { it.size > 1 }.flatten().sorted()
    }

    /** Higher throws first, compared round by round. A remaining tie keeps the lower seat earlier. */
    fun order(rounds: List<List<Int>>, players: Int): List<Int> =
        (0 until players).sortedWith { a, b ->
            rounds.firstOrNull { it[a] != it[b] }?.let { it[b].compareTo(it[a]) } ?: a.compareTo(b)
        }

    data class Step(
        val rounds: List<List<Int>>,
        val turn: Int,
        val opening: Boolean,
        val order: List<Int>,
    )

    /** Applies [face] (1..6) as [seat]'s throw. [rounds] includes the open round, 0 for not yet thrown. */
    fun roll(rounds: List<List<Int>>, players: Int, seat: Int, face: Int): Step {
        require(face in 1..6) { "roll must be 1..6" }
        val earlier = rounds.dropLast(1)
        val round = rounds.last().toMutableList().also { it[seat] = face }
        val filled = earlier + listOf(round)
        throwers(earlier, players).firstOrNull { round[it] == 0 }?.let {
            return Step(filled, it, true, emptyList())
        }
        throwers(filled, players).firstOrNull()?.let {
            return Step(filled + listOf(List(players) { 0 }), it, true, emptyList())
        }
        val order = order(filled, players)
        return Step(filled, order[0], false, order)
    }

    /**
     * The throw that turned [before] into [after], as seat to face, or null when [after]
     * did not fill one empty cell of the last round.
     */
    fun between(before: List<List<Int>>, after: List<List<Int>>): Pair<Int, Int>? {
        if (before.isEmpty()) return null
        val i = before.lastIndex
        val was = before.getOrNull(i) ?: return null
        val now = after.getOrNull(i) ?: return null
        val seat = was.indices.firstOrNull { was[it] == 0 && now.getOrElse(it) { 0 } != 0 } ?: return null
        return seat to now[seat]
    }
}
