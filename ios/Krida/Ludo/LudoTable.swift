import Foundation
import Shared

/// A new snapshot; `fresh` when it follows a roll or pawn move that can be animated.
struct LudoUpdate {
    let state: LudoState
    let fresh: Bool
}

/// What the ludo screen plays on: this phone, hosting a room, or a guest. Session callbacks
/// arrive on the main thread. Same as Android's `LudoTable`.
@MainActor
class LudoTable: ObservableObject {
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
    private(set) var latest: LudoState
    /// Receives every snapshot after `latest`, in order.
    var onUpdate: ((LudoUpdate) -> Void)?

    fileprivate(set) var active = true
    private var seq: Int32

    /// This device's seat; nil for pass-and-play (whoever's turn it is).
    var mySeat: Int? { nil }
    var canRestart: Bool { false }
    /// Nearby/online rooms can send preset reactions; games on this phone only cannot.
    var canEmote: Bool { false }

    /// Seats the computer plays (including dropped guests handed to it).
    var botSeats: Set<Int> { Set(players.filter(\.bot).map { Int($0.seat) }) }

    fileprivate init(first: LudoState, seq: Int32) {
        latest = first
        self.seq = seq
    }

    fileprivate func deliver(_ state: LudoState, seq: Int32) {
        guard active else { return }
        // Rebroadcasts keep seq, and a restart's first state has no throw yet; only a throw
        // right after the shown state animates, the ones for the play order included.
        let thrown = state.lastRoll != nil || state.openingRolls.contains { $0.contains { $0.intValue != 0 } }
        let fresh = seq == self.seq + 1 && thrown
        self.seq = seq
        latest = state
        onUpdate?(LudoUpdate(state: state, fresh: fresh))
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
    /// Moves `pawn` (0...3) for `seat` with the pending roll. Returns false when nothing was sent.
    func movePawn(seat: Int, pawn: Int) -> Bool { false }
    /// Lets a computer roll or move if it is its turn. Called once the board is idle.
    func stepBot() {}
    func restart() {}
    func leave() { active = false; onUpdate = nil; emotes = []; points = [] }
    /// Sends a preset reaction from this device's seat. No-op when `canEmote` is false.
    func sendEmote(_ id: String) {}
    func sendPoint(_ spot: Int) {}
}

/// The authoritative table: on this device only, or hosting a nearby room.
final class LudoHostTable: LudoTable {
    private let session: HostSession<LudoState, LudoMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let seat: Int?
    private var ticker: SecondTicker?

    init(session: HostSession<LudoState, LudoMove>, mySeat: Int?, transport: Transport) {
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
            ticker = SecondTicker { [weak self, weak session] in
                guard let self, let session else { return }
                session.handoffPaused = self.onlineHost?.awaitingResume == true
                for s in session.expiredSeats() {
                    _ = session.replaceWithBot(seat: s.int32Value, bot: LudoBot(level: .normal))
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
        active && session.submitLocal(seat: Int32(seat), move: LudoMove(pawn: nil)) == nil
    }

    override func movePawn(seat: Int, pawn: Int) -> Bool {
        active && session.submitLocal(seat: Int32(seat), move: LudoMove(pawn: KotlinInt(int: Int32(pawn)))) == nil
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
    /// it) with that entry's token colour. With a single person their seat is "you"; with more
    /// the phone goes round. Same as Android.
    static func local(players: [LocalPlayer]) -> LudoTable {
        let transport = LocalTransport()
        let session = HostSession<LudoState, LudoMove>(rules: LudoSettings.rules, transport: transport, roomCode: "LOCAL")
        for p in players {
            if p.computer {
                _ = session.addBot(name: p.name, platform: .ios, bot: LudoBot(level: .normal))
            } else {
                _ = session.addLocalPlayer(
                    name: p.name,
                    platform: .ios,
                    avatar: nil,
                    cosmetics: CosmeticsStore.shared.wire()
                )
            }
        }
        _ = session.setColors(colors: players.map { KotlinInt(int: Int32($0.color)) })
        session.start()
        let people = players.indices.filter { !players[$0].computer }
        return LudoHostTable(session: session, mySeat: people.count == 1 ? people[0] : nil, transport: transport)
    }
}

/// A guest in a nearby room: rolls and pawn picks go to the host, snapshots come back.
final class LudoGuestTable: LudoTable {
    private let session: GuestSession<LudoState, LudoMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?

    init(session: GuestSession<LudoState, LudoMove>) {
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
        active && seat == mySeat && session.sendMove(move: LudoMove(pawn: nil)) != nil
    }

    override func movePawn(seat: Int, pawn: Int) -> Bool {
        active && seat == mySeat && session.sendMove(move: LudoMove(pawn: KotlinInt(int: Int32(pawn)))) != nil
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

/// Ludo choices stored on this device: the seat tiles and the rule options. Same keys
/// and defaults as Android (`sixToEnter`, `sixRollsAgain` and `captureRollsAgain` on).
enum LudoSettings {
    static let seatsKey = "ludo.seats"
    static let sixToEnterKey = "ludo.sixToEnter"
    static let sixRollsAgainKey = "ludo.sixRollsAgain"
    static let captureRollsAgainKey = "ludo.captureRollsAgain"
    static let firstFinishEndsKey = "ludo.firstFinishEnds"
    static let blocksStopPassingKey = "ludo.blocksStopPassing"
    /// One-shot: tower blocks became the normal rule (2026-12-17).
    private static let towerDefaultKey = "ludo.towerBlocksDefaultOn"

    /// Turns tower blocks on once, including phones that saved the old off default.
    static func migrateTowerDefault() {
        let defaults = UserDefaults.standard
        guard defaults.object(forKey: towerDefaultKey) == nil else { return }
        defaults.set(true, forKey: blocksStopPassingKey)
        defaults.set(true, forKey: towerDefaultKey)
    }

    private static func flag(_ key: String, _ fallback: Bool) -> Bool {
        UserDefaults.standard.object(forKey: key) as? Bool ?? fallback
    }

    static var options: LudoOptions {
        migrateTowerDefault()
        return LudoOptions(
            sixToEnter: flag(sixToEnterKey, true),
            sixRollsAgain: flag(sixRollsAgainKey, true),
            captureRollsAgain: flag(captureRollsAgainKey, true),
            firstFinishEnds: flag(firstFinishEndsKey, false),
            blocksStopPassing: flag(blocksStopPassingKey, true)
        )
    }

    /// Rules for a new host session, with the chosen options.
    static var rules: LudoRules { LudoRules(options: options) }
}
