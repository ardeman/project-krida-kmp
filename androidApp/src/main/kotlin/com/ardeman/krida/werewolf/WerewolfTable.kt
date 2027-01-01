package com.ardeman.krida.werewolf

import com.ardeman.krida.ui.EmoteEvent
import com.ardeman.krida.ui.plusEmote
import com.ardeman.krida.ui.PointEvent
import com.ardeman.krida.ui.plusPoint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.R
import com.ardeman.krida.core.games.WerewolfBot
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.core.games.WerewolfMove
import com.ardeman.krida.core.games.WerewolfNightCard
import com.ardeman.krida.core.games.WerewolfPass
import com.ardeman.krida.core.games.WerewolfPhase
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.games.WerewolfState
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
import kotlin.random.Random

class WerewolfUpdate(val state: WerewolfState, val fresh: Boolean)

/**
 * Werewolf table bridge. The host session keeps full state; this device's UI always gets
 * [WerewolfGame.viewFor] for [mySeat]. Guests receive a filtered state from the relay.
 */
abstract class WerewolfTable {
    /** This player's seat. With several people on this phone: who acts in the open now, or −1. */
    abstract val mySeat: Int

    /** Several people share this phone, so nobody is "you" and the board shows no role. */
    open val passing: Boolean get() = false

    fun isMe(seat: Int) = !passing && seat == mySeat

    /** The person who holds the phone tonight; null by day, once all are done, and in rooms. */
    var nightCard by mutableStateOf<WerewolfNightCard?>(null)
        protected set

    /** What the seer on [nightCard] learns about [target]. */
    open fun peek(target: Int): String = ""

    /** The person on [nightCard] is done; [target] −1 for none. */
    open fun finishNight(target: Int, heal: Boolean) = Unit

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

    lateinit var latest: WerewolfState
        private set

    var onUpdate: ((WerewolfUpdate) -> Unit)? = null

    private var seq = 0

    open val canEmote: Boolean get() = false
    open val canClaim: Boolean get() = false
    open val canRestart: Boolean get() = false

    protected var active = true
        private set

    protected fun first(state: WerewolfState, seq: Int) {
        latest = state
        this.seq = seq
    }

