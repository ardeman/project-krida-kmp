import Foundation
import Shared
import UIKit

/// A room over BLE or LAN ("Nearby" on the play card) or through the online relay ("Online"),
/// from hosting or joining until the game starts. Then a game table (`congklak`, `ludo`, `gaple`…) takes over the session and that game's screen shows it.
/// A guest joins by code and learns the game from the host's Welcome. Same as Android.
@MainActor
final class NearbyRoom: ObservableObject {
    enum Game { case congklak, ularTangga, ludo, perangKapal, gaple, werewolf, penyusup, balok, kata, urut }
    /// Where the room stands; a guest goes searching → connecting → lobby, or stops at a
    /// failure. offline: the relay couldn't be reached (online only, host or guest).
    enum Stage { case searching, connecting, lobby, full, started, version, notFound, lost, unknownGame, refused, offline }

    let code: String
    let isHost: Bool
    /// Through the relay rather than over Bluetooth or Wi‑Fi.
    let online: Bool
    /// Nearby over Wi‑Fi/hotspot instead of BLE; ignored when `online`.
    /// Over Wi‑Fi. A guest that finds the host on the other radio switches (`EitherTransport`).
    @Published private(set) var lan: Bool
    /// Online and discoverable by matchmaking (host only).
    let publicRoom: Bool
    /// People only, with a rating at the end. A guest learns this from the lobby.
    var ranked: Bool
    /// Lobby size the online host chose; nil uses the game's maximum.
    private let hostSeats: Int?
    /// The room's game id (`GameRules.id`); nil for a guest until the host welcomes it.
    @Published private(set) var game: String?
    @Published private(set) var players: [PlayerInfo] = []
    @Published private(set) var maxPlayers = 2
    @Published private(set) var canStart = false
    @Published private(set) var stage: Stage
    /// This device's seat: 0 for the host, the host's choice for a guest (nil until then).
    @Published private(set) var mySeat: Int?
    /// The host's rule options, for a guest's lobby; nil from older hosts (and the other game).
    @Published private(set) var congklakOptions: CongklakOptions?
    @Published private(set) var ularOptions: UlarTanggaOptions?
    @Published private(set) var ludoOptions: LudoOptions?
    @Published private(set) var balokOptions: BalokOptions?
    @Published private(set) var perangKapalOptions: PerangKapalOptions?
    @Published private(set) var gapleOptions: GapleOptions?
    @Published private(set) var kataOptions: KataOptions?
    @Published private(set) var urutOptions: UrutOptions?
    /// Pawn colours to pick from in the lobby (ular tangga); 0 when the game has none.
    @Published private(set) var colorCount = 0
    /// The host can fill empty seats with computers (ular tangga and ludo).
    @Published private(set) var canAddBots = false
    @Published private(set) var congklak: CongklakTable?
    @Published private(set) var ular: UlarTanggaTable?
    @Published private(set) var ludo: LudoTable?
    @Published private(set) var perangKapal: PerangKapalTable?
    @Published private(set) var gaple: GapleTable?
    @Published private(set) var werewolf: WerewolfTable?
    @Published private(set) var penyusup: PenyusupTable?
    @Published private(set) var kata: KataTable?
    @Published private(set) var urut: UrutTable?
    @Published private(set) var balok: BalokTable?

    /// A game table has taken over the session.
    var playing: Bool { congklak != nil || ular != nil || ludo != nil || perangKapal != nil || gaple != nil || werewolf != nil || penyusup != nil || kata != nil || urut != nil || balok != nil }

    /// Ids of the friend invites whose guests hold a seat now (host only).
    @Published private(set) var joinedInvites: [String] = []

    /// The online room's host key, which sending a friend invite needs; nil otherwise.
    var hostKey: String? { (transport as? OnlineHostTransport)?.key }

    /// The host of an online room may invite friends; a quick match fills its own seats.
    var canInvite: Bool { isHost && online && hostKey != nil && quickMatchTarget == 0 }

    private let transport: Transport
    private var begin: (() -> Void)?
    private var guest: AnyObject?
    private var guestLeave: (() -> Void)?
    private var join: GuestJoin?
    private var pickColorAction: ((Int) -> Void)?
    private var addBotAction: ((String) -> Void)?
    private var removeBotAction: ((Int) -> Void)?
    private var notFoundTask: Task<Void, Never>?
    private var avatarTask: Task<Void, Never>?
    /// What the host chose, for `retry`.
    private var hostGame: Game?

