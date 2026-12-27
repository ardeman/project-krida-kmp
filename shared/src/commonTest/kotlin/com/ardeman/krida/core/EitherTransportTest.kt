package com.ardeman.krida.core

import com.ardeman.krida.core.transport.EitherTransport
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import com.ardeman.krida.core.transport.TransportListener.Companion.HOST_PEER
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class EitherTransportTest {
    private class Radio : Transport {
        var ear: TransportListener? = null
        var sent = 0
        var closed = false
        override fun setListener(listener: TransportListener?) { ear = listener }
        override fun send(peer: String?, data: ByteArray) { sent++ }
        override fun disconnect(peer: String) {}
        override fun close() { closed = true }
    }

    private class Log : TransportListener {
        val events = mutableListOf<String>()
        override fun onPeerConnected(peer: String) { events += "in" }
        override fun onPeerDisconnected(peer: String) { events += "out" }
        override fun onMessage(peer: String, data: ByteArray) { events += "msg" }
    }

    private val bluetooth = Radio()
    private val wifi = Radio()
    private val log = Log()
    private val either = EitherTransport(bluetooth, wifi).also { it.setListener(log) }

    @Test
    fun theRadioThatReachesTheHostTakesOver() {
        var chosen: Transport? = null
        either.onChosen = { chosen = it }
        // A failed try on one radio does not end the search.
        bluetooth.ear!!.onPeerDisconnected(HOST_PEER)
        assertTrue(either.searching)
        assertEquals(emptyList(), log.events)

        wifi.ear!!.onPeerConnected(HOST_PEER)
        assertSame(wifi, chosen)
        assertFalse(either.searching)
        assertTrue(bluetooth.closed)
        assertFalse(wifi.closed)

        either.send(null, byteArrayOf(1))
        assertEquals(1, wifi.sent)
        assertEquals(0, bluetooth.sent)
        wifi.ear!!.onMessage(HOST_PEER, byteArrayOf(1))
        // The one that lost is not heard any more, even if it still connects.
        bluetooth.ear!!.onPeerConnected(HOST_PEER)
        bluetooth.ear!!.onPeerDisconnected(HOST_PEER)
        wifi.ear!!.onPeerDisconnected(HOST_PEER)
        assertEquals(listOf("in", "msg", "out"), log.events)
    }

    @Test
    fun givingUpClosesBoth() {
        either.close()
        assertFalse(either.searching)
        assertTrue(bluetooth.closed && wifi.closed)
        wifi.ear!!.onPeerConnected(HOST_PEER)
        assertEquals(emptyList(), log.events)
    }
}
