package com.ardeman.krida.core

import com.ardeman.krida.core.session.LocalSeat.COMPUTER
import com.ardeman.krida.core.session.LocalSeat.EMPTY
import com.ardeman.krida.core.session.LocalSeat.PERSON
import com.ardeman.krida.core.session.LocalSeats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalSeatsTest {
    @Test
    fun tapCyclesPersonComputerEmpty() {
        var seats = listOf(PERSON, PERSON, PERSON, EMPTY)
        seats = LocalSeats.next(seats, 2, allowEmpty = true)
        assertEquals(listOf(PERSON, PERSON, COMPUTER, EMPTY), seats)
        seats = LocalSeats.next(seats, 2, allowEmpty = true)
        assertEquals(listOf(PERSON, PERSON, EMPTY, EMPTY), seats)
        seats = LocalSeats.next(seats, 2, allowEmpty = true)
        assertEquals(listOf(PERSON, PERSON, PERSON, EMPTY), seats)
    }

    @Test
    fun keepsTwoFilledSeats() {
        // Emptying seat 1 would leave one player: it goes back to a person.
        val seats = listOf(PERSON, COMPUTER, EMPTY, EMPTY)
        assertEquals(listOf(PERSON, PERSON, EMPTY, EMPTY), LocalSeats.next(seats, 1, allowEmpty = true))
    }

    @Test
    fun keepsOnePerson() {
        // The only person can't turn into a computer; emptying the seat would also leave no one.
        val seats = listOf(PERSON, COMPUTER, COMPUTER, EMPTY)
        assertEquals(seats, LocalSeats.next(seats, 0, allowEmpty = true))
        // With two computers left after emptying, still no person: unchanged.
        val two = listOf(PERSON, COMPUTER, EMPTY, EMPTY)
        assertEquals(two, LocalSeats.next(two, 0, allowEmpty = true))
    }

    @Test
    fun withoutEmptySeatsTogglesPersonAndComputer() {
        val seats = listOf(PERSON, PERSON)
        assertEquals(listOf(PERSON, COMPUTER), LocalSeats.next(seats, 1, allowEmpty = false))
        assertEquals(listOf(PERSON, PERSON), LocalSeats.next(listOf(PERSON, COMPUTER), 1, allowEmpty = false))
    }

    @Test
    fun encodeAndDecode() {
        val seats = listOf(PERSON, COMPUTER, EMPTY, PERSON)
        assertEquals("PC-P", LocalSeats.encode(seats))
        assertEquals(seats, LocalSeats.decode("PC-P", 4, listOf()))
        val fallback = listOf(PERSON, PERSON, EMPTY, EMPTY)
        assertEquals(fallback, LocalSeats.decode(null, 4, fallback))
        assertEquals(fallback, LocalSeats.decode("PX--", 4, fallback))
        assertEquals(fallback, LocalSeats.decode("CC--", 4, fallback))
        assertTrue(LocalSeats.isValid(listOf(COMPUTER, PERSON)))
        assertFalse(LocalSeats.isValid(listOf(PERSON, EMPTY)))
    }

    @Test
    fun coloursFollowSeatsUntilPicked() {
        val order = LocalSeats.colorOrder(null, 4)
        assertEquals(listOf(0, 1, 2, 3), order)
        assertEquals(listOf(0, 1, -1, 3), LocalSeats.colors(listOf(PERSON, COMPUTER, EMPTY, PERSON), order))
    }

    @Test
    fun pickingATakenColourSwitchesTheTwoSeats() {
        val order = LocalSeats.pickColor(LocalSeats.colorOrder(null, 4), seat = 2, color = 0)
        assertEquals(listOf(2, 1, 0, 3), order)
        // Its own colour, an unknown colour and an unknown seat change nothing.
        assertEquals(order, LocalSeats.pickColor(order, 2, 0))
        assertEquals(order, LocalSeats.pickColor(order, 2, 4))
        assertEquals(order, LocalSeats.pickColor(order, 4, 1))
    }

    @Test
    fun colourOrderIsSavedAndRepaired() {
        val order = listOf(7, 1, 2, 3, 4, 5, 6, 0)
        assertEquals("71234560", LocalSeats.encodeColors(order))
        assertEquals(order, LocalSeats.colorOrder("71234560", 8))
        val plain = List(8) { it }
        for (bad in listOf("", "7123", "11234567", "81234560", "abcdefgh")) assertEquals(plain, LocalSeats.colorOrder(bad, 8))
        // The colour picked before the update stays with the first seat.
        assertEquals(listOf(3, 1, 2, 0), LocalSeats.colorOrder(null, 4, personColor = 3))
    }
}