    /// A guest that hasn't reached the host by then gives up; online may be unreachable.
    private static let notFoundSeconds = 20
    /// A nearby guest also searches on the radio it did not pick after this long.
    private static let otherRadioSeconds = 3

    var failed: Bool { ![.searching, .connecting, .lobby].contains(stage) }

    private init(code: String, isHost: Bool, online: Bool, lan: Bool = false, transport: Transport, publicRoom: Bool = false, ranked: Bool = false, hostSeats: Int? = nil) {
        self.code = code
        self.isHost = isHost
        self.online = online
        self.lan = lan
        self.transport = transport
        self.publicRoom = publicRoom
        self.ranked = ranked
        self.hostSeats = hostSeats
        stage = isHost ? .lobby : .searching
        mySeat = isHost ? 0 : nil
    }

    private var quickMatchTarget = 0
    private var quickMatchExpectedHumans = 0
    private var quickMatchHumans = 0
    private var quickMatchBots = 0

    func configureQuickMatch(humans: Int, bots: Int) {
        quickMatchTarget = humans + bots
        quickMatchExpectedHumans = humans
        quickMatchHumans = humans
        quickMatchBots = bots
        canAddBots = false
        canStart = false
        fillQuickMatchSeats()
    }

    private func fillQuickMatchSeats() {
        guard quickMatchHumans > 0, players.filter({ !$0.bot }).count >= quickMatchHumans else { return }
        let missing = quickMatchBots - players.filter({ $0.bot }).count
        // Adding a bot synchronously calls onPlayersChanged again.
        quickMatchHumans = 0
        for _ in 0..<max(0, missing) {
            addBotAction?(ComputerNames.next(avoiding: players.map(\.name)))
        }
    }

    func start() {
        guard canStart else { return }
        RankedRoom.shared.arm(code: code, ranked: online && ranked && !players.contains { $0.bot })
        (transport as? OnlineHostTransport)?.updateLobby(bots: players.filter { $0.bot }.count, started: true)
        begin?()
    }

    /// Asks for pawn colour `color`: the host takes it at once, a guest asks the host.
    func pickColor(_ color: Int) { pickColorAction?(color) }

    /// Seats a computer called `name` in the next empty seat (host, ular tangga).
    func addBot(name: String) { if quickMatchTarget == 0 { addBotAction?(name) } }

    func removeBot(seat: Int) { if quickMatchTarget == 0 { removeBotAction?(seat) } }

    func leave() {
        RankedRoom.shared.clear()
        CupMatchRoom.shared.clear()
        notFoundTask?.cancel()
        avatarTask?.cancel()
        // A guest leaving the lobby gives up its seat; leaving a running game (the tables
        // handle that) or a search keeps it to come back to. Same as Android.
        if !isHost, !playing, stage == .lobby { LastRoom.shared.clear(code) }
        if let congklak { congklak.leave() }
        else if let ular { ular.leave() }
        else if let ludo { ludo.leave() }
        else if let perangKapal { perangKapal.leave() }
        else if let gaple { gaple.leave() }
        else if let werewolf { werewolf.leave() }
        else if let penyusup { penyusup.leave() }
        else if let kata { kata.leave() }
        else if let urut { urut.leave() }
        else if let balok { balok.leave() }
        else if let guestLeave { guestLeave() }
        else if let join { join.leave() }
        else { transport.close() }
    }

    /// Leaves and opens the same kind of room again: a new one for a host, the same code for a guest.
    func retry() -> NearbyRoom {
        leave()
        if isHost, let hostGame { return Self.host(game: hostGame, online: online, lan: lan, publicRoom: publicRoom, ranked: ranked, seats: hostSeats) }
        return Self.join(code: code, online: online, lan: lan)
    }

    private static var seatName: String { Account.shared.seatName(UIDevice.current.name) }
    private static var seatAvatar: String? { Account.shared.seatAvatar() }