    protected fun deliver(state: WerewolfState, seq: Int) {
        if (!active) return
        val fresh = seq == this.seq + 1
        this.seq = seq
        latest = state
        onUpdate?.invoke(WerewolfUpdate(state, fresh))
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

    abstract fun play(move: WerewolfMove): Boolean
    abstract fun playLocal(seat: Int, move: WerewolfMove): Boolean
    abstract fun advanceDiscuss(): Boolean
    open fun stepBot(): Boolean = false
    /** One bot discussion claim when phase is DISCUSS; false when none spoke. Host only. */
    open fun stepDiscussClaim(): Boolean = false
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

/** One discussion claim from [seat]; [n] numbers events so repeats still refresh the HUD. */
data class ClaimEvent(val seat: Int, val id: String, val target: Int?, val n: Int = next++) {
    private companion object { var next = 1 }
}

/** Keeps the session claim log (scrollable in the HUD); capped so a long table stays light. */
private const val CLAIM_LOG_MAX = 48

fun List<ClaimEvent>.plusClaim(seat: Int, id: String, target: Int?): List<ClaimEvent> =
    (this + ClaimEvent(seat, id, target)).takeLast(CLAIM_LOG_MAX)

class WerewolfHostTable(
    private val session: HostSession<WerewolfState, WerewolfMove>,
    mySeat: Int,
    private val transport: Transport,
    override val colors: List<Int> = emptyList(),
    /** Seats of the people when several share this phone. */
    people: List<Int> = emptyList(),
) : WerewolfTable() {
    private val ownSeat = mySeat
    private val pass = if (people.size > 1) WerewolfPass(people) else null
    override val passing get() = pass != null
    override val mySeat: Int get() = pass?.holder(checkNotNull(session.state)) ?: ownSeat

    override val isHost = true
    override val canRestart = true
    private val onlineHost = transport as? OnlineHostTransport

    private val ticker = SecondTicker {
        session.handoffPaused = onlineHost?.awaitingResume == true
        session.expiredSeats().forEach { session.replaceWithBot(it, WerewolfSettings.bot()) }
        waiting = session.waiting()
        session.pingLinks()
        linkBySeat = session.players.associate { it.seat to session.linkBars(it.seat) }
    }

    init {
        onlineHost?.onResumeReconcile = { session.reconcilePeers(it.toList()) }
        players = session.players
        first(view(checkNotNull(session.state)), session.seq)
        dealNightCard()
        session.onPlayersChanged = { list ->
            players = list
            notice = if (list.any { !it.connected }) R.string.werewolf_player_lost else null
        }
        session.onStateChanged = { state ->
            players = session.players
            notice = if (players.any { !it.connected }) R.string.werewolf_player_lost else null
            dealNightCard()
            deliver(view(state), session.seq)
        }
        session.onEmote = { seat, id -> showEmote(seat, id) }
        session.onPoint = { seat, spot -> showPoint(seat, spot) }
        session.onClaim = { seat, id, target -> showClaim(seat, id, target) }
        if (transport !is LocalTransport) ticker.start()
    }

    override val canEmote: Boolean get() = transport !is LocalTransport
    override val canClaim: Boolean get() = !passing

    private fun view(state: WerewolfState) = pass?.board(state) ?: WerewolfGame.viewFor(state, ownSeat)

    private fun dealNightCard() {
        val state = checkNotNull(session.state)
        nightCard = pass?.nightSeat(state)?.takeIf { it >= 0 }?.let { pass.card(state, it) }
    }

    override fun peek(target: Int) = pass?.peek(checkNotNull(session.state), target).orEmpty()

    override fun finishNight(target: Int, heal: Boolean) {
        val seat = nightCard?.seat ?: return
        if (!active) return
        val moves = pass?.finish(checkNotNull(session.state), seat, target, heal).orEmpty()
        moves.forEach { session.submitLocal(it.seat, it.move) }
        dealNightCard()
    }

    override fun play(move: WerewolfMove) = playLocal(mySeat, move)

    override fun playLocal(seat: Int, move: WerewolfMove) =
        active && session.submitLocal(seat, move) == null

    override fun advanceDiscuss() =
        active && session.submitLocal(0, WerewolfMove(advance = true)) == null

    // Computers wait at night until every person had the phone.
    override fun stepBot(): Boolean = active && nightCard == null && session.stepBot()

    override fun stepDiscussClaim(): Boolean {
        if (!active) return false
        val state = session.state ?: return false
        if (state.phase != WerewolfPhase.DISCUSS) return false
        val bots = players.filter { it.bot && state.alive.getOrElse(it.seat) { false } }.shuffled()
        for (p in bots) {
            val pick = WerewolfBot().chooseClaim(state, p.seat, Random.Default) ?: continue
            if (session.sendBotClaim(p.seat, pick.first, pick.second)) return true
        }
        return false
    }

    override fun restart() {
        if (active && WerewolfGame.isFinished(latest)) {
            claims = emptyList()
            emotes = emptyList(); points = emptyList()
            pass?.reset()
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
        /** You in seat 0 against enough computers to reach [players] (5–8). */
        fun vsComputer(
            you: String,
            players: Int = WerewolfSettings.targetSeats,
            colors: List<Int> = emptyList(),
            computerName: (Int) -> String,
        ): WerewolfHostTable {
            val total = players.coerceIn(WerewolfGame.minPlayers, WerewolfGame.maxPlayers)
            val transport = LocalTransport()
            val session = HostSession(WerewolfSettings.rules, transport, roomCode = "LOCAL")
            session.addLocalPlayer(you, Platform.ANDROID)
            for (i in 1 until total) {
                session.addBot(computerName(i), Platform.ANDROID, WerewolfSettings.bot())
            }
            session.start()
            return WerewolfHostTable(session, mySeat = 0, transport = transport, colors = colors)
        }

        /**
         * Everyone on this phone: [seats] says who is a person, a computer or empty. Several people
         * pass the phone. Names count from 1; [colors] has one colour index per filled seat.
         */
        fun onPhone(
            seats: List<LocalSeat>,
            personName: (Int) -> String,
            computerName: (Int) -> String,
            colors: List<Int> = emptyList(),
        ): WerewolfHostTable {
            val filled = seats.filter { it != LocalSeat.EMPTY }
            val transport = LocalTransport()
            val session = HostSession(WerewolfSettings.rules, transport, roomCode = "LOCAL")
            var person = 0
            var computer = 0
            filled.forEach {
                if (it == LocalSeat.PERSON) session.addLocalPlayer(personName(++person), Platform.ANDROID)
                else session.addBot(computerName(++computer), Platform.ANDROID, WerewolfSettings.bot())
            }
            session.start()
            val people = filled.indices.filter { filled[it] == LocalSeat.PERSON }
            return WerewolfHostTable(session, mySeat = 0, transport = transport, colors = colors, people = people)
        }
    }
}

class WerewolfGuestTable(
    private val session: GuestSession<WerewolfState, WerewolfMove>,
) : WerewolfTable() {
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
    override val canClaim: Boolean get() = !passing

    override fun play(move: WerewolfMove) = active && session.sendMove(move) != null

    override fun playLocal(seat: Int, move: WerewolfMove) =
        active && seat == mySeat && session.sendMove(move) != null

    override fun advanceDiscuss() = false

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