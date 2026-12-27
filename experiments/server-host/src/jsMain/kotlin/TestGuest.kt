package com.ardeman.krida.server

import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import kotlin.random.Random

/** Test only: the [GuestSession] the released apps join a room with, played by a computer. */
@JsExport
class TestGuest(name: String, token: String?, private val send: (data: ByteArray) -> Unit) {
    private val rules = StandardRules.congklak
    private val bot = CongklakBot(CongklakBot.Level.NORMAL)
    private val guest = GuestSession<CongklakState, CongklakMove>(rules, object : Transport {
        override fun setListener(listener: TransportListener?) = Unit
        override fun send(peer: String?, data: ByteArray) = this@TestGuest.send(data)
        override fun disconnect(peer: String) = Unit
        override fun close() = Unit
    }, name, Platform.ANDROID, token)
    var rejected: String? = null
        private set
    var invalid: String? = null
        private set

    init {
        guest.onRejected = { rejected = it }
        guest.onInvalid = { invalid = it }
    }

    val seat: Int get() = guest.seat ?: -1
    val token: String? get() = guest.rejoinToken
    val seq: Int get() = guest.stateSeq
    val finished: Boolean get() = guest.finished
    val stateJson: String get() = guest.state?.let { Codec.json.encodeToString(CongklakState.serializer(), it) } ?: ""
    /** Seats a computer plays or whose player is away. */
    val botSeats: IntArray get() = guest.players.filter { it.bot }.map { it.seat }.toIntArray()
    val canMove: Boolean get() = guest.state?.let { !guest.finished && guest.seat in rules.actingSeats(it) } == true

    fun connected() = guest.onPeerConnected("0")
    fun disconnected() = guest.onPeerDisconnected("0")
    fun message(data: ByteArray) = guest.onMessage("0", data)
    fun move() { guest.sendMove(bot.chooseMove(guest.state!!, seat, Random.Default)) }
    /** A hole that does not exist; the server must refuse it. */
    fun cheat() { guest.sendMove(CongklakMove(99)) }
}
