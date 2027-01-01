import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.session.Bot
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.GuestJoin
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the sessions below need to know about one game. Add a new game to [games]. */
internal class Game<S : Any, M : Any>(
    /** Any rules of the game: a guest reads states with them, the host's options do not matter. */
    val guest: GameRules<S, M>,
    /** The rules for the page's options. */
    val rules: (JsonObject) -> GameRules<S, M>,
    /** A computer of level `EASY`, `NORMAL` or `HARD`. */
    val bot: (level: String) -> Bot<S, M>,
    val table: (WebLink, S) -> WebTable<S, M>,
)

private val games = listOf(congklak, urut, kata, balok, gaple, kapal, ular, ludo, penyusup, werewolf).associateBy { it.guest.id }

/** States and moves only travel between a game's own rules, session and table. */
@Suppress("UNCHECKED_CAST")
private fun gameOf(id: String): Game<Any, Any>? = games[id] as Game<Any, Any>?

internal fun JsonObject.flag(name: String, other: Boolean): Boolean = this[name]?.jsonPrimitive?.booleanOrNull ?: other
internal fun JsonObject.number(name: String, other: Int): Int = this[name]?.jsonPrimitive?.intOrNull ?: other

internal fun JsonObject.text(name: String, other: String): String = this[name]?.jsonPrimitive?.contentOrNull ?: other

/** The equipped items ([WebPlayer.loadout]) as a `hello` carries them. */
private fun wire(loadout: String?): CosmeticsWire? = loadout?.let(CosmeticsEngine::decodeLoadout)?.forWire()

/** Who sits at a table and how moves get there: on this page ([WebLocal]), or in a room as its host or a guest. */
@JsExport
abstract class WebLink internal constructor() {
    internal abstract val people: List<PlayerInfo>
    /** The game's id; "" for a guest that has not heard it yet. */
    abstract val game: String
    /** The board, once a game has started. */
    var table: WebTable<*, *>? = null
        internal set
    /** A snapshot is waiting in [table]. */
    var onUpdate: (() -> Unit)? = null

    /** This page's seat. */
    abstract val me: Int
    /** Several people play on this page, so no seat is "you". */
    open val shared: Boolean get() = false
    /** This page runs the rules. */
    abstract val hosting: Boolean
    /** Someone at this page plays [seat]. */
    open fun isLocal(seat: Int): Boolean = seat == me
    /** Moves can be made. */
    internal open val ready: Boolean get() = true
    internal abstract fun send(seat: Int, move: Any)
    internal open fun botPlay() = Unit

    val started: Boolean get() = table != null
    fun nameOf(seat: Int): String = playerAt(seat)?.name.orEmpty()
    fun avatarOf(seat: Int): String? = playerAt(seat)?.avatar
    /** CSS color of [seat]'s avatar frame, or "". */
    fun frameOf(seat: Int): String =
        css(Cosmetics.frameRgb(CosmeticsEngine.resolvePeer(playerAt(seat)?.cosmetics).frame))
    fun isBot(seat: Int): Boolean = playerAt(seat)?.bot == true
    /** [seat] is a computer or a player who is connected. */
    fun isHere(seat: Int): Boolean = playerAt(seat)?.connected != false
    /** The pawn color [seat] has in a waiting room, or -1 when the game has none. */
    fun colorOf(seat: Int): Int = playerAt(seat)?.color ?: -1
    /** Takes another pawn color while the room waits; a computer that has it swaps. */
    open fun pickColor(color: Int) = Unit
    /** Names by seat. */
    fun names(): Array<String> = people.map { it.name }.toTypedArray()

    internal fun playerAt(seat: Int) = people.firstOrNull { it.seat == seat }

    /** The first state makes the [table], later ones are queued in it. */
    internal fun show(game: Game<Any, Any>, state: Any, seat: Int?, move: Any?) {
        @Suppress("UNCHECKED_CAST")
        val table = table as WebTable<Any, Any>?
        if (table == null) this.table = game.table(this, state) else table.deliver(state, seat, move)
        onUpdate?.invoke()
    }

    // In a room

