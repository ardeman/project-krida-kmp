package com.ardeman.krida.penyusup

import com.ardeman.krida.ui.EmoteEvent
import com.ardeman.krida.ui.plusEmote
import com.ardeman.krida.ui.PointEvent
import com.ardeman.krida.ui.plusPoint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.R
import com.ardeman.krida.core.games.PenyusupRules
import com.ardeman.krida.core.games.PenyusupMove
import com.ardeman.krida.core.games.PenyusupPass
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LocalTransport
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.nearby.LastRoom
import com.ardeman.krida.online.GuestWaiting
import com.ardeman.krida.online.OnlineHostTransport
import com.ardeman.krida.online.SecondTicker
import com.ardeman.krida.online.Waiting
import com.ardeman.krida.online.waiting
import com.ardeman.krida.werewolf.ClaimEvent
import com.ardeman.krida.werewolf.plusClaim
import kotlin.random.Random

/** Filtering, finish checks and timeouts are the same with spoken clues. */
private val rules = PenyusupRules()

class PenyusupUpdate(val state: PenyusupState, val fresh: Boolean)

/**
 * Penyusup table bridge. The host session keeps full state; this device's UI always gets the
 * view of [mySeat]. Guests receive a filtered state from the host.
 */
abstract class PenyusupTable {
    /**
     * This player's seat. With several people on this phone it is the one who uses it now, or −1
     * when it is nobody's turn or clues are spoken.
     */
    abstract val mySeat: Int

    /** Several people share this phone, so nobody is "you". */
    open val passing: Boolean get() = false

    fun isMe(seat: Int) = !passing && seat == mySeat

    /** People who still have to look at the word on this phone, in turn. */
    open fun lookers(): List<Int> = emptyList()

    /** Colour index per seat picked on the play card; empty in rooms (see [com.ardeman.krida.ui.LocalSeatColors]). */
    open val colors: List<Int> = emptyList()
    abstract val isHost: Boolean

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
    var claims by mutableStateOf<List<ClaimEvent>>(emptyList())
        protected set

    lateinit var latest: PenyusupState
        private set

    var onUpdate: ((PenyusupUpdate) -> Unit)? = null

    private var seq = 0

    open val canEmote: Boolean get() = false
    open val canClaim: Boolean get() = false
    open val canRestart: Boolean get() = false

    protected var active = true
        private set

    protected fun first(state: PenyusupState, seq: Int) {
        latest = state
        this.seq = seq
    }

    protected fun deliver(state: PenyusupState, seq: Int) {
        if (!active) return
        val fresh = seq == this.seq + 1
        this.seq = seq
        latest = state
        onUpdate?.invoke(PenyusupUpdate(state, fresh))
    }

    protected fun showEmote(seat: Int, id: String) {
        if (active) emotes = emotes.plusEmote(seat, id)
    }

    protected fun showPoint(seat: Int, spot: Int) {
        if (active) points = points.plusPoint(seat, spot)
    }

    protected fun showClaim(seat: Int, id: String, target: Int?) {
        if (active) claims = claims.plusClaim(seat, id, target)
    }

    val botSeats: Set<Int> get() = players.filter { it.bot }.map { it.seat }.toSet()

    fun name(seat: Int) = players.firstOrNull { it.seat == seat }?.name ?: "${seat + 1}"

    abstract fun play(move: PenyusupMove): Boolean
    abstract fun playLocal(seat: Int, move: PenyusupMove): Boolean
    /** The host's timer closes the look or result phase for everyone. */
    open fun advance(): Boolean = false
    /** What [seat] may see while the phone is passed around: their word, or that they are the impostor. */
    open fun peek(seat: Int): PenyusupState = latest
    open fun stepBot(): Boolean = false
    /** One computer says a quick-talk line while voting; false when none spoke. Host only. */
    open fun stepClaim(): Boolean = false
    abstract fun restart()
    open fun leave() {
        active = false
        onUpdate = null
        emotes = emptyList(); points = emptyList()
        claims = emptyList()
    }

