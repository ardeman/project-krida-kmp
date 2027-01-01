import Shared
import SwiftUI

private func tr(_ key: String.LocalizationValue) -> String { String(localized: key, bundle: .app) }

// The plates sit on the scene, so they keep one look in light and dark, day and night.
private let plateFace = Color(hex: 0x1A2332)
private let plateInk = Color(hex: 0xF6EADC)

/// Night is quiet and tense, both ballots pulse, and the rest of the day is lighter.
func werewolfMusic(_ phase: String) -> Sounds.Music {
    switch phase {
    case WerewolfPhase.shared.NIGHT: .werewolfNight
    case WerewolfPhase.shared.VOTE, WerewolfPhase.shared.SHERIFF_ELECT: .werewolfVote
    default: .werewolfDay
    }
}

/// How long each narrator line runs, plus a short breath, so the next line waits for it.
enum WerewolfVoice {
    static let introMs = 4900
    static let verdictMs = 4300
    static let nightMs = 5000
    static let wakeMs = 4100
    static let newHeadMs = 2500
    /// Lead-in for an effect that plays before a line.
    static let shotMs = 900
    static let bellMs = 700
}

@MainActor
final class WerewolfGameModel: ObservableObject {
    @Published private(set) var state: WerewolfState
    @Published private(set) var phaseSeconds = 0
    @Published private(set) var auto = false
    @Published var showRole = false
    @Published var witchHealChoice: Bool?
    @Published var witchPoisonTarget: Int?

    let table: WerewolfTable
    var loading = false
    private let game = WerewolfGame.shared
    private let sounds = Sounds.shared
    private let lifetime = GameLifetime()
    private var phaseKey: String?
    /// Phase calls only; must not include acting seats (bots finishing night would re-play “Night!”).
    private var announcedAudioKey: String?
    private var announcedPhase: String?
    private var dawnAudioPlayed: Set<String> = []
    private var roleShown = false
    @Published private(set) var selectedTarget: Int?

    private static let botPause: Double = 1.2

    private func makeMove(target: Int? = nil, witchHeal: Bool? = nil, done: Bool = false, advance: Bool = false) -> WerewolfMove {
        WerewolfMove(
            target: target.map { KotlinInt(int: Int32($0)) },
            witchHeal: witchHeal.map { KotlinBoolean(bool: $0) },
            done: done,
            advance: advance
        )
    }

    init(table: WerewolfTable) {
        self.table = table
        state = table.latest
        table.onUpdate = { [weak self] update in
            guard let self, self.lifetime.active else { return }
            let before = self.state
            self.state = update.state
            self.playBoardEffects(before: before)
            self.syncPhaseTimer()
            self.maybeShowRole()
            if update.fresh { self.scheduleBot() }
        }
        syncPhaseTimer()
        maybeShowRole()
        scheduleBot()
    }

    var me: Int { table.mySeat }
    var alive: Bool { state.alive.indices.contains(me) && state.alive[me].boolValue }
    var myRole: String { state.roles.indices.contains(me) ? state.roles[me] : "" }
    var acting: Bool { game.actingSeats(state: ruleState).contains { $0.intValue == me } }
    /// The Hunter's shot and a fallen Sheriff's successor are picked by a player who is out.
    var lastPick: Bool {
        acting && (state.phase == WerewolfPhase.shared.HUNTER || state.phase == WerewolfPhase.shared.SUCCESSOR)
    }
    var canPlay: Bool { alive || lastPick }
    var finished: Bool { state.phase == WerewolfPhase.shared.FINISHED || state.winnerSide != nil }

    private var ruleState: WerewolfState { table.authority ?? state }

    func phaseTotal() -> Int {
        switch state.phase {
        case WerewolfPhase.shared.NIGHT:
            return Int(Krida.shared.WEREWOLF_NIGHT_MS / 1000)
        case WerewolfPhase.shared.DISCUSS:
            return Int(Krida.shared.WEREWOLF_DISCUSS_MS / 1000)
        default:
            return Int(Krida.shared.WEREWOLF_VOTE_MS / 1000)
        }
    }

    /// A ballot for each new vote, and a shimmer when this seer's peek comes back.
    private func playBoardEffects(before: WerewolfState) {
        let voting = state.phase == WerewolfPhase.shared.VOTE || state.phase == WerewolfPhase.shared.SHERIFF_ELECT
        let cast: (WerewolfState) -> Int = { s in s.votes.filter { ($0 as? KotlinInt) != nil }.count }
        if voting && before.phase == state.phase && cast(state) > cast(before) {
            sounds.play(.vote)
        }
        if let peek = state.seerPeekTarget?.intValue, peek != before.seerPeekTarget?.intValue {
            sounds.play(.peek)
        }
    }

    private func maybeShowRole() {
        guard !roleShown, !myRole.isEmpty, state.day <= 1 else { return }
        roleShown = true
        showRole = true
    }

    private func scheduleBot() {
        lifetime.launch("bot") { [self] in
            while loading { try await Task.sleep(for: .milliseconds(100)) }
            var guardCount = 0
            while lifetime.active && guardCount < 48 {
                try await Task.sleep(for: .seconds(Self.botPause))
                guardCount += 1
                if !table.stepBot() { break }
            }
        }
    }

    private func syncPhaseTimer() {
        let hostFlag = table.isHost ? "h" : "g"
        // Discuss keeps one wall clock; ready marks shrink actingSeats and must not reset it.
        // On a shared phone a computer's vote must not undo the pick being made, so only the holder counts.
        let actors: [Int] = state.phase == WerewolfPhase.shared.DISCUSS
            ? []
            : table.passing ? [me]
            : game.actingSeats(state: ruleState).map(\.intValue).sorted()
        let key = "\(state.phase)-\(state.day)-\(hostFlag)-\(actors)"
        guard key != phaseKey else { return }
        phaseKey = key
        lifetime.cancel("phase")
        lifetime.cancel("discuss-bots")
        phaseSeconds = phaseTotal()
        witchHealChoice = nil
        witchPoisonTarget = nil
        selectedTarget = nil
        auto = false
        maybeAnnouncePhase()

        if table.isHost, state.phase == WerewolfPhase.shared.DISCUSS {
            lifetime.launch("discuss-bots") { [self] in
                try await Task.sleep(for: .seconds(2))
                while lifetime.active, phaseKey == key {
                    _ = table.stepDiscussClaim()
                    try await Task.sleep(for: .seconds(3.5))
                }
            }
        }

        // Passed around, only the talk is timed: the rest waits for the phone to arrive.
        guard !finished, !table.passing || state.phase == WerewolfPhase.shared.DISCUSS else {
            phaseSeconds = 0
            return
        }
        lifetime.launch("phase") { [self] in
            let total = phaseTotal()
            var left = total
            while left > 0 {
                try await Task.sleep(for: .seconds(1))
                guard lifetime.active else { return }
                if phaseKey != key { return }
                left -= 1
                phaseSeconds = left
            }
            resolveTimeouts()
        }
    }

    private func audioAnnounceKey(_ state: WerewolfState) -> String {
        let deaths = state.lastDeaths.map(\.intValue).sorted()
        return "\(state.phase)-\(state.day)-\(deaths)-\(state.winnerSide ?? "")"
    }

