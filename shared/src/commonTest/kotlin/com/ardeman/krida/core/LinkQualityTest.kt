package com.ardeman.krida.core

import com.ardeman.krida.core.games.CounterGame
import com.ardeman.krida.core.games.CounterMove
import com.ardeman.krida.core.games.CounterState
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.session.LinkQuality
import com.ardeman.krida.core.transport.LoopbackNetwork
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinkQualityTest {

    @Test
    fun barsFollowRttThresholds() {
        assertEquals(0, LinkQuality.barsFromRttMs(null))
        assertEquals(0, LinkQuality.barsFromRttMs(-1))
        assertEquals(4, LinkQuality.barsFromRttMs(0))
        assertEquals(4, LinkQuality.barsFromRttMs(100))
        assertEquals(3, LinkQuality.barsFromRttMs(101))
        assertEquals(3, LinkQuality.barsFromRttMs(200))
        assertEquals(2, LinkQuality.barsFromRttMs(201))
        assertEquals(2, LinkQuality.barsFromRttMs(400))
        assertEquals(1, LinkQuality.barsFromRttMs(401))
        assertEquals(1, LinkQuality.barsFromRttMs(800))
        assertEquals(0, LinkQuality.barsFromRttMs(801))
    }

    @Test
    fun hostMeasuresGuestAndGuestSeesHostLocals() {
        var now = 1_000L
        val net = LoopbackNetwork()
        val host = HostSession(CounterGame, net.host, roomCode = "KRD4", clock = { now })
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = GuestSession(CounterGame, net.guest("ayu"), "ayu", Platform.IOS, null) { now }
        net.connect("ayu")
        host.start()

        assertEquals(0, host.linkBars(0))
        assertEquals(0, host.linkBars(1))
        assertEquals(0, guest.linkBars(0))
        assertEquals(0, guest.linkBars(1))

        // Loopback replies in the same tick, so RTT is 0 → four dots.
        host.pingLinks()
        assertEquals(4, host.linkBars(1))
        assertEquals(0, host.linkBars(0))

        guest.pingLinks()
        assertEquals(4, guest.linkBars(0))
        assertEquals(0, guest.linkBars(1))

        now += LinkQuality.STALE_MS + 1
        assertEquals(0, host.linkBars(1))
        assertEquals(0, guest.linkBars(0))
    }

    @Test
    fun dropClearsHostSample() {
        var now = 0L
        val net = LoopbackNetwork()
        val host = HostSession(CounterGame, net.host, roomCode = "KRD4", clock = { now })
        host.addLocalPlayer("Redo", Platform.ANDROID)
        guestConnect(net, "ayu") { now }
        host.start()
        host.pingLinks()
        assertTrue(host.linkBars(1) > 0)
        net.drop("ayu")
        assertEquals(0, host.linkBars(1))
    }

    @Test
    fun moveStillWorksAlongsidePings() {
        var now = 0L
        val net = LoopbackNetwork()
        val host = HostSession(CounterGame, net.host, roomCode = "KRD4", clock = { now })
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = guestConnect(net, "ayu") { now }
        host.start()
        host.pingLinks()
        guest.pingLinks()
        assertEquals(null, host.submitLocal(0, CounterMove(3)))
        assertTrue(guest.isMyTurn)
        guest.sendMove(CounterMove(2))
        assertEquals(5, host.state?.total)
    }

    private fun guestConnect(
        net: LoopbackNetwork,
        id: String,
        clock: () -> Long,
    ): GuestSession<CounterState, CounterMove> {
        val guest = GuestSession(CounterGame, net.guest(id), id, Platform.IOS, null, clock = clock)
        net.connect(id)
        return guest
    }
}