    /** Only people, rated after the game. */
    open val ranked: Boolean get() = false
    /** Filled link dots of [seat], 0 to 4. */
    open fun linkBars(seat: Int): Int = 0
    /** Seconds until the computer takes a dropped player's seat, -1 when [seat] is not awaited. */
    open fun waitingFor(seat: Int): Int = -1
    open fun emote(id: String) = Unit
    /** A tap on the board, for the other players in a room. */
    open fun point(spot: Int) = Unit
    /** A ready-made line of [seat] about [target], or -1. */
    var onClaim: ((seat: Int, id: String, target: Int) -> Unit)? = null
    /** Says line [id] about seat [target], or -1. */
    open fun claim(id: String, target: Int) = Unit
    /** One computer says what [pick] gives for its seat. */
    internal open fun botTalk(pick: (seat: Int) -> Pair<String, Int?>?) = Unit
    /** Once a second. */
    open fun tick() = Unit
    /** Leaves on purpose; close the socket afterwards. */
    open fun leave() = Unit
}

private fun secondsOf(ms: Long): Int = if (ms < 0) -1 else ((ms + 999) / 1000).toInt()
private fun platform(apple: Boolean) = if (apple) Platform.IOS else Platform.ANDROID

/** This page runs the rules, with the apps' own [HostSession]. */
@JsExport
abstract class WebHosting internal constructor(id: String) : WebLink() {
    internal val kind = gameOf(id) ?: error("no such game: $id")
    // Getters: Kotlin/JS cannot assign an overridden property.
    override val game: String get() = kind.guest.id
    internal abstract val session: HostSession<Any, Any>
    private var seq = 0

    /** [shared]: only people, all on this page; some games then have rules of their own. */
    internal fun session(options: String, code: String, seats: Int, shared: Boolean, sendTo: (peer: Int, data: ByteArray) -> Unit) = HostSession(
        kind.rules(JsonObject(Json.parseToJsonElement(options).jsonObject + ("shared" to JsonPrimitive(shared)))),
        object : Transport {
            override fun setListener(listener: TransportListener?) = Unit
            override fun send(peer: String?, data: ByteArray) = sendTo(peer?.toInt() ?: 0, data)
            override fun disconnect(peer: String) = Unit
            override fun close() = Unit
        },
        roomCode = code,
        random = Random.Default,
        maxSeats = seats,
    ).also { session ->
        session.onClaim = { seat, id, target -> onClaim?.invoke(seat, id, target ?: -1) }
        session.onStateChanged = { state ->
            // The same state again (someone dropped or came back) keeps its number.
            if (session.seq != seq) {
                val fresh = session.seq == seq + 1
                seq = session.seq
                show(kind, state, session.lastSeat.takeIf { fresh }, session.lastMove.takeIf { fresh })
            }
        }
    }

    override val me: Int get() = 0
    override val hosting: Boolean get() = true
    override val people: List<PlayerInfo> get() = session.players
    override fun send(seat: Int, move: Any) { session.submitLocal(seat, move) }
    override fun botPlay() { session.stepBot() }
    override fun claim(id: String, target: Int) { session.sendClaim(me, id, target.takeIf { it >= 0 }) }
    override fun botTalk(pick: (seat: Int) -> Pair<String, Int?>?) {
        people.filter { it.bot }.shuffled().any { bot -> pick(bot.seat)?.let { (id, target) -> session.sendBotClaim(bot.seat, id, target) } == true }
    }

    /** The same seats again, once a game is over. */
    fun restart() { if (table?.idle == true && table?.finished == true) session.restart() }
}

/** On this page only: [people] take turns, computers named [bots] fill the other seats. */
@JsExport
class WebLocal(
    game: String,
    /** The page's options as JSON. */
    options: String,
    people: Array<String>,
    bots: Array<String>,
    level: String,
    /** The signed-in player's looks, for a single person. */
    avatar: String?,
    loadout: String?,
    /** Which seats, in order, are computers; without it they sit after the people. */
    computers: Array<Boolean>? = null,
) : WebHosting(game) {
    override val session = session(options, "LOCAL", people.size + bots.size, bots.isEmpty()) { _, _ -> }
    private val several = people.size > 1
    override val shared: Boolean get() = several
    override fun isLocal(seat: Int): Boolean = !isBot(seat)

    init {
        val persons = people.iterator()
        val robots = bots.iterator()
        for (computer in computers ?: Array(people.size + bots.size) { it >= people.size }) {
            if (computer) session.addBot(robots.next(), Platform.ANDROID, kind.bot(level))
            else session.addLocalPlayer(persons.next(), Platform.ANDROID, avatar.takeUnless { shared }, wire(loadout).takeUnless { shared })
        }
        session.start()
    }
}

