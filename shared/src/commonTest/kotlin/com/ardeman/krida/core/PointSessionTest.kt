package com.ardeman.krida.core

import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.Points
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Board taps fan out through the host and respect the cooldown. */
class PointSessionTest {
    private var now = 0L
    private val net = LoopbackNetwork()
    private val host = HostSession(CongklakGame, net.host, "KRD4", Random(1), { now })

    @Test
    fun hostFansOutGuestPointAndEchoes() {
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = GuestSession(CongklakGame, net.guest("ayu"), "ayu", Platform.IOS, null)
        net.connect("ayu")
        host.start()

        var hostSeen: Pair<Int, Int>? = null
        var guestSeen: Pair<Int, Int>? = null
        host.onPoint = { seat, spot -> hostSeen = seat to spot }
        guest.onPoint = { seat, spot -> guestSeen = seat to spot }

        guest.sendPoint(3)
        assertEquals(1 to 3, hostSeen)
        assertEquals(1 to 3, guestSeen)

        hostSeen = null
        guestSeen = null
        guest.sendPoint(4)
        assertEquals(null, hostSeen)
        assertEquals(null, guestSeen)

        now += Points.COOLDOWN_MS
        guest.sendPoint(4)
        assertEquals(1 to 4, hostSeen)
        assertEquals(1 to 4, guestSeen)
    }

    @Test
    fun localHostPointReachesGuest() {
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = GuestSession(CongklakGame, net.guest("ayu"), "ayu", Platform.IOS, null)
        net.connect("ayu")
        host.start()

        var guestSeen: Pair<Int, Int>? = null
        guest.onPoint = { seat, spot -> guestSeen = seat to spot }

        assertTrue(host.sendPoint(0, 7))
        assertEquals(0 to 7, guestSeen)
    }

    @Test
    fun lobbyAndOutOfRangePointsAreDropped() {
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = GuestSession(CongklakGame, net.guest("ayu"), "ayu", Platform.IOS, null)
        net.connect("ayu")

        assertFalse(host.sendPoint(0, 1))
        host.start()
        assertFalse(host.sendPoint(0, -1))
        assertFalse(host.sendPoint(0, Points.MAX_SPOT + 1))
        guest.sendPoint(999)
        now += Points.COOLDOWN_MS
        assertTrue(host.sendPoint(0, 2))
    }

    @Test
    fun moveStillWorksAlongsidePoints() {
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = GuestSession(CongklakGame, net.guest("ayu"), "ayu", Platform.IOS, null)
        net.connect("ayu")
        host.start()
        guest.sendPoint(1)
        val state = host.state as CongklakState
        if (state.turn == 0) {
            assertEquals(null, host.submitLocal(0, CongklakMove(0)))
        } else {
            guest.sendMove(CongklakMove(0))
        }
        assertTrue(host.seq >= 1)
    }
}
