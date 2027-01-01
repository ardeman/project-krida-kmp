import Foundation
import Shared
import SwiftUI

struct WerewolfUpdate {
    let state: WerewolfState
    let fresh: Bool
}

/// Werewolf session bridge: host or guest, fog-of-war via [WerewolfGame.viewFor]. Same shape as
/// `GapleTable` / `PerangKapalTable`.
@MainActor
class WerewolfTable: ObservableObject {
    @Published fileprivate(set) var players: [PlayerInfo] = []
    @Published fileprivate(set) var notice: String?
    @Published fileprivate(set) var waiting: Waiting?
    /// Filled link dots (0–4) per seat in Nearby / Online; empty when this phone only.
    @Published fileprivate(set) var linkBySeat: [Int: Int] = [:]
    @Published fileprivate(set) var emotes: [EmoteEvent] = []
    @Published fileprivate(set) var points: [PointEvent] = []
    @Published fileprivate(set) var claims: [ClaimEvent] = []
    private(set) var latest: WerewolfState
    var onUpdate: ((WerewolfUpdate) -> Void)?

    fileprivate(set) var active = true
    private var seq: Int32

    /// This player's seat. With several people on this phone: who acts in the open now, or −1.
    var mySeat: Int { 0 }
    /// Several people share this phone, so nobody is "you" and the board shows no role.
    var passing: Bool { false }
    func isMe(_ seat: Int) -> Bool { !passing && seat == mySeat }
    /// The person who holds the phone tonight; nil by day, once all are done, and in rooms.
    @Published fileprivate(set) var nightCard: WerewolfNightCard?
    /// What the seer on `nightCard` learns about `target`.
    func peek(_ target: Int) -> String { "" }
    /// The person on `nightCard` is done; `target` −1 for none.
    func finishNight(target: Int, heal: Bool) {}
    /// Colour index per seat picked on the play card; empty in rooms.
    fileprivate(set) var colors: [Int] = []
    func seatColor(_ seat: Int) -> Color { partySeatColor(seat, colors) }
    var isHost: Bool { false }
    var canEmote: Bool { false }
    var canClaim: Bool { false }
    var canRestart: Bool { false }
    /// Full authoritative state for phase timers on the host; nil for guests.
    var authority: WerewolfState? { nil }

    fileprivate init(first: WerewolfState, seq: Int32) {
        latest = first
        self.seq = seq
    }

    fileprivate func deliver(_ state: WerewolfState, seq: Int32) {
        guard active else { return }
        let fresh = seq == self.seq + 1
        self.seq = seq
        latest = state
        onUpdate?(WerewolfUpdate(state: state, fresh: fresh))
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

    func act(seat: Int, move: WerewolfMove) -> Bool { false }
    @discardableResult func stepBot() -> Bool { false }
    /// One bot discussion claim when phase is DISCUSS; false when none spoke. Host only.
    @discardableResult func stepDiscussClaim() -> Bool { false }
    func restart() {}
    func leave() { active = false; onUpdate = nil; emotes = []; points = []; claims = [] }
    func sendEmote(_ id: String) {}
    func sendPoint(_ spot: Int) {}
    func sendClaim(_ id: String, target: Int? = nil) {}
}

struct ClaimEvent: Identifiable, Equatable {
    let seat: Int
    let claimId: String
    let target: Int?
    let n: Int
    var id: Int { n }
    private static var next = 1
    init(seat: Int, claimId: String, target: Int?) {
        self.seat = seat
        self.claimId = claimId
        self.target = target
        n = ClaimEvent.next
        ClaimEvent.next += 1
    }
}

extension Array where Element == ClaimEvent {
    /// Session claim log (scrollable in the HUD); capped so a long table stays light.
    private static let claimLogMax = 48

    func plusClaim(seat: Int, id: String, target: Int?) -> [ClaimEvent] {
        Array((self + [ClaimEvent(seat: seat, claimId: id, target: target)]).suffix(Self.claimLogMax))
    }
}

final class WerewolfHostTable: WerewolfTable {
    private let session: HostSession<WerewolfState, WerewolfMove>
    private let transport: Transport
    private let onlineHost: OnlineHostTransport?
    private let seat: Int
    private let pass: WerewolfPass?
    private var ticker: SecondTicker?