/**
 * The host of an online room: this page rolls the dice and checks every move. The page owns the
 * socket. [onEvent] reports `players`, `emote` (`seat:id`) and `point` (`seat:spot`).
 */
@JsExport
class WebHost(
    game: String,
    /** The page's options as JSON. */
    options: String,
    seats: Int,
    name: String,
    apple: Boolean,
    avatar: String?,
    loadout: String?,
    code: String,
    private val rankedRoom: Boolean,
    sendTo: (peer: Int, data: ByteArray) -> Unit,
    private val onEvent: (type: String, detail: String) -> Unit,
) : WebHosting(game) {
    override val session = session(options, code, seats, false, sendTo)
    private val present = mutableSetOf<Int>()

    init {
        session.relayed = true
        session.addLocalPlayer(name, platform(apple), avatar, wire(loadout))
        session.ranked = rankedRoom
        session.onPlayersChanged = { onEvent("players", "") }
        session.onEmote = { seat, id -> onEvent("emote", "$seat:$id") }
        session.onPoint = { seat, spot -> onEvent("point", "$seat:$spot") }
    }

    override val ranked: Boolean get() = rankedRoom && people.none { it.bot }
    /** Ids of the friend invites whose guests are in. */
    fun joinedInvites(): Array<String> = session.joinedInvites.toTypedArray()
    val canStart: Boolean get() = session.canStart()

    fun start() { if (session.canStart()) session.start() }

    /** Seats a computer in the lobby. False when the room is full. */
    fun addBot(name: String, level: String): Boolean = session.addBot(name, Platform.ANDROID, kind.bot(level)) != null
    fun removeBot(seat: Int) { session.removeBot(seat) }

    fun joined(peer: Int) { if (present.add(peer)) session.onPeerConnected("$peer") }
    fun gone(peer: Int) { if (present.remove(peer)) session.onPeerDisconnected("$peer") }
    fun message(peer: Int, data: ByteArray) { if (peer in present) session.onMessage("$peer", data) }

    /** This page's own link dropped: guests keep their seats until [linkSettled]. */
    fun linkLost() {
        present.clear()
        session.handoffPaused = true
    }

    /** Back for a moment, so whoever has not said hello again is really gone. */
    fun linkSettled() {
        session.handoffPaused = false
        session.reconcilePeers(present.map { "$it" })
    }

    override fun waitingFor(seat: Int): Int = secondsOf(session.handOffInMs(seat))
    override fun linkBars(seat: Int): Int = session.linkBars(seat)
    override fun emote(id: String) { session.sendEmote(me, id) }
    override fun point(spot: Int) { session.sendPoint(me, spot) }
    override fun pickColor(color: Int) { session.setColor(me, color) }
    override fun tick() {
        session.expiredSeats().forEach { session.replaceWithBot(it, kind.bot("NORMAL")) }
        session.pingLinks()
    }
}

/**
 * A guest in someone's online room, with the apps' own [GuestSession]. The page owns the
 * socket: it passes relay payloads in and sends what [sendBytes] is given. [onEvent] reports
 * `lobby`, `players`, `emote` (`seat:id`), `point` (`seat:spot`), `lost`, `back`, `invalid`, `rejected` (with the reason), and
 * `game` (with its id) when the room plays something this page does not have.
 */
