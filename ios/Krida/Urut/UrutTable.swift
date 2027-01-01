import Foundation
import Shared
import SwiftUI

/// Urut angka table bridge: the host session or a guest's copy, for the screen. Same as
/// Android's `UrutTable`.
@MainActor
class UrutTable: ObservableObject {
    @Published private(set) var state: UrutState
    @Published fileprivate(set) var players: [PlayerInfo] = []
    @Published fileprivate(set) var notice: String?
    @Published fileprivate(set) var waiting: Waiting?
    /// Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only.
    @Published fileprivate(set) var linkBySeat: [Int: Int] = [:]
    @Published fileprivate(set) var emotes: [EmoteEvent] = []
    @Published fileprivate(set) var points: [PointEvent] = []
    /// Counts moves the host refused, so the board takes taps again.
    @Published fileprivate(set) var refusals = 0
    /// Runs after `state` or `players` changed, so the screen's clock can follow.
    var onUpdate: (() -> Void)?

    fileprivate(set) var active = true

    /// This player's seat, or −1 when several people share this phone.
    var mySeat: Int { 0 }
    /// Colour index per seat picked on the play card; empty in rooms.
    fileprivate(set) var colors: [Int] = []
    func seatColor(_ seat: Int) -> Color { partySeatColor(seat, colors) }
    var isHost: Bool { false }
    var canEmote: Bool { false }
    var canRestart: Bool { false }

    fileprivate init(first: UrutState) {
        state = first
    }

    fileprivate func deliver(_ next: UrutState) {
        guard active else { return }
        state = next
        onUpdate?()
    }

    fileprivate func showEmote(seat: Int, id: String) {
        guard active else { return }
        emotes = emotes.plusEmote(seat: seat, id: id)
    }

    fileprivate func showPoint(seat: Int, spot: Int) {
        guard active else { return }
        points = points.plusPoint(seat: seat, spot: spot)
    }

    fileprivate func playersChanged(_ list: [PlayerInfo]) {
        guard active else { return }
        players = list
        notice = list.contains { !$0.connected }
            ? String(localized: "A player disconnected. The computer takes over after 15 seconds.", bundle: .app)
            : nil
    }

    var turn: Int { Int(state.turn) }

    private func player(_ seat: Int) -> PlayerInfo? { players.first { Int($0.seat) == seat } }

    func isBot(_ seat: Int) -> Bool { player(seat)?.bot ?? false }
    func isConnected(_ seat: Int) -> Bool { player(seat)?.connected ?? true }
    func name(_ seat: Int) -> String { player(seat)?.name ?? "\(seat + 1)" }

    /// A person at this device answers for `seat`.
    func isMine(_ seat: Int) -> Bool { mySeat < 0 ? !isBot(seat) : seat == mySeat }

    /// The throw for who goes first.
    func roll() {}
    func open(_ card: Int) {}
    /// The player at this device ran out of time.
    func timeUp() {}
    /// The host picks a card for this seat, as the easy computer would.
    func autoPlay() {}
    /// The host's clock: closes the cards everyone was shown.
    func advance() {}
    /// The host's clock: ends the turn of a phone that did not answer in time.
    func endLateTurn() {}
    @discardableResult func stepBot() -> Bool { false }
    func restart() {}
    func leave() { active = false; onUpdate = nil; emotes = []; points = [] }
    func sendEmote(_ id: String) {}
    func sendPoint(_ spot: Int) {}
}

final class UrutHostTable: UrutTable {
    private let session: HostSession<UrutState, UrutMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let seat: Int
    private var ticker: SecondTicker?

