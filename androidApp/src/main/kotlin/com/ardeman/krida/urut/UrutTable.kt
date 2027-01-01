package com.ardeman.krida.urut

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.R
import com.ardeman.krida.core.games.UrutMove
import com.ardeman.krida.core.games.UrutPhase
import com.ardeman.krida.core.games.UrutRules
import com.ardeman.krida.core.games.UrutState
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
import com.ardeman.krida.ui.EmoteEvent
import com.ardeman.krida.ui.plusEmote
import com.ardeman.krida.ui.PointEvent
import com.ardeman.krida.ui.plusPoint

/** Urut angka table bridge: the host session or a guest's copy, for the screen. */
abstract class UrutTable {
    /** This player's seat, or −1 when several people share this phone. */
    abstract val mySeat: Int

    /** Colour index per seat picked on the play card; empty in rooms (see [com.ardeman.krida.ui.LocalSeatColors]). */
    open val colors: List<Int> = emptyList()
    abstract val isHost: Boolean

    var state by mutableStateOf<UrutState?>(null)
        protected set
    var players by mutableStateOf<List<PlayerInfo>>(emptyList())
        protected set
    var notice by mutableStateOf<Int?>(null)
        protected set
    var waiting by mutableStateOf<Waiting?>(null)
        protected set
    /** Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only. */
    var linkBySeat by mutableStateOf<Map<Int, Int>>(emptyMap())
        protected set
    var emotes by mutableStateOf<List<EmoteEvent>>(emptyList())
        protected set
    var points by mutableStateOf<List<PointEvent>>(emptyList())
        protected set
    /** Bumped when the host refuses a card, so the board takes taps again. */
    var refusals by mutableStateOf(0)
        protected set

    open val canEmote: Boolean get() = false
    open val canRestart: Boolean get() = false

    protected var active = true
        private set

    protected fun deliver(next: UrutState) {
        if (!active) return
        state = next
    }

    protected fun showEmote(seat: Int, id: String) {
        if (active) emotes = emotes.plusEmote(seat, id)
    }

    protected fun showPoint(seat: Int, spot: Int) {
        if (active) points = points.plusPoint(seat, spot)
    }

    fun isBot(seat: Int) = players.any { it.seat == seat && it.bot }
    fun isConnected(seat: Int) = players.firstOrNull { it.seat == seat }?.connected != false
    fun name(seat: Int) = players.firstOrNull { it.seat == seat }?.name ?: "${seat + 1}"

    /** A person at this device answers for [seat]. */
    fun isMine(seat: Int) = if (mySeat < 0) !isBot(seat) else seat == mySeat

    /** The throw for who goes first. */
    abstract fun roll()
    abstract fun open(card: Int)
    /** The player at this device ran out of time. */
    abstract fun timeUp()
    /** The host picks a card for this seat, as the easy computer would. */
    abstract fun autoPlay()
    /** The host's clock: closes the cards everyone was shown. */
    open fun advance() = Unit
    /** The host's clock: ends the turn of a phone that did not answer in time. */
    open fun endLateTurn() = Unit
    open fun stepBot(): Boolean = false
    abstract fun restart()
    open fun leave() {
        active = false
        emotes = emptyList(); points = emptyList()
    }

    open fun sendEmote(id: String) = Unit
    open fun sendPoint(spot: Int) = Unit
}

