import Foundation
import Shared
import SwiftUI

/// Filtering, finish checks and timeouts are the same with spoken clues.
let penyusupRules = PenyusupRules()

/// Penyusup table bridge. The host session keeps full state; this device's UI always gets the
/// view of `mySeat`. Guests receive a filtered state from the host. Same as Android's
/// `PenyusupTable`.
@MainActor
class PenyusupTable: ObservableObject {
    @Published fileprivate(set) var players: [PlayerInfo] = []
    @Published fileprivate(set) var notice: String?
    @Published fileprivate(set) var waiting: Waiting?
    /// Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only.
    @Published fileprivate(set) var linkBySeat: [Int: Int] = [:]
    @Published fileprivate(set) var emotes: [EmoteEvent] = []
    @Published fileprivate(set) var points: [PointEvent] = []
    @Published fileprivate(set) var claims: [ClaimEvent] = []
    private(set) var latest: PenyusupState
    var onUpdate: ((PenyusupState) -> Void)?

    fileprivate(set) var active = true

    /// This player's seat. With several people on this phone it is the one who uses it now, or −1
    /// when it is nobody's turn or clues are spoken.
    var mySeat: Int { 0 }
    /// Several people share this phone, so nobody is "you".
    var passing: Bool { false }
    func isMe(_ seat: Int) -> Bool { !passing && seat == mySeat }
    /// People who still have to look at the word on this phone, in turn.
    var lookers: [Int] { [] }
    /// Colour index per seat picked on the play card; empty in rooms.
    fileprivate(set) var colors: [Int] = []
    func seatColor(_ seat: Int) -> Color { partySeatColor(seat, colors) }
    var isHost: Bool { false }
    var canEmote: Bool { false }
    var canClaim: Bool { false }
    var canRestart: Bool { false }

    fileprivate init(first: PenyusupState) {
        latest = first
    }

    fileprivate func deliver(_ state: PenyusupState) {
        guard active else { return }
        latest = state
        onUpdate?(state)
    }

    fileprivate func showEmote(seat: Int, id: String) {
        guard active else { return }
        emotes = emotes.plusEmote(seat: seat, id: id)
    }

    fileprivate func showPoint(seat: Int, spot: Int) {
        guard active else { return }
        points = points.plusPoint(seat: seat, spot: spot)
    }

    fileprivate func showClaim(seat: Int, id: String, target: KotlinInt?) {
        guard active else { return }
        claims = claims.plusClaim(seat: seat, id: id, target: target?.intValue)
    }

    fileprivate func playersChanged(_ list: [PlayerInfo]) {
        players = list
        notice = list.contains { !$0.connected }
            ? String(localized: "A player disconnected. The computer takes over after 15 seconds.", bundle: .app)
            : nil
    }

    var botSeats: Set<Int> { Set(players.filter(\.bot).map { Int($0.seat) }) }

    func name(_ seat: Int) -> String {
        players.first { Int($0.seat) == seat }?.name ?? "\(seat + 1)"
    }

    @discardableResult func play(_ move: PenyusupMove) -> Bool { false }
    @discardableResult func playLocal(seat: Int, move: PenyusupMove) -> Bool { false }
    /// The host's timer closes the look or result phase for everyone.
    @discardableResult func advance() -> Bool { false }
    /// What `seat` may see while the phone is passed around: their word, or that they are the impostor.
    func peek(_ seat: Int) -> PenyusupState { latest }
    @discardableResult func stepBot() -> Bool { false }
    /// One computer says a quick-talk line while voting; false when none spoke. Host only.
    @discardableResult func stepClaim() -> Bool { false }
    func restart() {}
    func leave() { active = false; onUpdate = nil; emotes = []; points = []; claims = [] }
    func sendEmote(_ id: String) {}
    func sendPoint(_ spot: Int) {}
    func sendClaim(_ id: String, target: Int? = nil) {}
}

