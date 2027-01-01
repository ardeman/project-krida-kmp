package com.ardeman.krida.core.session

import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.protocol.ClaimCatalog
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.core.protocol.Emotes
import com.ardeman.krida.core.protocol.InvalidReason
import com.ardeman.krida.core.protocol.Points
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.LastMove
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.protocol.RejectReason
import com.ardeman.krida.core.protocol.WerewolfClaims
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import kotlin.random.Random
import kotlin.time.TimeSource

/**
 * The authoritative side of a room. Lives on the host device.
 *
 * - Local players (the host player, pass-and-play) act through [submitLocal].
 * - Bots ([addBot]) move when the host app calls [stepBot], so it can pace them to its
 *   animations; the session itself has no timers.
 * - Remote players connect through [transport] and send intents. When one drops out mid-game,
 *   the others see the seat disconnected; after [Krida.HANDOFF_WAIT_MS] the host app hands it
 *   to a bot ([expiredSeats], [replaceWithBot]) so nobody is stuck on that turn. The player
 *   can rejoin with its token at any time during the game and takes the seat back.
 * - Every applied move bumps [seq] and broadcasts a full snapshot.
 */
class HostSession<S, M>(
    private val rules: GameRules<S, M>,
    private val transport: Transport,
    val roomCode: String = RoomCode.generate(),
    private val random: Random = Random.Default,
    private val clock: () -> Long = defaultClock(),
    /** Lobby capacity chosen by the host, bounded by the game's player limits. */
    private val maxSeats: Int = rules.maxPlayers,
) : TransportListener {
    /** Online host opted into ranked. Dropped from the lobby once a computer takes a seat. */
    var ranked: Boolean = false

    /** Swift-friendly constructor (Kotlin default arguments are not visible from Swift). */
    constructor(rules: GameRules<S, M>, transport: Transport, roomCode: String) :
        this(rules, transport, roomCode, Random.Default, defaultClock())

    /** Swift-friendly constructor with a host-chosen lobby size. */
    constructor(rules: GameRules<S, M>, transport: Transport, roomCode: String, maxSeats: Int) :
        this(rules, transport, roomCode, Random.Default, defaultClock(), maxSeats)

    private inner class Seat(
        var name: String,
        val platform: Platform,
        var peer: String?,          // null = local player or bot
        val token: String,
        var bot: Bot<S, M>? = null,
        var connected: Boolean = true,
        var disconnectedAt: Long = 0,
        var color: Int = -1,        // -1 = the game has no colours
        var invite: String? = null, // the friend invite this guest answered, if any
        var avatar: String? = null, // mix or Google picture URL; null = neutral
        var cosmetics: CosmeticsWire? = null,
    )

    private val claims: ClaimCatalog = (rules as? ClaimRules)?.claims ?: WerewolfClaims

    private val seats = mutableListOf<Seat>()

    @Suppress("UNCHECKED_CAST")
    private val colorRules = rules as? SeatColorRules<S>

    /** Number of pawn colours players pick from in the lobby; 0 when the game has none. */
    val colorCount: Int get() = colorRules?.colorCount ?: 0

    var started: Boolean = false
        private set
    var seq: Int = 0
        private set
    var state: S? = null
        private set

    /** Seat and move that produced [state] (null before the first move). Read in [onStateChanged]. */
    var lastSeat: Int? = null
        private set
    var lastMove: M? = null
        private set

    /** UI hooks. Called on the transport's thread. */
    var onPlayersChanged: ((List<PlayerInfo>) -> Unit)? = null
    var onStateChanged: ((S) -> Unit)? = null
    /** A preset reaction from [seat] (local or remote); show it on the board. */
    var onEmote: ((seat: Int, id: String) -> Unit)? = null
    /** A board tap from [seat]; [spot] is the place that game names. */
    var onPoint: ((seat: Int, spot: Int) -> Unit)? = null
    /** A Werewolf discussion claim from [seat]; [target] is set when the claim needs one. */
    var onClaim: ((seat: Int, id: String, target: Int?) -> Unit)? = null

    /** Last successful emote time per seat, for [Emotes.COOLDOWN_MS]. */
    private val lastEmoteAt = mutableMapOf<Int, Long>()
    /** Last successful point time per seat, for [Points.COOLDOWN_MS]. */
    private val lastPointAt = mutableMapOf<Int, Long>()
    /** Last successful claim time per seat, for [WerewolfClaims.COOLDOWN_MS]. */
    private val lastClaimAt = mutableMapOf<Int, Long>()
    /** Last measured RTT (ms) per connected guest peer, from [pingLinks] / [Message.Pong]. */
    private val rttMsByPeer = mutableMapOf<String, Long>()
    private val rttAtByPeer = mutableMapOf<String, Long>()
    private val pingAtByPeer = mutableMapOf<String, Long>()

    /** True in an online room: [pingLinks] then spares the relay ([LinkQuality.RELAY_PING_MS]). */
    var relayed: Boolean = false

    private var share: AvatarShare? = null

    /** Nearby rooms: lets phones here pass on the moving avatars in use ([AvatarShare]). */
    fun shareAvatars(files: AvatarFiles) {
        share = AvatarShare(files, clock, ::send)
    }

    /** Once a second while the room waits; [pingLinks] does it during a game. */
    fun tickAvatars() {
        val share = share ?: return
        val holders = LinkedHashMap<Int, String>()
        for (s in seats) {
            val peer = s.peer?.takeIf { s.connected } ?: continue
            AvatarShare.moving(s.avatar)?.let { holders.getOrPut(it) { peer } }
        }
        share.tick(holders)
    }

    init {
        transport.setListener(this)
    }

    val players: List<PlayerInfo>
        get() = seats.mapIndexed { i, s ->
            PlayerInfo(seat = i, name = s.name, platform = s.platform, connected = s.connected || s.bot != null,
                local = s.peer == null && s.bot == null, bot = s.bot != null,
                color = s.color.takeIf { it >= 0 }, avatar = s.avatar,
                cosmetics = s.cosmetics)
        }

    /** Ids of the friend invites whose guests hold a seat now. Read it in [onPlayersChanged]. */
    val joinedInvites: List<String> get() = seats.mapNotNull { it.invite }

    /** Adds a player sitting at this device. Returns the seat, or null if full/started. */
    fun addLocalPlayer(name: String, platform: Platform): Int? = addLocalPlayer(name, platform, null)

    /** Like [addLocalPlayer] with an optional drawn avatar or Google picture URL. */
    fun addLocalPlayer(name: String, platform: Platform, avatar: String?): Int? =
        addLocalPlayer(name, platform, avatar, null)

    /** Like [addLocalPlayer] with optional avatar and cosmetics. */
    fun addLocalPlayer(
        name: String,
        platform: Platform,
        avatar: String?,
        cosmetics: CosmeticsWire?,
    ): Int? {
        if (started || seats.size >= capacity()) return null
        seat(
            Seat(
                name, platform, peer = null, token = newToken(),
                avatar = avatar?.take(AVATAR_MAX),
                cosmetics = cosmetics?.takeUnless { it.isEmpty() },
            ),
        )
        lobbyChanged()
        return seats.lastIndex
    }

    /** Adds a computer player run by this device. Returns the seat, or null if full/started. */
    fun addBot(name: String, platform: Platform, bot: Bot<S, M>): Int? {
        if (started || seats.size >= capacity()) return null
        val next = seats.size
        seat(
            Seat(
                name, platform, peer = null, token = newToken(), bot = bot,
                avatar = Avatar.botMix(next).encode(),
            ),
        )
        lobbyChanged()
        return seats.lastIndex
    }

    /** Removes a computer player before the game starts; later seats move up one. */
    fun removeBot(seat: Int): Boolean {
        if (started || seats.getOrNull(seat)?.bot == null) return false
        seats.removeAt(seat)
        lobbyChanged()
        return true
    }

    /**
     * Gives a seat at this device (a local player or a bot) another pawn colour before the
     * game starts. Returns false when the game has no colours, [color] is out of range, or a
     * person already holds it. A computer that holds [color] swaps with this seat. Guests pick
     * their own with `GuestSession.pickColor` (same swap rule).
     */
    fun setColor(seat: Int, color: Int): Boolean {
        val s = seats.getOrNull(seat) ?: return false
        if (s.peer != null) return false
        return changeColor(s, color)
    }

    /**
     * Gives every seat its colour at once, for a game on one phone: one at a time, two people
     * could not switch. Returns false, changing nothing, unless [colors] has one free colour per
     * seat, all seats are at this device and the game has not started.
     */
    fun setColors(colors: List<Int>): Boolean {
        if (started || colors.size != seats.size || seats.any { it.peer != null }) return false
        if (colors.any { it !in 0 until colorCount } || colors.toSet().size != colors.size) return false
        seats.forEachIndexed { i, s -> s.color = colors[i] }
        lobbyChanged()
        return true
    }

    /**
     * Seat of a bot that may move now, or null when only people act (or no game is on).
     * When several bots may act (simultaneous placement), returns the lowest seat.
     */
    fun botToMove(): Int? {
        val current = state ?: return null
        if (rules.isFinished(current)) return null
        for (seat in rules.actingSeats(current)) {
            if (seats.getOrNull(seat)?.bot != null) return seat
        }
        return null
    }

    /**
     * Plays one move for the bot whose turn it is. Returns false when no bot is to move.
     * Call it after each state change (once the previous move has animated) until it returns
     * false; a bot that earns another turn simply moves again on the next call.
     */
    fun stepBot(): Boolean {
        val seat = botToMove() ?: return false
        val move = seats[seat].bot!!.chooseMove(state!!, seat, random)
        val reason = submit(seat, move)
        check(reason == null) { "Bot at seat $seat chose an illegal move: $reason" }
        return true
    }

    /**
     * Remote seats whose player dropped out of a started game more than [Krida.HANDOFF_WAIT_MS]
     * ago and that no bot plays yet. The host app checks this now and then (the session has no
     * timers) and passes each seat to [replaceWithBot]. Skip while the host's own online link
     * is resuming ([handoffPaused]).
     */
    fun expiredSeats(): List<Int> {
        if (!started || handoffPaused) return emptyList()
        return seats.indices.filter { waiting(seats[it]) && handOffInMs(it) == 0L }
    }

    /**
     * When true, [expiredSeats] is empty so a host link blip (relay deploy, brief drop) does
     * not hand seats to bots before guests rejoin. The online host transport sets this.
     */
    var handoffPaused: Boolean = false

    /**
     * After the host's own socket comes back, keep only remote seats whose [peer] is still
     * on the wire. Guests that already rejoined (new peer id via Hello + rejoinToken) stay;
     * anyone missing is dropped from the lobby or marked disconnected mid-game.
     */
    fun reconcilePeers(presentPeers: List<String>) {
        val present = presentPeers.toSet()
        if (!started) {
            val gone = seats.indices.filter { i ->
                val p = seats[i].peer
                p != null && p !in present
            }.sortedDescending()
            if (gone.isEmpty()) return
            for (i in gone) seats.removeAt(i)
            lobbyChanged()
            return
        }
        var changed = false
        for (s in seats) {
            val p = s.peer ?: continue
            if (!s.connected || p in present) continue
            s.connected = false
            s.disconnectedAt = clock()
            rttMsByPeer.remove(p)
            rttAtByPeer.remove(p)
            changed = true
        }
        if (changed) broadcastState()
    }

    /**
     * Milliseconds until a dropped player's seat is due for a bot (0 when due), or -1 when
     * [seat] is not waiting for its player. For the host's "Waiting for Ayu… 15" countdown;
     * guests count down on their own from the `state` that shows the seat disconnected.
     */
    fun handOffInMs(seat: Int): Long {
        val s = seats.getOrNull(seat) ?: return -1
        if (!started || !waiting(s)) return -1
        return (Krida.HANDOFF_WAIT_MS - (clock() - s.disconnectedAt)).coerceAtLeast(0)
    }

    /**
     * Lets [bot] play a disconnected remote seat. The seat keeps its name and is shown with
     * `bot` set. Its player can rejoin with its token at any time, also after a restart, and
     * takes the seat back. Returns false when [seat] is not a disconnected remote seat without a bot.
     * Call [stepBot] afterwards as usual, in case it is that seat's turn.
     */
    fun replaceWithBot(seat: Int, bot: Bot<S, M>): Boolean {
        val s = seats.getOrNull(seat) ?: return false
        if (!started || !waiting(s)) return false
        s.bot = bot
        broadcastState()
        return true
    }

    /** A remote player dropped out and no bot stands in yet. */
    private fun waiting(s: Seat): Boolean = s.peer != null && !s.connected && s.bot == null

    fun canStart(): Boolean = !started && seats.size >= rules.minPlayers

    fun start() {
        check(canStart()) { "Need at least ${rules.minPlayers} players" }
        started = true
        state = newGame()
        lastSeat = null
        lastMove = null
        seq = 1
        broadcastState()
        GamesPlayed.started(rules.id)
    }

    /** New game with the same seats, once the current one is finished. [seq] keeps rising. */
    fun restart() {
        val current = state
        check(started && current != null && rules.isFinished(current)) { "Game is not finished" }
        state = newGame()
        lastSeat = null
        lastMove = null
        seq++
        broadcastState()
        GamesPlayed.started(rules.id)
    }

    /** A local player's move. Returns null when applied, otherwise an [InvalidReason] / rules reason. */
    fun submitLocal(seat: Int, move: M): String? {
        val s = seats.getOrNull(seat) ?: return InvalidReason.NOT_SEATED
        if (s.peer != null || s.bot != null) return InvalidReason.NOT_SEATED
        return submit(seat, move)
    }

    /**
     * Sends a preset reaction from a local seat during a running game. Returns false when the
     * seat is remote/bot, the id is unknown, the game has not started, or the cooldown applies.
     */
    fun sendEmote(seat: Int, id: String): Boolean {
        val s = seats.getOrNull(seat) ?: return false
        if (s.peer != null || s.bot != null) return false
        return fanoutEmote(seat, id)
    }

    /**
     * Sends a board tap from a local seat during a running game. Returns false when the
     * seat is remote/bot, the spot is out of range, the game has not started, or the
     * cooldown applies.
     */
    fun sendPoint(seat: Int, spot: Int): Boolean {
        val s = seats.getOrNull(seat) ?: return false
        if (s.peer != null || s.bot != null) return false
        return fanoutPoint(seat, spot)
    }

    /**
     * Sends a Werewolf claim from a local seat. [target] is required when the claim needs
     * one; returns false for unknown ids, missing/invalid targets, bots, or cooldown.
     */
    fun sendClaim(seat: Int, id: String, target: Int? = null): Boolean {
        val s = seats.getOrNull(seat) ?: return false
        if (s.peer != null || s.bot != null) return false
        return fanoutClaim(seat, id, target)
    }

    /**
     * Sends a Werewolf claim from a bot seat. Returns false when the seat is not a bot,
     * the id/target is invalid, or cooldown applies. Host apps drive this during discuss
     * (bots are not in [actingSeats] then, so [stepBot] alone never posts claims).
     */
    fun sendBotClaim(seat: Int, id: String, target: Int? = null): Boolean {
        val s = seats.getOrNull(seat) ?: return false
        if (s.bot == null) return false
        return fanoutClaim(seat, id, target)
    }

    /**
     * Pings every connected guest so [linkBars] can update. The host app calls this from its
     * second ticker (the session has no timers of its own); online most calls send nothing.
     */
    fun pingLinks() {
        tickAvatars()
        val t = clock()
        remotePeers().filter { LinkQuality.pingDue(relayed, pingAtByPeer[it], t) }.forEach {
            pingAtByPeer[it] = t
            send(it, Message.Ping(t))
        }
    }

    /**
     * How many of the four seat-tile link dots to fill for [seat] (0–[LinkQuality.BARS]).
     * Local seats, bots, disconnected guests and stale samples stay at 0.
     */
    fun linkBars(seat: Int): Int {
        val s = seats.getOrNull(seat) ?: return 0
        val peer = s.peer ?: return 0
        if (s.bot != null || !s.connected) return 0
        val at = rttAtByPeer[peer] ?: return 0
        if (clock() - at > LinkQuality.staleMs(relayed)) return 0
        return LinkQuality.barsFromRttMs(rttMsByPeer[peer])
    }

    // ---- TransportListener -------------------------------------------------

    override fun onPeerConnected(peer: String) {
        // Wait for Hello.
    }

    override fun onPeerDisconnected(peer: String) {
        rttMsByPeer.remove(peer)
        rttAtByPeer.remove(peer)
        pingAtByPeer.remove(peer)
        val index = seats.indexOfFirst { it.peer == peer }
        if (index < 0 || !seats[index].connected) return
        if (!started) {
            seats.removeAt(index)
            lobbyChanged()
        } else {
            seats[index].connected = false
            seats[index].disconnectedAt = clock()
            broadcastState()
        }
    }

    override fun onMessage(peer: String, data: ByteArray) {
        when (val msg = Codec.decode(data) ?: return) {
            is Message.Hello -> handleHello(peer, msg)
            is Message.Intent -> handleIntent(peer, msg)
            is Message.PickColor -> handlePickColor(peer, msg)
            is Message.Emote -> handleEmote(peer, msg)
            is Message.Point -> handlePoint(peer, msg)
            is Message.Claim -> handleClaim(peer, msg)
            is Message.Ping -> send(peer, Message.Pong(msg.t))
            is Message.Pong -> recordRtt(peer, msg.t)
            is Message.ArtWant -> if (peer in remotePeers()) share?.onWant(peer, msg, AvatarShare.moving(players))
            is Message.Art -> share?.onArt(peer, msg)
            is Message.Bye -> onPeerDisconnected(peer)
            else -> Unit // host ignores host->guest messages
        }
    }

    private fun recordRtt(peer: String, sentAt: Long) {
        val now = clock()
        val rtt = now - sentAt
        if (rtt < 0L) return
        rttMsByPeer[peer] = rtt
        rttAtByPeer[peer] = now
    }

    // ---- internals -----------------------------------------------------------

    private fun handleHello(peer: String, hello: Message.Hello) {
        if (hello.protocol != Krida.PROTOCOL_VERSION) return reject(peer, RejectReason.VERSION)

        // Rejoin with a token we issued earlier.
        val rejoin = hello.rejoinToken?.let { t -> seats.indexOfFirst { it.token == t && it.peer != null } }
        if (rejoin != null && rejoin >= 0) {
            // No time limit: a seat only outlives its player in a running game, where the
            // computer may stand in until the player comes back (even after leaving on purpose).
            val seat = seats[rejoin]
            seat.peer = peer
            seat.connected = true
            seat.bot = null   // takes the seat back from a stand-in bot
            // Refresh the name and avatar the player shows now (profile may have changed).
            seat.name = hello.name.take(24)
            seat.avatar = hello.avatar?.take(AVATAR_MAX)
            seat.cosmetics = hello.cosmetics?.takeUnless { it.isEmpty() }
            send(peer, Message.Welcome(rejoin, roomCode, rules.id, seat.token))
            if (started) broadcastState() else lobbyChanged()
            return
        }

        if (started) return reject(peer, RejectReason.STARTED)
        if (seats.size >= capacity()) return reject(peer, RejectReason.FULL)

        val seat = seat(Seat(
            hello.name.take(24), hello.platform, peer, newToken(),
            invite = hello.invite?.take(64), avatar = hello.avatar?.take(AVATAR_MAX),
            cosmetics = hello.cosmetics?.takeUnless { it.isEmpty() },
        ))
        send(peer, Message.Welcome(seats.lastIndex, roomCode, rules.id, seat.token))
        lobbyChanged()
    }

    private fun handlePickColor(peer: String, pick: Message.PickColor) {
        val s = seats.firstOrNull { it.peer == peer && it.connected } ?: return
        if (!changeColor(s, pick.color)) {
            // Refused: resend the lobby so the guest's picker shows the colour it still has.
            if (!started) send(peer, lobby(seats.indexOf(s)))
        }
    }

    private fun changeColor(s: Seat, color: Int): Boolean {
        if (started || color !in 0 until colorCount) return false
        val holder = seats.firstOrNull { it !== s && it.color == color }
        if (holder != null && holder.bot == null) return false
        if (s.color == color) return true
        if (holder != null) holder.color = s.color
        s.color = color
        lobbyChanged()
        return true
    }

    /** Adds [s] to the seats with the first free colour (if the game has colours). */
    private fun seat(s: Seat): Seat {
        s.color = (0 until colorCount).firstOrNull { c -> seats.none { it.color == c } } ?: -1
        seats += s
        return s
    }

    private fun newGame(): S =
        colorRules?.initialState(seats.size, seats.map { it.color }, random)
            ?: rules.initialState(seats.size, random)

    private fun handleIntent(peer: String, intent: Message.Intent) {
        val seat = seats.indexOfFirst { it.peer == peer && it.connected }
        if (seat < 0) return send(peer, Message.Invalid(intent.seq, InvalidReason.NOT_SEATED))
        val move = try {
            Codec.json.decodeFromJsonElement(rules.moveSerializer, intent.move)
        } catch (e: Exception) {
            return send(peer, Message.Invalid(intent.seq, InvalidReason.BAD_MOVE))
        }
        val reason = submit(seat, move)
        if (reason != null) send(peer, Message.Invalid(intent.seq, reason))
    }

    private fun handleEmote(peer: String, msg: Message.Emote) {
        val seat = seats.indexOfFirst { it.peer == peer && it.connected }
        if (seat < 0) return
        fanoutEmote(seat, msg.id)
    }

    private fun handlePoint(peer: String, msg: Message.Point) {
        val seat = seats.indexOfFirst { it.peer == peer && it.connected }
        if (seat < 0) return
        fanoutPoint(seat, msg.spot)
    }

    private fun handleClaim(peer: String, msg: Message.Claim) {
        val seat = seats.indexOfFirst { it.peer == peer && it.connected }
        if (seat < 0) return
        fanoutClaim(seat, msg.id, msg.target)
    }

    private fun fanoutEmote(seat: Int, id: String): Boolean {
        if (!started || !Emotes.valid(id)) return false
        val now = clock()
        val last = lastEmoteAt[seat]
        if (last != null && now - last < Emotes.COOLDOWN_MS) return false
        lastEmoteAt[seat] = now
        val bytes = Codec.encode(Message.Emote(id, seat))
        remotePeers().forEach { transport.send(it, bytes) }
        onEmote?.invoke(seat, id)
        return true
    }

    private fun fanoutPoint(seat: Int, spot: Int): Boolean {
        if (!started || !Points.valid(spot)) return false
        val now = clock()
        val last = lastPointAt[seat]
        if (last != null && now - last < Points.COOLDOWN_MS) return false
        lastPointAt[seat] = now
        val bytes = Codec.encode(Message.Point(spot, seat))
        remotePeers().forEach { transport.send(it, bytes) }
        onPoint?.invoke(seat, spot)
        return true
    }

    private fun fanoutClaim(seat: Int, id: String, target: Int?): Boolean {
        if (!started || !claims.valid(id)) return false
        val need = claims.needsTarget(id)
        val resolved = when {
            need -> {
                val t = target ?: return false
                if (t !in seats.indices || t == seat) return false
                t
            }
            else -> null
        }
        val now = clock()
        val last = lastClaimAt[seat]
        if (last != null && now - last < WerewolfClaims.COOLDOWN_MS) return false
        lastClaimAt[seat] = now
        val bytes = Codec.encode(Message.Claim(id, seat, resolved))
        remotePeers().forEach { transport.send(it, bytes) }
        onClaim?.invoke(seat, id, resolved)
        return true
    }

    private fun submit(seat: Int, move: M): String? {
        val current = state ?: return InvalidReason.NOT_STARTED
        if (rules.isFinished(current)) return InvalidReason.FINISHED
        if (seat !in rules.actingSeats(current)) return InvalidReason.NOT_YOUR_TURN
        rules.validate(current, seat, move)?.let { return it }
        state = rules.apply(current, seat, move, random)
        lastSeat = seat
        lastMove = move
        seq++
        broadcastState()
        return null
    }

    @Suppress("UNCHECKED_CAST")
    private fun broadcastState() {
        val s = state ?: return
        val privateRules = rules as? PrivateStateRules<S, M>
        val actor = lastSeat
        val move = lastMove
        seats.forEachIndexed { i, seat ->
            val peer = seat.peer
            if (peer == null || !seat.connected) return@forEachIndexed
            val view = privateRules?.viewFor(s, i) ?: s
            val last = if (move != null && actor != null) {
                val shown = privateRules?.viewMove(move, actor, i) ?: move.takeIf { privateRules == null }
                shown?.let { m ->
                    LastMove(actor, Codec.json.encodeToJsonElement(rules.moveSerializer, m))
                }
            } else null
            send(
                peer,
                Message.State(
                    seq = seq,
                    // From the guest's own view: the full state could name a hidden actor.
                    turn = rules.currentTurn(view),
                    finished = rules.isFinished(s),
                    state = Codec.json.encodeToJsonElement(rules.stateSerializer, view),
                    players = players,
                    last = last,
                ),
            )
        }
        onPlayersChanged?.invoke(players)
        onStateChanged?.invoke(s)
    }

    private fun lobby(you: Int) = Message.Lobby(
        players, you = you, capacity = capacity(), options = options(),
        ranked = ranked && seats.none { it.bot != null },
    )

    private fun lobbyChanged() {
        val list = players
        seats.forEachIndexed { i, s ->
            val peer = s.peer
            if (peer != null && s.connected) send(peer, lobby(i))
        }
        onPlayersChanged?.invoke(list)
    }

    private fun reject(peer: String, reason: String) {
        send(peer, Message.Reject(reason))
        transport.disconnect(peer)
    }

    private fun remotePeers(): List<String> = seats.filter { it.connected }.mapNotNull { it.peer }

    private fun send(peer: String, message: Message) = transport.send(peer, Codec.encode(message))

    private fun options() = (rules as? LobbyOptionRules)?.lobbyOptions

    private fun capacity(): Int = minOf(rules.maxPlayers, Krida.MAX_PLAYERS, maxSeats.coerceAtLeast(rules.minPlayers))

    private fun newToken(): String =
        buildString { repeat(16) { append("0123456789abcdef"[random.nextInt(16)]) } }

    companion object {
        /** Caps a Google picture URL or mix string on the wire. */
        private const val AVATAR_MAX = 256

        fun defaultClock(): () -> Long {
            val start = TimeSource.Monotonic.markNow()
            return { start.elapsedNow().inWholeMilliseconds }
        }
    }
}
