import Foundation
import Shared
import SwiftUI

/// A word the host refused, and why (`KataRefusal`). Only its player sees it.
struct KataRefused: Equatable {
    let id = UUID()
    let word: String
    let reason: String
}

/// Kata berantai table bridge: the host session or a guest's copy, for the screen. Same as
/// Android's `KataTable`.
@MainActor
class KataTable: ObservableObject {
    @Published private(set) var state: KataState
    @Published fileprivate(set) var players: [PlayerInfo] = []
    @Published fileprivate(set) var notice: String?
    @Published fileprivate(set) var waiting: Waiting?
    /// Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only.
    @Published fileprivate(set) var linkBySeat: [Int: Int] = [:]
    @Published fileprivate(set) var emotes: [EmoteEvent] = []
    @Published fileprivate(set) var points: [PointEvent] = []
    @Published var refused: KataRefused?
    /// Runs after `state` or `players` changed, so the screen's clock can follow.
    var onUpdate: (() -> Void)?

    fileprivate(set) var active = true

    /// This player's seat, or −1 when one phone is passed around.
    var mySeat: Int { 0 }
    /// Colour index per seat picked on the play card; empty in rooms.
    fileprivate(set) var colors: [Int] = []
    func seatColor(_ seat: Int) -> Color { partySeatColor(seat, colors) }
    var isHost: Bool { false }
    var canEmote: Bool { false }
    var canRestart: Bool { false }

    fileprivate init(first: KataState) {
        state = first
    }

    fileprivate func deliver(_ next: KataState) {
        guard active else { return }
        refused = nil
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

    func playWord(_ word: String) {}
    /// The player at this device gives the turn up, or ran out of time.
    func giveUp() {}
    /// The host's clock: opens the first turn of a round.
    func openRound() {}
    /// The host's clock: ends the turn of a phone that did not answer in time.
    func endLateTurn() {}
    @discardableResult func stepBot() -> Bool { false }
    func restart() {}
    func leave() { active = false; onUpdate = nil; emotes = []; points = [] }
    func sendEmote(_ id: String) {}
    func sendPoint(_ spot: Int) {}
}

final class KataHostTable: KataTable {
    private let session: HostSession<KataState, KataMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let seat: Int
    private var ticker: SecondTicker?

    init(session: HostSession<KataState, KataMove>, mySeat: Int, transport: Transport) {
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
                _ = session.replaceWithBot(seat: s.int32Value, bot: KataSettings.bot())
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

    private func submit(_ seat: Int, _ move: KataMove) -> String? {
        guard active else { return nil }
        return session.submitLocal(seat: Int32(seat), move: move)
    }

    override func playWord(_ word: String) {
        guard isMine(turn) else { return }
        if let reason = submit(turn, KataMove.companion.play(word: word)) {
            refused = KataRefused(word: word, reason: reason)
        }
    }

    override func giveUp() {
        if isMine(turn) { _ = submit(turn, KataMove.companion.giveUp()) }
    }

    override func openRound() { _ = submit(0, KataMove.companion.open()) }

    override func endLateTurn() { _ = submit(0, KataMove.companion.giveUp()) }

    @discardableResult
    override func stepBot() -> Bool { active && session.stepBot() }

    override func restart() {
        guard active, state.phase == KataPhase.shared.FINISHED else { return }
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

    /// You in seat 0 against enough computers to reach `players` (2–8).
    static func vsComputer(
        you: String, players: Int, rules: KataRules, computerName: (Int) -> String
    ) -> KataTable {
        onPhone(
            seats: LocalSeats.shared.firstSeats(filled: Int32(KataSettings.clamp(players)), size: Int32(KataSettings.maxPlayers), others: .computer),
            rules: rules, personName: { _ in you }, computerName: computerName
        )
    }

    /// This phone with `seats` from the play card; the first is a person. People are named by
    /// `personName` (1…) and pass the phone, computers by `computerName` (1…). `colors` has one
    /// colour index per filled seat.
    static func onPhone(
        seats: [LocalSeat], rules: KataRules, colors: [Int] = [], personName: (Int) -> String, computerName: (Int) -> String
    ) -> KataTable {
        let transport = LocalTransport()
        let session = HostSession<KataState, KataMove>(rules: rules, transport: transport, roomCode: "LOCAL")
        var people = 0, computers = 0
        for kind in seats {
            switch kind {
            case .person:
                people += 1
                _ = session.addLocalPlayer(name: personName(people), platform: .ios)
            case .computer:
                computers += 1
                _ = session.addBot(name: computerName(computers), platform: .ios, bot: KataSettings.bot())
            default: break
            }
        }
        session.start()
        let table = KataHostTable(session: session, mySeat: people == 1 ? 0 : -1, transport: transport)
        table.colors = colors
        return table
    }
}

final class KataGuestTable: KataTable {
    private let session: GuestSession<KataState, KataMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?
    private var sent = ""

    init(session: GuestSession<KataState, KataMove>) {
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
        session.onInvalid = { [weak self] reason in
            guard let self, self.active else { return }
            self.refused = KataRefused(word: self.sent, reason: reason)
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

    override func playWord(_ word: String) {
        guard active else { return }
        sent = word
        _ = session.sendMove(move: KataMove.companion.play(word: word))
    }

    override func giveUp() {
        if active { _ = session.sendMove(move: KataMove.companion.giveUp()) }
    }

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

/// Kata berantai choices on this device: table size (2–8), language, one phone passed around,
/// computer level.
enum KataSettings {
    static let gameId = StandardRules.shared.kataBerantai.id
    static let seatsKey = "kata.seats"
    static let levelKey = "kata.level"
    /// Before the seat tiles: everyone passes the phone (true) or plays computers. Only read.
    private static let passKey = "kata.pass"
    static let tilesKey = "kata.tiles"
    static let langKey = "kata.lang"
    static let minPlayers = 2
    static let maxPlayers = 8
    static let defaultPlayers = 4
    /// Bluetooth carries the host and three guests.
    static let maxBluetoothPlayers = 4

    static func clamp(_ seats: Int) -> Int { min(max(seats, minPlayers), maxPlayers) }

    static var target: Int {
        clamp(UserDefaults.standard.object(forKey: seatsKey) as? Int ?? defaultPlayers)
    }

    /// On this phone: the first seat is a person, the rest a person, a computer or empty.
    static func seats(_ text: String?) -> [LocalSeat] {
        let before = LocalSeats.shared.firstSeats(
            filled: Int32(target), size: Int32(maxPlayers),
            others: UserDefaults.standard.bool(forKey: passKey) ? .person : .computer)
        let list = LocalSeats.shared.decode(text: text?.isEmpty == false ? text : nil, size: Int32(maxPlayers), fallback: before)
        return list.first == .person ? list : before
    }

    /// Accepted words in rooms and games started here; the app's language until one is chosen.
    @MainActor static func lang(_ stored: String) -> String {
        if KataLang.shared.ALL.contains(stored) { return stored }
        return Language.shared.code == .id ? KataLang.shared.ID : KataLang.shared.EN
    }

    @MainActor static var rules: KataRules {
        KataRules(options: KataOptions(lang: lang(UserDefaults.standard.string(forKey: langKey) ?? "")))
    }

    static func bot() -> KataBot {
        // Stored as 0 easy, 1 medium, 2 hard; a missing key is medium.
        let raw = UserDefaults.standard.object(forKey: levelKey) as? Int ?? 1
        return KataBot(level: raw == 0 ? .easy : raw == 2 ? .hard : .normal)
    }
}
