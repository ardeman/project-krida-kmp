import Foundation
import Shared

/// A new snapshot; `fresh` when it follows a throw or roll that can be animated from the one before.
struct UlarTanggaUpdate {
    let state: UlarTanggaState
    let fresh: Bool
}

/// What the ular tangga screen plays on: pass-and-play or against computers on this device,
/// hosting a nearby room, or a guest in one. Session callbacks arrive on the main thread.
/// Same as Android's `UlarTanggaTable`.
@MainActor
class UlarTanggaTable: ObservableObject {
    @Published fileprivate(set) var players: [PlayerInfo] = []
    /// Shown under the status (disconnects, refusals), or nil.
    @Published fileprivate(set) var notice: String?
    /// A dropped player the game waits for, with the seconds left; shown instead of `notice`.
    @Published fileprivate(set) var waiting: Waiting?
    /// Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only.
    @Published fileprivate(set) var linkBySeat: [Int: Int] = [:]
    /// Latest preset reaction to show as a bubble; nil when none is up.
    @Published fileprivate(set) var emotes: [EmoteEvent] = []
    @Published fileprivate(set) var points: [PointEvent] = []
    /// Latest snapshot; the screen starts from it.
    private(set) var latest: UlarTanggaState
    /// Receives every snapshot after `latest`, in order.
    var onUpdate: ((UlarTanggaUpdate) -> Void)?

    fileprivate(set) var active = true
    private var seq: Int32

    /// This device's seat; nil for pass-and-play (whoever's turn it is).
    var mySeat: Int? { nil }
    var canRestart: Bool { false }
    /// Nearby/online rooms can send preset reactions; games on this phone only cannot.
    var canEmote: Bool { false }

    /// Seats the computer plays (including dropped guests handed to it).
    var botSeats: Set<Int> { Set(players.filter(\.bot).map { Int($0.seat) }) }

    fileprivate init(first: UlarTanggaState, seq: Int32) {
        latest = first
        self.seq = seq
    }

    fileprivate func deliver(_ state: UlarTanggaState, seq: Int32) {
        guard active else { return }
        // Rebroadcasts keep seq, and a restart's first state has no throw yet; only a throw
        // or roll right after the shown state animates.
        let thrown = state.lastRoll != nil || state.openingRolls.contains { $0.contains { $0.intValue != 0 } }
        let fresh = seq == self.seq + 1 && thrown
        self.seq = seq
        latest = state
        onUpdate?(UlarTanggaUpdate(state: state, fresh: fresh))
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
        players = list
        notice = list.contains { !$0.connected }
            ? String(localized: "A player disconnected. The computer takes over after 15 seconds.", bundle: .app)
            : nil
    }

    func name(_ seat: Int) -> String {
        players.first { Int($0.seat) == seat }?.name ?? "\(seat + 1)"
    }

    /// The seat can be played from this device (own seat, or any person in pass-and-play).
    func isLocal(_ seat: Int) -> Bool {
        !botSeats.contains(seat) && (mySeat == nil || mySeat == seat)
    }

    /// Rolls for `seat`. Returns false when nothing was sent.
    func roll(seat: Int) -> Bool { false }
    /// Lets a computer roll if it is its turn. Called once the board is idle.
    func stepBot() {}
    func restart() {}
    func leave() { active = false; onUpdate = nil; emotes = []; points = [] }
    /// Sends a preset reaction from this device's seat. No-op when `canEmote` is false.
    func sendEmote(_ id: String) {}
    func sendPoint(_ spot: Int) {}
}

/// The authoritative table: on this device only, or hosting a nearby room.
final class UlarTanggaHostTable: UlarTanggaTable {
    private let session: HostSession<UlarTanggaState, UlarTanggaMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let seat: Int?
    private var ticker: SecondTicker?