class UrutHostTable(
    private val session: HostSession<UrutState, UrutMove>,
    override val mySeat: Int,
    private val transport: Transport,
    override val colors: List<Int> = emptyList(),
) : UrutTable() {
    override val isHost = true
    override val canRestart = true
    private val onlineHost = transport as? OnlineHostTransport

    private val ticker = SecondTicker {
        session.handoffPaused = onlineHost?.awaitingResume == true
        session.expiredSeats().forEach { session.replaceWithBot(it, UrutSettings.bot()) }
        waiting = session.waiting()
        session.pingLinks()
        linkBySeat = session.players.associate { it.seat to session.linkBars(it.seat) }
    }

    init {
        onlineHost?.onResumeReconcile = { session.reconcilePeers(it.toList()) }
        players = session.players
        deliver(checkNotNull(session.state))
        session.onPlayersChanged = { list ->
            players = list
            notice = if (list.any { !it.connected }) R.string.werewolf_player_lost else null
        }
        session.onStateChanged = { next ->
            players = session.players
            notice = if (players.any { !it.connected }) R.string.werewolf_player_lost else null
            deliver(next)
        }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        if (transport !is LocalTransport) ticker.start()
    }

    override val canEmote: Boolean get() = transport !is LocalTransport

    private val turnSeat: Int get() = session.state?.turn ?: 0

    private fun mine(move: UrutMove) {
        if (active && isMine(turnSeat)) session.submitLocal(turnSeat, move)
    }

    override fun roll() = mine(UrutMove.roll())
    override fun open(card: Int) = mine(UrutMove.open(card))
    override fun timeUp() = mine(UrutMove.timeUp())
    override fun autoPlay() = mine(UrutMove.auto())

    override fun advance() {
        if (active) session.submitLocal(0, UrutMove.advance())
    }

    override fun endLateTurn() {
        if (active) session.submitLocal(0, UrutMove.timeUp())
    }

    override fun stepBot(): Boolean = active && session.stepBot()

    override fun restart() {
        val now = session.state ?: return
        if (active && now.phase == UrutPhase.FINISHED) {
            emotes = emptyList(); points = emptyList()
            session.restart()
        }
    }

    override fun sendEmote(id: String) {
        if (active && canEmote) session.sendEmote(mySeat, id)
    }

    override fun sendPoint(spot: Int) {
        if (active && canEmote) session.sendPoint(mySeat, spot)
    }

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        transport.close()
    }

    companion object {
        /** You in seat 0 against enough computers to reach [players] (2–6). */
        fun vsComputer(you: String, players: Int, rules: UrutRules, computerName: (Int) -> String): UrutHostTable =
            onPhone(List(players) { if (it == 0) LocalSeat.PERSON else LocalSeat.COMPUTER }, { you }, computerName, rules)

        /**
         * This phone with [seats] from the play card; the first is a person. People are named by
         * [personName] (1..) and take turns on the open board, computers by [computerName] (1..).
         * [colors] has one colour index per filled seat.
         */
        fun onPhone(
            seats: List<LocalSeat>,
            personName: (Int) -> String,
            computerName: (Int) -> String,
            rules: UrutRules = UrutSettings.rules,
            colors: List<Int> = emptyList(),
        ): UrutHostTable {
            val transport = LocalTransport()
            val session = HostSession(rules, transport, roomCode = "LOCAL")
            var people = 0
            var computers = 0
            for (kind in seats) when (kind) {
                LocalSeat.PERSON -> session.addLocalPlayer(personName(++people), Platform.ANDROID)
                LocalSeat.COMPUTER -> session.addBot(computerName(++computers), Platform.ANDROID, UrutSettings.bot())
                LocalSeat.EMPTY -> Unit
            }
            session.start()
            return UrutHostTable(session, mySeat = if (people == 1) 0 else -1, transport = transport, colors = colors)
        }
    }
}

class UrutGuestTable(
    private val session: GuestSession<UrutState, UrutMove>,
) : UrutTable() {
    override val mySeat: Int get() = session.seat ?: 0
    override val isHost = false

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
        deliver(checkNotNull(session.state))
        session.onState = { next ->
            players = session.players
            away.players(players)
            notice = if (players.any { !it.connected }) R.string.werewolf_player_lost else null
            deliver(next)
        }
        session.onPlayers = { list ->
            players = list
            away.players(list)
            notice = if (list.any { !it.connected }) R.string.werewolf_player_lost else null
        }
        session.onInvalid = { if (active) refusals += 1 }
        session.onDisconnected = { away.hostLost() }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        ticker.start()
    }

    override val canEmote: Boolean get() = true

    private fun send(move: UrutMove) {
        if (active) session.sendMove(move)
    }

    override fun roll() = send(UrutMove.roll())
    override fun open(card: Int) = send(UrutMove.open(card))
    override fun timeUp() = send(UrutMove.timeUp())
    override fun autoPlay() = send(UrutMove.auto())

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
        if (session.finished) session.roomCode?.let(LastRoom::clear)
        session.leave()
    }
}
