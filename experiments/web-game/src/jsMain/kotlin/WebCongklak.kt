import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.games.CongklakBoard
import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakRules
import com.ardeman.krida.core.games.CongklakSeeds
import com.ardeman.krida.core.games.CongklakStarter
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.games.DiceOff
import com.ardeman.krida.core.games.DieSketch
import com.ardeman.krida.core.games.SowStep
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.Progression
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.core.protocol.Emotes
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.qr.QrCode
import com.ardeman.krida.core.session.GuestJoin
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.session.RoomCode
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.random.Random

/** A mesh as typed arrays, ready for a WebGL buffer. */
@JsExport
class WebMesh internal constructor(mesh: VoxelMesh) {
    val positions: FloatArray = mesh.positionArray()
    val colors: FloatArray = mesh.colorArray()
    val indices: IntArray = mesh.indexArray()
}

/** An avatar to draw: [picture] on [color], or both empty for the neutral person. */
@JsExport
class WebFace internal constructor(val picture: String, val color: String)

/** A QR code's modules, row by row. */
@JsExport
class WebQr internal constructor(code: QrCode) {
    val size: Int = code.size
    val dark: BooleanArray = BooleanArray(size * size) { code.isDark(it / size, it % size) }
}

/** The shared board shapes and positions, as plain JavaScript values. */
@JsExport
object WebBoard {
    val pits = CongklakGame.PITS
    val holes = CongklakGame.HOLES
    val seedCount = CongklakBoard.SEED_COUNT
    val cameraEye: FloatArray = CongklakBoard.cameraEye
    val cameraTarget: FloatArray = CongklakBoard.cameraTarget
    val cameraFov: Float = CongklakBoard.CAMERA_HORIZONTAL_FOV_DEGREES

    /** The board in the wood of cosmetics item [boardId]. */
    fun board(boardId: String): WebMesh {
        val (wood, dark) = Cosmetics.congklakWood(boardId)
        return WebMesh(CongklakBoard.boardMesh(wood, dark))
    }
    fun seed(variant: Int, seedsId: String) =
        WebMesh(CongklakBoard.seedMesh(variant, Cosmetics.congklakSeeds(seedsId)[variant]))
    fun ring() = WebMesh(CongklakBoard.ringMesh())
    fun seedVariant(seed: Int): Int = CongklakBoard.seedVariant(seed)
    fun yaw(seed: Int): Float = CongklakBoard.yaw(seed)
    fun pitAnchor(pit: Int): FloatArray = CongklakBoard.pitAnchor(pit)
    fun ringOrigin(pit: Int): FloatArray = CongklakBoard.ringOrigin(pit)
    fun isStore(pit: Int): Boolean = CongklakGame.isStore(pit)

    /** The room code in a share link or typed text, or null. */
    fun parseRoom(text: String): String? = RoomCode.parseOnline(text)
    val relayUrl: String = Krida.RELAY_URL
    val missionStars = Progression.MISSION_STARS
    val achievementStars = Progression.ACHIEVEMENT_STARS
    fun newRoom(): String = RoomCode.generateOnline()
    fun shareUrl(code: String): String = RoomCode.shareUrl(code)
    fun qr(text: String) = WebQr(QrCode.encode(text))

    /** Ids of the reactions everyone has. */
    fun emotes(): Array<String> = Emotes.CLASSIC.map { it.id }.toTypedArray()
    fun emoteGlyph(id: String): String = Emotes.glyph(id).orEmpty()

    /** What an account's avatar is called in a `hello`. */
    fun wireAvatar(avatar: String?, accountId: String, picture: String?): String? =
        when (val shown = Avatar.resolve(avatar, accountId, picture)) {
            is Avatar.Resolved.Picture -> shown.emoji.encode()
            is Avatar.Resolved.Google -> shown.url
            Avatar.Resolved.Neutral -> null
        }

