package com.ardeman.krida.server

import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import kotlin.random.Random

/**
 * A Congklak room hosted by the server: the apps' own [HostSession] with nobody sitting at it.
 * Every phone is a guest. All input comes in with its time and all chance comes from [seed], so
 * replaying the same calls after the Durable Object slept gives back the same room.
 */
@JsExport
class ServerRoom(
    code: String,
    seed: Int,
    private val send: (peer: Int, data: ByteArray) -> Unit,
    private val kick: (peer: Int) -> Unit,
) {
    private var now = 0L
    private var botDue = -1L
    private val transport = object : Transport {
        override fun setListener(listener: TransportListener?) = Unit
        override fun send(peer: String?, data: ByteArray) = this@ServerRoom.send(peer?.toInt() ?: 0, data)
        override fun disconnect(peer: String) = kick(peer.toInt())
        override fun close() = Unit
    }
    private val host = HostSession<CongklakState, CongklakMove>(
        StandardRules.congklak, transport, code, Random(seed), { now },
    )

    init {
        host.onStateChanged = { botDue = if (host.botToMove() != null) now + BOT_MS else -1 }
    }

    val started: Boolean get() = host.started
    val finished: Boolean get() = host.state?.let { StandardRules.congklak.isFinished(it) } == true
    val seq: Int get() = host.seq
    val stateJson: String get() = host.state?.let { Codec.json.encodeToString(CongklakState.serializer(), it) } ?: ""

    /** Whether [data] can change the room; pings and emotes need no place in the log. */
    fun matters(data: ByteArray): Boolean = when (Codec.decode(data)) {
        is Message.Hello, is Message.Intent, is Message.PickColor, is Message.Bye -> true
        else -> false
    }

    fun message(peer: Int, data: ByteArray, at: Double) {
        now = at.toLong()
        host.onMessage(peer.toString(), data)
        // Nobody holds a Start button here: two players are a full table.
        if (host.canStart()) host.start()
    }

    fun disconnected(peer: Int, at: Double) {
        now = at.toLong()
        host.onPeerDisconnected(peer.toString())
    }

    /** After a restart that lost sockets without a close event. */
    fun reconcile(peers: IntArray, at: Double) {
        now = at.toLong()
        host.reconcilePeers(peers.map { it.toString() })
    }

    /** Hands dropped seats to a computer and moves computers, as the host app's ticker does. */
    fun tick(at: Double) {
        now = at.toLong()
        for (seat in host.expiredSeats()) host.replaceWithBot(seat, CongklakBot(CongklakBot.Level.NORMAL))
        if (botDue in 0..now) host.stepBot()
    }

    /** When [tick] has something to do next, or -1. */
    fun nextAt(): Double {
        val waits = host.players.indices.map { host.handOffInMs(it) }.filter { it >= 0 }.map { now + it }
        return ((waits + botDue).filter { it >= 0 }.minOrNull() ?: -1L).toDouble()
    }

    private companion object {
        /** Stands in for the board animation a phone host waits for. */
        const val BOT_MS = 2_000L
    }
}
