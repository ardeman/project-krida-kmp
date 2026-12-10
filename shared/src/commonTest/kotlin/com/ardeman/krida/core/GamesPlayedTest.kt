package com.ardeman.krida.core

import com.ardeman.krida.core.games.CounterGame
import com.ardeman.krida.core.games.CounterMove
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.GamesPlayed
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class GamesPlayedTest {
    private val started = mutableListOf<String>()

    @AfterTest
    fun detach() {
        GamesPlayed.onStarted = null
    }

    @Test
    fun hostCountsEachStartAndRestartOnce() {
        GamesPlayed.onStarted = { started += it }
        val net = LoopbackNetwork()
        val host = HostSession(CounterGame, net.host, roomCode = "KRD4")
        host.addLocalPlayer("Redo", Platform.ANDROID)
        val guest = GuestSession(CounterGame, net.guest("ayu"), "ayu", Platform.IOS, null).also { net.connect("ayu") }
        host.start()
        assertEquals(listOf(CounterGame.id), started)

        while (!CounterGame.isFinished(host.state!!)) {
            if (guest.isMyTurn) guest.sendMove(CounterMove(1)) else host.submitLocal(0, CounterMove(1))
        }
        host.restart()
        assertEquals(listOf(CounterGame.id, CounterGame.id), started)
    }

    @Test
    fun compactCounts() {
        assertEquals("0", GamesPlayed.compact(0, indonesian = false))
        assertEquals("950", GamesPlayed.compact(950, indonesian = false))
        assertEquals("1k", GamesPlayed.compact(1_000, indonesian = false))
        assertEquals("1.2k", GamesPlayed.compact(1_250, indonesian = false))
        assertEquals("1,2 rb", GamesPlayed.compact(1_250, indonesian = true))
        assertEquals("12k", GamesPlayed.compact(12_900, indonesian = false))
        assertEquals("999k", GamesPlayed.compact(999_999, indonesian = false))
        assertEquals("1.5M", GamesPlayed.compact(1_500_000, indonesian = false))
        assertEquals("2 jt", GamesPlayed.compact(2_000_000, indonesian = true))
    }
}