    fun face(avatar: String?): WebFace = when (val shown = Avatar.resolve(avatar)) {
        is Avatar.Resolved.Picture -> WebFace(
            Avatar.MOTION_URL + shown.emoji.stillFile + (if (shown.emoji.animated) "-anim" else "") + ".webp",
            "#" + (shown.emoji.backgroundArgb and 0xffffff).toString(16).padStart(6, '0'),
        )
        is Avatar.Resolved.Google -> WebFace(shown.url, "")
        Avatar.Resolved.Neutral -> WebFace("", "")
    }
}

/** The apps' dice-off die ([DieSketch]): poses to pass around, and the quads to paint. */
@JsExport
object WebDie {
    val reach: Float = DieSketch.REACH
    fun idle(seconds: Float): FloatArray = DieSketch.idle(seconds)
    fun rest(face: Int): FloatArray = DieSketch.rest(face)
    fun thrown(from: FloatArray, face: Int, seed: Int, t: Float): FloatArray = DieSketch.thrown(from, face, seed, t)
    fun hop(t: Float): Float = DieSketch.hop(t)

    /** Back to front, 11 numbers each: four x, y corners, then red, green, blue. */
    fun quads(pose: FloatArray): FloatArray =
        DieSketch.quads(pose).flatMap { q -> q.points.toList() + listOf(q.r, q.g, q.b) }.toFloatArray()
}

/**
 * How the next snapshot differs from the shown board. Apply each step with [WebTable.step],
 * then [WebTable.settle].
 */
@JsExport
class WebMove internal constructor(
    /** Who moved, -1 for a snapshot without a move (a new game, a rejoin). */
    val seat: Int,
    val steps: Int,
    val captured: Boolean,
    val extraTurn: Boolean,
    /** The face [seat] threw in the opening dice-off, or 0. */
    val die: Int,
)

/**
 * The board this page shows, fed with snapshots by a [WebLocal] or [WebRoom]. Everything read
 * here is the shown state: it trails the rules while a move is animated.
 */
@JsExport
abstract class WebTable internal constructor(first: CongklakState) {
    internal class Update(val state: CongklakState, val seat: Int?, val move: CongklakMove?)

    internal var shown = first
    private val queue = ArrayDeque<Update>()
    private val seeds = CongklakSeeds(first.pits)
    private var pending: CongklakState? = null
    private var steps: List<SowStep> = emptyList()

    /** This page's seat; it sits on the near side. */
    abstract val me: Int
    /** A snapshot is waiting: call [next]. */
    var onUpdate: (() -> Unit)? = null

    val turn: Int get() = shown.turn
    val finished: Boolean get() = shown.finished
    /** The dice-off for the first turn is still on. */
    val opening: Boolean get() = shown.opening
    /** 0 or 1, -1 for a draw, -2 while playing. */
    val winner: Int get() = CongklakGame.winner(shown) ?: -2
    val idle: Boolean get() = queue.isEmpty() && pending == null

    fun score(seat: Int): Int = CongklakGame.score(shown, seat)
    fun counts(): IntArray = seeds.counts().toIntArray()
    fun hand(): Int = seeds.handCount()
    fun targets(): FloatArray = seeds.targets()

    /** Dice-off throws per round, one face per seat, 0 where none was thrown. */
    fun rounds(): Array<IntArray> = shown.openingRolls.map { it.toIntArray() }.toTypedArray()

    /** The rules of this game, chosen before it (or by the host). */
    val captureAfterStore: Boolean get() = shown.tembakAfterStore
    val storeEndsTurn: Boolean get() = shown.storeEndsTurn

    /** Someone at this page plays [seat]. */
    open fun isLocal(seat: Int): Boolean = seat == me

    /** This page may act now: throw the die ([opening]) or pick a hole, for the seat in [turn]. */
    open val canAct: Boolean get() = idle && !shown.finished && isLocal(shown.turn)