    private func maybeAnnouncePhase() {
        let key = audioAnnounceKey(state)
        guard key != announcedAudioKey else { return }
        announcedAudioKey = key
        let previous = announcedPhase
        announcedPhase = state.phase
        lifetime.cancel("announce")
        announcePhase(key: key, previous: previous)
    }

    private func resolveTimeouts() {
        let full = ruleState
        if table.isHost {
            if full.phase == WerewolfPhase.shared.DISCUSS {
                _ = table.act(seat: 0, move: makeMove(advance: true))
                return
            }
            for seat in game.actingSeats(state: full) {
                let s = Int(seat.int32Value)
                if pending(full, seat: s),
                   let move = game.timeoutMove(state: full, seat: Int32(s), random: KotlinRandom.companion) {
                    _ = table.act(seat: s, move: move)
                }
            }
            scheduleBot()
            return
        }
        guard acting, canPlay else { return }
        auto = true
        lifetime.launch("auto") { [self] in
            try await Task.sleep(for: .seconds(Double(Krida.shared.AUTO_PLAY_MS) / 1000))
            guard acting, canPlay else { return }
            if let move = game.timeoutMove(state: ruleState, seat: Int32(me), random: KotlinRandom.companion) {
                _ = table.act(seat: me, move: move)
            }
        }
    }

    private func pending(_ state: WerewolfState, seat: Int) -> Bool {
        switch state.phase {
        case WerewolfPhase.shared.NIGHT:
            return game.nightActors(state: state).map(\.intValue).contains(seat)
                && state.nightDone.indices.contains(seat) && !state.nightDone[seat].boolValue
        case WerewolfPhase.shared.VOTE, WerewolfPhase.shared.SHERIFF_ELECT:
            // KMP exposes List<Int?> as NSArray; an unset vote is missing KotlinInt.
            return state.votes.indices.contains(seat) && (state.votes[seat] as? KotlinInt) == nil
        case WerewolfPhase.shared.HUNTER:
            return state.hunterSeat?.intValue == seat
        case WerewolfPhase.shared.SUCCESSOR:
            return state.successorFrom?.intValue == seat
        default: return false
        }
    }

    func pickTarget(_ seat: Int) {
        guard acting, canPlay else { return }
        selectedTarget = seat
        sounds.play(.tap)
    }

    func abstain() {
        guard acting else { return }
        _ = submit(makeMove(target: -1))
    }

    func markDiscussReady() {
        guard state.phase == WerewolfPhase.shared.DISCUSS, alive else { return }
        guard !state.isDiscussReady(seat: Int32(me)) else { return }
        _ = submit(makeMove(done: true))
    }

    func confirmTarget() {
        guard acting, let t = selectedTarget else { return }
        _ = submit(makeMove(target: t))
    }

    func skipNight() {
        guard acting, state.phase == WerewolfPhase.shared.NIGHT else { return }
        let role = myRole
        if role == WerewolfRole.shared.WITCH {
            finishWitch(heal: false, poison: -1)
            return
        }
        if role == WerewolfRole.shared.VILLAGER || state.nightDone[me].boolValue {
            _ = submit(makeMove(done: true))
            return
        }
        _ = submit(makeMove(target: -1, done: true))
    }

    /// The person with the phone tonight is done; computers go on once everybody was.
    func finishNight(target: Int, heal: Bool) {
        table.finishNight(target: target, heal: heal)
        if table.nightCard == nil { scheduleBot() }
    }

    func startVote() {
        guard state.phase == WerewolfPhase.shared.DISCUSS else { return }
        _ = table.act(seat: 0, move: makeMove(advance: true))
    }

    func setWitchHeal(_ heal: Bool) {
        witchHealChoice = heal
    }

    func confirmWitch() {
        let poison = witchPoisonTarget ?? selectedTarget ?? -1
        finishWitch(heal: witchHealChoice ?? false, poison: poison)
    }

    private func finishWitch(heal: Bool, poison: Int) {
        _ = submit(makeMove(target: poison >= 0 ? poison : -1, witchHeal: heal, done: true))
    }

    private func submit(_ move: WerewolfMove) -> Bool {
        auto = false
        sounds.play(.tap)
        return table.act(seat: me, move: move)
    }

    func resumeManual() {
        auto = false
        phaseSeconds = phaseTotal()
    }

    /// Host Play again: new deal at the same table; reset phase audio / role card.
    func restart() {
        guard lifetime.active, table.canRestart else { return }
        announcedAudioKey = nil
        announcedPhase = nil
        dawnAudioPlayed = []
        phaseKey = nil
        roleShown = false
        showRole = false
        phaseSeconds = 0
        auto = false
        table.restart()
    }

    func stop() {
        lifetime.stop()
        table.leave()
        sounds.stopGameAudio()
    }

    /// Wake calls for the night roles still in play.
    private func nightCalls() -> [Sounds.Line] {
        // Passed around, a call for a role would match whoever holds the phone.
        table.passing ? [] : game.nightCallRoles(state: state).compactMap { role in
            switch role {
            case WerewolfRole.shared.WEREWOLF: .wolvesWake
            case WerewolfRole.shared.SEER: .seerWake
            case WerewolfRole.shared.DOCTOR: .doctorWake
            case WerewolfRole.shared.WITCH: .witchWake
            default: nil
            }
        }
    }

    /// Dawn / peaceful VO once per death signature (election must not replay it).
    private func playDawnRevealIfNeeded(announceKey key: String) async throws {
        let deaths = state.lastDeaths.map(\.intValue).sorted()
        let dawnKey = "dawn-\(state.day)-\(deaths)"
        let nightReveal = state.lastDeaths.isEmpty || state.lastDeaths.indices.contains {
            state.lastDeathCauses.indices.contains($0) && state.lastDeathCauses[$0] != "lynch"
        }
        guard !dawnAudioPlayed.contains(dawnKey), nightReveal else { return }
        dawnAudioPlayed.insert(dawnKey)
        sounds.play(.dawn)
        try await Task.sleep(for: .milliseconds(350))
        guard lifetime.active, announcedAudioKey == key else { return }
        if state.lastDeaths.isEmpty {
            sounds.say(.peaceful)
        } else {
            sounds.say(.dawn)
        }
        // Narrative dawn / peaceful lines run ~3.5–4.1 s.
        try await Task.sleep(for: .milliseconds(4300))
        guard lifetime.active, announcedAudioKey == key else { return }
        if let idx = state.lastDeaths.firstIndex(where: { $0.intValue == me }),
           state.lastDeathCauses.indices.contains(idx),
           state.lastDeathCauses[idx] != "lynch" {
            sounds.say(.youDied)
            try await Task.sleep(for: .milliseconds(1800))
            guard lifetime.active, announcedAudioKey == key else { return }
        }
    }

    /// Speaks [line], then waits [ms] so the next line does not cut it off.
    private func say(_ line: Sounds.Line, thenWait ms: Int, key: String) async throws {
        sounds.say(line)
        try await Task.sleep(for: .milliseconds(ms))
        guard lifetime.active, announcedAudioKey == key else { throw CancellationError() }
    }

