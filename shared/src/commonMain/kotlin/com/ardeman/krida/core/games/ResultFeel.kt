package com.ardeman.krida.core.games

/**
 * Pure helpers for the end-of-game result card: "So close?", a numeric score for personal
 * bests, and place (1 = first). Platforms format the strings. Pass-and-play with no
 * [mySeat] skips personal tones.
 */
object ResultFeel {
    /** Seeds in [seat]'s store, and how far ahead of the other seat (negative if behind). */
    fun congklakSeeds(state: CongklakState, seat: Int): Int = CongklakGame.score(state, seat)

    fun congklakMargin(state: CongklakState, seat: Int): Int =
        congklakSeeds(state, seat) - congklakSeeds(state, 1 - seat)

    /** Lost by at most 6 seeds. */
    fun congklakSoClose(state: CongklakState, mySeat: Int?): Boolean {
        val me = mySeat ?: return false
        val winner = CongklakGame.winner(state) ?: return false
        if (winner < 0 || winner == me) return false
        return congklakSeeds(state, winner) - congklakSeeds(state, me) in 1..6
    }

    fun ludoHome(state: LudoState, seat: Int): Int =
        state.tokens.getOrNull(seat)?.count { it == LudoGame.FINISH } ?: 0

    fun ludoPlace(state: LudoState, seat: Int): Int? {
        val rank = LudoGame.ranking(state)
        val i = rank.indexOf(seat)
        return if (i < 0) null else i + 1
    }

    /** Second place with three pawns home. */
    fun ludoSoClose(state: LudoState, mySeat: Int?): Boolean {
        val me = mySeat ?: return false
        return ludoPlace(state, me) == 2 && ludoHome(state, me) >= 3
    }

    fun ularPlace(state: UlarTanggaState, seat: Int): Int? {
        val rank = UlarTanggaGame.ranking(state)
        val i = rank.indexOf(seat)
        return if (i < 0) null else i + 1
    }

    fun ularSquare(state: UlarTanggaState, seat: Int): Int =
        state.positions.getOrNull(seat) ?: 0

    /** Second place within 10 squares of 100. */
    fun ularSoClose(state: UlarTanggaState, mySeat: Int?): Boolean {
        val me = mySeat ?: return false
        return ularPlace(state, me) == 2 && ularSquare(state, me) >= 90
    }

    fun balokPlace(state: BalokState, seat: Int): Int? {
        val scores = state.scores
        if (seat !in scores.indices) return null
        val winner = state.winner
        val rank = scores.indices.sortedWith(
            compareByDescending<Int> { scores[it] }.thenBy { if (it == winner) 0 else 1 },
        )
        val i = rank.indexOf(seat)
        return if (i < 0) null else i + 1
    }

    fun balokScore(state: BalokState, seat: Int): Int = state.scores.getOrNull(seat) ?: 0

    /** Lost by at most 20 points. */
    fun balokSoClose(state: BalokState, mySeat: Int?): Boolean {
        val me = mySeat ?: return false
        val winner = state.winner ?: return false
        if (winner == me) return false
        return balokScore(state, winner) - balokScore(state, me) in 1..20
    }

    fun gapleScore(state: GapleState, seat: Int): Int = state.scores.getOrNull(seat) ?: 0

    fun gaplePlace(state: GapleState, seat: Int): Int? {
        val winner = state.winner ?: return null
        if (state.partners) {
            val mine = state.team(seat)
            val winTeam = state.team(winner)
            return if (mine == winTeam) 1 else 2
        }
        val rank = state.scores.indices.sortedWith(
            compareByDescending<Int> { state.scores[it] }.thenBy { if (it == winner) 0 else 1 },
        )
        val i = rank.indexOf(seat)
        return if (i < 0) null else i + 1
    }

    /** Lost by at most 10 points (team total with partners). */
    fun gapleSoClose(state: GapleState, mySeat: Int?): Boolean {
        val me = mySeat ?: return false
        val winner = state.winner ?: return false
        if (state.partners) {
            if (state.team(me) == state.team(winner)) return false
            return gapleScore(state, winner) - gapleScore(state, me) in 1..10
        }
        if (winner == me) return false
        return gapleScore(state, winner) - gapleScore(state, me) in 1..10
    }

    /** Ships still afloat for [seat] (cells not all hit by the foe). */
    fun perangShipsLeft(state: PerangKapalState, seat: Int): Int {
        val fleet = state.fleets.getOrNull(seat) ?: return 0
        val incoming = state.shots.getOrNull(1 - seat).orEmpty()
        return fleet.count { ship -> ship.cells.any { c -> incoming.none { it.cell == c && it.hit } } }
    }

    /** Hit rate 0..100 for [seat]'s shots; 0 when they never fired. */
    fun perangHitRate(state: PerangKapalState, seat: Int): Int {
        val shots = state.shots.getOrNull(seat).orEmpty()
        if (shots.isEmpty()) return 0
        return (shots.count { it.hit } * 100) / shots.size
    }

    /**
     * You lost and the winner has only one ship left — one more hit chain and you would
     * have cleared them.
     */
    fun perangSoClose(state: PerangKapalState, mySeat: Int?): Boolean {
        val me = mySeat ?: return false
        val winner = state.winner ?: return false
        if (winner == me) return false
        return perangShipsLeft(state, winner) == 1
    }

    fun werewolfMine(state: WerewolfState, mySeat: Int): Boolean =
        state.winnerSide != null && state.teamOf(mySeat) == state.winnerSide
}
