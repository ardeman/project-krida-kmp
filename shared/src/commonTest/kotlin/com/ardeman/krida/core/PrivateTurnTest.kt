package com.ardeman.krida.core

import com.ardeman.krida.core.games.GapleBot
import com.ardeman.krida.core.games.GapleGame
import com.ardeman.krida.core.games.PenyusupBot
import com.ardeman.krida.core.games.PerangKapalBot
import com.ardeman.krida.core.games.PerangKapalGame
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.session.Bot
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.PrivateStateRules
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Hosts send `turn` from each guest's view. Where the acting seat is public, that must be the
 * same seat as in the full state.
 */
class PrivateTurnTest {
    private fun <S, M> check(rules: GameRules<S, M>, bot: Bot<S, M>, players: Int) {
        @Suppress("UNCHECKED_CAST")
        val views = rules as PrivateStateRules<S, M>
        for (seed in 1..5) {
            val random = Random(seed)
            var s = rules.initialState(players, random)
            var moves = 0
            while (!rules.isFinished(s) && moves++ < 400) {
                for (seat in 0 until players) {
                    assertEquals(rules.currentTurn(s), rules.currentTurn(views.viewFor(s, seat)), "${rules.id} $seat")
                }
                val seat = rules.actingSeats(s).random(random)
                s = rules.apply(s, seat, bot.chooseMove(s, seat, random), random)
            }
            assertTrue(moves > 4)
        }
    }

    @Test
    fun gaple() = check(GapleGame, GapleBot(), 4)

    @Test
    fun perangKapal() = check(PerangKapalGame, PerangKapalBot(), 2)

    @Test
    fun penyusup() = check(StandardRules.penyusup, PenyusupBot(PenyusupBot.Level.NORMAL), 5)
}