    /// `people`: seats of the people when several share this phone.
    init(session: HostSession<WerewolfState, WerewolfMove>, mySeat: Int, transport: Transport, people: [Int] = []) {
        self.session = session
        let pass = people.count > 1 ? WerewolfPass(people: people.map { KotlinInt(int: Int32($0)) }) : nil
        self.pass = pass
        self.transport = transport
        onlineHost = transport as? OnlineHostTransport
        seat = mySeat
        super.init(first: pass?.board(state: session.state!) ?? Self.view(session.state!, mySeat), seq: session.seq)
        dealNightCard()
        onlineHost?.onResumeReconcile = { [weak session] peers in
            session?.reconcilePeers(presentPeers: Array(peers))
        }
        players = session.players
        session.onPlayersChanged = { [weak self] list in self?.playersChanged(list) }
        session.onStateChanged = { [weak self, weak session] state in
            guard let self, let session, let state else { return }
            self.playersChanged(session.players)
            self.dealNightCard()
            self.deliver(pass?.board(state: state) ?? Self.view(state, mySeat), seq: session.seq)
        }
        session.onEmote = { [weak self] seat, id in self?.showEmote(seat: seat.intValue, id: id) }
        session.onPoint = { [weak self] seat, spot in self?.showPoint(seat: seat.intValue, spot: spot.intValue) }
        session.onClaim = { [weak self] seat, id, target in
            self?.showClaim(seat: seat.intValue, id: id, target: target)
        }
        ticker = SecondTicker { [weak self, weak session] in
            guard let self, let session else { return }
            session.handoffPaused = self.onlineHost?.awaitingResume == true
            for s in session.expiredSeats() {
                _ = session.replaceWithBot(seat: s.int32Value, bot: WerewolfSettings.bot())
            }
            self.waiting = hostWaiting(players: session.players) { session.handOffInMs(seat: $0) }
            if !(self.transport is LocalTransport) {
                session.pingLinks()
                var bars: [Int: Int] = [:]
                for p in session.players {
                    bars[Int(p.seat)] = Int(session.linkBars(seat: p.seat))
                }
                self.linkBySeat = bars
            }
        }
        ticker?.start()
    }

    override var mySeat: Int { pass.map { Int($0.holder(state: session.state!)) } ?? seat }
    override var passing: Bool { pass != nil }
    override var isHost: Bool { true }
    override var canEmote: Bool { !(transport is LocalTransport) }
    override var canClaim: Bool { !passing }
    override var canRestart: Bool { true }
    override var authority: WerewolfState? { session.state }

    private static func view(_ state: WerewolfState, _ seat: Int) -> WerewolfState {
        WerewolfGame.shared.viewFor(state: state, seat: Int32(seat))
    }

    private func dealNightCard() {
        guard let pass, let state = session.state else { return }
        let holder = pass.nightSeat(state: state)
        nightCard = holder >= 0 ? pass.card(state: state, seat: holder) : nil
    }

    override func peek(_ target: Int) -> String { pass?.peek(state: session.state!, target: Int32(target)) ?? "" }

    override func finishNight(target: Int, heal: Bool) {
        guard active, let pass, let card = nightCard else { return }
        for kept in pass.finish(state: session.state!, seat: card.seat, target: Int32(target), heal: heal) {
            _ = session.submitLocal(seat: kept.seat, move: kept.move)
        }
        dealNightCard()
    }

    override func act(seat: Int, move: WerewolfMove) -> Bool {
        active && session.submitLocal(seat: Int32(seat), move: move) == nil
    }

    @discardableResult
    override func stepBot() -> Bool {
        // Computers wait at night until every person had the phone.
        guard active, nightCard == nil else { return false }
        return session.stepBot()
    }

    @discardableResult
    override func stepDiscussClaim() -> Bool {
        guard active, let state = session.state, state.phase == WerewolfPhase.shared.DISCUSS else {
            return false
        }
        let bots = players.filter { $0.bot && state.alive.indices.contains(Int($0.seat))
            && state.alive[Int($0.seat)].boolValue }.shuffled()
        for p in bots {
            let seat = Int(p.seat)
            guard let pick = WerewolfBot().chooseClaim(
                state: state, seat: Int32(seat), random: KotlinRandom.companion
            ) else { continue }
            guard let id = pick.first as? String else { continue }
            let target = pick.second as? KotlinInt
            if session.sendBotClaim(seat: Int32(seat), id: id, target: target) { return true }
        }
        return false
    }

    override func sendEmote(_ id: String) {
        guard active else { return }
        _ = session.sendEmote(seat: Int32(seat), id: id)
    }

    override func sendPoint(_ spot: Int) {
        guard active, canEmote else { return }
        _ = session.sendPoint(seat: Int32(seat), spot: Int32(spot))
    }

    override func sendClaim(_ id: String, target: Int? = nil) {
        guard active else { return }
        let t = target.map { KotlinInt(int: Int32($0)) }
        _ = session.sendClaim(seat: Int32(seat), id: id, target: t)
    }

    override func restart() {
        guard active, let full = session.state, WerewolfGame.shared.isFinished(state: full) else { return }
        claims = []
        emotes = []; points = []
        pass?.reset()
        session.restart()
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        transport.close()
    }