    fun canPlay(hole: Int): Boolean =
        canAct && !shown.opening && CongklakGame.validate(shown, shown.turn, CongklakMove(hole)) == null

    /** The hole the hard computer would play, or -1. */
    fun hint(): Int = if (!canAct || shown.opening) -1 else
        CongklakBot(CongklakBot.Level.HARD).chooseMove(shown, shown.turn, Random.Default).hole

    /** Plays [hole] (any value throws the die while [opening]). False when it is not allowed. */
    fun play(hole: Int): Boolean {
        if (!canAct || CongklakGame.validate(shown, shown.turn, CongklakMove(hole)) != null) return false
        send(CongklakMove(hole))
        return true
    }

    /** What the apps play when the turn timer runs out. */
    fun timeoutHole(): Int = CongklakGame.timeoutMove(shown, shown.turn, Random.Default)?.hole ?: 0

    internal abstract fun send(move: CongklakMove)

    internal fun deliver(state: CongklakState, seat: Int?, move: CongklakMove?) {
        queue.addLast(Update(state, seat, move))
        // A tab that slept catches up at once instead of replaying every move.
        if (queue.size > MAX_BEHIND) {
            queue.clear()
            queue.addLast(Update(state, null, null))
        }
        onUpdate?.invoke()
    }

    /** Takes the next snapshot, or null when the board is up to date. */
    fun next(): WebMove? {
        if (pending != null) return null
        val update = queue.removeFirstOrNull() ?: return null
        val before = shown
        pending = update.state
        steps = emptyList()
        val seat = update.seat
        val move = update.move
        if (seat == null || move == null) return WebMove(-1, 0, false, false, 0)
        if (before.opening) {
            val thrown = DiceOff.between(before.openingRolls, update.state.openingRolls)
            return WebMove(thrown?.first ?: -1, 0, false, false, thrown?.second ?: 0)
        }
        if (before.finished || before.turn != seat || CongklakGame.validate(before, seat, move) != null) {
            return WebMove(-1, 0, false, false, 0)
        }
        val play = CongklakGame.play(before, seat, move)
        steps = CongklakSeeds.steps(before.pits, CongklakGame.pit(seat, move.hole), play.path)
        return WebMove(seat, steps.size, play.capturedFrom != null, play.extraTurn && !update.state.finished, 0)
    }

    /** Shows step [i] of the move. Returns the pit a seed fell into, -1 for a pick-up. */
    fun step(i: Int): Int {
        val step = steps[i]
        seeds.apply(step)
        return if (step.pickUp) -1 else step.pit
    }

    /** Ends the snapshot: moves what still differs into place. True when any seed moved. */
    fun settle(): Boolean {
        val state = pending ?: return false
        pending = null
        shown = state
        if (seeds.counts() == state.pits) return false
        seeds.settle(state.pits)
        return true
    }

    private companion object {
        const val MAX_BEHIND = 4
    }
}

private fun rules(captureAfterStore: Boolean, storeEndsTurn: Boolean) =
    CongklakRules(captureAfterStore, CongklakStarter.RANDOM, storeEndsTurn)

/** On this page only: seat 0 against the computer, or two people taking turns ([bot] null). */
@JsExport
class WebLocal private constructor(private val bot: CongklakBot?, private val rules: CongklakRules) :
    WebTable(rules.initialState(2, Random.Default)) {
    /** [level] is a [CongklakBot.Level] name, or null for two people. */
    @JsName("create")
    constructor(level: String?, captureAfterStore: Boolean, storeEndsTurn: Boolean) : this(
        level?.let { CongklakBot(CongklakBot.Level.valueOf(it)) },
        rules(captureAfterStore, storeEndsTurn),
    )

    override val me: Int get() = 0
    override fun isLocal(seat: Int): Boolean = bot == null || seat == me

    override fun send(move: CongklakMove) = apply(shown.turn, move)

    /** Lets the computer act when it is its turn. */
    fun botPlay() {
        val bot = bot ?: return
        if (!idle || shown.finished || shown.turn == me) return
        apply(1, bot.chooseMove(shown, 1, Random.Default))
    }

    private fun apply(seat: Int, move: CongklakMove) =
        deliver(rules.apply(shown, seat, move, Random.Default), seat, move)
}

