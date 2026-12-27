package com.ardeman.krida.core.progress

/**
 * Daily mission catalog. Ids are stable across platforms; counters come from
 * [ProgressEngine] events. Exactly three are drawn per local calendar day.
 */
object Missions {
    enum class Kind {
        PLAY_ANY,
        WIN_ANY,
        WIN_GAME,
        ROLL_SIX,
        CLEAR_LINE,
        CAPTURE,
        PLAY_ONLINE,
    }

    data class Def(
        val id: String,
        val kind: Kind,
        /** Game id for [Kind.WIN_GAME], otherwise null. */
        val gameId: String?,
        val target: Int,
    )

    val ALL: List<Def> = listOf(
        Def("play_any_1", Kind.PLAY_ANY, null, 1),
        Def("win_any_1", Kind.WIN_ANY, null, 1),
        Def("win_congklak_1", Kind.WIN_GAME, "congklak", 1),
        Def("win_ludo_1", Kind.WIN_GAME, "ludo", 1),
        Def("win_ular_1", Kind.WIN_GAME, "ular_tangga", 1),
        Def("win_gaple_1", Kind.WIN_GAME, "gaple", 1),
        Def("win_kapal_1", Kind.WIN_GAME, "perang_kapal", 1),
        Def("win_balok_1", Kind.WIN_GAME, "balok", 1),
        Def("win_werewolf_1", Kind.WIN_GAME, "werewolf", 1),
        Def("win_penyusup_1", Kind.WIN_GAME, "penyusup", 1),
        Def("win_kata_1", Kind.WIN_GAME, "kata_berantai", 1),
        Def("win_urut_1", Kind.WIN_GAME, "urut_angka", 1),
        Def("roll_six_3", Kind.ROLL_SIX, null, 3),
        Def("clear_line_2", Kind.CLEAR_LINE, null, 2),
        Def("capture_3", Kind.CAPTURE, null, 3),
        Def("play_online_1", Kind.PLAY_ONLINE, null, 1),
    )

    fun def(id: String): Def? = ALL.firstOrNull { it.id == id }

    /**
     * Picks three missions for [dayKey] (`yyyy-MM-dd`). At most one [Kind.WIN_GAME] per
     * day. Deterministic from the day string so both platforms agree without talking.
     */
    fun pick(dayKey: String): List<String> {
        val seed = dayKey.fold(0) { acc, c -> acc * 31 + c.code }
        val rng = kotlin.random.Random(seed)
        val pool = ALL.toMutableList()
        val picked = mutableListOf<Def>()
        var winGameTaken = false
        while (picked.size < 3 && pool.isNotEmpty()) {
            val i = rng.nextInt(pool.size)
            val d = pool.removeAt(i)
            if (d.kind == Kind.WIN_GAME) {
                if (winGameTaken) continue
                winGameTaken = true
            }
            picked += d
        }
        return picked.map { it.id }
    }
}