    /// You in seat 0 against enough computers to reach [players] (5–8). For simulator smoke /
    /// local practice without opening an Online room.
    static func vsComputer(you: String, players: Int = 5, colors: [Int] = [], computerName: (Int) -> String) -> WerewolfTable {
        let total = min(max(players, WerewolfSettings.minPlayers), WerewolfSettings.maxPlayers)
        let transport = LocalTransport()
        let session = HostSession<WerewolfState, WerewolfMove>(
            rules: StandardRules.shared.werewolf, transport: transport, roomCode: "LOCAL")
        _ = session.addLocalPlayer(name: you, platform: .ios)
        for i in 1..<total {
            _ = session.addBot(name: computerName(i), platform: .ios, bot: WerewolfSettings.bot())
        }
        session.start()
        let table = WerewolfHostTable(session: session, mySeat: 0, transport: transport)
        table.colors = colors
        return table
    }

    /// Everyone on this phone: `seats` says who is a person, a computer or empty. Several
    /// people pass the phone. Names
    /// count from 1; `colors` has one colour index per filled seat.
    static func onPhone(
        seats: [LocalSeat], colors: [Int] = [], personName: (Int) -> String, computerName: (Int) -> String
    ) -> WerewolfTable {
        let filled = seats.filter { $0 != .empty }
        let transport = LocalTransport()
        let session = HostSession<WerewolfState, WerewolfMove>(
            rules: WerewolfGame.shared, transport: transport, roomCode: "LOCAL")
        var people: [Int] = [], computers = 0
        for (seat, kind) in filled.enumerated() {
            if kind == .person {
                people.append(seat)
                _ = session.addLocalPlayer(name: personName(people.count), platform: .ios)
            } else {
                computers += 1
                _ = session.addBot(name: computerName(computers), platform: .ios, bot: WerewolfSettings.bot())
            }
        }
        session.start()
        let table = WerewolfHostTable(session: session, mySeat: 0, transport: transport, people: people)
        table.colors = colors
        return table
    }
}

final class WerewolfGuestTable: WerewolfTable {
    private let session: GuestSession<WerewolfState, WerewolfMove>
    private var away = GuestWaiting()
    private var ticker: SecondTicker?

    init(session: GuestSession<WerewolfState, WerewolfMove>) {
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

    override func act(seat: Int, move: WerewolfMove) -> Bool {
        guard active, seat == mySeat else { return false }
        return session.sendMove(move: move) != nil
    }

    override func sendEmote(_ id: String) {
        if active { session.sendEmote(id: id) }
    }

    override func sendPoint(_ spot: Int) {
        if active { session.sendPoint(spot: Int32(spot)) }
    }

    override func sendClaim(_ id: String, target: Int? = nil) {
        guard active else { return }
        let t = target.map { KotlinInt(int: Int32($0)) }
        session.sendClaim(id: id, target: t)
    }

    override func leave() {
        guard active else { return }
        super.leave()
        ticker?.stop()
        if session.finished, let code = session.roomCode { LastRoom.shared.clear(code) }
        session.leave()
    }
}

/// Target seats (5–8) and computer difficulty for This phone / quick-match practice.
enum WerewolfSettings {
    static let targetKey = "werewolf.target"
    static let levelKey = "werewolf.level"
    static let minPlayers = 5
    static let maxPlayers = 8

    static var target: Int {
        let v = UserDefaults.standard.integer(forKey: targetKey)
        return (minPlayers...maxPlayers).contains(v) ? v : maxPlayers
    }

    static let tilesKey = "werewolf.tiles"

    /// On this phone: the first seat is a person, the rest a person, a computer or empty.
    static func seats(_ text: String) -> [LocalSeat] {
        let before = LocalSeats.shared.firstSeats(filled: Int32(target), size: Int32(maxPlayers), others: .computer)
        let list = LocalSeats.shared.decode(text: text.isEmpty ? nil : text, size: Int32(maxPlayers), fallback: before)
        return LocalSeats.shared.fits(seats: list, minFilled: Int32(minPlayers)) ? list : before
    }

    static func setTarget(_ seats: Int) {
        UserDefaults.standard.set(min(max(seats, minPlayers), maxPlayers), forKey: targetKey)
    }

    static var botLevel: WerewolfBot.Level {
        get {
            // `integer(forKey:)` reads a missing key as 0, which is easy; medium is the default.
            guard let raw = UserDefaults.standard.object(forKey: levelKey) as? Int else { return .normal }
            let entries = WerewolfBot.Level.entries
            if raw >= 0 && raw < entries.count { return entries[raw] }
            return .normal
        }
        set { UserDefaults.standard.set(Int(newValue.ordinal), forKey: levelKey) }
    }

    static func bot() -> WerewolfBot { WerewolfBot(level: botLevel) }
}