    private func hostSession<S: AnyObject, M: AnyObject>(_ rules: any GameRules, transport: Transport) -> HostSession<S, M> {
        game = rules.id
        maxPlayers = hostSeats ?? Int(rules.maxPlayers)
        let session = HostSession<S, M>(rules: rules, transport: transport, roomCode: code, maxSeats: Int32(maxPlayers))
        session.ranked = online && ranked
        session.relayed = online
        colorCount = Int(session.colorCount)
        if game == KataSettings.gameId, let rules = rules as? KataRules { kataOptions = rules.options }
        if game == UrutSettings.gameId, let rules = rules as? UrutRules { urutOptions = rules.options }
        session.onPlayersChanged = { [weak self, weak session] list in
            guard let self, let session else { return }
            self.players = list
            self.joinedInvites = session.joinedInvites
            (transport as? OnlineHostTransport)?.updateLobby(bots: list.filter { $0.bot }.count)
            self.fillQuickMatchSeats()
            self.canStart = session.canStart() && (self.quickMatchTarget == 0 ||
                self.players.count == self.quickMatchTarget &&
                self.players.filter { !$0.bot }.count >= self.quickMatchExpectedHumans)
        }
        if !online {
            session.shareAvatars(files: SharedAvatarFiles())
            tickAvatars { [weak session] in session?.tickAvatars() }
        }
        _ = session.addLocalPlayer(
            name: Self.seatName, platform: .ios, avatar: Self.seatAvatar,
            cosmetics: CosmeticsStore.shared.wire()
        )
        pickColorAction = { [weak session] in _ = session?.setColor(seat: 0, color: Int32($0)) }
        return session
    }