extension PenyusupMove {
    /// Swift sees no default arguments; exactly one of these is set.
    static func make(
        clue: Int? = nil, vote: Int? = nil, guess: Int? = nil, accuse: Int? = nil,
        done: Bool = false, advance: Bool = false
    ) -> PenyusupMove {
        func boxed(_ v: Int?) -> KotlinInt? { v.map { KotlinInt(int: Int32($0)) } }
        return PenyusupMove(
            clue: boxed(clue), vote: boxed(vote), guess: boxed(guess), accuse: boxed(accuse),
            done: done, advance: advance
        )
    }
}

final class PenyusupHostTable: PenyusupTable {
    private let session: HostSession<PenyusupState, PenyusupMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let seat: Int
    /// Seats of the people when several share this phone.
    private let people: [Int]
    private var ticker: SecondTicker?

    init(session: HostSession<PenyusupState, PenyusupMove>, mySeat: Int, transport: Transport, people: [Int] = []) {
        self.session = session
        self.people = people
        self.transport = transport
        onlineHost = transport as? OnlineHostTransport
        seat = mySeat
        let mixed = Self.mixed(session.state!, people)
        super.init(first: mixed ? PenyusupPass.shared.board(state: session.state!) : Self.view(session.state!, mySeat))
        onlineHost?.onResumeReconcile = { [weak session] peers in
            session?.reconcilePeers(presentPeers: Array(peers))
        }
        players = session.players
        session.onPlayersChanged = { [weak self] list in self?.playersChanged(list) }
        session.onStateChanged = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.playersChanged(session.players)
            self.deliver(mixed ? PenyusupPass.shared.board(state: state) : Self.view(state, mySeat))
        }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        session.onClaim = { [weak self] seat, id, target in
            self?.showClaim(seat: seat.intValue, id: id, target: target)
        }
        // Nobody can drop out when everyone shares this phone.
        guard !(transport is LocalTransport) else { return }
        ticker = SecondTicker { [weak self, weak session] in
            guard let self, let session else { return }
            session.handoffPaused = self.onlineHost?.awaitingResume == true
            for s in session.expiredSeats() {
                _ = session.replaceWithBot(seat: s.int32Value, bot: PenyusupSettings.bot())
            }
            self.waiting = hostWaiting(players: session.players) { session.handOffInMs(seat: $0) }
            session.pingLinks()
            var bars: [Int: Int] = [:]
            for p in session.players {
                bars[Int(p.seat)] = Int(session.linkBars(seat: p.seat))
            }
            self.linkBySeat = bars
        }
        ticker?.start()
    }

    /// People and computers mixed: the board shows no secret and the phone changes hands.
    private static func mixed(_ state: PenyusupState, _ people: [Int]) -> Bool { people.count > 1 && !state.spoken }

    override var passing: Bool { people.count > 1 }
    override var mySeat: Int {
        guard let state = session.state, Self.mixed(state, people) else { return seat }
        return Int(PenyusupPass.shared.holder(state: state, people: people.map { KotlinInt(int: Int32($0)) }))
    }
    override var lookers: [Int] {
        guard let state = session.state, state.phase == PenyusupPhase.shared.LOOK else { return [] }
        return people.filter { !state.isReady(seat: Int32($0)) }
    }
    override var isHost: Bool { true }
    override var canEmote: Bool { !(transport is LocalTransport) }
    override var canClaim: Bool { !passing }
    override var canRestart: Bool { true }

    private static func view(_ state: PenyusupState, _ seat: Int) -> PenyusupState {
        penyusupRules.viewFor(state: state, seat: Int32(seat))
    }

    override func peek(_ seat: Int) -> PenyusupState { Self.view(session.state!, seat) }

    @discardableResult
    override func play(_ move: PenyusupMove) -> Bool { playLocal(seat: max(mySeat, 0), move: move) }

    @discardableResult
    override func playLocal(seat: Int, move: PenyusupMove) -> Bool {
        active && session.submitLocal(seat: Int32(seat), move: move) == nil
    }

    @discardableResult
    override func advance() -> Bool { playLocal(seat: 0, move: .make(advance: true)) }

    @discardableResult
    override func stepBot() -> Bool { active && session.stepBot() }

    @discardableResult
    override func stepClaim() -> Bool {
        guard active, let state = session.state, state.phase == PenyusupPhase.shared.VOTE else { return false }
        for p in players.filter(\.bot).shuffled() {
            guard let pick = PenyusupSettings.bot().chooseClaim(
                state: state, seat: p.seat, random: KotlinRandom.companion
            ), let id = pick.first as? String else { continue }
            if session.sendBotClaim(seat: p.seat, id: id, target: pick.second as? KotlinInt) { return true }
        }
        return false
    }

    override func restart() {
        guard active, penyusupRules.isFinished(state: latest) else { return }
        claims = []
        emotes = []; points = []
        session.restart()
    }

    override func sendEmote(_ id: String) {
        guard active, canEmote else { return }
        _ = session.sendEmote(seat: Int32(seat), id: id)
    }

    override func sendPoint(_ spot: Int) {
        guard active, canEmote else { return }
        _ = session.sendPoint(seat: Int32(seat), spot: Int32(spot))
    }

    override func sendClaim(_ id: String, target: Int? = nil) {
        guard active, canClaim else { return }
        _ = session.sendClaim(seat: Int32(seat), id: id, target: target.map { KotlinInt(int: Int32($0)) })
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        transport.close()
    }

    /// You in seat 0 against enough computers to reach `players` (3–8).
    static func vsComputer(you: String, players: Int, colors: [Int] = [], computerName: (Int) -> String) -> PenyusupTable {
        let transport = LocalTransport()
        let session = HostSession<PenyusupState, PenyusupMove>(
            rules: StandardRules.shared.penyusup, transport: transport, roomCode: "LOCAL")
        _ = session.addLocalPlayer(name: you, platform: .ios)
        for i in 1..<PenyusupSettings.clamp(players) {
            _ = session.addBot(name: computerName(i), platform: .ios, bot: PenyusupSettings.bot())
        }
        session.start()
        let table = PenyusupHostTable(session: session, mySeat: 0, transport: transport)
        table.colors = colors
        return table
    }

    /// One phone passed around `players` people; clues are spoken.
    static func passPhone(players: Int, colors: [Int] = [], personName: (Int) -> String) -> PenyusupTable {
        let transport = LocalTransport()
        let session = HostSession<PenyusupState, PenyusupMove>(
            rules: PenyusupRules(spoken: true), transport: transport, roomCode: "LOCAL")
        for i in 1...PenyusupSettings.clamp(players) {
            _ = session.addLocalPlayer(name: personName(i), platform: .ios)
        }
        session.start()
        let table = PenyusupHostTable(session: session, mySeat: -1, transport: transport, people: session.players.map { Int($0.seat) })
        table.colors = colors
        return table
    }

    /// Everyone on this phone: `seats` says who is a person, a computer or empty. Only people:
    /// clues are spoken. One person: against computers. Both: the phone goes round with clue chips. Names
    /// count from 1; `colors` has one colour index per filled seat.
    static func onPhone(
        seats: [LocalSeat], colors: [Int] = [], personName: (Int) -> String, computerName: (Int) -> String
    ) -> PenyusupTable {
        let filled = seats.filter { $0 != .empty }
        if filled.allSatisfy({ $0 == .person }) { return passPhone(players: filled.count, colors: colors, personName: personName) }
        let transport = LocalTransport()
        let session = HostSession<PenyusupState, PenyusupMove>(
            rules: StandardRules.shared.penyusup, transport: transport, roomCode: "LOCAL")
        var people: [Int] = [], computers = 0
        for (seat, kind) in filled.enumerated() {
            if kind == .person {
                people.append(seat)
                _ = session.addLocalPlayer(name: personName(people.count), platform: .ios)
            } else {
                computers += 1
                _ = session.addBot(name: computerName(computers), platform: .ios, bot: PenyusupSettings.bot())
            }
        }
        session.start()
        let table = PenyusupHostTable(session: session, mySeat: 0, transport: transport, people: people)
        table.colors = colors
        return table
    }
}