@JsExport
class WebRoom(
    name: String,
    apple: Boolean,
    token: String?,
    /** The signed-in account's avatar, or null. */
    avatar: String?,
    loadout: String?,
    /** The friend invite this join answers, or null. */
    invite: String?,
    private val sendBytes: (data: ByteArray) -> Unit,
    private val onEvent: (type: String, detail: String) -> Unit,
) : WebLink() {
    private val transport = object : Transport {
        var listener: TransportListener? = null
        override fun setListener(listener: TransportListener?) { this.listener = listener }
        override fun send(peer: String?, data: ByteArray) = sendBytes(data)
        override fun disconnect(peer: String) = Unit
        override fun close() = Unit
    }

    // Released hosts drop a hello with a platform they don't know, so a browser says the
    // phone system it is closest to.
    private val join = GuestJoin(transport, name, platform(apple), token, avatar, wire(loadout))
    private var session: GuestSession<Any, Any>? = null
    private var hostHere = false
    private var wasLost = false
    /** A move is on its way to the host. */
    private var sent = false
    private val clock = HostSession.defaultClock()
    /** When each dropped player was first missed. */
    private val awaySince = mutableMapOf<Int, Long>()

    init {
        join.invite = invite
        join.onRejected = { onEvent("rejected", it) }
        join.onGame = { game, _ -> gameOf(game)?.let(::take) ?: onEvent("game", game) }
    }

    private var kind = ""
    override val game: String get() = kind
    override val me: Int get() = session?.seat ?: 1
    override val hosting: Boolean get() = false
    override val ready: Boolean get() = hostHere && !sent
    val connected: Boolean get() = hostHere
    override val people: List<PlayerInfo> get() = session?.players.orEmpty()
    /** Seats in the room. */
    val capacity: Int get() = session?.lobbyCapacity ?: 0
    /** The host's rule options as JSON, or null. */
    val options: String? get() = session?.lobbyOptions?.toString()
    /** Told in the lobby only: a page that rejoins a running game has to remember it. */
    override val ranked: Boolean get() = session?.lobbyRanked == true && people.none { it.bot }
    /** Keep it to take the same seat back. */
    val token: String? get() = session?.rejoinToken ?: join.rejoinToken

    private fun take(game: Game<Any, Any>) {
        kind = game.guest.id
        val guest = GuestSession(game.guest, join)
        session = guest
        guest.relayed = true
        guest.onRejected = { onEvent("rejected", it) }
        guest.onLobby = { onEvent("lobby", "") }
        guest.onState = { state ->
            sent = false
            missed()
            show(game, state, guest.lastSeat, guest.lastMove)
        }
        // Also the answer to a rejoin: a move sent into a dropped socket never arrived.
        guest.onPlayers = { sent = false; missed(); onEvent("players", "") }
        guest.onEmote = { seat, id -> onEvent("emote", "$seat:$id") }
        guest.onPoint = { seat, spot -> onEvent("point", "$seat:$spot") }
        guest.onClaim = { seat, id, target -> onClaim?.invoke(seat, id, target ?: -1) }
        guest.onInvalid = { sent = false; onEvent("invalid", it) }
        guest.replay()
    }

    private fun missed() {
        val away = people.filter { !it.connected && !it.bot }.map { it.seat }
        awaySince.keys.retainAll(away.toSet())
        away.forEach { awaySince.getOrPut(it, clock) }
    }

    override fun waitingFor(seat: Int): Int =
        awaySince[seat]?.let { secondsOf((Krida.HANDOFF_WAIT_MS - (clock() - it)).coerceAtLeast(0)) } ?: -1

    override fun send(seat: Int, move: Any) {
        sent = true // First: the answer may come while sending.
        if (session?.sendMove(move) == null) sent = false
    }

    fun hostConnected() {
        hostHere = true
        transport.listener?.onPeerConnected(TransportListener.HOST_PEER)
        if (wasLost) onEvent("back", "")
        wasLost = false
    }

    fun hostLost() {
        if (!hostHere) return
        hostHere = false
        wasLost = true
        transport.listener?.onPeerDisconnected(TransportListener.HOST_PEER)
        onEvent("lost", "")
    }

    fun message(data: ByteArray) { transport.listener?.onMessage(TransportListener.HOST_PEER, data) }

    override fun linkBars(seat: Int): Int = session?.linkBars(seat) ?: 0
    override fun emote(id: String) { session?.sendEmote(id) }
    override fun point(spot: Int) { session?.sendPoint(spot) }
    override fun claim(id: String, target: Int) { session?.sendClaim(id, target.takeIf { it >= 0 }) }
    override fun pickColor(color: Int) { session?.pickColor(color) }
    override fun tick() { if (hostHere) session?.pingLinks() }

    override fun leave() { session?.leave() ?: join.leave() }
}
