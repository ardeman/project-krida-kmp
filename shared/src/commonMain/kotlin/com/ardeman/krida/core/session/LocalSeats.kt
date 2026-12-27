package com.ardeman.krida.core.session

/** Who sits at a seat of a game played on one phone. */
enum class LocalSeat { PERSON, COMPUTER, EMPTY }

/**
 * The seat tiles of a game on one phone: people pass the phone round, computers play on it,
 * empty seats are left out. Every table keeps at least [MIN_FILLED] filled seats and at least
 * one person.
 */
object LocalSeats {
    const val MIN_FILLED = 2

    /** Whether [seats] can start a game. */
    fun isValid(seats: List<LocalSeat>): Boolean =
        seats.count { it != LocalSeat.EMPTY } >= MIN_FILLED && seats.any { it == LocalSeat.PERSON }

    /**
     * The seats after a tap on [index]: person → computer → empty → person (empty is skipped
     * when [allowEmpty] is false), passing over a kind that would break [isValid]. Returns
     * [seats] unchanged when no other kind fits.
     */
    fun next(seats: List<LocalSeat>, index: Int, allowEmpty: Boolean): List<LocalSeat> {
        if (index !in seats.indices) return seats
        val order = if (allowEmpty) LocalSeat.entries else listOf(LocalSeat.PERSON, LocalSeat.COMPUTER)
        val at = order.indexOf(seats[index]).coerceAtLeast(0)
        for (step in 1 until order.size) {
            val candidate = seats.toMutableList().also { it[index] = order[(at + step) % order.size] }
            if (isValid(candidate)) return candidate
        }
        return seats
    }

    /** Swift-friendly overload with empty seats allowed. */
    fun next(seats: List<LocalSeat>, index: Int): List<LocalSeat> = next(seats, index, allowEmpty = true)

    /** [next] for a game that needs at least [minFilled] players. */
    fun next(seats: List<LocalSeat>, index: Int, minFilled: Int): List<LocalSeat> {
        val after = next(seats, index)
        // Only a computer that turns into an empty seat can leave too few; a person comes next.
        return if (after.count { it != LocalSeat.EMPTY } >= minFilled) after else next(after, index)
    }

    /** The first seat is a person and at least [minFilled] seats are taken. */
    fun fits(seats: List<LocalSeat>, minFilled: Int): Boolean =
        seats.firstOrNull() == LocalSeat.PERSON && seats.count { it != LocalSeat.EMPTY } >= minFilled

    /** A person first, then [others] up to [filled] seats, the rest of [size] empty. */
    fun firstSeats(filled: Int, size: Int, others: LocalSeat): List<LocalSeat> =
        List(size) { if (it == 0) LocalSeat.PERSON else if (it < filled) others else LocalSeat.EMPTY }

    /** Seats as a short string for settings: P (person), C (computer), - (empty). */
    fun encode(seats: List<LocalSeat>): String = seats.joinToString("") {
        when (it) {
            LocalSeat.PERSON -> "P"
            LocalSeat.COMPUTER -> "C"
            LocalSeat.EMPTY -> "-"
        }
    }

    /** Reads [encode]'s string back as [size] seats; [fallback] when it is missing or invalid. */
    fun decode(text: String?, size: Int, fallback: List<LocalSeat>): List<LocalSeat> {
        if (text == null || text.length != size) return fallback
        val seats = text.map {
            when (it) {
                'P' -> LocalSeat.PERSON
                'C' -> LocalSeat.COMPUTER
                '-' -> LocalSeat.EMPTY
                else -> return fallback
            }
        }
        return if (isValid(seats)) seats else fallback
    }

    /**
     * The colour each seat of this phone plays in, as a permutation of `0 until count` read back
     * from [encodeColors]'s string. Without one, seat colours, with [personColor] (what the first
     * seat had picked before every seat could) in front.
     */
    fun colorOrder(text: String?, count: Int, personColor: Int = -1): List<Int> {
        val saved = text?.map { it - '0' }
        if (saved != null && saved.size == count && saved.toSet() == (0 until count).toSet()) return saved
        return pickColor(List(count) { it }, 0, personColor)
    }

    /** [order] with the colours up to [count] added after it, for a game that got more colours. */
    fun widen(order: List<Int>, count: Int): List<Int> = order + (order.size until count)

    /** A colour order as a short string for settings, one digit per seat. */
    fun encodeColors(order: List<Int>): String = order.joinToString("")

    /** [seat] takes [color]; the seat that held it gets the old one, so no two seats share a colour. */
    fun pickColor(order: List<Int>, seat: Int, color: Int): List<Int> {
        val holder = order.indexOf(color)
        if (holder < 0 || seat !in order.indices) return order
        return order.toMutableList().also { it[holder] = order[seat]; it[seat] = color }
    }

    /** Colour per seat index from [order], `-1` when the seat is empty. */
    fun colors(seats: List<LocalSeat>, order: List<Int>): List<Int> =
        seats.mapIndexed { i, kind -> if (kind == LocalSeat.EMPTY) -1 else order[i] }
}