final class PenyusupGuestTable: PenyusupTable {
    private let session: GuestSession<PenyusupState, PenyusupMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?

    init(session: GuestSession<PenyusupState, PenyusupMove>) {
        self.session = session
        super.init(first: session.state!)
        players = session.players
        away.players(players)
        session.onState = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.playersChanged(session.players)
            self.away.players(session.players)
            self.deliver(state)
        }
        session.onPlayers = { [weak self] list in
            self?.playersChanged(list)
            self?.away.players(list)
        }
        session.onInvalid = { [weak self] _ in self?.notice = String(localized: "Move refused", bundle: .app) }
        session.onDisconnected = { [weak self] in self?.away.hostLost() }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        session.onClaim = { [weak self] seat, id, target in
            self?.showClaim(seat: seat.intValue, id: id, target: target)
        }
        ticker = SecondTicker { [weak self] in
            guard let self else { return }
            let w = self.away.current(self.players)
            self.waiting = w.flatMap { $0.seconds > 0 ? $0 : nil }
            session.pingLinks()
            var bars: [Int: Int] = [:]
            for p in session.players {
                bars[Int(p.seat)] = Int(session.linkBars(seat: p.seat))
            }
            self.linkBySeat = bars
            if let w, w.host, w.seconds == 0 {
                self.notice = String(localized: "Disconnected from the host", bundle: .app)
            }
        }
        ticker?.start()
    }

    override var mySeat: Int { session.seat.map { Int($0.int32Value) } ?? 0 }
    override var canEmote: Bool { true }
    override var canClaim: Bool { true }

    @discardableResult
    override func play(_ move: PenyusupMove) -> Bool {
        active && session.sendMove(move: move) != nil
    }

    @discardableResult
    override func playLocal(seat: Int, move: PenyusupMove) -> Bool {
        seat == mySeat && play(move)
    }

    override func sendEmote(_ id: String) {
        if active { session.sendEmote(id: id) }
    }

    override func sendPoint(_ spot: Int) {
        if active { session.sendPoint(spot: Int32(spot)) }
    }

    override func sendClaim(_ id: String, target: Int? = nil) {
        guard active else { return }
        session.sendClaim(id: id, target: target.map { KotlinInt(int: Int32($0)) })
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        if session.finished, let code = session.roomCode { LastRoom.shared.clear(code) }
        session.leave()
    }
}

