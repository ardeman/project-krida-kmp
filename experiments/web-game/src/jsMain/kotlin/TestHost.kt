import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.games.KataMove
import com.ardeman.krida.core.games.KataPhase
import com.ardeman.krida.core.games.KataState
import com.ardeman.krida.core.games.PenyusupRules
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.games.UrutMove
import com.ardeman.krida.core.games.UrutPhase
import com.ardeman.krida.core.games.UrutState
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.core.games.WerewolfState
import kotlin.random.Random

/** Test only: a host whose own seat is moved by a computer ([step]), as a phone's player would. */
@JsExport
class TestHost(game: String, name: String, seats: Int, code: String, sendTo: (peer: Int, data: ByteArray) -> Unit) {
    private val host = WebHost(game, "{}", seats, name, false, null, null, code, false, sendTo) { _, _ -> }
    private val session = host.session
    private val bot = host.kind.bot("NORMAL")

    val players: Int get() = session.players.size
    val names: String get() = session.players.joinToString { it.name }
    val connected: Boolean get() = session.players.all { it.connected }
    val seq: Int get() = session.seq
    val opening: Boolean get() = session.state?.let { host.kind.table(host, it).opening } == true
    val finished: Boolean get() = session.state?.let(host.kind.guest::isFinished) == true
    /** Congklak only. */
    val pits: IntArray get() = (session.state as? CongklakState)?.pits.orEmpty().toIntArray()

    fun start() = session.start()
    fun restart() = session.restart()
    /** Moves for the host's own player, and what the host's clock does. */
    fun step(): Boolean {
        val state = session.state ?: return false
        if (finished) return false
        if (state is UrutState && (state.phase == UrutPhase.MISS || state.phase == UrutPhase.HINT)) {
            return session.submitLocal(0, UrutMove.advance()) == null
        }
        if (state is KataState && state.phase == KataPhase.INTRO) return session.submitLocal(0, KataMove.open()) == null
        // Everyone acts at once in these two.
        if (state is PenyusupState || state is WerewolfState) {
            val acting = if (state is PenyusupState) PenyusupRules(state.spoken).actingSeats(state) else WerewolfGame.actingSeats(state as WerewolfState)
            return 0 in acting && session.submitLocal(0, bot.chooseMove(state, 0, Random.Default)) == null
        }
        if (host.kind.guest.currentTurn(state) != 0) return false
        return session.submitLocal(0, bot.chooseMove(state, 0, Random.Default)) == null
    }
    fun joined(peer: Int) = host.joined(peer)
    fun gone(peer: Int) = host.gone(peer)
    fun message(peer: Int, data: ByteArray) = host.message(peer, data)
}