    /// Night / dawn / day / vote calls with transition SFX; spaced so lines don’t overlap.
    /// [previous] is the phase of the last call, so a vote result or a new head is told once.
    private func announcePhase(key: String, previous: String?) {
        lifetime.launch("announce") { [self] in
            // Use announcedAudioKey (not phaseKey — that changes when bots act).
            let fromVote = previous == WerewolfPhase.shared.VOTE
            let lynched = state.lastDeathCauses.contains("lynch")
            if previous == WerewolfPhase.shared.HUNTER && state.lastDeathCauses.contains("hunter") {
                sounds.play(.shot)
                try await Task.sleep(for: .milliseconds(WerewolfVoice.shotMs))
                guard lifetime.active, announcedAudioKey == key else { return }
            }
            switch state.phase {
            case WerewolfPhase.shared.NIGHT:
                if previous == nil && state.day == 1 {
                    try await say(.intro, thenWait: WerewolfVoice.introMs, key: key)
                } else if fromVote {
                    try await say(lynched ? .lynched : .noLynch, thenWait: WerewolfVoice.verdictMs, key: key)
                }
                sounds.play(.night)
                try await Task.sleep(for: .milliseconds(350))
                guard lifetime.active, announcedAudioKey == key else { return }
                try await say(.night, thenWait: WerewolfVoice.nightMs, key: key)
                for line in nightCalls() {
                    try await say(line, thenWait: WerewolfVoice.wakeMs, key: key)
                }
            case WerewolfPhase.shared.HUNTER, WerewolfPhase.shared.SUCCESSOR:
                if fromVote {
                    try await say(.lynched, thenWait: WerewolfVoice.verdictMs, key: key)
                } else {
                    try await playDawnRevealIfNeeded(announceKey: key)
                    guard lifetime.active, announcedAudioKey == key else { return }
                }
                sounds.say(state.phase == WerewolfPhase.shared.HUNTER ? .hunterShot : .successor)
            case WerewolfPhase.shared.SHERIFF_ELECT:
                try await playDawnRevealIfNeeded(announceKey: key)
                guard lifetime.active, announcedAudioKey == key else { return }
                sounds.say(.election)
            case WerewolfPhase.shared.DISCUSS:
                try await playDawnRevealIfNeeded(announceKey: key)
                guard lifetime.active, announcedAudioKey == key else { return }
                if previous == WerewolfPhase.shared.SHERIFF_ELECT || previous == WerewolfPhase.shared.SUCCESSOR {
                    sounds.play(.bell)
                    try await Task.sleep(for: .milliseconds(WerewolfVoice.bellMs))
                    guard lifetime.active, announcedAudioKey == key else { return }
                    try await say(.newHead, thenWait: WerewolfVoice.newHeadMs, key: key)
                }
                sounds.say(.day)
            case WerewolfPhase.shared.VOTE:
                sounds.say(.vote)
            case WerewolfPhase.shared.FINISHED:
                let town = state.winnerSide == "town"
                let mySide = state.teamOf(seat: Int32(me))
                let won = table.passing || (town && mySide == "town") || (!town && mySide == "wolves")
                sounds.play(won ? .win : .lose)
                try await Task.sleep(for: .milliseconds(400))
                guard lifetime.active, announcedAudioKey == key else { return }
                sounds.say(town ? .townWin : .wolvesWin)
            default:
                break
            }
        }
    }
}

struct WerewolfView: View {
    let table: WerewolfTable
    let onExit: () -> Void

    var body: some View {
        WerewolfBoardView(table: table, onExit: onExit)
    }
}

@MainActor
private final class WerewolfVillageHolder: ObservableObject {
    let scene: WerewolfScene
    init(colors: [Int]) { scene = WerewolfScene(colors: colors) }
}

private struct WerewolfBoardView: View {
    @ObservedObject var table: WerewolfTable
    @StateObject private var model: WerewolfGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var confirmingLeave = false
    /// A `StateObject` so the 3D view is built once, not on every redraw of the parent.
    @StateObject private var village: WerewolfVillageHolder
    @State private var labelPoints: [SeatSpot] = []
    /// A claim waiting for its player: tap one on the board.
    @State private var asking: String?
    @State private var beating = false
    /// Seats whose Eliminated nameplate is held until their dawn/lynch beat ends.
    @State private var beatingSinks: Set<Int> = []
    @State private var autoSkipBeats = false
    @State private var playedBeats: Set<String> = []
    @State private var winBeatDone = false
    @State private var finale = FinaleClock()
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall
    /// Safe area of the stage. Same source Ludo uses for the island side.
    @State private var sideInsets = EdgeInsets()
    private var side: CGFloat { (tall ? 16 : 24) * s }
    let onExit: () -> Void

    init(table: WerewolfTable, onExit: @escaping () -> Void) {
        self.table = table
        _model = StateObject(wrappedValue: WerewolfGameModel(table: table))
        _village = StateObject(wrappedValue: WerewolfVillageHolder(colors: table.colors))
        self.onExit = onExit
    }

