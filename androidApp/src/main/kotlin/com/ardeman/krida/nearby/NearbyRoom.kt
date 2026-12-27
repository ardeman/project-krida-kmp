package com.ardeman.krida.nearby

import android.content.Context
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.ble.BleGuestTransport
import com.ardeman.krida.ble.BleHostTransport
import com.ardeman.krida.lan.LanGuestTransport
import com.ardeman.krida.lan.LanHostTransport
import com.ardeman.krida.congklak.CongklakSettings
import com.ardeman.krida.congklak.CongklakTable
import com.ardeman.krida.congklak.GuestTable
import com.ardeman.krida.congklak.HostTable
import com.ardeman.krida.balok.BalokGuestTable
import com.ardeman.krida.balok.BalokHostTable
import com.ardeman.krida.balok.BalokSettings
import com.ardeman.krida.balok.BalokTable
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.GapleBot
import com.ardeman.krida.core.games.GapleGame
import com.ardeman.krida.core.games.LudoBot
import com.ardeman.krida.core.games.LudoGame
import com.ardeman.krida.core.games.PerangKapalBot
import com.ardeman.krida.core.games.PerangKapalGame
import com.ardeman.krida.gaple.GapleGuestTable
import com.ardeman.krida.gaple.GapleHostTable
import com.ardeman.krida.gaple.GapleSettings
import com.ardeman.krida.gaple.GapleTable
import com.ardeman.krida.ludo.LudoGuestTable
import com.ardeman.krida.ludo.LudoHostTable
import com.ardeman.krida.ludo.LudoSettings
import com.ardeman.krida.ludo.LudoTable
import com.ardeman.krida.perangkapal.PerangKapalGuestTable
import com.ardeman.krida.perangkapal.PerangKapalHostTable
import com.ardeman.krida.perangkapal.PerangKapalSettings
import com.ardeman.krida.perangkapal.PerangKapalTable
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.games.UlarTanggaBot
import com.ardeman.krida.core.games.UlarTanggaGame
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.protocol.RejectReason
import com.ardeman.krida.account.EmojiMotion
import com.ardeman.krida.core.session.AvatarFiles
import com.ardeman.krida.core.session.BotNames
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.GuestJoin
import com.ardeman.krida.core.session.GuestSession
import kotlinx.serialization.json.JsonElement
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.session.LobbyOptionRules
import com.ardeman.krida.core.session.RoomCode
import com.ardeman.krida.core.session.SavedRoom
import com.ardeman.krida.core.session.SeatColorRules
import com.ardeman.krida.core.transport.EitherTransport
import com.ardeman.krida.core.transport.Transport
import com.ardeman.krida.online.OnlineGuestTransport
import com.ardeman.krida.online.OnlineHostTransport
import com.ardeman.krida.online.OnlineTransport
import com.ardeman.krida.ulartangga.UlarTanggaGuestTable
import com.ardeman.krida.ulartangga.UlarTanggaHostTable
import com.ardeman.krida.ulartangga.UlarTanggaSettings
import com.ardeman.krida.ulartangga.UlarTanggaTable
import com.ardeman.krida.urut.UrutGuestTable
import com.ardeman.krida.urut.UrutHostTable
import com.ardeman.krida.urut.UrutSettings
import com.ardeman.krida.urut.UrutTable
import com.ardeman.krida.kata.KataGuestTable
import com.ardeman.krida.kata.KataHostTable
import com.ardeman.krida.kata.KataSettings
import com.ardeman.krida.kata.KataTable
import com.ardeman.krida.penyusup.PenyusupGuestTable
import com.ardeman.krida.penyusup.PenyusupHostTable
import com.ardeman.krida.penyusup.PenyusupSettings
import com.ardeman.krida.penyusup.PenyusupTable
import com.ardeman.krida.core.games.WerewolfBot
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.werewolf.WerewolfGuestTable
import com.ardeman.krida.werewolf.WerewolfHostTable
import com.ardeman.krida.werewolf.WerewolfSettings
import com.ardeman.krida.werewolf.WerewolfTable

