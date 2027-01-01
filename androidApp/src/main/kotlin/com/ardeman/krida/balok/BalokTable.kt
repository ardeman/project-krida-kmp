package com.ardeman.krida.balok

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.R
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.core.games.BalokMove
import com.ardeman.krida.core.games.BalokState
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.transport.LocalTransport
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.nearby.LastRoom
import com.ardeman.krida.online.GuestWaiting
import com.ardeman.krida.online.OnlineHostTransport
import com.ardeman.krida.online.SecondTicker
import com.ardeman.krida.online.Waiting
import com.ardeman.krida.online.waiting
import com.ardeman.krida.ui.PointEvent
import com.ardeman.krida.ui.plusPoint

class BalokUpdate(val state: BalokState, val fresh: Boolean)

/**
 * Balok on this phone. Session callbacks arrive on the main thread.
 * Several people pass the phone with the board in view; computers play on it.
 */
abstract class BalokTable {
    /** This device's seat, or null when more than one person shares the phone. */
    abstract val mySeat: Int?
    abstract val canRestart: Boolean

    var players by mutableStateOf<List<PlayerInfo>>(emptyList())
        protected set

    /** A dropped phone, or a refused move. Empty on this phone. */
    var notice by mutableStateOf<Int?>(null)
    var waiting by mutableStateOf<Waiting?>(null)

    lateinit var latest: BalokState
        private set

    var onUpdate: ((BalokUpdate) -> Unit)? = null

    private var seq = 0

    val botSeats: Set<Int> get() = players.filter { it.bot }.map { it.seat }.toSet()

    /** Filled link dots (0–4) per seat in Nearby / Online; empty on this phone. */
    var linkBySeat by mutableStateOf<Map<Int, Int>>(emptyMap())
        protected set

    /** True in a room with other phones, so the seats show their link. */
    open val linked: Boolean get() = false

    var points by mutableStateOf<List<PointEvent>>(emptyList())
        protected set

    protected fun showPoint(seat: Int, spot: Int) {
        if (active) points = points.plusPoint(seat, spot)
    }

    /** Pawn colour index per session seat. Empty means the seat index. */
    var colors: List<Int> = emptyList()
        protected set

    fun colorOf(seat: Int): Int = colors.getOrElse(seat) { seat }.let { if (it >= 0) it else seat }

    protected fun first(state: BalokState, seq: Int) {
        latest = state
        this.seq = seq
    }

    protected var active = true
        private set

    protected fun deliver(state: BalokState, seq: Int) {
        if (!active) return
        val fresh = seq == this.seq + 1
        this.seq = seq
        latest = state
        onUpdate?.invoke(BalokUpdate(state, fresh))
    }

    fun name(seat: Int) = players.firstOrNull { it.seat == seat }?.name ?: "${seat + 1}"

    fun isLocal(seat: Int) = seat !in botSeats && (mySeat == null || mySeat == seat)

    abstract fun place(seat: Int, slot: Int, row: Int, col: Int): Boolean
    open fun stepBot() = Unit
    abstract fun restart()
    open fun leave() {
        active = false
        onUpdate = null
        points = emptyList()
    }

    open fun sendPoint(spot: Int) = Unit
}

class BalokHostTable(
    private val session: HostSession<BalokState, BalokMove>,
    override val mySeat: Int?,
    private val transport: Transport,
    seatColors: List<Int>,
) : BalokTable() {
    override val canRestart = true
    override val linked: Boolean get() = transport !is LocalTransport
    private val onlineHost = transport as? OnlineHostTransport

    private val ticker = SecondTicker {
        session.handoffPaused = onlineHost?.awaitingResume == true
        session.expiredSeats().forEach { session.replaceWithBot(it, BalokBot(BalokBot.Level.NORMAL)) }
        waiting = session.waiting()
        session.pingLinks()
        linkBySeat = session.players.associate { it.seat to session.linkBars(it.seat) }
    }

    init {
        onlineHost?.onResumeReconcile = { session.reconcilePeers(it.toList()) }
        colors = seatColors
        players = session.players
        first(checkNotNull(session.state), session.seq)
        session.onPlayersChanged = { players = it }
        session.onStateChanged = { state ->
            players = session.players
            deliver(state, session.seq)
        }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        if (linked) ticker.start()
    }

    override fun place(seat: Int, slot: Int, row: Int, col: Int) =
        active && isLocal(seat) && session.submitLocal(seat, BalokMove(slot, row, col)) == null

    override fun stepBot() {
        if (active) session.stepBot()
    }

    override fun restart() {
        if (active && latest.finished) {
            points = emptyList()
            session.restart()
        }
    }

    override fun sendPoint(spot: Int) {
        val seat = mySeat ?: return
        if (active && linked) session.sendPoint(seat, spot)
    }

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        transport.close()
    }

    companion object {
        /**
         * This phone with [seats] from the play card. People are named by [personName] (1..),
         * computers by [computerName] (1..), at [level]. [colors] is a pawn colour per seat
         * index, `-1` for an empty seat.
         */
        fun onPhone(
            seats: List<LocalSeat>,
            personName: (Int) -> String,
            computerName: (Int) -> String,
            level: BalokBot.Level,
            colors: List<Int> = emptyList(),
        ): BalokTable {
            val transport = LocalTransport()
            val session = HostSession(BalokSettings.rules, transport, roomCode = "LOCAL")
            var person = 0
            var computer = 0
            var seat = 0
            var onlyPerson: Int? = null
            val chosen = mutableListOf<Int>()
            for ((i, kind) in seats.withIndex()) when (kind) {
                LocalSeat.PERSON -> {
                    session.addLocalPlayer(
                        personName(++person),
                        Platform.ANDROID,
                        avatar = null,
                        cosmetics = com.ardeman.krida.cosmetics.CosmeticsStore.wire(),
                    )
                    if (person == 1) onlyPerson = seat
                    chosen += colors.getOrElse(i) { seat }.let { if (it >= 0) it else seat }
                    seat++
                }
                LocalSeat.COMPUTER -> {
                    session.addBot(computerName(++computer), Platform.ANDROID, BalokBot(level))
                    chosen += colors.getOrElse(i) { seat }.let { if (it >= 0) it else seat }
                    seat++
                }
                LocalSeat.EMPTY -> Unit
            }
            session.start()
            val mine = if (person == 1) onlyPerson else null
            return BalokHostTable(session, mySeat = mine, transport = transport, seatColors = chosen)
        }
    }
}

/** A seat at someone else's Balok table. Moves go to the host; the host places them. */
class BalokGuestTable(
    private val session: GuestSession<BalokState, BalokMove>,
) : BalokTable() {
    override val mySeat: Int? get() = session.seat
    override val canRestart = false
    override val linked = true

    private val away = GuestWaiting()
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
        first(checkNotNull(session.state), session.stateSeq)
        session.onState = { state ->
            players = session.players
            away.players(players)
            deliver(state, session.stateSeq)
        }
        session.onPlayers = { list ->
            players = list
            away.players(list)
        }
        session.onInvalid = { notice = R.string.nearby_move_refused }
        session.onDisconnected = { away.hostLost() }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        ticker.start()
    }

    override fun place(seat: Int, slot: Int, row: Int, col: Int) =
        active && seat == session.seat && session.sendMove(BalokMove(slot, row, col)) != null

    override fun sendPoint(spot: Int) {
        if (active) session.sendPoint(spot)
    }

    override fun restart() = Unit

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        if (session.finished) session.roomCode?.let(LastRoom::clear)
        session.leave()
    }
}