/** A board in an online room, as its host ([WebHost]) or a guest ([WebRoom]). */
@JsExport
abstract class WebOnline internal constructor(first: CongklakState) : WebTable(first) {
    internal abstract val people: List<PlayerInfo>
    /** The host has started a game. */
    abstract val started: Boolean

    fun nameOf(seat: Int): String = playerAt(seat)?.name.orEmpty()
    fun avatarOf(seat: Int): String? = playerAt(seat)?.avatar
    /** CSS color of [seat]'s avatar frame, or "". */
    fun frameOf(seat: Int): String =
        css(Cosmetics.frameRgb(CosmeticsEngine.resolvePeer(playerAt(seat)?.cosmetics).frame))
    /** Only people, rated after the game. */
    abstract val ranked: Boolean
    fun isBot(seat: Int): Boolean = playerAt(seat)?.bot == true
    /** Names by seat. */
    fun names(): Array<String> = people.map { it.name }.toTypedArray()

    /** Filled link dots of [seat], 0 to 4. */
    abstract fun linkBars(seat: Int): Int
    abstract fun emote(id: String)
    /** Once a second. */
    abstract fun tick()
    /** Leaves on purpose; close the socket afterwards. */
    abstract fun leave()

    private fun playerAt(seat: Int) = people.firstOrNull { it.seat == seat }
}

/** The equipped items ([WebPlayer.loadout]) as a `hello` carries them. */
private fun wire(loadout: String?): CosmeticsWire? = loadout?.let(CosmeticsEngine::decodeLoadout)?.forWire()

/**
 * The host of an online room, with the apps' own [HostSession]: this page rolls the dice and
 * checks every move. The page owns the socket. [onEvent] reports `players` and `emote`
 * (`seat:id`).
 */
@JsExport
class WebHost(
    name: String,
    apple: Boolean,
    avatar: String?,
    code: String,
    captureAfterStore: Boolean,
    storeEndsTurn: Boolean,
    private val rankedRoom: Boolean,
    loadout: String?,
    private val sendTo: (peer: Int, data: ByteArray) -> Unit,
    private val onEvent: (type: String, detail: String) -> Unit,
) : WebOnline(CongklakGame.initialState(captureAfterStore, storeEndsTurn)) {
    private val session = HostSession<CongklakState, CongklakMove>(
        rules(captureAfterStore, storeEndsTurn),
        object : Transport {
            override fun setListener(listener: TransportListener?) = Unit
            override fun send(peer: String?, data: ByteArray) = sendTo(peer?.toInt() ?: 0, data)
            override fun disconnect(peer: String) = Unit
            override fun close() = Unit
        },
        roomCode = code,
    )
    private val present = mutableSetOf<Int>()
    private var seq = 0

    init {
        session.relayed = true
        session.addLocalPlayer(name, if (apple) Platform.IOS else Platform.ANDROID, avatar, wire(loadout))
        session.ranked = rankedRoom
        session.onPlayersChanged = { onEvent("players", "") }
        session.onEmote = { seat, id -> onEvent("emote", "$seat:$id") }
        session.onStateChanged = { state ->
            // The same state again (someone dropped or came back) keeps its number.
            if (session.seq != seq) {
                val fresh = session.seq == seq + 1
                seq = session.seq
                deliver(state, session.lastSeat.takeIf { fresh }, session.lastMove.takeIf { fresh })
            }
        }
    }

    override val me: Int get() = 0
    override val people: List<PlayerInfo> get() = session.players
    override val started: Boolean get() = session.started
    override val ranked: Boolean get() = rankedRoom && people.none { it.bot }
    /** Ids of the friend invites whose guests are in. */
    fun joinedInvites(): Array<String> = session.joinedInvites.toTypedArray()
    val canStart: Boolean get() = session.canStart()

    fun start() { if (session.canStart()) session.start() }
    fun restart() { if (idle && shown.finished) session.restart() }

    override fun send(move: CongklakMove) { session.submitLocal(me, move) }

    /** Lets the computer play for a guest that stayed away. */
    fun botPlay() { if (idle) session.stepBot() }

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

    /** Seconds until the computer takes a dropped guest's seat, -1 when nobody is awaited. */
    fun waitingFor(seat: Int): Int = session.handOffInMs(seat).let { if (it < 0) -1 else ((it + 999) / 1000).toInt() }

    override fun linkBars(seat: Int): Int = session.linkBars(seat)
    override fun emote(id: String) { session.sendEmote(me, id) }
    override fun tick() {
        session.expiredSeats().forEach { session.replaceWithBot(it, CongklakBot(CongklakBot.Level.NORMAL)) }
        session.pingLinks()
    }
    override fun leave() = Unit
}