/**
 * A room over BLE or LAN ("Nearby") or through the online relay ("Online"), from hosting or
 * joining until the game starts. Then a game table ([congklak], [ludo], [gaple]…) takes over the session and
 * that game's screen shows it. A guest joins by code and learns the game from the host's Welcome.
 */
class NearbyRoom private constructor(
    val code: String,
    val isHost: Boolean,
    /** Through the relay rather than over Bluetooth or Wi‑Fi. */
    val online: Boolean,
    /** Nearby over Wi‑Fi/hotspot instead of BLE; ignored when [online]. */
    lan: Boolean = false,
    private val transport: Transport,
    val publicRoom: Boolean = false,
    rankedRoom: Boolean = false,
    private val hostSeats: Int? = null,
) {
    /** Over Wi‑Fi. A guest that finds the host on the other radio switches ([EitherTransport]). */
    var lan by mutableStateOf(lan)
        private set

    /** Online room the host marked Ranked. Guests learn it from the lobby. */
    var ranked by mutableStateOf(rankedRoom)
    /**
     * Where the room stands; a guest goes SEARCHING → CONNECTING → LOBBY, or stops at a
     * failure. OFFLINE: the relay couldn't be reached (online only, host or guest).
     */
    enum class Stage { SEARCHING, CONNECTING, LOBBY, FULL, STARTED, VERSION, NOT_FOUND, LOST, UNKNOWN_GAME, REFUSED, OFFLINE }

    /** The room's game id (`GameRules.id`); null for a guest until the host welcomes it. */
    var game by mutableStateOf<String?>(null)
        private set
    var players by mutableStateOf<List<PlayerInfo>>(emptyList())
        private set
    var maxPlayers by mutableStateOf(2)
        private set
    var canStart by mutableStateOf(false)
        private set
    var stage by mutableStateOf(if (isHost) Stage.LOBBY else Stage.SEARCHING)
        private set

    /** This device's seat: 0 for the host, the host's choice for a guest (null until then). */
    var mySeat by mutableStateOf<Int?>(if (isHost) 0 else null)
        private set

    /** The host's rule options, for a guest's lobby (read with `LobbyOptions`); null from older hosts. */
    var lobbyOptions by mutableStateOf<JsonElement?>(null)
        private set

    /** Pawn colours to pick from in the lobby (ular tangga); 0 when the game has none. */
    var colorCount by mutableStateOf(0)
        private set

    /** The host can fill empty seats with computers (ular tangga only). */
    var canAddBots by mutableStateOf(false)
        private set

    var congklak by mutableStateOf<CongklakTable?>(null)
        private set
    var ular by mutableStateOf<UlarTanggaTable?>(null)
        private set
    var ludo by mutableStateOf<LudoTable?>(null)
        private set
    var perangKapal by mutableStateOf<PerangKapalTable?>(null)
        private set
    var gaple by mutableStateOf<GapleTable?>(null)
        private set
    var werewolf by mutableStateOf<WerewolfTable?>(null)
    var kata by mutableStateOf<KataTable?>(null)
        private set
    var urut by mutableStateOf<UrutTable?>(null)
        private set
    var penyusup by mutableStateOf<PenyusupTable?>(null)
        private set
    var balok by mutableStateOf<BalokTable?>(null)
        private set

    /** A game table has taken over the session. */
    private val playing: Boolean get() = congklak != null || ular != null || ludo != null || perangKapal != null || gaple != null || werewolf != null || penyusup != null || kata != null || urut != null || balok != null

    /** Ids of the friend invites whose guests hold a seat now (host only). */
    var joinedInvites by mutableStateOf<List<String>>(emptyList())
        private set

    /** The online room's host key, which sending a friend invite needs; null otherwise. */
    val hostKey: String? get() = (transport as? OnlineHostTransport)?.key

    /** The host of an online room may invite friends; a quick match fills its own seats. */
    val canInvite: Boolean get() = isHost && online && hostKey != null && quickMatchTarget == 0

    val failed: Boolean get() = stage !in listOf(Stage.SEARCHING, Stage.CONNECTING, Stage.LOBBY)

    /** What the host chose, for [retry]. */
    private var hostGame: Game? = null

    private var begin: (() -> Unit)? = null
    private var guest: GuestSession<*, *>? = null
    private var join: GuestJoin? = null
    private var pickColor: ((Int) -> Unit)? = null
    /** Moving avatars to pass on; null online, where each phone downloads them. */
    private var avatarFiles: AvatarFiles? = null
    private var avatarTick: Runnable? = null
    private var addBot: ((String) -> Unit)? = null
    private var removeBot: ((Int) -> Unit)? = null
    private var quickMatchTarget = 0
    private var quickMatchExpectedHumans = 0
    private var quickMatchHumans = 0
    private var quickMatchBots = 0

    fun configureQuickMatch(humans: Int, bots: Int) {
        quickMatchTarget = humans + bots
        quickMatchExpectedHumans = humans
        canAddBots = false
        canStart = false
        quickMatchHumans = humans
        quickMatchBots = bots
        fillQuickMatchSeats()
    }

    private fun fillQuickMatchSeats() {
        if (quickMatchHumans == 0 || players.count { !it.bot } < quickMatchHumans) return
        val missing = quickMatchBots - players.count { it.bot }
        // Clear before adding: addBot synchronously calls onPlayersChanged again.
        quickMatchHumans = 0
        repeat(missing.coerceAtLeast(0)) {
            addBot?.invoke(BotNames.next(players.map { it.name }))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val notFound = Runnable {
        if (stage == Stage.SEARCHING) {
            // Only the relay's NO_ROOM response proves an online room is missing.
            stage = if (online) Stage.OFFLINE else Stage.NOT_FOUND
            leave()
        }
    }

    fun start() {
        if (canStart) {
            (transport as? OnlineHostTransport)?.updateLobby(players.count { it.bot }, started = true)
            com.ardeman.krida.progress.RankedRoom.arm(code, online && ranked && players.none { it.bot })
            begin?.invoke()
        }
    }

    /** Asks for pawn colour [color]: the host takes it at once, a guest asks the host. */
    fun pickColor(color: Int) {
        pickColor?.invoke(color)
    }

    /** Seats a computer called [name] in the next empty seat (host, ular tangga). */
    fun addBot(name: String) {
        if (quickMatchTarget == 0) addBot?.invoke(name)
    }

    fun removeBot(seat: Int) {
        if (quickMatchTarget == 0) removeBot?.invoke(seat)
    }

    fun leave() {
        com.ardeman.krida.progress.RankedRoom.clear()
        main.removeCallbacks(notFound)
        avatarTick?.let(main::removeCallbacks)
        // A guest leaving the lobby gives up its seat; leaving a running game (the tables
        // handle that) or a search keeps it to come back to.
        if (!isHost && !playing && stage == Stage.LOBBY) LastRoom.clear(code)
        when {
            congklak != null -> congklak?.leave()
            ular != null -> ular?.leave()
            ludo != null -> ludo?.leave()
            perangKapal != null -> perangKapal?.leave()
            gaple != null -> gaple?.leave()
            werewolf != null -> werewolf?.leave()
            penyusup != null -> penyusup?.leave()
            kata != null -> kata?.leave()
            urut != null -> urut?.leave()
            balok != null -> balok?.leave()
            guest != null -> guest?.leave()
            join != null -> join?.leave()
            else -> transport.close()
        }
    }

    /** Leaves and opens the same kind of room again: a new one for a host, the same code for a guest. */
    fun retry(context: Context, name: String, avatar: String? = null): NearbyRoom {
        leave()
        val game = hostGame
        return if (isHost && game != null) {
            host(context, name, game, online, lan = lan, publicRoom = publicRoom, ranked = ranked, seats = hostSeats, avatar = avatar)
        } else {
            join(context, code, name, online, lan = lan, avatar = avatar)
        }
    }

    private fun <S, M> hostSession(rules: GameRules<S, M>, name: String, transport: Transport, avatar: String?): HostSession<S, M> {
        game = rules.id
        maxPlayers = hostSeats ?: rules.maxPlayers
        val session = HostSession(rules, transport, roomCode = code, maxSeats = maxPlayers)
        session.ranked = online && ranked
        session.relayed = online
        colorCount = session.colorCount
        lobbyOptions = (rules as? LobbyOptionRules)?.lobbyOptions
        session.onPlayersChanged = { list ->
            players = list
            joinedInvites = session.joinedInvites
            (transport as? OnlineHostTransport)?.updateLobby(list.count { it.bot })
            fillQuickMatchSeats()
            canStart = session.canStart() && (quickMatchTarget == 0 ||
                players.size == quickMatchTarget && players.count { !it.bot } >= quickMatchExpectedHumans)
        }
        avatarFiles?.let { session.shareAvatars(it); tickAvatars(session::tickAvatars) }
        session.addLocalPlayer(
            name, Platform.ANDROID, avatar,
            com.ardeman.krida.cosmetics.CosmeticsStore.wire(),
        )
        pickColor = { session.setColor(0, it) }
        return session
    }

    /** Passes on moving avatars while the room waits; during a game the table's pings do it. */
    private fun tickAvatars(tick: () -> Unit) {
        avatarTick?.let(main::removeCallbacks)
        avatarTick = object : Runnable {
            override fun run() {
                if (playing || failed) return
                tick()
                main.postDelayed(this, 1_000)
            }
        }.also { main.postDelayed(it, 1_000) }
    }

    private fun <S, M> guestSession(rules: GameRules<S, M>, join: GuestJoin): GuestSession<S, M> {
        game = rules.id
        maxPlayers = rules.maxPlayers
        colorCount = (rules as? SeatColorRules<*>)?.colorCount ?: 0
        val session = GuestSession(rules, join)
        session.relayed = online
        session.onLobby = { list ->
            maxPlayers = session.lobbyCapacity
            lobbyOptions = session.lobbyOptions
            ranked = session.lobbyRanked
            players = list
            mySeat = session.seat
            stage = Stage.LOBBY
            com.ardeman.krida.progress.RankedRoom.arm(code, online && ranked && list.none { it.bot })
        }
        avatarFiles?.let { session.shareAvatars(it); tickAvatars(session::tickAvatars) }
        session.onRejected = ::rejected
        // Online retries within grace; relayClosed ends the lobby. Nearby/LAN still use lost().
        session.onDisconnected = if (online) null else ::lost
        pickColor = session::pickColor
        guest = session
        return session
    }

    private fun rejected(reason: String) {
        main.removeCallbacks(notFound)
        // STARTED means the room is mid-game; keep the saved seat so Rejoin still works
        // (a join without the token hits this screen — clearing would strand the player).
        if (reason != RejectReason.STARTED) LastRoom.clear(code)
        stage = when (reason) {
            RejectReason.VERSION -> Stage.VERSION
            RejectReason.FULL -> Stage.FULL
            RejectReason.STARTED -> Stage.STARTED
            else -> Stage.REFUSED
        }
    }

    /** The relay closed a guest's socket for good; the game's table shows drops once it runs. */
    private fun relayClosed(closeCode: Int) {
        main.removeCallbacks(notFound)
        if (failed || playing) return // table owns the drop once the game runs
        if (closeCode != OnlineTransport.GAVE_UP) LastRoom.clear(code)
        stage = when (closeCode) {
            OnlineTransport.NO_ROOM -> Stage.NOT_FOUND
            OnlineTransport.FULL -> Stage.FULL
            OnlineTransport.KICKED -> Stage.REFUSED
            OnlineTransport.GAVE_UP -> if (stage == Stage.SEARCHING) Stage.OFFLINE else Stage.LOST
            else -> Stage.LOST
        }
    }

    private fun lost() {
        main.removeCallbacks(notFound)
        if (!failed) stage = Stage.LOST
    }

    enum class Game { CONGKLAK, ULAR_TANGGA, LUDO, PERANG_KAPAL, GAPLE, WEREWOLF, PENYUSUP, BALOK, KATA, URUT }

    companion object {
        /** A guest that hasn't reached the host by then gives up; online may be unreachable. */
        private const val NOT_FOUND_MS = 20_000L
        /** A nearby guest also searches on the radio it did not pick after this long. */
        private const val OTHER_RADIO_MS = 3_000L

        private fun bluetoothAllowed(context: Context): Boolean {
            val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            return needed.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }

        fun host(context: Context, name: String, game: Game, online: Boolean = false, lan: Boolean = false, code: String? = null, onOnlineReady: (() -> Unit)? = null, publicRoom: Boolean = false, ranked: Boolean = false, seats: Int? = null, standardRules: Boolean = false, avatar: String? = null): NearbyRoom {
            val roomCode = code ?: if (online) RoomCode.generateOnline() else RoomCode.generate()
            val gameId = when (game) {
                Game.ULAR_TANGGA -> UlarTanggaGame.id
                Game.LUDO -> LudoGame.id
                Game.PERANG_KAPAL -> PerangKapalGame.id
                Game.GAPLE -> GapleGame.id
                Game.WEREWOLF -> WerewolfGame.id
                Game.PENYUSUP -> StandardRules.penyusup.id
                Game.KATA -> StandardRules.kataBerantai.id
                Game.URUT -> StandardRules.urutAngka.id
                Game.BALOK -> BalokGame.id
                Game.CONGKLAK -> CongklakGame.id
            }
            val total = when (game) {
                Game.CONGKLAK, Game.PERANG_KAPAL -> 2
                Game.WEREWOLF -> seats?.coerceIn(WerewolfGame.minPlayers, WerewolfGame.maxPlayers) ?: WerewolfSettings.targetSeats
                // A quick match says how many play only after the room opens.
                Game.PENYUSUP -> (seats ?: if (standardRules) PenyusupSettings.MAX_SEATS else PenyusupSettings.targetSeats)
                    .coerceIn(PenyusupSettings.MIN_SEATS, if (online || lan) PenyusupSettings.MAX_SEATS else PenyusupSettings.MAX_BLUETOOTH_SEATS)
                Game.KATA -> (seats ?: if (standardRules) KataSettings.MAX_SEATS else KataSettings.targetSeats)
                    .coerceIn(KataSettings.MIN_SEATS, if (online || lan) KataSettings.MAX_SEATS else KataSettings.MAX_BLUETOOTH_SEATS)
                Game.URUT -> (seats ?: if (standardRules) UrutSettings.MAX_SEATS else UrutSettings.roomSeats)
                    .coerceIn(UrutSettings.MIN_SEATS, if (online || lan) UrutSettings.MAX_SEATS else UrutSettings.MAX_BLUETOOTH_SEATS)
                else -> seats?.coerceIn(2, 4) ?: 4
            }
            val useLan = lan && !online
            val transport: Transport = when {
                online -> OnlineHostTransport(roomCode, game = gameId, seats = total, publicRoom = publicRoom, ranked = ranked)
                useLan -> LanHostTransport(context, roomCode)
                else -> BleHostTransport(context, roomCode)
            }
            val room = NearbyRoom(roomCode, isHost = true, online = online, lan = useLan, transport = transport, publicRoom = online && publicRoom, rankedRoom = online && ranked, hostSeats = if (online || game == Game.PENYUSUP || game == Game.KATA || game == Game.URUT) total else null)
            if (!online) room.avatarFiles = EmojiMotion.sharing(context.applicationContext.cacheDir)
            room.hostGame = game
            when (game) {
                Game.CONGKLAK -> {
                    val session = room.hostSession(if (standardRules) StandardRules.congklak else CongklakSettings.rules, name, transport, avatar)
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.congklak = HostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.ULAR_TANGGA -> {
                    val session = room.hostSession(if (standardRules) StandardRules.ularTangga else UlarTanggaSettings.rules, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, UlarTanggaBot) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.ular = UlarTanggaHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.LUDO -> {
                    val session = room.hostSession(if (standardRules) StandardRules.ludo else LudoSettings.rules, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, LudoBot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.ludo = LudoHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.PERANG_KAPAL -> {
                    val session = room.hostSession(
                        if (standardRules) StandardRules.perangKapal else PerangKapalSettings.rules,
                        name, transport, avatar,
                    )
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, PerangKapalBot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.perangKapal = PerangKapalHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.GAPLE -> {
                    val session = room.hostSession(if (standardRules) StandardRules.gaple else GapleSettings.rules, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, GapleBot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.gaple = GapleHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.WEREWOLF -> {
                    val session = room.hostSession(WerewolfGame, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, WerewolfSettings.bot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.werewolf = WerewolfHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.PENYUSUP -> {
                    val session = room.hostSession(StandardRules.penyusup, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, PenyusupSettings.bot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.penyusup = PenyusupHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.KATA -> {
                    val session = room.hostSession(if (standardRules) StandardRules.kataBerantai else KataSettings.rules, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, KataSettings.bot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.kata = KataHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.URUT -> {
                    val session = room.hostSession(if (standardRules) StandardRules.urutAngka else UrutSettings.rules, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, UrutSettings.bot()) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.urut = UrutHostTable(session, mySeat = 0, transport = transport)
                        }
                    }
                }
                Game.BALOK -> {
                    val session = room.hostSession(if (standardRules) StandardRules.balok else BalokSettings.rules, name, transport, avatar)
                    room.canAddBots = true
                    room.addBot = { botName -> session.addBot(botName, Platform.ANDROID, BalokBot(BalokBot.Level.NORMAL)) }
                    room.removeBot = { seat -> session.removeBot(seat) }
                    room.begin = {
                        if (session.canStart()) {
                            session.start()
                            room.balok = BalokHostTable(session, mySeat = 0, transport = transport, seatColors = emptyList())
                        }
                    }
                }
            }
            when (transport) {
                is BleHostTransport -> transport.start()
                is LanHostTransport -> transport.start()
                is OnlineHostTransport -> {
                    // Only before the game: once it runs, the table shows the drop.
                    transport.onReady = onOnlineReady
                    transport.onClosed = {
                        if (!room.playing) {
                            room.stage = Stage.OFFLINE
                        }
                    }
                    transport.start()
                }
            }
            return room
        }

        /** [invite]: the id of the friend invite this join answers, so the host sees "Joined". */
        fun join(
            context: Context,
            code: String,
            name: String,
            online: Boolean = false,
            lan: Boolean = false,
            reservation: String? = null,
            invite: String? = null,
            avatar: String? = null,
            /** Emulator e2e: TCP host (e.g. 10.0.2.2) when NSD is unavailable. */
            lanHost: String? = null,
            lanPort: Int = 0,
        ): NearbyRoom {
            val useLan = lan && !online
            var wifi: LanGuestTransport? = null
            var ble: BleGuestTransport? = null
            val transport: Transport = when {
                online -> OnlineGuestTransport(code, reservation)
                // The code does not say which radio the host is on, so a nearby guest tries both.
                useLan -> EitherTransport(LanGuestTransport(context, code, lanHost, lanPort).also { wifi = it }, BleGuestTransport(context, code).also { ble = it })
                else -> EitherTransport(BleGuestTransport(context, code).also { ble = it }, LanGuestTransport(context, code, lanHost, lanPort).also { wifi = it })
            }
            val room = NearbyRoom(code, isHost = false, online = online, lan = useLan, transport = transport)
            if (!online) room.avatarFiles = EmojiMotion.sharing(context.applicationContext.cacheDir)
            // Joining a room this device has a seat in asks for that seat back.
            val join = GuestJoin(
                transport, name, Platform.ANDROID, LastRoom.tokenFor(code, online), avatar,
                com.ardeman.krida.cosmetics.CosmeticsStore.wire(),
            )
            room.join = join
            join.invite = invite
            join.onConnected = { if (room.stage == Stage.SEARCHING) room.stage = Stage.CONNECTING }
            join.onRejected = room::rejected
            // Online sockets retry within the reconnect grace; only onClosed / relayClosed end the lobby.
            join.onDisconnected = if (online) null else room::lost
            join.onGame = { game, token ->
                LastRoom.save(SavedRoom(code, online, game, token, System.currentTimeMillis()))
                when (game) {
                    CongklakGame.id -> room.guestSession(CongklakGame, join).also { s ->
                        s.onState = { _ -> room.congklak = GuestTable(s) }
                        s.replay()
                    }
                    UlarTanggaGame.id -> room.guestSession(UlarTanggaGame, join).also { s ->
                        s.onState = { _ -> room.ular = UlarTanggaGuestTable(s) }
                        s.replay()
                    }
                    LudoGame.id -> room.guestSession(LudoGame, join).also { s ->
                        s.onState = { _ -> room.ludo = LudoGuestTable(s) }
                        s.replay()
                    }
                    PerangKapalGame.id -> room.guestSession(PerangKapalGame, join).also { s ->
                        s.onState = { _ -> room.perangKapal = PerangKapalGuestTable(s) }
                        s.replay()
                    }
                    GapleGame.id -> room.guestSession(GapleGame, join).also { s ->
                        s.onState = { _ -> room.gaple = GapleGuestTable(s) }
                        s.replay()
                    }
                    WerewolfGame.id -> room.guestSession(WerewolfGame, join).also { s ->
                        s.onState = { _ -> room.werewolf = WerewolfGuestTable(s) }
                        s.replay()
                    }
                    StandardRules.penyusup.id -> room.guestSession(StandardRules.penyusup, join).also { s ->
                        s.onState = { _ -> room.penyusup = PenyusupGuestTable(s) }
                        s.replay()
                    }
                    StandardRules.kataBerantai.id -> room.guestSession(StandardRules.kataBerantai, join).also { s ->
                        s.onState = { _ -> room.kata = KataGuestTable(s) }
                        s.replay()
                    }
                    StandardRules.urutAngka.id -> room.guestSession(StandardRules.urutAngka, join).also { s ->
                        s.onState = { _ -> room.urut = UrutGuestTable(s) }
                        s.replay()
                    }
                    BalokGame.id -> room.guestSession(BalokGame, join).also { s ->
                        s.onState = { _ -> room.balok = BalokGuestTable(s) }
                        s.replay()
                    }
                    else -> room.stage = Stage.UNKNOWN_GAME
                }
            }
            room.main.postDelayed(room.notFound, NOT_FOUND_MS)
            when (transport) {
                is EitherTransport -> {
                    transport.onChosen = { radio -> room.lan = radio is LanGuestTransport }
                    if (useLan) wifi?.start() else ble?.start()
                    room.main.postDelayed({
                        if (transport.searching && room.stage == Stage.SEARCHING) {
                            // Bluetooth only when it is already allowed: no permission question mid-search.
                            if (!useLan) wifi?.start() else if (bluetoothAllowed(context)) ble?.start()
                        }
                    }, OTHER_RADIO_MS)
                }
                is OnlineGuestTransport -> {
                    transport.onClosed = { closeCode -> room.relayClosed(closeCode) }
                    transport.start()
                }
            }
            return room
        }
    }
}
