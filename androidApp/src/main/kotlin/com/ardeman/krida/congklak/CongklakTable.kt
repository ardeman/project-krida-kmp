package com.ardeman.krida.congklak

import com.ardeman.krida.ui.EmoteEvent
import com.ardeman.krida.ui.plusEmote
import com.ardeman.krida.ui.PointEvent
import com.ardeman.krida.ui.plusPoint
import com.ardeman.krida.nearby.LastRoom
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.R
import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LocalTransport
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.online.GuestWaiting
import com.ardeman.krida.online.OnlineHostTransport
import com.ardeman.krida.online.SecondTicker
import com.ardeman.krida.online.Waiting
import com.ardeman.krida.online.waiting

/** A new snapshot, plus the move that produced it when it can be animated. */
class CongklakUpdate(val state: CongklakState, val seat: Int?, val move: CongklakMove?)

/**
 * What the congklak screen plays against: pass-and-play or vs computer on this device, a
 * BLE host, or a BLE guest. Session callbacks arrive on the main thread, so this needs no locks.
 */
abstract class CongklakTable {
    /** Seat whose side faces this device; null for pass-and-play (whoever's turn it is). */
    abstract val mySeat: Int?
    abstract val canRestart: Boolean

    var players by mutableStateOf<List<PlayerInfo>>(emptyList())
        protected set

    /** Pawn colour index per session seat. Empty means the seat index (red, then blue). */
    var colors: List<Int> = emptyList()

    fun colorOf(seat: Int): Int = colors.getOrElse(seat) { seat }.let { if (it >= 0) it else seat }

    /** A string resource to show under the score (disconnects, refusals), or null. */
    var notice by mutableStateOf<Int?>(null)
        protected set

    /** A dropped player the game waits for, with the seconds left; shown instead of [notice]. */
    var waiting by mutableStateOf<Waiting?>(null)
        protected set
    /** Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only. */
    var linkBySeat by mutableStateOf<Map<Int, Int>>(emptyMap())
        protected set

    /** Latest preset reaction to show as a bubble; null when none is up. */
    var emotes by mutableStateOf<List<EmoteEvent>>(emptyList())
        protected set
    var points by mutableStateOf<List<PointEvent>>(emptyList())
        protected set

    /** The computer's difficulty, shown next to its name; null without a computer player. */
    var botLevel: String? = null
        protected set

    /** Latest snapshot; the screen starts from it. */
    var latest: CongklakState? = null
        private set

    /** Receives every snapshot after [latest], in order. */
    var onUpdate: ((CongklakUpdate) -> Unit)? = null

    protected var active = true
        private set

    /** True in a nearby/online room (preset reactions); false for pass-and-play / vs computer. */
    open val canEmote: Boolean get() = false

    protected fun deliver(state: CongklakState, seat: Int?, move: CongklakMove?) {
        if (!active) return
        latest = state
        onUpdate?.invoke(CongklakUpdate(state, seat, move))
    }

    protected fun showEmote(seat: Int, id: String) {
        if (active) emotes = emotes.plusEmote(seat, id)
    }

    protected fun showPoint(seat: Int, spot: Int) {
        if (active) points = points.plusPoint(seat, spot)
    }

    /** Sow from [hole] for [seat]. Returns false when nothing was sent. */
    abstract fun play(seat: Int, hole: Int): Boolean
    abstract fun restart()
    open fun leave() { active = false; onUpdate = null; emotes = emptyList(); points = emptyList() }

    /** Lets a computer player move if it is its turn. Called once the board is idle. */
    open fun stepBot() = Unit

    /** Sends a preset reaction from this device's seat. No-op when [canEmote] is false. */
    open fun sendEmote(id: String) = Unit
    open fun sendPoint(spot: Int) = Unit
}

