package com.ardeman.krida.core.transport

/**
 * A guest looking for its host over two radios at once: a room code does not say whether the host
 * is on Bluetooth or Wi‑Fi. The first one to reach the host is the connection from then on and the
 * other is closed. The platform starts both radios itself, the second a little later.
 */
class EitherTransport(private val first: Transport, private val second: Transport) : Transport {
    private var listener: TransportListener? = null
    private var chosen: Transport? = null
    private var closed = false

    /** Kept here: a transport may hold its listener weakly. */
    private val ears = listOf(Ear(first), Ear(second))

    /** The radio that reached the host, called before the listener hears of it. */
    var onChosen: ((Transport) -> Unit)? = null

    /** True until one of the radios has reached the host or the guest gave up. */
    val searching: Boolean get() = chosen == null && !closed

    init {
        ears.forEach { it.of.setListener(it) }
    }

    override fun setListener(listener: TransportListener?) {
        this.listener = listener
    }

    override fun send(peer: String?, data: ByteArray) {
        chosen?.send(peer, data)
    }

    override fun disconnect(peer: String) {
        chosen?.disconnect(peer)
    }

    override fun close() {
        closed = true
        first.close()
        second.close()
    }

    private inner class Ear(val of: Transport) : TransportListener {
        override fun onPeerConnected(peer: String) {
            if (closed) return
            if (chosen == null) {
                chosen = of
                (if (of === first) second else first).close()
                onChosen?.invoke(of)
            }
            if (chosen === of) listener?.onPeerConnected(peer)
        }

        override fun onPeerDisconnected(peer: String) {
            if (chosen === of) listener?.onPeerDisconnected(peer)
        }

        override fun onMessage(peer: String, data: ByteArray) {
            if (chosen === of) listener?.onMessage(peer, data)
        }
    }
}
