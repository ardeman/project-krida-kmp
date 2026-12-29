import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakRules
import com.ardeman.krida.core.games.CongklakStarter
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import kotlin.random.Random

/** Test only: the [HostSession] a phone hosts a room with, its own seat moved by [step]. */
@JsExport
class TestHost(name: String, code: String, sendTo: (peer: Int, data: ByteArray) -> Unit) {
    private val session = HostSession<CongklakState, CongklakMove>(
        CongklakRules(tembakAfterStore = true, starter = CongklakStarter.RANDOM),
        object : Transport {
            override fun setListener(listener: TransportListener?) = Unit
            override fun send(peer: String?, data: ByteArray) = sendTo(peer?.toInt() ?: 0, data)
            override fun disconnect(peer: String) = Unit
            override fun close() = Unit
        },
        roomCode = code,
    ).apply { addLocalPlayer(name, Platform.ANDROID) }
    private val bot = CongklakBot(CongklakBot.Level.NORMAL)

    val players: Int get() = session.players.size
    val names: String get() = session.players.joinToString { it.name }
    val connected: Boolean get() = session.players.all { it.connected }
    val seq: Int get() = session.seq
    val opening: Boolean get() = session.state?.opening == true
    val finished: Boolean get() = session.state?.let(CongklakGame::isFinished) == true
    val pits: IntArray get() = session.state?.pits.orEmpty().toIntArray()

    fun start() = session.start()
    fun restart() = session.restart()
    /** Moves for the host's own player when it is its turn. */
    fun step(): Boolean {
        val state = session.state ?: return false
        if (state.finished || state.turn != 0) return false
        return session.submitLocal(0, bot.chooseMove(state, 0, Random.Default)) == null
    }
    fun joined(peer: Int) = session.onPeerConnected("$peer")
    fun gone(peer: Int) = session.onPeerDisconnected("$peer")
    fun message(peer: Int, data: ByteArray) = session.onMessage("$peer", data)
}
