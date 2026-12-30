package com.ardeman.krida.core

import com.ardeman.krida.core.games.WerewolfBot
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.core.games.WerewolfMove
import com.ardeman.krida.core.games.WerewolfPhase
import com.ardeman.krida.core.games.WerewolfRole
import com.ardeman.krida.core.games.WerewolfState
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import com.ardeman.krida.core.transport.TransportListener
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a guest can read off the wire at night, not only what its screen shows. */
class WerewolfPrivacyTest {
    private val game = WerewolfGame

    /** A raw guest that keeps every `state` message. */
    private class Recorder(net: LoopbackNetwork, id: String) : TransportListener {
        private val end = net.guest(id)
        val states = mutableListOf<Message.State>()

        init {
            end.setListener(this)
            net.connect(id)
        }

        override fun onPeerConnected(peer: String) =
            end.send(null, Codec.encode(Message.Hello(Krida.PROTOCOL_VERSION, "G", Platform.ANDROID)))

        override fun onPeerDisconnected(peer: String) = Unit

        override fun onMessage(peer: String, data: ByteArray) {
            (Codec.decode(data) as? Message.State)?.let { states += it }
        }

        fun act(seq: Int, move: WerewolfMove) =
            end.send(null, Codec.encode(Message.Intent(seq, Codec.json.encodeToJsonElement(WerewolfMove.serializer(), move))))
    }

    private fun view(msg: Message.State): WerewolfState =
        Codec.json.decodeFromJsonElement(WerewolfState.serializer(), msg.state)

    /** Seat 0 is the host's player, seats 1.. are guests. Plays the first night to its end. */
    private fun playNight(players: Int, seed: Int): Pair<WerewolfState, Map<Int, Recorder>> {
        val random = Random(seed)
        val net = LoopbackNetwork()
        val host = HostSession(WerewolfGame, net.host, "ABCD", random)
        host.addLocalPlayer("Host", Platform.ANDROID)
        val guests = (1 until players).associateWith { Recorder(net, "g$it") }
        host.start()
        val dealt = host.state!!
        val bot = WerewolfBot()
        var n = 0
        while (host.state!!.phase == WerewolfPhase.NIGHT && n++ < 24) {
            val s = host.state!!
            val seat = game.actingSeats(s).random(random)
            val move = assertNotNull(bot.chooseMove(s, seat, random))
            if (seat == 0) assertNull(host.submitLocal(0, move)) else guests.getValue(seat).act(n, move)
        }
        assertFalse(host.state!!.phase == WerewolfPhase.NIGHT)
        return dealt to guests
    }

    @Test
    fun villagerCannotTellWhoActsAtNight() {
        for (players in 5..8) for (seed in 1..12) {
            val (dealt, guests) = playNight(players, seed)
            for ((seat, guest) in guests) {
                if (dealt.roles[seat] != WerewolfRole.VILLAGER) continue
                val at = "players=$players seed=$seed seat=$seat"
                val night = guest.states.filter { view(it).phase == WerewolfPhase.NIGHT }
                assertTrue(night.size >= 3, at)
                // Same as an idle table: nothing points at a seat with a night role.
                assertEquals(setOf(0), night.map { it.turn }.toSet(), "turn $at")
                assertTrue(night.all { s -> view(s).nightDone.none { it } }, "nightDone $at")
                // The first snapshot after the night still carries a night move.
                val dawn = guest.states[night.size]
                assertTrue((night + dawn).all { it.last == null }, "last $at")
            }
        }
    }

    @Test
    fun actorStillSeesItsOwnTurnAndMove() {
        for (seed in 1..12) {
            val (dealt, guests) = playNight(8, seed)
            for ((seat, guest) in guests) {
                if (dealt.roles[seat] != WerewolfRole.SEER) continue
                assertEquals(seat, guest.states.first().turn)
                assertEquals(1, guest.states.count { it.last?.seat == seat })
                assertTrue(guest.states.mapNotNull { it.last }.all { it.seat == seat })
                val after = guest.states.first { it.last != null }
                if (view(after).phase == WerewolfPhase.NIGHT) assertTrue(view(after).nightDone[seat])
            }
        }
    }

    @Test
    fun nightDoneShowsOwnSeatAndFellowWolvesOnly() {
        val start = game.initialState(8, Random(3))
        val all = start.copy(nightDone = List(8) { true })
        val wolves = start.livingWolves()
        for (seat in 0 until 8) {
            val seen = if (seat in wolves) wolves else listOf(seat)
            assertEquals(List(8) { it in seen }, game.viewFor(all, seat).nightDone)
        }
    }

    /** Hidden wolves would give each device other ranks, and a ranked game would end in dispute. */
    @Test
    fun everyoneLearnsAllRolesWhenTheGameIsOver() {
        val start = game.initialState(5, Random(3))
        val over = start.copy(phase = WerewolfPhase.FINISHED, winnerSide = "wolves")
        for (seat in 0 until 5) assertEquals(start.roles, game.viewFor(over, seat).roles)
        val townie = start.roles.indexOfFirst { it != WerewolfRole.WEREWOLF }
        assertTrue("" in game.viewFor(start, townie).roles)
    }
}