/** The authoritative table: pass-and-play, vs computer (no transport peers) or hosting a BLE room. */
class HostTable(
    private val session: HostSession<CongklakState, CongklakMove>,
    override val mySeat: Int?,
    private val transport: Transport,
) : CongklakTable() {
    private var seq = session.seq
    private val onlineHost = transport as? OnlineHostTransport

    override val canRestart = true

    /** Counts down a dropped guest's wait, then lets the computer play that seat. */
    private val ticker = SecondTicker {
        session.handoffPaused = onlineHost?.awaitingResume == true
        session.expiredSeats().forEach { session.replaceWithBot(it, CongklakBot(CongklakBot.Level.NORMAL)) }
        waiting = session.waiting()
        session.pingLinks()
        linkBySeat = session.players.associate { it.seat to session.linkBars(it.seat) }
    }

    init {
        onlineHost?.onResumeReconcile = { session.reconcilePeers(it.toList()) }
        players = session.players
        session.onPlayersChanged = { list ->
            players = list
            notice = if (list.any { !it.connected }) R.string.nearby_player_lost else null
        }
        session.onStateChanged = { state ->
            // Rebroadcasts (e.g. after a disconnect) keep seq; only animate a fresh move.
            val fresh = session.seq == seq + 1
            seq = session.seq
            deliver(state, session.lastSeat.takeIf { fresh }, session.lastMove.takeIf { fresh })
        }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        session.state?.let { deliver(it, null, null) }
        if (transport !is LocalTransport) ticker.start()
    }

    override val canEmote: Boolean get() = transport !is LocalTransport

    override fun play(seat: Int, hole: Int) = active && session.submitLocal(seat, CongklakMove(hole)) == null

    override fun restart() {
        if (!active) return
        val s = session.state ?: return
        if (CongklakGame.isFinished(s)) session.restart()
    }

    override fun stepBot() {
        if (active) session.stepBot()
    }

    override fun sendEmote(id: String) {
        val seat = mySeat ?: return
        if (active && canEmote) session.sendEmote(seat, id)
    }

    override fun sendPoint(spot: Int) {
        val seat = mySeat ?: return
        if (active && canEmote) session.sendPoint(seat, spot)
    }

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        transport.close()
    }

    companion object {
        fun passAndPlay(names: List<String>, colors: List<Int> = emptyList()): HostTable {
            val transport = LocalTransport()
            val session = HostSession(CongklakSettings.rules, transport, roomCode = "LOCAL")
            names.forEach { session.addLocalPlayer(it, Platform.ANDROID) }
            session.start()
            return HostTable(session, mySeat = null, transport = transport).apply { this.colors = colors }
        }

        /** You (seat 0, moving first) against a [CongklakBot] on this device. */
        fun vsComputer(
            you: String,
            computer: String,
            level: CongklakBot.Level,
            levelName: String,
            colors: List<Int> = emptyList(),
        ): HostTable {
            val transport = LocalTransport()
            val session = HostSession(CongklakSettings.rules, transport, roomCode = "LOCAL")
            session.addLocalPlayer(you, Platform.ANDROID)
            session.addBot(computer, Platform.ANDROID, CongklakBot(level))
            session.start()
            return HostTable(session, mySeat = 0, transport = transport).apply {
                botLevel = levelName
                this.colors = colors
            }
        }
    }
}

/** A remote player's table: moves go to the host, snapshots come back. */
class GuestTable(private val session: GuestSession<CongklakState, CongklakMove>) : CongklakTable() {
    override val mySeat: Int? get() = session.seat
    override val canRestart = false

    private val away = GuestWaiting()

    /** The host's and other guests' waits; past the host's wait the game is over ("host left"). */
    private val ticker = SecondTicker {
        val w = away.current(players)
        waiting = w?.takeIf { it.seconds > 0 }
        session.pingLinks()
        linkBySeat = session.players.associate { it.seat to session.linkBars(it.seat) }
        if (w?.host == true && w.seconds == 0) notice = R.string.nearby_host_lost
    }

    init {
        players = session.players
        away.players(players)
        session.onState = { state ->
            players = session.players
            away.players(players)
            notice = null
            deliver(state, session.lastSeat, session.lastMove)
        }
        session.onPlayers = { list ->
            players = list
            away.players(list)
            notice = null
        }
        session.onInvalid = { notice = R.string.nearby_move_refused }
        session.onDisconnected = { away.hostLost() }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        session.state?.let { deliver(it, null, null) }
        ticker.start()
    }

    override val canEmote: Boolean get() = true

    override fun play(seat: Int, hole: Int) = active && session.sendMove(CongklakMove(hole)) != null

    override fun restart() = Unit

    override fun sendEmote(id: String) {
        if (active) session.sendEmote(id)
    }

    override fun sendPoint(spot: Int) {
        if (active) session.sendPoint(spot)
    }

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        // Leaving a running game keeps the seat to rejoin; after the end there is nothing to go back to.
        if (session.finished) session.roomCode?.let(LastRoom::clear)
        session.leave()
    }
}