    open fun sendEmote(id: String) = Unit
    open fun sendPoint(spot: Int) = Unit
    open fun sendClaim(id: String, target: Int? = null) = Unit
}

class PenyusupHostTable(
    private val session: HostSession<PenyusupState, PenyusupMove>,
    mySeat: Int,
    private val transport: Transport,
    override val colors: List<Int> = emptyList(),
    /** Seats of the people when several share this phone. */
    private val people: List<Int> = emptyList(),
) : PenyusupTable() {
    private val ownSeat = mySeat
    /** People and computers mixed: the board shows no secret and the phone changes hands. */
    private val mixed get() = people.size > 1 && !checkNotNull(session.state).spoken
    override val passing get() = people.size > 1
    override val mySeat: Int
        get() = if (mixed) PenyusupPass.holder(checkNotNull(session.state), people) else ownSeat

    override fun lookers(): List<Int> {
        val state = checkNotNull(session.state)
        return if (state.phase == PenyusupPhase.LOOK) people.filter { !state.isReady(it) } else emptyList()
    }

    override val isHost = true
    override val canRestart = true
    private val onlineHost = transport as? OnlineHostTransport

    private val ticker = SecondTicker {
        session.handoffPaused = onlineHost?.awaitingResume == true
        session.expiredSeats().forEach { session.replaceWithBot(it, PenyusupSettings.bot()) }
        waiting = session.waiting()
        session.pingLinks()
        linkBySeat = session.players.associate { it.seat to session.linkBars(it.seat) }
    }

    init {
        onlineHost?.onResumeReconcile = { session.reconcilePeers(it.toList()) }
        players = session.players
        first(view(checkNotNull(session.state)), session.seq)
        session.onPlayersChanged = { list ->
            players = list
            notice = if (list.any { !it.connected }) R.string.werewolf_player_lost else null
        }
        session.onStateChanged = { state ->
            players = session.players
            notice = if (players.any { !it.connected }) R.string.werewolf_player_lost else null
            deliver(view(state), session.seq)
        }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        session.onClaim = { seat, id, target -> showClaim(seat, id, target) }
        if (transport !is LocalTransport) ticker.start()
    }

    override val canEmote: Boolean get() = transport !is LocalTransport
    override val canClaim: Boolean get() = !passing

    private fun view(state: PenyusupState) =
        if (mixed) PenyusupPass.board(state) else rules.viewFor(state, ownSeat)

    override fun peek(seat: Int) = rules.viewFor(checkNotNull(session.state), seat)

    override fun play(move: PenyusupMove) = playLocal(maxOf(mySeat, 0), move)

    override fun playLocal(seat: Int, move: PenyusupMove) =
        active && session.submitLocal(seat, move) == null

    override fun advance() = active && session.submitLocal(0, PenyusupMove(advance = true)) == null

    override fun stepBot(): Boolean = active && session.stepBot()

    override fun stepClaim(): Boolean {
        if (!active) return false
        val state = session.state ?: return false
        if (state.phase != PenyusupPhase.VOTE) return false
        for (p in players.filter { it.bot }.shuffled()) {
            val pick = PenyusupSettings.bot().chooseClaim(state, p.seat, Random.Default) ?: continue
            if (session.sendBotClaim(p.seat, pick.first, pick.second)) return true
        }
        return false
    }

    override fun restart() {
        if (active && rules.isFinished(latest)) {
            claims = emptyList()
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

    override fun sendClaim(id: String, target: Int?) {
        if (active && canClaim) session.sendClaim(mySeat, id, target)
    }

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        transport.close()
    }

    companion object {
        /** You in seat 0 against enough computers to reach [players] (3–8). */
        fun vsComputer(
            you: String,
            players: Int = PenyusupSettings.targetSeats,
            colors: List<Int> = emptyList(),
            computerName: (Int) -> String,
        ): PenyusupHostTable {
            val total = players.coerceIn(rules.minPlayers, rules.maxPlayers)
            val transport = LocalTransport()
            val session = HostSession(rules, transport, roomCode = "LOCAL")
            session.addLocalPlayer(you, Platform.ANDROID)
            for (i in 1 until total) {
                session.addBot(computerName(i), Platform.ANDROID, PenyusupSettings.bot())
            }
            session.start()
            return PenyusupHostTable(session, mySeat = 0, transport = transport, colors = colors)
        }

        /** One phone passed around [players] people; clues are spoken. */
        fun passPhone(players: Int, colors: List<Int> = emptyList(), personName: (Int) -> String): PenyusupHostTable {
            val transport = LocalTransport()
            val session = HostSession(PenyusupRules(spoken = true), transport, roomCode = "LOCAL")
            for (i in 1..players.coerceIn(rules.minPlayers, rules.maxPlayers)) {
                session.addLocalPlayer(personName(i), Platform.ANDROID)
            }
            session.start()
            return PenyusupHostTable(
                session, mySeat = -1, transport = transport, colors = colors, people = session.players.map { it.seat },
            )
        }

        /**
         * Everyone on this phone: [seats] says who is a person, a computer or empty. Only people:
         * clues are spoken. One person: against computers. Both: the phone goes round and everyone
         * uses the clue chips. Names count from 1; [colors] has one colour index per filled seat.
         */
        fun onPhone(
            seats: List<LocalSeat>,
            personName: (Int) -> String,
            computerName: (Int) -> String,
            colors: List<Int> = emptyList(),
        ): PenyusupHostTable {
            val filled = seats.filter { it != LocalSeat.EMPTY }
            val count = filled.count { it == LocalSeat.PERSON }
            if (count == filled.size) return passPhone(count, colors, personName)
            val transport = LocalTransport()
            val session = HostSession(rules, transport, roomCode = "LOCAL")
            var person = 0
            var computer = 0
            filled.forEach {
                if (it == LocalSeat.PERSON) session.addLocalPlayer(personName(++person), Platform.ANDROID)
                else session.addBot(computerName(++computer), Platform.ANDROID, PenyusupSettings.bot())
            }
            session.start()
            val people = filled.indices.filter { filled[it] == LocalSeat.PERSON }
            return PenyusupHostTable(session, mySeat = 0, transport = transport, colors = colors, people = people)
        }
    }
}

class PenyusupGuestTable(
    private val session: GuestSession<PenyusupState, PenyusupMove>,
) : PenyusupTable() {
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
        first(checkNotNull(session.state), session.stateSeq)
        session.onState = { state ->
            players = session.players
            away.players(players)
            notice = if (players.any { !it.connected }) R.string.werewolf_player_lost else null
            deliver(state, session.stateSeq)
        }
        session.onPlayers = { list ->
            players = list
            away.players(list)
            notice = if (list.any { !it.connected }) R.string.werewolf_player_lost else null
        }
        session.onInvalid = { notice = R.string.nearby_move_refused }
        session.onDisconnected = { away.hostLost() }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        session.onClaim = { seat, id, target -> showClaim(seat, id, target) }
        ticker.start()
    }

    override val canEmote: Boolean get() = true
    override val canClaim: Boolean get() = true

    override fun play(move: PenyusupMove) = active && session.sendMove(move) != null

    override fun playLocal(seat: Int, move: PenyusupMove) =
        active && seat == mySeat && session.sendMove(move) != null

    override fun restart() = Unit

    override fun sendEmote(id: String) {
        if (active) session.sendEmote(id)
    }

    override fun sendPoint(spot: Int) {
        if (active) session.sendPoint(spot)
    }

    override fun sendClaim(id: String, target: Int?) {
        if (active) session.sendClaim(id, target)
    }

    override fun leave() {
        if (!active) return
        super.leave()
        ticker.stop()
        if (session.finished) session.roomCode?.let(LastRoom::clear)
        session.leave()
    }
}
