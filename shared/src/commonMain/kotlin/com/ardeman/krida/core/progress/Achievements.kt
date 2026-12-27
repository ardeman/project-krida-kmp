package com.ardeman.krida.core.progress

/**
 * Permanent unlocks. Each awards [Progression.ACHIEVEMENT_STARS] once.
 */
object Achievements {
    enum class Kind {
        FIRST_WIN,
        WINS_10,
        PLAY_ALL,
        STREAK_7,
    }

    data class Def(
        val id: String,
        val kind: Kind,
        val gameId: String?,
        val target: Int,
    )

    private val GAMES = listOf(
        "congklak", "ludo", "ular_tangga", "gaple", "perang_kapal", "balok", "werewolf", "penyusup",
        "kata_berantai", "urut_angka",
    )

    val ALL: List<Def> = buildList {
        for (g in GAMES) {
            add(Def("first_$g", Kind.FIRST_WIN, g, 1))
            add(Def("wins10_$g", Kind.WINS_10, g, 10))
        }
        add(Def("play_all", Kind.PLAY_ALL, null, GAMES.size))
        add(Def("streak_7", Kind.STREAK_7, null, 7))
    }

    fun def(id: String): Def? = ALL.firstOrNull { it.id == id }

    val gameIds: List<String> get() = GAMES
}