    private var state: WerewolfState { model.state }
    private var night: Bool { state.phase == WerewolfPhase.shared.NIGHT }
    var body: some View {
        GeometryReader { outer in
            board
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
    }

    private var board: some View {
        ZStack(alignment: .top) {
            Theme.backdropGradient
            VStack(spacing: 8 * s) {
                header
                    .clearPunchHole(hole, .topLeading, already: side)
                    .clearTopCamera(hole, already: side)
                    .zIndex(1)
                Group {
                    if tall {
                        VStack(spacing: 8 * s) {
                            villagePanel
                            sidePanel.frame(maxWidth: .infinity).frame(height: 340 * s)
                        }
                    } else {
                        HStack(spacing: 10 * s) {
                            villagePanel
                            sidePanel.frame(maxHeight: .infinity).frame(width: 282 * s)
                        }
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .liftAbovePunchHole(hole, already: 12 * s)
                .dropBelowTopCamera(hole)
            }
            .padding(.horizontal, side)
            .padding(.vertical, 12 * s)
            .gameHudSafePadding(tall: tall, scale: s, horizontal: side, vertical: 12 * s, geometry: sideInsets)
            notices
            if model.showRole { roleCard }
            if let card = table.nightCard, !beating {
                WerewolfNightCardView(table: table, card: card) { model.finishNight(target: $0, heal: $1) }
                    .id("\(state.day)-\(card.seat)")
            }
            if model.finished, winBeatDone {
                WinFinaleGate(clock: finale, entries: finaleEntries, banner: finaleBanner) { resultCard }
            }
            if confirmingLeave {
                HostLeaveConfirm(
                    onCancel: { confirmingLeave = false },
                    onConfirm: { confirmingLeave = false; exit() }
                )
            }
        }
        // Edge to edge, then one island inset from gameHudSafePadding (same as Ludo); without
        // this the stage's inset and the HUD's stack into a wide empty band.
        .ignoresSafeArea()
        .finalePush(finale)
        .foregroundStyle(Theme.ink)
        .onAppear {
            village.scene.onLabelsProjected = { labelPoints = $0 }
            syncVillage()
        }
        .onChange(of: villageSyncKey) { _, _ in syncVillage() }
        .onChange(of: beating) { _, _ in syncVillage() }
        .onChange(of: state.phase) { _, _ in asking = nil }
        // Claim chips: the speaker hops with a bubble on the village and the others turn to look.
        .onChange(of: table.claims.last?.n) { _, _ in
            guard let claim = table.claims.last else { return }
            village.scene.claim(seat: claim.seat, target: claim.target)
        }
        .gameMusic(werewolfMusic(state.phase))
        .onGameRemoval {
            village.scene.onLabelsProjected = nil
            village.scene.destroy()
            model.stop()
        }
        .sheet(isPresented: $showRules) { WerewolfRulesSheet() }
    }

    /// Phase / deaths / votes / pick — drives the village ring without requiring Equatable state.
    private var villageSyncKey: String {
        let deaths = state.lastDeaths.map(\.intValue)
        let causes = state.lastDeathCauses
        let votes = state.votes.map { ($0 as? KotlinInt)?.intValue ?? -9 }
        let alive = state.alive.map { $0.boolValue ? 1 : 0 }
        return "\(state.phase)-\(state.day)-\(deaths)-\(causes)-\(votes)-\(alive)-\(state.sheriff?.intValue ?? -1)-\(state.winnerSide ?? "")-\(model.selectedTarget ?? -1)-\(autoSkipBeats)"
    }

    private var focusSeat: Int? {
        if let pick = model.selectedTarget { return pick }
        if state.phase == WerewolfPhase.shared.VOTE || state.phase == WerewolfPhase.shared.SHERIFF_ELECT {
            return topVotedSeat(state)
        }
        let me = model.me
        guard state.alive.indices.contains(me), state.alive[me].boolValue else { return nil }
        return me
    }

    private func syncVillage() {
        let scene = village.scene
        scene.applyBoard(state: state, me: model.me, focusSeat: focusSeat)
        guard !scene.beating, !beating else { return }
        guard let next = nextVillageBeat(state: state, played: playedBeats) else { return }
        playedBeats.insert(next.key)
        if autoSkipBeats {
            // Settle graves without the motion (pending deaths must not stay standing).
            scene.playBeat(next.kind, sinkSeats: next.sinks)
            scene.skipBeat()
            beatingSinks = []
            if next.kind == .winTown || next.kind == .winWolves { winBeatDone = true }
            return
        }
        beatingSinks = (next.kind == .dawn || next.kind == .lynch) ? Set(next.sinks) : []
        if next.kind == .lynch {
            Sounds.shared.play(.fire)
        } else if next.kind == .dawn && !next.sinks.isEmpty {
            Sounds.shared.play(.fall)
        }
        beating = true
        scene.onBeatEnded = {
            beating = false
            beatingSinks = []
            if next.kind == .winTown || next.kind == .winWolves { winBeatDone = true }
        }
        scene.playBeat(next.kind, sinkSeats: next.sinks)
    }

    private func skipVillageBeat() {
        guard village.scene.beating || beating else { return }
        autoSkipBeats = true
        village.scene.skipBeat()
        beating = false
        beatingSinks = []
    }

    private var holdEliminated: Set<Int> {
        deathBadgeHold(state: state, played: playedBeats, beating: beating, beatingSinks: beatingSinks)
    }

    private func exit() {
        village.scene.onLabelsProjected = nil
        village.scene.destroy()
        model.stop()
        ads.afterGame(then: onExit)
    }

    /// Host of a linked room: confirm before ending the game for every guest.
    private func requestExit() {
        if table.isHost && table.canEmote { confirmingLeave = true } else { exit() }
    }

    private func seatName(_ seat: Int) -> String {
        table.isMe(seat) ? String(localized: "You", bundle: .app) : table.name(seat)
    }

    private var header: some View {
        HStack(spacing: 8 * s) {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
            VStack(alignment: .leading, spacing: 0) {
                Text(tr("Werewolf")).font(Theme.font(18 * s, .black)).minimumScaleFactor(0.7)
                Text("\(tr("Day \(state.day)")) · \(headline)")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .minimumScaleFactor(0.8)
            }
            .lineLimit(1)
            .padding(.leading, 4 * s)
            .frame(maxWidth: .infinity, alignment: .leading)
            if !model.finished, !table.passing || model.phaseSeconds > 0 {
                TurnTimer(
                    seconds: model.phaseSeconds, total: model.phaseTotal(), auto: model.auto,
                    size: 44, onResume: model.resumeManual
                )
            }
            EmoteHud(canEmote: table.canEmote, emotes: table.emotes, playerName: seatName, onSend: table.sendEmote, s: s)
            SoundToggles()
            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
        }
    }

    /// Living seats the local player may tap on the board, or nil when not picking.
    private var boardPickSeats: Set<Int>? {
        guard !beating, model.canPlay, asking != nil || model.acting else { return nil }
        let living = Set((0..<Int(state.players)).filter {
            state.alive.indices.contains($0) && state.alive[$0].boolValue
        })
        let me = model.me
        switch state.phase {
        case WerewolfPhase.shared.DISCUSS:
            return asking == nil ? nil : living.subtracting([me])
        case WerewolfPhase.shared.NIGHT:
            switch model.myRole {
            case WerewolfRole.shared.WITCH:
                // Heal buttons first (local choice or already spent); then poison on the board.
                if !state.witchPoisonLeft { return nil }
                if state.witchHealLeft && model.witchHealChoice == nil { return nil }
                return living.subtracting([me])
            case WerewolfRole.shared.DOCTOR:
                return living
            case WerewolfRole.shared.WEREWOLF, WerewolfRole.shared.SEER:
                return living.subtracting([me])
            default:
                return nil
            }
        case WerewolfPhase.shared.VOTE, WerewolfPhase.shared.SHERIFF_ELECT,
             WerewolfPhase.shared.HUNTER, WerewolfPhase.shared.SUCCESSOR:
            return living.subtracting([me])
        default:
            return nil
        }
    }

    private func boardPick(_ seat: Int) {
        guard let seats = boardPickSeats, seats.contains(seat) else { return }
        if state.phase == WerewolfPhase.shared.DISCUSS {
            if let asking { table.sendClaim(asking, target: seat) }
            asking = nil
            Sounds.shared.play(.tap)
            return
        }
        model.pickTarget(seat)
        // Passed around, a second tap would vote for the next person: confirm in the panel.
        if table.passing { return }
        if model.myRole == WerewolfRole.shared.WITCH, state.phase == WerewolfPhase.shared.NIGHT {
            model.confirmWitch()
        } else {
            model.confirmTarget()
        }
    }

    /// One line over a villager's head (or under the front row's feet): face, name, number and
    /// marks. Gold rim only on seats this player can pick now.
    private func seatPlate(_ seat: Int) -> some View {
        let alive = state.alive.indices.contains(seat) && state.alive[seat].boolValue
        // Keep the plate looking “living” until the sink beat finishes (matches the 3D body).
        let out = !alive && !holdEliminated.contains(seat)
        let selectable = boardPickSeats?.contains(seat) == true
        let selected = model.selectedTarget == seat
        let shape = RoundedRectangle(cornerRadius: 10 * s)
        let mine = seat == table.mySeat && !model.myRole.isEmpty
        let act = {
            if selectable { boardPick(seat) }
            else if mine { model.showRole = true }
            else if table.canEmote { table.sendPoint(seat) }
        }
        return VStack(spacing: 0) {
            HStack(spacing: 4 * s) {
                if state.players < 7 { seatFace(seat, size: 16) }
                Text(seatName(seat)).font(Theme.font(11 * s, .black)).strikethrough(out)
                Text(verbatim: "\(seat + 1)").font(Theme.font(9 * s, .black)).opacity(0.7)
                if state.sheriff?.intValue == seat, !out {
                    Image(systemName: "star.fill").font(.system(size: 9 * s)).foregroundStyle(Theme.gold)
                        .accessibilityLabel(tr("Sheriff"))
                }
                if seatHasVoted(seat) {
                    Text(verbatim: "✓").font(Theme.font(11 * s, .black)).foregroundStyle(Theme.gold)
                        .accessibilityLabel(tr("Voted"))
                }
                if out { Color.clear.frame(width: 0, height: 0).accessibilityLabel(tr("Eliminated")) }
            }
            // A seat the Seer just peeked; the player's own role is in the panel.
            if state.seerPeekTarget?.intValue == seat, let role = state.seerPeekRole, !role.isEmpty, !model.finished {
                Text(werewolfRoleName(role)).font(Theme.font(10 * s, .bold)).foregroundStyle(Theme.gold)
            }
            if table.canEmote { LinkDots(bars: table.linkBySeat[seat] ?? 0, s: s) }
        }
        .lineLimit(1)
        .foregroundStyle(plateInk)
        .padding(.horizontal, 6 * s)
        .padding(.vertical, 3 * s)
        .background(selected ? Theme.accent : plateFace.opacity(0.9), in: shape)
        .overlay(shape.strokeBorder(
            selected ? .white : selectable ? Theme.gold : .white.opacity(0.35),
            lineWidth: selected || selectable ? 2 : 1
        ))
        .opacity(out ? 0.6 : 1)
        .contentShape(shape)
        .onTapGesture(perform: act)
        .allowsHitTesting(selectable || mine || table.canEmote)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(selectable || mine || table.canEmote ? .isButton : [])
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityAction(.default, act)
    }

    /// The seat's picture, or its number on the seat colour.
    @ViewBuilder
    private func seatFace(_ seat: Int, size: CGFloat) -> some View {
        let avatar = table.players.avatar(of: seat)
        if table.botSeats.contains(seat) {
            BotFace(avatar: avatar, size: size)
        } else if let avatar {
            SeatAvatar(avatar: avatar, color: table.seatColor(seat), size: size)
        } else {
            Image(systemName: "person.fill")
                .font(.system(size: size * 0.55 * s))
                .foregroundStyle(.white)
                .frame(width: size * s, height: size * s)
                .background(table.seatColor(seat), in: Circle())
        }
    }

    private func seatHasVoted(_ seat: Int) -> Bool {
        let voting = state.phase == WerewolfPhase.shared.VOTE
            || state.phase == WerewolfPhase.shared.SHERIFF_ELECT
        guard voting,
              state.alive.indices.contains(seat), state.alive[seat].boolValue,
              state.votes.indices.contains(seat)
        else { return false }
        return (state.votes[seat] as? KotlinInt) != nil
    }

    private var headline: String {
        let phase = WerewolfPhase.shared
        let dawn = beating && ![phase.NIGHT, phase.VOTE, phase.FINISHED].contains(state.phase)
        return dawn ? tr("Dawn") : phaseTitle
    }

    private var villagePanel: some View {
        let crowded = state.players >= 7
        return ZStack(alignment: .bottomTrailing) {
            RealityBoardHost(view: village.scene.view).allowsHitTesting(false)
            PlateLayout(edge: 4 * s, aside: crowded ? 28 * s : 0) {
                ForEach(Array(labelPoints.enumerated()), id: \.offset) { seat, spot in
                    if seat < Int(state.players) {
                        seatPlate(seat)
                            .layoutValue(key: PlateSpot.self, value: spot)
                            .layoutValue(key: PlateWidth.self, value: (crowded ? 92 : 112) * s)
                    }
                }
            }
            BoardPoints(
                points: table.points,
                players: table.players,
                nameOf: seatName,
                colorOf: { table.seatColor($0) },
                at: { seat in labelPoints.indices.contains(seat) ? labelPoints[seat].point : nil },
            )
            if beating {
                Button(action: skipVillageBeat) { Text(tr("Skip")) }
                    .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    .padding(10 * s)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(LinearGradient(
            colors: night ? [Color(hex: 0x1A2332), Color(hex: 0x0F1520)] : [Color(hex: 0xB9D4EF), Color(hex: 0xF3E6D2)],
            startPoint: .top, endPoint: .bottom
        ))
        .clipShape(RoundedRectangle(cornerRadius: 20 * s))
        .contentShape(Rectangle())
        .onTapGesture { if beating { skipVillageBeat() } }
    }

    // MARK: The panel beside (or under) the village

    private var sidePanel: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            HStack(spacing: 8 * s) {
                if !model.myRole.isEmpty { roleTag }
                Spacer(minLength: 0)
                if !beating { dawnNote }
            }
            if beating || model.finished {
                heading(headline)
                Spacer(minLength: 0)
            } else if table.passing {
                passActions
            } else if !model.canPlay {
                heading(tr("You died"))
                claimFeed
            } else {
                actions
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .padding(14 * s)
        .clay(RoundedRectangle(cornerRadius: 20 * s))
    }

    /// This player's role; tap for what it does.
    private var roleTag: some View {
        Button { model.showRole = true } label: {
            HStack(spacing: 5 * s) {
                Image(systemName: roleIcon(model.myRole)).font(.system(size: 13 * s, weight: .bold))
                Text(werewolfRoleName(model.myRole)).font(Theme.font(14 * s, .black)).lineLimit(1)
            }
            .foregroundStyle(roleColor(model.myRole))
            .frame(minHeight: 22 * s)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .fixedSize()
        .accessibilityHint(tr("Your role"))
    }

    @ViewBuilder
    private var dawnNote: some View {
        // "You died" already covers this player.
        let fallen = state.lastDeaths.map(\.intValue).filter { table.passing || $0 != model.me }
        if !fallen.isEmpty, !night {
            let names = fallen.map(table.name).joined(separator: ", ")
            // "Last night" only when nobody in the list was lynched or shot by day.
            let byDay = state.lastDeathCauses.contains { $0 == "lynch" || $0 == "hunter" }
            Text(byDay ? tr("Eliminated: \(names)") : tr("Eliminated last night: \(names)"))
                .font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.error)
                .lineLimit(1).minimumScaleFactor(0.7)
        } else if state.phase == WerewolfPhase.shared.DISCUSS, state.lastDeaths.isEmpty {
            Text(tr("Peaceful night")).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted).lineLimit(1)
        }
    }

    private func heading(_ text: String) -> some View {
        Text(text).font(Theme.font(17 * s, .black)).lineLimit(2)
    }

    private func note(_ text: String) -> some View {
        Text(text).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func label(_ text: String) -> some View {
        Text(text).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center).frame(maxWidth: .infinity)
    }

    private func secondary(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { label(title) }.buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
    }

    @ViewBuilder
    private var actions: some View {
        let phase = WerewolfPhase.shared
        if state.phase == phase.DISCUSS {
            discussion
        } else {
            let voting = state.phase == phase.VOTE || state.phase == phase.SHERIFF_ELECT
            let witch = night && model.acting && model.myRole == WerewolfRole.shared.WITCH
            let healing = witch && state.witchHealLeft && model.witchHealChoice == nil
            if !model.acting {
                heading(tr("Waiting for others…"))
            } else if witch {
                heading(healing ? tr("Heal tonight’s victim?") : state.witchPoisonLeft ? tr("Poison someone") : headline)
            } else {
                heading(actionPrompt)
            }
            if boardPickSeats != nil { note(tr("Tap a name on the board to choose.")) }
            if voting {
                let living = livingSeats
                note(tr("Voted \(living.filter(seatHasVoted).count) / \(living.count)"))
            }
            if night { Spacer(minLength: 0) } else { claimFeed }
            if model.acting {
                if healing {
                    Button { decideHeal(true) } label: { label(tr("Heal the victim")) }.buttonStyle(PrimaryButtonStyle())
                    secondary(tr("Skip heal")) { decideHeal(false) }
                } else if witch, state.witchPoisonLeft {
                    secondary(tr("Skip poison")) {
                        model.witchPoisonTarget = -1
                        model.confirmWitch()
                    }
                } else if night {
                    secondary(tr("Pass tonight")) { model.skipNight() }
                } else if state.phase == phase.VOTE {
                    secondary(tr("Abstain")) { model.abstain() }
                }
            }
        }
    }

    /// People pass this phone: who acts now, by name, and never a role.
    @ViewBuilder
    private var passActions: some View {
        let phase = WerewolfPhase.shared
        if state.phase == phase.DISCUSS {
            heading(tr("Put the phone in the middle and talk it over."))
            claimFeed
            Button { model.startVote() } label: { label(tr("Start the vote")) }.buttonStyle(PrimaryButtonStyle())
        } else if model.me < 0 {
            heading(tr("Waiting for others…"))
            Spacer(minLength: 0)
        } else {
            HStack(spacing: 8 * s) {
                seatFace(model.me, size: 28)
                heading(table.name(model.me))
            }
            heading(actionPrompt)
            note(tr("Tap a name on the board to choose."))
            if state.phase == phase.VOTE || state.phase == phase.SHERIFF_ELECT {
                let living = livingSeats
                note(tr("Voted \(living.filter(seatHasVoted).count) / \(living.count)"))
            }
            Spacer(minLength: 0)
            if state.phase == phase.VOTE { secondary(tr("Abstain")) { model.abstain() } }
            Button { model.confirmTarget() } label: {
                label(model.selectedTarget.map { tr("Vote for \(table.name($0))") } ?? tr("Tap a player"))
            }
            .buttonStyle(PrimaryButtonStyle())
            .opacity(model.selectedTarget == nil ? 0.5 : 1)
            .disabled(model.selectedTarget == nil)
        }
    }

    private var livingSeats: [Int] {
        (0..<Int(state.players)).filter { state.alive.indices.contains($0) && state.alive[$0].boolValue }
    }

    private func decideHeal(_ heal: Bool) {
        model.setWitchHeal(heal)
        if !state.witchPoisonLeft { model.confirmWitch() }
    }

    @ViewBuilder
    private var discussion: some View {
        let living = livingSeats
        let ready = living.filter { state.isDiscussReady(seat: Int32($0)) }.count
        if asking != nil {
            Text(tr("About whom? Tap a player.")).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.accent)
        }
        if table.claims.isEmpty {
            note(tr("Tap a claim to speak, then Ready."))
            Spacer(minLength: 0)
        } else {
            claimFeed
        }
        if table.canClaim { claimChips }
        if state.isDiscussReady(seat: Int32(model.me)) {
            Text("\(tr("You're ready")) · \(ready) / \(living.count)")
                .font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                .frame(maxWidth: .infinity).frame(height: 44 * s)
        } else {
            Button { model.markDiscussReady() } label: { label("\(tr("Ready")) · \(ready) / \(living.count)") }
                .buttonStyle(PrimaryButtonStyle())
        }
    }

    /// Two a row, so all eight show without scrolling.
    private var claimChips: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 5 * s), count: 2), spacing: 5 * s) {
            ForEach(Array(WerewolfClaims.shared.ALL), id: \.id) { item in
                let on = asking == item.id
                Button {
                    Sounds.shared.play(.tap)
                    asking = item.needsTarget && !on ? item.id : nil
                    if !item.needsTarget { table.sendClaim(item.id) }
                } label: {
                    Text(claimLine(item.id, target: "…"))
                        .font(Theme.font(12 * s, .bold))
                        .foregroundStyle(on ? .white : Theme.ink)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .padding(.horizontal, 6 * s)
                        .frame(maxWidth: .infinity, minHeight: 36 * s)
                        .background(on ? Theme.accent : Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
                }
                .buttonStyle(.plain)
            }
        }
    }

    /// Claim feed labels always include the seat number (bots keep their picked name).
    private func shortSeatName(_ seat: Int) -> String {
        if table.isMe(seat) { return seatName(seat) }
        return namedSeat(seatName(seat), seat)
    }

    /// Everything said so far, newest at the bottom.
    private var claimFeed: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 3 * s) {
                    ForEach(table.claims) { event in
                        let line = claimLine(event.claimId, target: event.target.map(shortSeatName))
                        HStack(alignment: .top, spacing: 5 * s) {
                            seatFace(event.seat, size: 14)
                            Text(seatTagged("\(shortSeatName(event.seat)): \(line)", muted: Theme.muted))
                                .font(Theme.font(12 * s, .bold))
                                .multilineTextAlignment(.leading)
                        }
                        .id(event.id)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .onAppear { if let id = table.claims.last?.id { proxy.scrollTo(id, anchor: .bottom) } }
            .onChange(of: table.claims.last?.n) { _, _ in
                guard let id = table.claims.last?.id else { return }
                withAnimation(.easeOut(duration: 0.2)) { proxy.scrollTo(id, anchor: .bottom) }
            }
        }
    }