    init(session: HostSession<UlarTanggaState, UlarTanggaMove>, mySeat: Int?, transport: Transport) {
        self.session = session
        self.transport = transport
        onlineHost = transport as? OnlineHostTransport
        seat = mySeat
        super.init(first: session.state!, seq: session.seq)
        onlineHost?.onResumeReconcile = { [weak session] peers in
            session?.reconcilePeers(presentPeers: Array(peers))
        }
        players = session.players
        session.onPlayersChanged = { [weak self] list in self?.playersChanged(list) }
        session.onStateChanged = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.playersChanged(session.players)
            self.deliver(state, seq: session.seq)
        }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        if !(transport is LocalTransport) {
            // Counts down a dropped guest's wait, then lets the computer play that seat.
            ticker = SecondTicker { [weak self, weak session] in
                guard let self, let session else { return }
                session.handoffPaused = self.onlineHost?.awaitingResume == true
                for s in session.expiredSeats() {
                    _ = session.replaceWithBot(seat: s.int32Value, bot: UlarTanggaBot.shared)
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
    }

    override var mySeat: Int? { seat }
    override var canRestart: Bool { true }
    override var canEmote: Bool { !(transport is LocalTransport) }

    override func roll(seat: Int) -> Bool {
        active && session.submitLocal(seat: Int32(seat), move: UlarTanggaMove()) == nil
    }

    override func stepBot() { if active { _ = session.stepBot() } }

    override func restart() {
        if active && latest.finished { session.restart() }
    }

    override func sendEmote(_ id: String) {
        guard active, canEmote, let seat else { return }
        _ = session.sendEmote(seat: Int32(seat), id: id)
    }

    override func sendPoint(_ spot: Int) {
        guard active, canEmote, let seat else { return }
        _ = session.sendPoint(seat: Int32(seat), spot: Int32(spot))
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        transport.close()
    }

    /// A game on this phone: one seat per `players` entry (a name, and whether a computer plays
    /// it) with that entry's pawn colour. With a single
    /// person their seat is "you"; with more the phone goes round. Same as Android.
    static func local(players: [LocalPlayer]) -> UlarTanggaTable {
        let transport = LocalTransport()
        let session = HostSession<UlarTanggaState, UlarTanggaMove>(rules: UlarTanggaRules(options: UlarTanggaSettings.options, colorCount: UlarTanggaBoard.shared.PALETTE),
            transport: transport, roomCode: "LOCAL")
        for p in players {
            if p.computer {
                _ = session.addBot(name: p.name, platform: .ios, bot: UlarTanggaBot.shared)
            } else {
                _ = session.addLocalPlayer(name: p.name, platform: .ios)
            }
        }
        _ = session.setColors(colors: players.map { KotlinInt(int: Int32($0.color)) })
        session.start()
        let people = players.indices.filter { !players[$0].computer }
        return UlarTanggaHostTable(session: session, mySeat: people.count == 1 ? people[0] : nil, transport: transport)
    }
}

/// A guest in a nearby room: rolls go to the host, snapshots come back.
final class UlarTanggaGuestTable: UlarTanggaTable {
    private let session: GuestSession<UlarTanggaState, UlarTanggaMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?

    init(session: GuestSession<UlarTanggaState, UlarTanggaMove>) {
        self.session = session
        super.init(first: session.state!, seq: session.stateSeq)
        players = session.players
        away.players(players)
        session.onState = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.playersChanged(session.players)
            self.away.players(session.players)
            self.deliver(state, seq: session.stateSeq)
        }
        session.onPlayers = { [weak self] list in
            self?.playersChanged(list)
            self?.away.players(list)
        }
        session.onInvalid = { [weak self] _ in self?.notice = String(localized: "Move refused", bundle: .app) }
        session.onDisconnected = { [weak self] in self?.away.hostLost() }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        // The host's and other guests' waits; past the host's wait the game is over ("host left").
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

    override var mySeat: Int? { session.seat.map { Int($0.int32Value) } }
    override var canEmote: Bool { true }

    override func roll(seat: Int) -> Bool {
        active && seat == mySeat && session.sendMove(move: UlarTanggaMove()) != nil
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
        // Leaving a running game keeps the seat to rejoin; after the end there is nothing to go back to.
        if session.finished, let code = session.roomCode { LastRoom.shared.clear(code) }
        session.leave()
    }
}

/// One seat of a game on this phone, for `UlarTanggaHostTable.local`.
struct LocalPlayer {
    let name: String
    let computer: Bool
    let color: Int
}

/// Ular tangga choices stored on this device: the seat tiles and the rule options. Same keys
/// and defaults as Android.
enum UlarTanggaSettings {
    static let playersKey = "ularTangga.players"
    static let seatsKey = "ularTangga.seats"
    static let bounceBackKey = "ularTangga.bounceBack"
    static let sixToEnterKey = "ularTangga.sixToEnter"
    static let firstFinishEndsKey = "ularTangga.firstFinishEnds"
    static let sixRollsAgainKey = "ularTangga.sixRollsAgain"

    private static func flag(_ key: String, _ fallback: Bool) -> Bool {
        UserDefaults.standard.object(forKey: key) as? Bool ?? fallback
    }

    /// The player count stored before the seat tiles, 2...4; read once to seed the tiles.
    static var players: Int {
        min(max(UserDefaults.standard.object(forKey: playersKey) as? Int ?? 2, 2), 4)
    }

    static var options: UlarTanggaOptions {
        UlarTanggaOptions(
            bounceBack: flag(bounceBackKey, false),
            sixToEnter: flag(sixToEnterKey, false),
            firstFinishEnds: flag(firstFinishEndsKey, false),
            sixRollsAgain: flag(sixRollsAgainKey, true)
        )
    }

    /// Rules for a new host session, with the chosen options.
    static var rules: UlarTanggaRules { UlarTanggaRules(options: options) }
}
