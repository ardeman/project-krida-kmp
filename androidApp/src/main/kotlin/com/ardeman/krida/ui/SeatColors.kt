package com.ardeman.krida.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Player colours of the games without pawns (Penyusup, Kata Berantai, Urut Angka, Werewolf): up to
 * eight seats, so more than the four pawn colours. Same order as the figures' clothes in
 * `WerewolfVillage.seatColor`. Same list as iOS.
 */
private val PARTY = listOf(
    0xFF3F76BC, 0xFFB0473C, 0xFF3F8A55, 0xFF7B55B4, 0xFFB98218, 0xFF2E8C97, 0xFFB85C86, 0xFF737B86,
).map { Color(it) }

fun partyColor(color: Int) = PARTY[color.mod(PARTY.size)]

/** Colour index per seat of a game on this phone; empty in rooms, where seats keep their own. */
val LocalSeatColors = compositionLocalOf<List<Int>> { emptyList() }

/** The colour of [seat] at the table on screen. */
@Composable
@ReadOnlyComposable
fun partySeatColor(seat: Int): Color = partyColor(LocalSeatColors.current.getOrElse(seat) { seat })