/// Penyusup choices on this device: seats on this phone, table size in a room (3–8), computer level.
enum PenyusupSettings {
    static let gameId = StandardRules.shared.penyusup.id
    static let seatsKey = "penyusup.seats"
    static let levelKey = "penyusup.level"
    /// Before the seat tiles: everyone passes the phone (true) or plays computers. Only read.
    static let passKey = "penyusup.pass"
    static let tilesKey = "penyusup.tiles"
    static let minPlayers = 3
    static let maxPlayers = 8
    static let defaultPlayers = 5
    /// Bluetooth carries the host and three guests.
    static let maxBluetoothPlayers = 4

    static func clamp(_ seats: Int) -> Int { min(max(seats, minPlayers), maxPlayers) }

    static var target: Int {
        clamp(UserDefaults.standard.object(forKey: seatsKey) as? Int ?? defaultPlayers)
    }

    /// On this phone: the first seat is a person, the rest a person, a computer or empty.
    static func seats(_ text: String) -> [LocalSeat] {
        let pass = UserDefaults.standard.object(forKey: passKey) as? Bool ?? true
        let before = LocalSeats.shared.firstSeats(filled: Int32(target), size: Int32(maxPlayers), others: pass ? .person : .computer)
        let list = LocalSeats.shared.decode(text: text.isEmpty ? nil : text, size: Int32(maxPlayers), fallback: before)
        return LocalSeats.shared.fits(seats: list, minFilled: Int32(minPlayers)) ? list : before
    }

    static func bot() -> PenyusupBot {
        // Stored as 0 easy, 1 medium, 2 hard; a missing key is medium.
        let raw = UserDefaults.standard.object(forKey: levelKey) as? Int ?? 1
        return PenyusupBot(level: raw == 0 ? .easy : raw == 2 ? .hard : .normal)
    }
}
