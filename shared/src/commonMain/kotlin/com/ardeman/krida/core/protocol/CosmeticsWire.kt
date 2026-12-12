package com.ardeman.krida.core.protocol

import kotlinx.serialization.Serializable

/**
 * Optional cosmetics on `hello` and each `players[]` entry. Absent fields mean the free
 * default. Unknown ids fall back to default on the receiving phone. See
 * docs/mockups/cosmetics.md; protocol version stays 1.
 */
@Serializable
data class CosmeticsWire(
    val frame: String? = null,
    val emotes: String? = null,
    val dice: String? = null,
    val congklakBoard: String? = null,
    val congklakSeeds: String? = null,
    val ludoPawns: String? = null,
    val ularBoard: String? = null,
    val gapleTiles: String? = null,
    val kapalShips: String? = null,
    val balokPieces: String? = null,
    val werewolfRing: String? = null,
    /** Equipped title. Omitted when the player has no title. */
    val title: String? = null,
) {
    fun isEmpty(): Boolean = listOf(
        frame, emotes, dice, congklakBoard, congklakSeeds, ludoPawns,
        ularBoard, gapleTiles, kapalShips, balokPieces, werewolfRing, title,
    ).all { it == null }
}
