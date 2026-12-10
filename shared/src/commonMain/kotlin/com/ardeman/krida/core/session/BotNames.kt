package com.ardeman.krida.core.session

import kotlin.random.Random

/**
 * Display names for computer seats. Short Indonesian given names that fit nameplates;
 * same string in every locale (proper nouns). Hosts pick with [next] / [pick] so bots
 * look like people instead of "Computer 1", "Computer 2".
 */
object BotNames {
    /**
     * Pool shared by every game. Long enough for a full werewolf table of bots plus a
     * nearby lobby with humans already seated; beyond that [next] adds a numeric suffix.
     */
    val NAMES: List<String> = listOf(
        "Ayu", "Budi", "Citra", "Dian", "Eka", "Fajar", "Gita", "Hadi",
        "Indah", "Joko", "Kartika", "Lestari", "Made", "Nina", "Omar", "Putri",
        "Raka", "Sari", "Tono", "Umi", "Vina", "Wulan", "Yudi", "Zahra",
        "Adi", "Bella", "Cahya", "Dewi", "Evan", "Fitri", "Gilang", "Hana",
    )

    /** One unused name, avoiding [taken] (case-sensitive match against seated names). */
    fun next(taken: List<String>): String = next(taken, Random.Default)

    fun next(taken: List<String>, random: Random): String {
        val blocked = taken.toHashSet()
        val free = NAMES.filter { it !in blocked }
        if (free.isNotEmpty()) return free.random(random)
        for (suffix in 2..99) {
            for (base in NAMES.shuffled(random)) {
                val candidate = "$base $suffix"
                if (candidate !in blocked) return candidate
            }
        }
        return "Bot ${blocked.size + 1}"
    }

    /** [count] distinct names, each avoiding [taken] and earlier picks in this call. */
    fun pick(count: Int): List<String> = pick(count, emptyList(), Random.Default)

    fun pick(count: Int, taken: List<String>): List<String> = pick(count, taken, Random.Default)

    fun pick(count: Int, taken: List<String>, random: Random): List<String> {
        if (count <= 0) return emptyList()
        val used = taken.toMutableList()
        return List(count) {
            val name = next(used, random)
            used.add(name)
            name
        }
    }
}