    @ViewBuilder
    private var notices: some View {
        Group {
            if let away = table.waiting {
                CountdownNotice(text: away.text, seconds: away.seconds, total: Int(Krida.shared.HANDOFF_WAIT_MS / 1000), fontSize: 14)
            } else if let notice = table.notice {
                Text(notice)
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.error)
                    .padding(.horizontal, 14 * s)
                    .padding(.vertical, 8 * s)
                    .background(Theme.surface.opacity(0.92), in: RoundedRectangle(cornerRadius: 12 * s))
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 12 * s + (tall ? PortraitEars.band(geometryTop: sideInsets.top, scale: s) : 0))
        .allowsHitTesting(false)
    }

    private var roleCard: some View {
        ZStack {
            Color.black.opacity(0.35).ignoresSafeArea().onTapGesture { model.showRole = false }
            VStack(spacing: 10 * s) {
                Text(tr("Your role")).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                Image(systemName: roleIcon(model.myRole))
                    .font(.system(size: 28 * s, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 60 * s, height: 60 * s)
                    .background(roleColor(model.myRole), in: Circle())
                    .accessibilityHidden(true)
                Text(werewolfRoleName(model.myRole)).font(Theme.font(22 * s, .black)).foregroundStyle(roleColor(model.myRole))
                Text(werewolfRoleBlurb(model.myRole))
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                Button { model.showRole = false } label: { Text(tr("Done")).frame(maxWidth: .infinity) }
                    .buttonStyle(PrimaryButtonStyle())
            }
            .padding(24 * s)
            .frame(maxWidth: 360 * s)
            .foregroundStyle(Theme.ink)
            .clay(RoundedRectangle(cornerRadius: 20 * s))
            // Same inset as HostLeaveConfirm / Ludo — maxWidth alone fills a portrait phone.
            .padding(.horizontal, 24 * s)
        }
    }

    private var finaleEntries: [FinaleEntry] {
        guard let winner = state.winnerSide else { return [] }
        let town = winner == "town"
        return [FinaleEntry(
            name: town ? String(localized: "Town", bundle: .app) : String(localized: "Wolves", bundle: .app),
            color: town ? Color(hex: 0x3E9B4F) : Color(hex: 0xC0392B),
            me: !table.passing && state.teamOf(seat: Int32(model.me)) == winner
        )]
    }

    private var finaleBanner: String {
        state.winnerSide == "town"
            ? String(localized: "Town wins", bundle: .app)
            : String(localized: "Wolves win", bundle: .app)
    }

    private var resultCard: some View {
        let town = state.winnerSide == "town"
        let mine = !table.passing && ResultFeel.shared.werewolfMine(state: state, mySeat: Int32(model.me))
        let title = town
            ? String(localized: "Town wins", bundle: .app)
            : String(localized: "Wolves win", bundle: .app)
        let detail = String(format: String(localized: "Day %d", bundle: .app), Int(state.day))
        let note = GameRecords.finish(
            gameId: "werewolf", mySeat: table.passing ? nil : model.me,
            place: mine ? 1 : 2, score: nil, won: mine
        )
        let places = Ranked.shared.placesForTeam(
            seats: Int32(state.alive.count),
            winning: state.alive.indices.filter { state.teamOf(seat: Int32($0)) == (state.winnerSide ?? "") }
                .map { KotlinInt(int: Int32($0)) }
        ).map(\.intValue)
        return ResultPanel(title: title, won: mine, detail: detail, note: note, gameId: "werewolf", mySeat: table.passing ? nil : table.mySeat, online: table.canEmote, grantKey: "werewolf", places: places) {
            if !table.passing {
                Text(mine ? String(localized: "You won", bundle: .app) : String(localized: "You lost", bundle: .app))
                    .font(Theme.font(15 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            // Who the fallen were, wrapped so eight players still fit a wide phone.
            FlowRow(spacing: 6 * s) {
                ForEach(state.revealed.indices.filter { state.revealed[$0] is String }, id: \.self) { seat in
                    let role = state.revealed[seat] as? String ?? ""
                    HStack(spacing: 4 * s) {
                        Image(systemName: roleIcon(role)).font(.system(size: 11 * s, weight: .bold))
                        Text("\(seatName(seat)) · \(werewolfRoleName(role))").font(Theme.font(12 * s, .bold)).lineLimit(1)
                    }
                    .foregroundStyle(roleColor(role))
                    .padding(.horizontal, 8 * s)
                    .padding(.vertical, 4 * s)
                    .background(Theme.chip, in: RoundedRectangle(cornerRadius: 8 * s))
                }
            }
        } buttons: {
            HStack(spacing: 10 * s) {
                Button(action: requestExit) { Text("Menu").frame(maxWidth: .infinity) }
                    .buttonStyle(SecondaryButtonStyle(height: 48, tint: Theme.muted))
                if table.canRestart {
                    Button {
                        playedBeats = []
                        winBeatDone = false
                        autoSkipBeats = false
                        beating = false
                        beatingSinks = []
                        ads.afterGame(then: model.restart)
                    } label: {
                        Text("Play again").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PrimaryButtonStyle(height: 48))
                } else {
                    Text("Waiting for the host to start again…")
                        .font(Theme.font(14 * s, .bold))
                        .foregroundStyle(Theme.muted)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                }
            }
        }
    }

    private var actionPrompt: String {
        switch state.phase {
        case WerewolfPhase.shared.NIGHT: roleActionPrompt
        case WerewolfPhase.shared.VOTE: tr("Vote to lynch")
        case WerewolfPhase.shared.SHERIFF_ELECT: tr("Vote for Sheriff")
        case WerewolfPhase.shared.HUNTER: tr("Shoot someone")
        case WerewolfPhase.shared.SUCCESSOR: tr("Name a successor")
        default: tr("Pick a target")
        }
    }

    private var roleActionPrompt: String {
        switch model.myRole {
        case WerewolfRole.shared.WEREWOLF: tr("Pick a victim")
        case WerewolfRole.shared.SEER: tr("Peek at someone")
        case WerewolfRole.shared.DOCTOR: tr("Protect someone")
        default: tr("Pick a target")
        }
    }

    private var phaseTitle: String {
        switch state.phase {
        case WerewolfPhase.shared.NIGHT: String(localized: "Night", bundle: .app)
        case WerewolfPhase.shared.DISCUSS: String(localized: "Discussion", bundle: .app)
        case WerewolfPhase.shared.VOTE: String(localized: "Vote", bundle: .app)
        case WerewolfPhase.shared.SHERIFF_ELECT: String(localized: "Election", bundle: .app)
        case WerewolfPhase.shared.HUNTER: String(localized: "Hunter", bundle: .app)
        case WerewolfPhase.shared.SUCCESSOR: String(localized: "Successor", bundle: .app)
        case WerewolfPhase.shared.FINISHED: tr("Result")
        default: ""
        }
    }
}

func werewolfRoleName(_ id: String) -> String {
    switch id {
    case WerewolfRole.shared.WEREWOLF: tr("werewolf.role_wolf")
    case WerewolfRole.shared.SEER: String(localized: "Seer", bundle: .app)
    case WerewolfRole.shared.DOCTOR: String(localized: "Doctor", bundle: .app)
    case WerewolfRole.shared.HUNTER: String(localized: "Hunter", bundle: .app)
    case WerewolfRole.shared.WITCH: String(localized: "Witch", bundle: .app)
    default: String(localized: "Villager", bundle: .app)
    }
}

private func roleIcon(_ id: String) -> String {
    switch id {
    case WerewolfRole.shared.WEREWOLF: "pawprint.fill"
    case WerewolfRole.shared.SEER: "eye.fill"
    case WerewolfRole.shared.DOCTOR: "cross.fill"
    case WerewolfRole.shared.HUNTER: "scope"
    case WerewolfRole.shared.WITCH: "flask.fill"
    default: "house.fill"
    }
}

private func roleColor(_ id: String) -> Color {
    switch id {
    case WerewolfRole.shared.WEREWOLF: Color(light: 0xB83227, dark: 0xE0705F)
    case WerewolfRole.shared.SEER: Color(light: 0x6A4BA8, dark: 0xA98BE0)
    case WerewolfRole.shared.DOCTOR: Color(light: 0x2F7344, dark: 0x6DC28C)
    case WerewolfRole.shared.HUNTER: Color(light: 0x8A5A14, dark: 0xD9A04A)
    case WerewolfRole.shared.WITCH: Color(light: 0x1F6E7A, dark: 0x5FB9C6)
    default: Color(light: 0x4A5D78, dark: 0x9DB2D0)
    }
}

private struct VillageBeatWant {
    let key: String
    let kind: WerewolfBeat
    let sinks: [Int]
}

/// Seats that died this reveal but whose dawn/lynch beat has not finished — keep Eliminated
/// off the nameplate until the motion (and its VO) has played.
private func deathBadgeHold(
    state: WerewolfState,
    played: Set<String>,
    beating: Bool,
    beatingSinks: Set<Int>
) -> Set<Int> {
    if beating { return beatingSinks }
    guard let next = nextVillageBeat(state: state, played: played) else { return [] }
    switch next.kind {
    case .dawn, .lynch: return Set(next.sinks)
    default: return []
    }
}

private func nextVillageBeat(state: WerewolfState, played: Set<String>) -> VillageBeatWant? {
    if state.phase == WerewolfPhase.shared.FINISHED, let side = state.winnerSide {
        let key = "win-\(side)"
        if !played.contains(key) {
            let kind: WerewolfBeat = side == "town" ? .winTown : .winWolves
            return VillageBeatWant(key: key, kind: kind, sinks: [])
        }
    }
    let deathSig = state.lastDeaths.map(\.intValue).sorted().map(String.init).joined(separator: ",")
    let lynchSeats = state.lastDeaths.enumerated().compactMap { i, seat -> Int? in
        guard state.lastDeathCauses.indices.contains(i), state.lastDeathCauses[i] == "lynch" else { return nil }
        return seat.intValue
    }
    // Night / poison / hunter sinks only — lynch has its own walk-to-fire beat.
    let dawnSeats = state.lastDeaths.enumerated().compactMap { i, seat -> Int? in
        guard state.lastDeathCauses.indices.contains(i), state.lastDeathCauses[i] != "lynch" else { return nil }
        return seat.intValue
    }
    if !lynchSeats.isEmpty {
        let key = "lynch-\(deathSig)"
        if !played.contains(key) {
            return VillageBeatWant(key: key, kind: .lynch, sinks: lynchSeats)
        }
    }
    switch state.phase {
    case WerewolfPhase.shared.NIGHT:
        let key = "night-\(state.day)"
        if !played.contains(key) {
            return VillageBeatWant(key: key, kind: .night, sinks: [])
        }
    // Reveal at first post-night step (hunter / election / discuss), not only after election.
    case WerewolfPhase.shared.DISCUSS, WerewolfPhase.shared.SHERIFF_ELECT,
         WerewolfPhase.shared.HUNTER, WerewolfPhase.shared.SUCCESSOR:
        let key = "dawn-\(state.day)-\(deathSig)"
        if !played.contains(key) {
            return VillageBeatWant(key: key, kind: .dawn, sinks: dawnSeats)
        }
    default:
        break
    }
    return nil
}

private func topVotedSeat(_ state: WerewolfState) -> Int? {
    var counts: [Int: Int] = [:]
    let living = state.alive.indices.filter { state.alive[$0].boolValue }
    for voter in living {
        guard let target = (state.votes[voter] as? KotlinInt)?.intValue, target >= 0 else { continue }
        let weight = state.sheriff?.intValue == voter ? 2 : 1
        counts[target, default: 0] += weight
    }
    return counts.max(by: { $0.value < $1.value })?.key
}

func werewolfRoleBlurb(_ id: String) -> String {
    switch id {
    case WerewolfRole.shared.WEREWOLF:
        String(localized: "Each night, pick one living player to eliminate. Wolves see each other.", bundle: .app)
    case WerewolfRole.shared.SEER:
        String(localized: "Each night, peek one living player’s exact role.", bundle: .app)
    case WerewolfRole.shared.DOCTOR:
        String(localized: "Each night, protect one living player (you may pick yourself).", bundle: .app)
    case WerewolfRole.shared.HUNTER:
        String(localized: "No night action. If you die, you shoot one living player.", bundle: .app)
    case WerewolfRole.shared.WITCH:
        String(localized: "Once each per game: heal tonight’s victim, and/or poison someone.", bundle: .app)
    default:
        String(localized: "No night action. Survive and vote with the village.", bundle: .app)
    }
}

struct WerewolfRulesSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.uiScale) private var s

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10 * s) {
                    Text(String(localized: "5–8 players get secret roles. Villagers win by eliminating all werewolves; wolves win when they match or outnumber the village.", bundle: .app))
                    Text(String(localized: "Werewolves choose one victim each night (majority; random tie). Wolves see each other.", bundle: .app))
                    Text(String(localized: "The Seer peeks one living seat; the Doctor protects one; the Witch may heal or poison once each per game; the Hunter shoots when eliminated.", bundle: .app))
                    Text(String(localized: "Sheriff (Kepala desa) is elected when vacant. Lynch votes count double. When the Sheriff dies, they name a successor.", bundle: .app))
                    Text(String(localized: "Night actions, dawn deaths, discussion (claim chips, emotes, Ready to end early), then a lynch vote. Timers auto-resolve unused actions.", bundle: .app))
                }
                .font(Theme.font(14 * s, .semibold))
                .foregroundStyle(Theme.muted)
                .padding()
            }
            .navigationTitle(Text("How to play"))
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}