    init(session: HostSession<UrutState, UrutMove>, mySeat: Int, transport: Transport) {
        self.session = session
        self.transport = transport
        onlineHost = transport as? OnlineHostTransport
        seat = mySeat
        super.init(first: session.state!)
        onlineHost?.onResumeReconcile = { [weak session] peers in
            session?.reconcilePeers(presentPeers: Array(peers))
        }
        players = session.players
        session.onPlayersChanged = { [weak self] list in
            self?.playersChanged(list)
            self?.onUpdate?()
        }
        session.onStateChanged = { [weak self, weak session] next in
            guard let self, let session, let next else { return }
            self.playersChanged(session.players)
            self.deliver(next)
        }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        // Nobody can drop out when everyone shares this phone.
        guard !(transport is LocalTransport) else { return }
        ticker = SecondTicker { [weak self, weak session] in
            guard let self, let session else { return }
            session.handoffPaused = self.onlineHost?.awaitingResume == true
            for s in session.expiredSeats() {
                _ = session.replaceWithBot(seat: s.int32Value, bot: UrutSettings.bot())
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

    override var mySeat: Int { seat }
    override var isHost: Bool { true }
    override var canEmote: Bool { !(transport is LocalTransport) }
    override var canRestart: Bool { true }

    private func submit(_ seat: Int, _ move: UrutMove) {
        guard active else { return }
        _ = session.submitLocal(seat: Int32(seat), move: move)
    }

    private func mine(_ move: UrutMove) {
        if isMine(turn) { submit(turn, move) }
    }

    override func roll() { mine(UrutMove.companion.roll()) }
    override func open(_ card: Int) { mine(UrutMove.companion.open(card: Int32(card))) }
    override func timeUp() { mine(UrutMove.companion.timeUp()) }
    override func autoPlay() { mine(UrutMove.companion.auto()) }

    override func advance() { submit(0, UrutMove.companion.advance()) }

    override func endLateTurn() { submit(0, UrutMove.companion.timeUp()) }

    @discardableResult
    override func stepBot() -> Bool { active && session.stepBot() }

    override func restart() {
        guard active, state.phase == UrutPhase.shared.FINISHED else { return }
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

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        transport.close()
    }

    /// You in seat 0 against enough computers to reach `players` (2–6).
    static func vsComputer(you: String, players: Int, rules: UrutRules, computerName: (Int) -> String) -> UrutTable {
        let seats = (0..<UrutSettings.clamp(players)).map { $0 == 0 ? LocalSeat.person : LocalSeat.computer }
        return onPhone(seats: seats, rules: rules, personName: { _ in you }, computerName: computerName)
    }

    /// This phone with `seats` from the play card; the first is a person. People are named by
    /// `personName` (1…) and take turns on the open board, computers by `computerName` (1…).
    static func onPhone(
        seats: [LocalSeat], rules: UrutRules, colors: [Int] = [], personName: (Int) -> String, computerName: (Int) -> String
    ) -> UrutTable {
        let transport = LocalTransport()
        let session = HostSession<UrutState, UrutMove>(rules: rules, transport: transport, roomCode: "LOCAL")
        var people = 0, computers = 0
        for kind in seats {
            switch kind {
            case .person:
                people += 1
                _ = session.addLocalPlayer(name: personName(people), platform: .ios)
            case .computer:
                computers += 1
                _ = session.addBot(name: computerName(computers), platform: .ios, bot: UrutSettings.bot())
            default: break
            }
        }
        session.start()
        let table = UrutHostTable(session: session, mySeat: people == 1 ? 0 : -1, transport: transport)
        table.colors = colors
        return table
    }
}

final class UrutGuestTable: UrutTable {
    private let session: GuestSession<UrutState, UrutMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?

    init(session: GuestSession<UrutState, UrutMove>) {
        self.session = session
        super.init(first: session.state!)
        players = session.players
        away.players(players)
        session.onState = { [weak self, weak session] next in
            guard let self, let session, let next else { return }
            self.playersChanged(session.players)
            self.away.players(session.players)
            self.deliver(next)
        }
        session.onPlayers = { [weak self] list in
            self?.playersChanged(list)
            self?.away.players(list)
        }
        session.onInvalid = { [weak self] _ in
            guard let self, self.active else { return }
            self.refusals += 1
        }
        session.onDisconnected = { [weak self] in self?.away.hostLost() }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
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

    private func send(_ move: UrutMove) {
        if active { _ = session.sendMove(move: move) }
    }

    override func roll() { send(UrutMove.companion.roll()) }
    override func open(_ card: Int) { send(UrutMove.companion.open(card: Int32(card))) }
    override func timeUp() { send(UrutMove.companion.timeUp()) }
    override func autoPlay() { send(UrutMove.companion.auto()) }

    override func sendEmote(_ id: String) {
        if active { session.sendEmote(id: id) }
    }

    override func sendPoint(_ spot: Int) {
        if active { session.sendPoint(spot: Int32(spot)) }
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        if session.finished, let code = session.roomCode { LastRoom.shared.clear(code) }
        session.leave()
    }
}

/// Urut angka choices on this device: seats on this phone, table size in a room, cards, computer
/// level. Same keys and defaults as Android.
enum UrutSettings {
    static let gameId = StandardRules.shared.urutAngka.id
    static let seatsKey = "urut.seats"
    static let roomKey = "urut.room"
    static let cardsKey = "urut.cards"
    static let levelKey = "urut.level"
    static let minPlayers = 2
    static let maxPlayers = Int(UrutRules.companion.MAX_PLAYERS)
    static let defaultPlayers = 4
    static let defaultCards = Int(UrutRules.companion.DEFAULT_CARDS)
    /// Bluetooth carries the host and three guests.
    static let maxBluetoothPlayers = 4

    private static let fallback: [LocalSeat] = (0..<maxPlayers).map {
        $0 == 0 ? .person : $0 == 1 ? .computer : .empty
    }

    static func clamp(_ seats: Int) -> Int { min(max(seats, minPlayers), maxPlayers) }

    /// Seats in a room this device opens.
    static var target: Int {
        clamp(UserDefaults.standard.object(forKey: roomKey) as? Int ?? defaultPlayers)
    }

    /// On this phone: the first seat is a person, the rest a person, a computer or empty.
    static func seats(_ text: String?) -> [LocalSeat] {
        let list = LocalSeats.shared.decode(text: text?.isEmpty == false ? text : nil, size: Int32(maxPlayers), fallback: fallback)
        return list.first == .person ? list : fallback
    }

    /// Nine cards only suit a small table; a bigger one plays twelve.
    static func nineFits(_ seats: [LocalSeat]) -> Bool {
        seats.filter { $0 != .empty }.count <= Int(UrutRules.companion.MAX_PLAYERS_NINE)
    }

    static var rules: UrutRules {
        let stored = UserDefaults.standard.object(forKey: cardsKey) as? Int ?? defaultCards
        let known = UrutRules.companion.CARDS.map(\.intValue).contains(stored)
        return UrutRules(options: UrutOptions(cards: Int32(known ? stored : defaultCards)))
    }

    static func bot() -> UrutBot {
        // Stored as 0 easy, 1 medium, 2 hard; a missing key is medium.
        let raw = UserDefaults.standard.object(forKey: levelKey) as? Int ?? 1
        return UrutBot(level: raw == 0 ? .easy : raw == 2 ? .hard : .normal)
    }
}
