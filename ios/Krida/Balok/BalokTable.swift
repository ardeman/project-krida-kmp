import Foundation
import Shared

struct BalokUpdate {
    let state: BalokState
    let fresh: Bool
}

/// Balok on this phone. Session callbacks arrive on the main thread.
/// Several people share the board; computers play on it. Same as Android's `BalokTable`.
@MainActor
class BalokTable: ObservableObject {
    @Published fileprivate(set) var players: [PlayerInfo] = []
    private(set) var latest: BalokState
    var onUpdate: ((BalokUpdate) -> Void)?

    /// This device's seat, or nil when more than one person shares the phone.
    var mySeat: Int? { nil }
    var canRestart: Bool { false }

    fileprivate(set) var active = true
    private var seq: Int32

    fileprivate init(first: BalokState, seq: Int32) {
        latest = first
        self.seq = seq
    }

    fileprivate func deliver(_ state: BalokState, seq: Int32) {
        guard active else { return }
        let fresh = seq == self.seq + 1
        self.seq = seq
        latest = state
        onUpdate?(BalokUpdate(state: state, fresh: fresh))
    }

    var botSeats: Set<Int> { Set(players.filter(\.bot).map { Int($0.seat) }) }

    /// Filled link dots (0–4) per seat in Nearby / Online; empty on this phone.
    @Published fileprivate(set) var linkBySeat: [Int: Int] = [:]
    /// A dropped phone, or a refused move. Empty on this phone.
    @Published fileprivate(set) var notice: String?
    @Published fileprivate(set) var waiting: Waiting?
    /// True in a room with other phones, so the seats show their link.
    var linked: Bool { false }
    @Published fileprivate(set) var points: [PointEvent] = []

    fileprivate func showPoint(seat: Int, spot: Int) {
        guard active else { return }
        points = points.plusPoint(seat: seat, spot: spot)
    }

    /// Pawn colour index per session seat. Empty means the seat index.
    var colors: [Int] = []

    func colorOf(_ seat: Int) -> Int {
        guard colors.indices.contains(seat), colors[seat] >= 0 else { return seat }
        return colors[seat]
    }

    func name(_ seat: Int) -> String {
        players.first { Int($0.seat) == seat }?.name ?? "\(seat + 1)"
    }

    func isLocal(_ seat: Int) -> Bool {
        !botSeats.contains(seat) && (mySeat == nil || mySeat == seat)
    }

    func place(seat: Int, slot: Int, row: Int, col: Int) -> Bool { false }
    func stepBot() {}
    func restart() {}
    func leave() {
        active = false
        onUpdate = nil
        points = []
    }
    func sendPoint(_ spot: Int) {}
}

final class BalokHostTable: BalokTable {
    private let session: HostSession<BalokState, BalokMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let mine: Int?
    private var ticker: SecondTicker?

    init(session: HostSession<BalokState, BalokMove>, mySeat: Int?, transport: Transport) {
        self.session = session
        self.transport = transport
        onlineHost = transport as? OnlineHostTransport
        mine = mySeat
        super.init(first: session.state!, seq: session.seq)
        onlineHost?.onResumeReconcile = { [weak session] peers in
            session?.reconcilePeers(presentPeers: Array(peers))
        }
        players = session.players
        session.onPlayersChanged = { [weak self] list in self?.players = list }
        session.onStateChanged = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.players = session.players
            self.deliver(state, seq: session.seq)
        }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        if linked {
            ticker = SecondTicker { [weak self, weak session] in
                guard let self, let session else { return }
                session.handoffPaused = self.onlineHost?.awaitingResume == true
                for seat in session.expiredSeats() {
                    _ = session.replaceWithBot(seat: seat.int32Value, bot: BalokBot(level: .normal))
                }
                self.waiting = hostWaiting(players: session.players) { session.handOffInMs(seat: $0) }
                session.pingLinks()
                var bars: [Int: Int] = [:]
                for p in session.players { bars[Int(p.seat)] = Int(session.linkBars(seat: p.seat)) }
                self.linkBySeat = bars
            }
            ticker?.start()
        }
    }

    override var mySeat: Int? { mine }
    override var canRestart: Bool { true }
    override var linked: Bool { !(transport is LocalTransport) }

    override func place(seat: Int, slot: Int, row: Int, col: Int) -> Bool {
        active && isLocal(seat) && session.submitLocal(
            seat: Int32(seat),
            move: BalokMove(slot: Int32(slot), row: Int32(row), col: Int32(col))
        ) == nil
    }

    override func stepBot() { if active { _ = session.stepBot() } }

    override func restart() {
        if active && latest.finished {
            points = []
            session.restart()
        }
    }

    override func sendPoint(_ spot: Int) {
        guard active, linked, let mine else { return }
        _ = session.sendPoint(seat: Int32(mine), spot: Int32(spot))
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        transport.close()
    }

    /// This phone with `seats` from the play card. People are named by `personName` (1...),
    /// computers by `computerName` (1...), at `level`.
    /// `colors` is a pawn colour per seat index, `-1` for an empty seat.
    static func onPhone(
        seats: [LocalSeat],
        personName: (Int) -> String,
        computerName: (Int) -> String,
        level: BalokBot.Level,
        colors: [Int] = []
    ) -> BalokTable {
        let transport = LocalTransport()
        let session = HostSession<BalokState, BalokMove>(rules: BalokSettings.rules, transport: transport, roomCode: "LOCAL")
        var person = 0
        var computer = 0
        var seat = 0
        var onlyPerson: Int?
        var chosen: [Int] = []
        for (i, kind) in seats.enumerated() {
            let color = i < colors.count && colors[i] >= 0 ? colors[i] : seat
            switch kind {
            case .person:
                person += 1
                _ = session.addLocalPlayer(
                    name: personName(person),
                    platform: .ios,
                    avatar: nil,
                    cosmetics: CosmeticsStore.shared.wire()
                )
                if person == 1 { onlyPerson = seat }
                chosen.append(color)
                seat += 1
            case .computer:
                computer += 1
                _ = session.addBot(name: computerName(computer), platform: .ios, bot: BalokBot(level: level))
                chosen.append(color)
                seat += 1
            default:
                break
            }
        }
        session.start()
        let table = BalokHostTable(session: session, mySeat: person == 1 ? onlyPerson : nil, transport: transport)
        table.colors = chosen
        return table
    }
}