private func claimLine(_ id: String, target: String?) -> String {
    switch id {
    case "suspect":
        String(localized: "I suspect \(target ?? "…")", bundle: .app)
    case "trust":
        String(localized: "I trust \(target ?? "…")", bundle: .app)
    case "saw_wolf":
        String(localized: "\(target ?? "…") looked like a wolf", bundle: .app)
    case "i_seer":
        String(localized: "I am the Seer", bundle: .app)
    case "i_doctor":
        String(localized: "I am the Doctor", bundle: .app)
    case "i_villager":
        String(localized: "I am a Villager", bundle: .app)
    case "i_hunter":
        String(localized: "I am the Hunter", bundle: .app)
    default:
        String(localized: "Nothing to add", bundle: .app)
    }
}

// Private-use marks around a seat tag; stripped from names so a typed "#3" stays plain.
private let tagOpen: Character = "\u{E000}"
private let tagClose: Character = "\u{E001}"

/// `name #N`, with the `#N` marked for `seatTagged`.
private func namedSeat(_ name: String, _ seat: Int) -> String {
    let clean = name.filter { $0 != tagOpen && $0 != tagClose }
    return "\(clean) \(tagOpen)#\(seat + 1)\(tagClose)"
}

/// `text` with the marks dropped and the seat tags `namedSeat` marked in `muted`.
private func seatTagged(_ text: String, muted: Color) -> AttributedString {
    var result = AttributedString()
    var run = ""
    for c in text {
        switch c {
        case tagOpen:
            result += AttributedString(run)
            run = ""
        case tagClose:
            var tag = AttributedString(run)
            tag.foregroundColor = muted
            result += tag
            run = ""
        default:
            run.append(c)
        }
    }
    result += AttributedString(run)
    return result
}
