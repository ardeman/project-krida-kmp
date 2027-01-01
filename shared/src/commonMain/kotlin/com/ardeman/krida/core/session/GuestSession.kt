package com.ardeman.krida.core.session

import com.ardeman.krida.core.protocol.ClaimCatalog
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.core.protocol.Emotes
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.Points
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.protocol.WerewolfClaims
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.core.transport.TransportListener
import kotlinx.serialization.json.JsonElement

/**
 * A remote player's view of a room. Sends intents, renders whatever the host says.
 * Says Hello automatically when the transport reports the host connected.
 */
class GuestSession<S, M>(
    private val rules: GameRules<S, M>,
    private val transport: Transport,
    private val name: String,
    private val platform: Platform,
    /** Pass the token from a previous Welcome to reclaim the same seat. */
    rejoinToken: String? = null,
    private val avatar: String? = null,
    private val cosmetics: CosmeticsWire? = null,
    private val clock: () -> Long = HostSession.defaultClock(),
) : TransportListener {

    private val claims: ClaimCatalog = (rules as? ClaimRules)?.claims ?: WerewolfClaims

    var seat: Int? = null
        private set
    var roomCode: String? = null
        private set
    var rejoinToken: String? = rejoinToken
        private set
    /** Optional host-selected lobby size; older hosts use the game maximum. */
    var lobbyCapacity: Int = rules.maxPlayers
        private set
    /** The host's rule options from the lobby (read them with `LobbyOptions`); null from older hosts. */
    var lobbyOptions: JsonElement? = null
        private set
    /** True when the host's lobby is a ranked online room. */
    var lobbyRanked: Boolean = false
        private set

    var players: List<PlayerInfo> = emptyList()
        private set
    var state: S? = null
        private set
    var turn: Int = -1
        private set
    var finished: Boolean = false
        private set
    var stateSeq: Int = 0
        private set

    /**
     * Seat and move that produced [state], when it directly follows the previous snapshot
     * (null after a gap, a rejoin, or for the first snapshot). Read in [onState] to animate.
     */
    var lastSeat: Int? = null
        private set
    var lastMove: M? = null
        private set

    private var intentSeq = 0
    /** Last measured RTT to the host (ms), from [pingLinks] / [Message.Pong]. */
    private var hostRttMs: Long? = null
    private var hostRttAt: Long = 0L
    private var hostPingAt: Long? = null

    /** True in an online room: [pingLinks] then spares the relay ([LinkQuality.RELAY_PING_MS]). */
    var relayed: Boolean = false

    private var share: AvatarShare? = null

    /** Nearby rooms: lets phones here pass on the moving avatars in use ([AvatarShare]). */
    fun shareAvatars(files: AvatarFiles) {
        share = AvatarShare(files, clock) { _, message -> transport.send(null, Codec.encode(message)) }
    }

    /** Once a second while the room waits; [pingLinks] does it during a game. */
    fun tickAvatars() {
        if (seat == null) return
        share?.tick(AvatarShare.moving(players).associateWith { TransportListener.HOST_PEER })
    }

    var onLobby: ((List<PlayerInfo>) -> Unit)? = null
    var onState: ((S) -> Unit)? = null
    /** The player list changed during a game without a move (connected / bot flags). */
    var onPlayers: ((List<PlayerInfo>) -> Unit)? = null
    var onRejected: ((String) -> Unit)? = null
    var onInvalid: ((String) -> Unit)? = null
    var onDisconnected: (() -> Unit)? = null
    /** A preset reaction the host fanned out; [seat] is who sent it. */
    var onEmote: ((seat: Int, id: String) -> Unit)? = null
    /** A board tap the host fanned out; [spot] is the place that game names. */
    var onPoint: ((seat: Int, spot: Int) -> Unit)? = null
    /** A Werewolf claim the host fanned out; [target] is set when the claim needs one. */
    var onClaim: ((seat: Int, id: String, target: Int?) -> Unit)? = null

    private var join: GuestJoin? = null

    /**
     * Takes over a [GuestJoin] once its game is known: the Hello is already sent, and the
     * Welcome and anything after it are replayed here. Set the callbacks, then call [replay].
     */
    constructor(rules: GameRules<S, M>, join: GuestJoin) :
        this(rules, join.transport, join.name, join.platform, null, join.avatar, join.cosmetics) {
        this.join = join
    }

    init {
        transport.setListener(this)
    }

    /** After the [GuestJoin] constructor: delivers the messages the join received so far. */
    fun replay() {
        join?.handOver(this)
        join = null
    }

    /** This player's pawn colour from the latest player list, or null (none yet / no colours). */
    val color: Int? get() = players.firstOrNull { it.seat == seat }?.color

    /**
     * Asks the host for pawn colour [color] while the room waits. The answer is the next
     * lobby: [color] changes if the host agreed, and stays as it was if someone holds it.
     */
    fun pickColor(color: Int) {
        if (seat == null) return
        transport.send(null, Codec.encode(Message.PickColor(color)))
    }

    val isMyTurn: Boolean get() = seat != null && seat == turn && !finished

    /** Returns the intent seq (matches a later Invalid), or null if not seated. */
    fun sendMove(move: M): Int? {
        if (seat == null) return null
        val seq = ++intentSeq
        val json = Codec.json.encodeToJsonElement(rules.moveSerializer, move)
        transport.send(null, Codec.encode(Message.Intent(seq, json)))
        return seq
    }

    fun leave() {
        transport.send(null, Codec.encode(Message.Bye))
        transport.close()
    }

    /** Asks the host to fan out a preset reaction. The answer is [onEmote] for everyone. */
    fun sendEmote(id: String) {
        if (seat == null || !Emotes.valid(id)) return
        transport.send(null, Codec.encode(Message.Emote(id)))
    }

    /** Asks the host to fan out a board tap. The answer is [onPoint] for everyone. */
    fun sendPoint(spot: Int) {
        if (seat == null || !Points.valid(spot)) return
        transport.send(null, Codec.encode(Message.Point(spot)))
    }

    /** Asks the host to fan out a Werewolf claim. The answer is [onClaim] for everyone. */
    fun sendClaim(id: String, target: Int? = null) {
        if (seat == null || !claims.valid(id)) return
        if (claims.needsTarget(id) && target == null) return
        transport.send(null, Codec.encode(Message.Claim(id, target = target)))
    }

    /**
     * Pings the host so [linkBars] can update. The guest app calls this from its second
     * ticker (the session has no timers of its own); online most calls send nothing.
     */
    fun pingLinks() {
        if (seat == null) return
        tickAvatars()
        val t = clock()
        if (!LinkQuality.pingDue(relayed, hostPingAt, t)) return
        hostPingAt = t
        transport.send(null, Codec.encode(Message.Ping(t)))
    }

    /**
     * How many of the four seat-tile link dots to fill for [seat]. This guest only measures
     * the host link, so host-side people ([PlayerInfo.local]) share that sample; own seat,
     * bots and other guests stay at 0.
     */
    fun linkBars(seat: Int): Int {
        val mine = this.seat ?: return 0
        if (seat == mine) return 0
        val p = players.firstOrNull { it.seat == seat } ?: return 0
        if (p.bot || !p.connected || !p.local) return 0
        val rtt = hostRttMs ?: return 0
        if (clock() - hostRttAt > LinkQuality.staleMs(relayed)) return 0
        return LinkQuality.barsFromRttMs(rtt)
    }

    override fun onPeerConnected(peer: String) {
        val hello = Message.Hello(
            Krida.PROTOCOL_VERSION, name, platform, rejoinToken,
            avatar = avatar, cosmetics = cosmetics,
        )
        transport.send(null, Codec.encode(hello))
    }

    override fun onPeerDisconnected(peer: String) {
        hostRttMs = null
        hostRttAt = 0L
        hostPingAt = null
        onDisconnected?.invoke()
    }

    override fun onMessage(peer: String, data: ByteArray) {
        when (val msg = Codec.decode(data) ?: return) {
            is Message.Welcome -> {
                seat = msg.seat
                roomCode = msg.roomCode
                rejoinToken = msg.rejoinToken
            }
            is Message.Lobby -> {
                lobbyCapacity = (msg.capacity ?: rules.maxPlayers).coerceIn(rules.minPlayers, rules.maxPlayers)
                seat = msg.you
                lobbyOptions = msg.options
                lobbyRanked = msg.ranked
                players = msg.players
                onLobby?.invoke(players)
            }
            is Message.State -> {
                if (msg.seq < stateSeq) return // stale
                if (msg.seq == stateSeq) {
                    // Same game state, new player list (someone dropped out, rejoined, or
                    // was handed to the computer).
                    players = msg.players
                    onPlayers?.invoke(players)
                    return
                }
                val decoded = try {
                    Codec.json.decodeFromJsonElement(rules.stateSerializer, msg.state)
                } catch (e: Exception) {
                    return
                }
                val follows = msg.seq == stateSeq + 1
                val last = msg.last?.takeIf { follows }?.let { l ->
                    try {
                        l.seat to Codec.json.decodeFromJsonElement(rules.moveSerializer, l.move)
                    } catch (e: Exception) {
                        null
                    }
                }
                lastSeat = last?.first
                lastMove = last?.second
                stateSeq = msg.seq
                turn = msg.turn
                finished = msg.finished
                players = msg.players
                state = decoded
                onState?.invoke(decoded)
            }
            is Message.Reject -> onRejected?.invoke(msg.reason)
            is Message.Invalid -> onInvalid?.invoke(msg.reason)
            is Message.Emote -> {
                val s = msg.seat ?: return
                if (Emotes.valid(msg.id)) onEmote?.invoke(s, msg.id)
            }
            is Message.Point -> {
                val s = msg.seat ?: return
                if (Points.valid(msg.spot)) onPoint?.invoke(s, msg.spot)
            }
            is Message.Claim -> {
                val s = msg.seat ?: return
                if (claims.valid(msg.id)) onClaim?.invoke(s, msg.id, msg.target)
            }
            // The host only needs this player's own avatar.
            is Message.ArtWant -> share?.onWant(peer, msg, setOfNotNull(AvatarShare.moving(avatar)))
            is Message.Art -> share?.onArt(peer, msg)
            is Message.Ping -> transport.send(null, Codec.encode(Message.Pong(msg.t)))
            is Message.Pong -> {
                val now = clock()
                val rtt = now - msg.t
                if (rtt >= 0L) {
                    hostRttMs = rtt
                    hostRttAt = now
                }
            }
            else -> Unit
        }
    }
}