/**
 * A guest in someone's online room, with the apps' own [GuestSession]. The page owns the
 * socket: it passes relay payloads in and sends what [send] hands out. [onEvent] reports
 * `lobby`, `players`, `emote` (`seat:id`), `lost`, `back`, `invalid`, `rejected` (with the reason), and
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
) : WebOnline(CongklakGame.initialState(2, Random.Default)) {
    private val transport = object : Transport {
        var listener: TransportListener? = null
        override fun setListener(listener: TransportListener?) { this.listener = listener }
        override fun send(peer: String?, data: ByteArray) = sendBytes(data)
        override fun disconnect(peer: String) = Unit
        override fun close() = Unit
    }

    // Released hosts drop a hello with a platform they don't know, so a browser says the
    // phone system it is closest to.
    private val join = GuestJoin(transport, name, if (apple) Platform.IOS else Platform.ANDROID, token, avatar, wire(loadout))
    private var session: GuestSession<CongklakState, CongklakMove>? = null
    private var hostHere = false
    private var wasLost = false
    /** A move is on its way to the host. */
    private var sent = false

    init {
        join.invite = invite
        join.onRejected = { onEvent("rejected", it) }
        join.onGame = { game, _ -> if (game == CongklakGame.id) take() else onEvent("game", game) }
    }

    override val me: Int get() = session?.seat ?: 1
    override val canAct: Boolean get() = super.canAct && started && hostHere && !sent
    val connected: Boolean get() = hostHere
    override val people: List<PlayerInfo> get() = session?.players.orEmpty()
    override val started: Boolean get() = session?.state != null
    /** Told in the lobby only: a page that rejoins a running game has to remember it. */
    override val ranked: Boolean get() = session?.lobbyRanked == true && people.none { it.bot }
    /** Keep it to take the same seat back. */
    val token: String? get() = session?.rejoinToken ?: join.rejoinToken

    private fun take() {
        val guest = GuestSession(CongklakGame, join)
        session = guest
        guest.relayed = true
        guest.onRejected = { onEvent("rejected", it) }
        guest.onLobby = { onEvent("lobby", "") }
        guest.onState = { state ->
            sent = false
            deliver(state, guest.lastSeat, guest.lastMove)
        }
        // Also the answer to a rejoin: a move sent into a dropped socket never arrived.
        guest.onPlayers = { sent = false; onEvent("players", "") }
        guest.onEmote = { seat, id -> onEvent("emote", "$seat:$id") }
        guest.onInvalid = { sent = false; onEvent("invalid", it) }
        guest.replay()
    }

    override fun send(move: CongklakMove) {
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
    override fun tick() { if (hostHere) session?.pingLinks() }

    override fun leave() { session?.leave() ?: join.leave() }
}