/// Balok on this phone: the first seat is a person, the other three cycle. One rule chip:
/// a cleared line plays again. Same keys and default as Android.
enum BalokSettings {
    static let seatsKey = "balok.seats"
    static let clearPlaysAgainKey = "balok.clearPlaysAgain"

    /// A placement that clears a line lets the same player go again. Off by default.
    static var clearPlaysAgain: Bool {
        UserDefaults.standard.object(forKey: clearPlaysAgainKey) as? Bool ?? false
    }

    /// Rules for a new host session (this phone and rooms this device hosts).
    static var rules: BalokRules { BalokRules(options: BalokOptions(clearPlaysAgain: clearPlaysAgain)) }
    static let size = 4

    private static let fallback: [LocalSeat] = [.person, .computer, .empty, .empty]

    static func seats(_ text: String?) -> [LocalSeat] {
        let list = LocalSeats.shared.decode(text: text?.isEmpty == false ? text : nil, size: Int32(size), fallback: fallback)
        let fixed = list.enumerated().map { i, s in i == 0 ? LocalSeat.person : s }
        return LocalSeats.shared.isValid(seats: fixed) ? fixed : fallback
    }
}

/// A seat at someone else's Balok table. Moves go to the host; the host places them.
final class BalokGuestTable: BalokTable {
    private let session: GuestSession<BalokState, BalokMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?

    init(session: GuestSession<BalokState, BalokMove>) {
        self.session = session
        super.init(first: session.state!, seq: session.stateSeq)
        players = session.players
        away.players(players)
        session.onState = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.players = session.players
            self.away.players(session.players)
            self.deliver(state, seq: session.stateSeq)
        }
        session.onPlayers = { [weak self] list in
            self?.players = list
            self?.away.players(list)
        }
        session.onInvalid = { [weak self] _ in self?.notice = String(localized: "Move refused", bundle: .app) }
        session.onDisconnected = { [weak self] in self?.away.hostLost() }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        ticker = SecondTicker { [weak self, weak session] in
            guard let self, let session else { return }
            let w = self.away.current(self.players)
            self.waiting = w.flatMap { $0.seconds > 0 ? $0 : nil }
            session.pingLinks()
            var bars: [Int: Int] = [:]
            for p in session.players { bars[Int(p.seat)] = Int(session.linkBars(seat: p.seat)) }
            self.linkBySeat = bars
            if let w, w.host, w.seconds == 0 {
                self.notice = String(localized: "Disconnected from the host", bundle: .app)
            }
        }
        ticker?.start()
    }

    override var mySeat: Int? { session.seat.map { Int($0.int32Value) } }
    override var linked: Bool { true }

    override func place(seat: Int, slot: Int, row: Int, col: Int) -> Bool {
        active && mySeat == seat && session.sendMove(
            move: BalokMove(slot: Int32(slot), row: Int32(row), col: Int32(col))
        ) != nil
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