    /// Passes on moving avatars while the room waits; during a game the table's pings do it.
    private func tickAvatars(_ tick: @escaping () -> Void) {
        avatarTask?.cancel()
        avatarTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled, let self, !self.playing, !self.failed else { return }
                tick()
            }
        }
    }

    private func guestSession<S: AnyObject, M: AnyObject>(_ rules: any GameRules, join: GuestJoin) -> GuestSession<S, M> {
        game = rules.id
        maxPlayers = Int(rules.maxPlayers)
        colorCount = Int((rules as? SeatColorRules)?.colorCount ?? 0)
        let session = GuestSession<S, M>(rules: rules, join: join)
        session.relayed = online
        session.onLobby = { [weak self, weak session] list in
            guard let self else { return }
            if let session {
                self.maxPlayers = Int(session.lobbyCapacity)
                self.congklakOptions = self.game == CongklakGame.shared.id ? LobbyOptions.shared.congklak(options: session.lobbyOptions) : nil
                self.ularOptions = self.game == UlarTanggaGame.shared.id ? LobbyOptions.shared.ularTangga(options: session.lobbyOptions) : nil
                self.ludoOptions = self.game == LudoGame.shared.id ? LobbyOptions.shared.ludo(options: session.lobbyOptions) : nil
                self.balokOptions = self.game == BalokGame.shared.id ? LobbyOptions.shared.balok(options: session.lobbyOptions) : nil
                self.perangKapalOptions = self.game == PerangKapalGame.shared.id ? LobbyOptions.shared.perangKapal(options: session.lobbyOptions) : nil
                self.gapleOptions = self.game == GapleGame.shared.id ? LobbyOptions.shared.gaple(options: session.lobbyOptions) : nil
                self.kataOptions = self.game == KataSettings.gameId ? LobbyOptions.shared.kataBerantai(options: session.lobbyOptions) : nil
                self.urutOptions = self.game == UrutSettings.gameId ? LobbyOptions.shared.urutAngka(options: session.lobbyOptions) : nil
            }
            self.players = list
            self.mySeat = session?.seat.map { $0.intValue }
            self.ranked = session?.lobbyRanked ?? false
            RankedRoom.shared.arm(code: self.code, ranked: self.online && self.ranked && !list.contains { $0.bot })
            self.stage = .lobby
        }
        if !online {
            session.shareAvatars(files: SharedAvatarFiles())
            tickAvatars { [weak session] in session?.tickAvatars() }
        }
        session.onRejected = { [weak self] in self?.rejected($0) }
        // Online retries within grace; relayClosed ends the lobby. Nearby/LAN still use lost().
        session.onDisconnected = online ? nil : { [weak self] in self?.lost() }
        pickColorAction = { [weak session] in session?.pickColor(color: Int32($0)) }
        guest = session
        guestLeave = { [weak session] in session?.leave() }
        return session
    }

    private func rejected(_ reason: String) {
        notFoundTask?.cancel()
        // STARTED means the room is mid-game; keep the saved seat so Rejoin still works
        // (a join without the token hits this screen — clearing would strand the player).
        if reason != RejectReason.shared.STARTED { LastRoom.shared.clear(code) }
        stage = switch reason {
        case RejectReason.shared.VERSION: .version
        case RejectReason.shared.FULL: .full
        case RejectReason.shared.STARTED: .started
        default: .refused
        }
    }

    /// The relay closed a guest's socket for good; the game's table shows drops once it runs.
    private func relayClosed(_ closeCode: Int) {
        notFoundTask?.cancel()
        if failed || playing { return }
        if closeCode != OnlineTransport.gaveUp { LastRoom.shared.clear(code) }
        stage = switch closeCode {
        case OnlineTransport.noRoom: .notFound
        case OnlineTransport.full: .full
        case OnlineTransport.kicked: .refused
        case OnlineTransport.gaveUp: stage == .searching ? .offline : .lost
        default: .lost
        }
    }

    private func lost() {
        notFoundTask?.cancel()
        if !failed { stage = .lost }
    }

    static func host(game: Game, online: Bool = false, lan: Bool = false, code: String? = nil, onOnlineReady: (() -> Void)? = nil,
                     publicRoom: Bool = false, ranked: Bool = false, seats: Int? = nil, standardRules: Bool = false) -> NearbyRoom {
        let roomCode = code ?? (online ? RoomCode.shared.generateOnline() : RoomCode.shared.generate())
        let gameId = switch game {
        case .ularTangga: UlarTanggaGame.shared.id
        case .ludo: LudoGame.shared.id
        case .perangKapal: PerangKapalGame.shared.id
        case .gaple: GapleGame.shared.id
        case .werewolf: WerewolfGame.shared.id
        case .penyusup: PenyusupSettings.gameId
        case .kata: KataSettings.gameId
        case .urut: UrutSettings.gameId
        case .balok: BalokGame.shared.id
        case .congklak: CongklakGame.shared.id
        }
        let total: Int = switch game {
        case .congklak, .perangKapal: 2
        case .werewolf:
            min(max(seats ?? WerewolfSettings.target, WerewolfSettings.minPlayers), WerewolfSettings.maxPlayers)
        case .penyusup:
            // A quick match says how many play only after the room opens; Bluetooth holds four.
            min(PenyusupSettings.clamp(seats ?? (standardRules ? PenyusupSettings.maxPlayers : PenyusupSettings.target)),
                online || lan ? PenyusupSettings.maxPlayers : PenyusupSettings.maxBluetoothPlayers)
        case .kata:
            min(KataSettings.clamp(seats ?? (standardRules ? KataSettings.maxPlayers : KataSettings.target)),
                online || lan ? KataSettings.maxPlayers : KataSettings.maxBluetoothPlayers)
        case .urut:
            min(UrutSettings.clamp(seats ?? (standardRules ? UrutSettings.maxPlayers : UrutSettings.target)),
                online || lan ? UrutSettings.maxPlayers : UrutSettings.maxBluetoothPlayers)
        default: min(max(seats ?? 4, 2), 4)
        }
        let useLan = lan && !online
        let relay = online ? OnlineHostTransport(code: roomCode, game: gameId, seats: total, publicRoom: publicRoom, ranked: ranked) : nil
        let lanHost = useLan ? LanHostTransport(roomCode: roomCode) : nil
        let ble = (!online && !useLan) ? BleHostTransport(roomCode: roomCode) : nil
        let transport: Transport = (relay as Transport?) ?? (lanHost as Transport?) ?? ble!
        let room = NearbyRoom(code: roomCode, isHost: true, online: online, lan: useLan, transport: transport,
                              publicRoom: online && publicRoom, ranked: online && ranked, hostSeats: online || game == .penyusup || game == .kata || game == .urut ? total : nil)
        room.hostGame = game
        switch game {
        case .congklak:
            let session: HostSession<CongklakState, CongklakMove> = room.hostSession(standardRules ? StandardRules.shared.congklak : CongklakSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.congklak = HostTable(session: session, mySeat: 0, transport: transport)
            }
        case .ularTangga:
            let session: HostSession<UlarTanggaState, UlarTanggaMove> = room.hostSession(standardRules ? StandardRules.shared.ularTangga : UlarTanggaSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.ular = UlarTanggaHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: UlarTanggaBot.shared) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .ludo:
            let session: HostSession<LudoState, LudoMove> = room.hostSession(standardRules ? StandardRules.shared.ludo : LudoSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.ludo = LudoHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: LudoBot(level: .normal)) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .perangKapal:
            let session: HostSession<PerangKapalState, PerangKapalMove> = room.hostSession(
                standardRules ? StandardRules.shared.perangKapal : PerangKapalSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.perangKapal = PerangKapalHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: PerangKapalBot()) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .gaple:
            let session: HostSession<GapleState, GapleMove> = room.hostSession(standardRules ? StandardRules.shared.gaple : GapleSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.gaple = GapleHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: GapleBot(level: .normal)) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .werewolf:
            let session: HostSession<WerewolfState, WerewolfMove> = room.hostSession(StandardRules.shared.werewolf, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.werewolf = WerewolfHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: WerewolfBot(level: .normal)) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .penyusup:
            let session: HostSession<PenyusupState, PenyusupMove> = room.hostSession(StandardRules.shared.penyusup, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.penyusup = PenyusupHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: PenyusupSettings.bot()) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .kata:
            let session: HostSession<KataState, KataMove> = room.hostSession(standardRules ? StandardRules.shared.kataBerantai : KataSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.kata = KataHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: KataSettings.bot()) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .urut:
            let session: HostSession<UrutState, UrutMove> = room.hostSession(standardRules ? StandardRules.shared.urutAngka : UrutSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.urut = UrutHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: UrutSettings.bot()) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        case .balok:
            let session: HostSession<BalokState, BalokMove> = room.hostSession(standardRules ? StandardRules.shared.balok : BalokSettings.rules, transport: transport)
            room.begin = { [weak room] in
                guard let room, session.canStart() else { return }
                session.start()
                room.balok = BalokHostTable(session: session, mySeat: 0, transport: transport)
            }
            room.canAddBots = true
            room.addBotAction = { [weak session] name in _ = session?.addBot(name: name, platform: .ios, bot: BalokBot(level: .normal)) }
            room.removeBotAction = { [weak session] seat in _ = session?.removeBot(seat: Int32(seat)) }
        }
        if let relay {
            // Only before the game: once it runs, the table shows the drop.
            relay.onClosed = { [weak room] _ in
                guard let room, !room.playing else { return }
                room.stage = .offline
            }
            relay.onReady = onOnlineReady
            relay.start()
        }
        lanHost?.start()
        ble?.start()
        return room
    }

    /// `invite`: the id of the friend invite this join answers, so the host sees "Joined".
    /// `lanHost`/`lanPort`: emulator e2e TCP (skip Bonjour), e.g. 127.0.0.1 after adb forward.
    static func join(code: String, online: Bool = false, lan: Bool = false, reservation: String? = nil, invite: String? = nil,
                     lanHost: String? = nil, lanPort: UInt16? = nil) -> NearbyRoom {
        let useLan = lan && !online
        let relay = online ? OnlineGuestTransport(code: code, reservation: reservation) : nil
        // The code does not say which radio the host is on, so a nearby guest tries both.
        let lanGuest = online ? nil : LanGuestTransport(roomCode: code, host: lanHost, port: lanPort)
        let ble = online ? nil : BleGuestTransport(roomCode: code)
        let either: EitherTransport? = if let lanGuest, let ble {
            useLan ? EitherTransport(first: lanGuest, second: ble) : EitherTransport(first: ble, second: lanGuest)
        } else { nil }
        let transport: Transport = (relay as Transport?) ?? either!
        let room = NearbyRoom(code: code, isHost: false, online: online, lan: useLan, transport: transport)
        // Joining a room this device has a seat in asks for that seat back.
        let join = GuestJoin(
            transport: transport, name: seatName, platform: .ios,
            rejoinToken: LastRoom.shared.token(for: code, online: online),
            avatar: seatAvatar,
            cosmetics: CosmeticsStore.shared.wire()
        )
        room.join = join
        join.invite = invite
        join.onConnected = { [weak room] in if room?.stage == .searching { room?.stage = .connecting } }
        join.onRejected = { [weak room] in room?.rejected($0) }
        // Online sockets retry within the reconnect grace; only onClosed / relayClosed end the lobby.
        join.onDisconnected = online ? nil : { [weak room] in room?.lost() }
        join.onGame = { [weak room] game, token in
            guard let room, let join = room.join else { return }
            // Token comes from Welcome via the callback (don't read join.rejoinToken from Swift).
            LastRoom.shared.save(code: code, online: online, game: game, token: token)
            switch game {
            case CongklakGame.shared.id:
                let s: GuestSession<CongklakState, CongklakMove> = room.guestSession(CongklakGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.congklak == nil else { return }
                    room.congklak = GuestTable(session: s)
                }
                s.replay()
            case UlarTanggaGame.shared.id:
                let s: GuestSession<UlarTanggaState, UlarTanggaMove> = room.guestSession(UlarTanggaGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.ular == nil else { return }
                    room.ular = UlarTanggaGuestTable(session: s)
                }
                s.replay()
            case LudoGame.shared.id:
                let s: GuestSession<LudoState, LudoMove> = room.guestSession(LudoGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.ludo == nil else { return }
                    room.ludo = LudoGuestTable(session: s)
                }
                s.replay()
            case PerangKapalGame.shared.id:
                let s: GuestSession<PerangKapalState, PerangKapalMove> = room.guestSession(PerangKapalGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.perangKapal == nil else { return }
                    room.perangKapal = PerangKapalGuestTable(session: s)
                }
                s.replay()
            case GapleGame.shared.id:
                let s: GuestSession<GapleState, GapleMove> = room.guestSession(GapleGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.gaple == nil else { return }
                    room.gaple = GapleGuestTable(session: s)
                }
                s.replay()
            case WerewolfGame.shared.id:
                let s: GuestSession<WerewolfState, WerewolfMove> = room.guestSession(WerewolfGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.werewolf == nil else { return }
                    room.werewolf = WerewolfGuestTable(session: s)
                }
                s.replay()
            case PenyusupSettings.gameId:
                let s: GuestSession<PenyusupState, PenyusupMove> = room.guestSession(StandardRules.shared.penyusup, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.penyusup == nil else { return }
                    room.penyusup = PenyusupGuestTable(session: s)
                }
                s.replay()
            case KataSettings.gameId:
                let s: GuestSession<KataState, KataMove> = room.guestSession(StandardRules.shared.kataBerantai, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.kata == nil else { return }
                    room.kata = KataGuestTable(session: s)
                }
                s.replay()
            case UrutSettings.gameId:
                let s: GuestSession<UrutState, UrutMove> = room.guestSession(StandardRules.shared.urutAngka, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.urut == nil else { return }
                    room.urut = UrutGuestTable(session: s)
                }
                s.replay()
            case BalokGame.shared.id:
                let s: GuestSession<BalokState, BalokMove> = room.guestSession(BalokGame.shared, join: join)
                s.onState = { [weak room, weak s] _ in
                    guard let room, let s, room.balok == nil else { return }
                    room.balok = BalokGuestTable(session: s)
                }
                s.replay()
            default:
                room.stage = .unknownGame
            }
        }
        room.notFoundTask = Task { [weak room] in
            try? await Task.sleep(for: .seconds(notFoundSeconds))
            guard !Task.isCancelled, let room, room.stage == .searching else { return }
            // Only the relay's noRoom response proves an online room is missing.
            room.stage = room.online ? .offline : .notFound
            room.leave()
        }
        if let relay {
            relay.onClosed = { [weak room] in room?.relayClosed($0) }
            relay.start()
        }
        if let either, let lanGuest, let ble {
            either.onChosen = { [weak room] radio in room?.lan = radio is LanGuestTransport }
            // The picked radio first: the other one may ask for a permission nobody needs.
            if useLan { lanGuest.start() } else { ble.start() }
            Task { [weak room] in
                try? await Task.sleep(for: .seconds(otherRadioSeconds))
                guard either.searching, room?.stage == .searching else { return }
                if useLan { ble.start() } else { lanGuest.start() }
            }
        }
        return room
    }
}
