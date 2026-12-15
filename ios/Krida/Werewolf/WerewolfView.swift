import Shared
import SwiftUI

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

    private static let botPause: Double = 0.5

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
        let actors: [Int] = state.phase == WerewolfPhase.shared.DISCUSS
            ? []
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
        guard acting, alive else { return }
        auto = true
        lifetime.launch("auto") { [self] in
            try await Task.sleep(for: .seconds(Double(Krida.shared.AUTO_PLAY_MS) / 1000))
            guard acting, alive else { return }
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
        guard acting, alive else { return }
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
        game.nightCallRoles(state: state).compactMap { role in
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
                let won = (town && mySide == "town") || (!town && mySide == "wolves")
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
private final class WerewolfVillageHolder {
    let scene = WerewolfScene()
}

private struct WerewolfBoardView: View {
    @ObservedObject var table: WerewolfTable
    @StateObject private var model: WerewolfGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var confirmingLeave = false
    @State private var village = WerewolfVillageHolder()
    @State private var labelPoints: [CGPoint] = []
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
    @Environment(\.islandEdge) private var islandEdge
    /// Safe area of the stage. Same source Ludo uses for the island side.
    @State private var sideInsets = EdgeInsets()
    /// Small extra air on the island side. The safe area plus the HUD island inset already
    /// clear the pill; a 72pt gap here left a wide empty band beside the seats.
    private var islandRailGap: CGFloat { islandEdge == nil ? 0 : 8 * s }
    let onExit: () -> Void

    init(table: WerewolfTable, onExit: @escaping () -> Void) {
        self.table = table
        _model = StateObject(wrappedValue: WerewolfGameModel(table: table))
        self.onExit = onExit
    }

    private var state: WerewolfState { model.state }
    private var night: Bool { state.phase == WerewolfPhase.shared.NIGHT }
    /// Day/night ink follows the phase, not system appearance (day sky is always light).
    private var boardInk: Color { night ? Color(hex: 0xF6EADC) : Color(hex: 0x2B1D14) }
    private var boardMuted: Color { night ? Color(hex: 0xB7A593) : Color(hex: 0x5A4537) }
    private var boardSurface: Color { night ? Color(hex: 0x243044).opacity(0.92) : Color(hex: 0xFFFBF5) }
    /// Day chips are white with a stronger rim so they don’t melt into the cream panel.
    private var boardChip: Color { night ? Color.white.opacity(0.22) : Color.white }
    private var boardLine: Color { night ? Color.white.opacity(0.4) : Color(hex: 0x8B6F52) }

    var body: some View {
        GeometryReader { outer in
            board
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
    }

    private var board: some View {
        ZStack {
            atmosphere
            Group {
                if tall {
                    VStack(alignment: .leading, spacing: 10 * s) {
                        HStack {
                            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                                .clearPunchHole(hole, .topLeading, already: 24 * s)
                            Text(String(localized: "Werewolf", bundle: .app))
                                .font(Theme.font(18 * s, .black))
                                .padding(.leading, 12 * s)
                                .lineLimit(1)
                                .minimumScaleFactor(0.7)
                            Spacer(minLength: 0)
                            HStack(spacing: 8 * s) {
                                SoundToggles()
                                CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                            }
                        }
                        .zIndex(1)
                        .clearTopCamera(hole, already: 24 * s)
                        if table.canEmote {
                            EmoteHud(canEmote: true, emotes: table.emotes, playerName: seatName, onSend: table.sendEmote, s: s, opensRight: true)
                                .clearTopCamera(hole, already: 24 * s)
                        }
                        centerPanel
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .dropBelowTopCamera(hole)
                        rightColumn
                    }
                } else {
                    HStack(alignment: .top, spacing: 0) {
                        leftColumn
                            .padding(.leading, islandEdge == .leading ? islandRailGap : 0)
                        Spacer(minLength: 12 * s)
                        centerPanel.frame(maxWidth: .infinity, maxHeight: .infinity)
                        Spacer(minLength: 12 * s)
                        rightColumn
                            .padding(.trailing, islandEdge == .trailing ? islandRailGap : 0)
                    }
                }
            }
            .padding(.horizontal, 24 * s)
            .padding(.vertical, 14 * s)
            .gameHudSafePadding(tall: tall, scale: s, horizontal: 24 * s, vertical: 14 * s, geometry: sideInsets)
            notices
            if model.showRole { roleCard }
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
        .foregroundStyle(boardInk)
        .onAppear {
            village.scene.onLabelsProjected = { labelPoints = $0 }
            syncVillage()
        }
        .onChange(of: villageSyncKey) { _, _ in syncVillage() }
        .onChange(of: beating) { _, _ in syncVillage() }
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

    private var atmosphere: some View {
        let top = night ? Color(hex: 0x1A2332) : Color(hex: 0xB9D4EF)
        let bottom = night ? Color(hex: 0x0F1520) : Color(hex: 0xF3E6D2)
        return LinearGradient(colors: [top, bottom], startPoint: .top, endPoint: .bottom)
            .ignoresSafeArea()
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
        seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
    }

    private var leftColumn: some View {
        VStack(alignment: .leading, spacing: 8 * s) {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
            Text(String(localized: "Werewolf", bundle: .app)).font(Theme.font(16 * s, .black))
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            Text(phaseTitle).font(Theme.font(11 * s, .bold)).foregroundStyle(boardMuted).lineLimit(2)
            Text(String(localized: "Day \(state.day)", bundle: .app))
                .font(Theme.font(11 * s, .bold))
                .foregroundStyle(boardMuted)
            Spacer(minLength: 0)
        }
        // The rail is too narrow to step aside from a corner camera: start below it.
        .dropBelowPunchHole(hole, already: 14 * s)
        .frame(width: 72 * s, alignment: .leading)
    }

    /// Distinct seat tints so bots aren’t a wall of identical computer icons.
    private func seatTint(_ seat: Int) -> Color {
        let colors: [UInt32] = [
            0x4A5D78, 0x6B4E3D, 0x3D5A45, 0x5A4568,
            0x6B5A3D, 0x3D5568, 0x684545, 0x456068,
        ]
        return Color(hex: colors[seat % colors.count])
    }

    /// Living seats the local player may tap on the board, or nil when not picking.
    private var boardPickSeats: Set<Int>? {
        guard model.acting, !beating else { return nil }
        let living = Set((0..<Int(state.players)).filter {
            state.alive.indices.contains($0) && state.alive[$0].boolValue
        })
        let me = model.me
        switch state.phase {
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
        model.pickTarget(seat)
        if model.myRole == WerewolfRole.shared.WITCH, state.phase == WerewolfPhase.shared.NIGHT {
            model.confirmWitch()
        } else {
            model.confirmTarget()
        }
    }

    /// Compact chip above a villager; same data as the old left-rail seat tile.
    private func seatNameplate(
        _ seat: Int,
        selectable: Bool,
        selected: Bool,
        dimmed: Bool,
        showEliminated: Bool
    ) -> some View {
        let alive = state.alive.indices.contains(seat) && state.alive[seat].boolValue
        // Keep the plate looking “living” until the sink beat finishes (matches the 3D body).
        let lookAlive = alive || !showEliminated
        let sheriff = state.sheriff?.intValue == seat
        let voted = seatHasVoted(seat)
        let acting = WerewolfGame.shared.actingSeats(state: state).contains { $0.intValue == seat }
        let bot = table.botSeats.contains(seat)
        let avatar = table.players.avatar(of: seat)
        let shape = RoundedRectangle(cornerRadius: 10 * s)
        let number = "\(seat + 1)"
        let rim = selected || selectable || voted || (acting && lookAlive)
        return VStack(spacing: 1 * s) {
            ZStack(alignment: .topTrailing) {
                ZStack(alignment: .bottomTrailing) {
                    if bot {
                        BotFace(avatar: avatar, size: 22)
                            .opacity(lookAlive ? 1 : 0.35)
                    } else if let avatar {
                        AvatarBadge(avatar: avatar, size: 22)
                            .opacity(lookAlive ? 1 : 0.35)
                    } else {
                        Text(number)
                            .font(Theme.font(11 * s, .black))
                            .foregroundStyle(Color(hex: 0xFFF6E8).opacity(lookAlive ? 1 : 0.5))
                            .frame(width: 22 * s, height: 22 * s)
                            .background(seatTint(seat).opacity(lookAlive ? 1 : 0.45), in: Circle())
                            .overlay(Circle().stroke(boardLine, lineWidth: 1))
                    }
                    if bot || avatar != nil {
                        Text(number)
                            .font(Theme.font(8 * s, .black))
                            .foregroundStyle(Color.white)
                            .padding(.horizontal, 2 * s)
                            .background(seatTint(seat), in: Capsule())
                    }
                }
                if sheriff && lookAlive {
                    Image(systemName: "star.fill")
                        .font(.system(size: 9 * s))
                        .foregroundStyle(Theme.gold)
                        .offset(x: 3 * s, y: -3 * s)
                }
            }
            Text(seatName(seat))
                .font(Theme.font(10 * s, .bold))
                .lineLimit(1)
                .minimumScaleFactor(0.65)
            if table.canEmote {
                LinkDots(bars: table.linkBySeat[seat] ?? 0, s: s)
            }
            // Own role, or a seat the Seer just peeked — under the name, not in the action strip.
            if let role = knownRole(on: seat), !model.finished {
                Text(roleName(role))
                    .font(Theme.font(8 * s, .bold))
                    .foregroundStyle(Theme.accent)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            if voted {
                Text(String(localized: "Voted", bundle: .app))
                    .font(Theme.font(8 * s, .semibold))
                    .foregroundStyle(Theme.accent)
            }
            if showEliminated {
                Text(String(localized: "Eliminated", bundle: .app))
                    .font(Theme.font(8 * s, .semibold))
                    .foregroundStyle(boardMuted)
            }
        }
        .padding(.horizontal, 5 * s)
        .padding(.vertical, 4 * s)
        .frame(maxWidth: 88 * s)
        .background(
            (selected ? Theme.accent.opacity(0.55) : (selectable || voted || acting ? boardChip : boardSurface))
                .opacity(dimmed ? 0.45 : (lookAlive ? 0.94 : 0.72)),
            in: shape
        )
        .overlay(shape.stroke(rim ? Theme.accent : boardLine, lineWidth: rim ? 2 : 1))
        .accessibilityLabel("\(number), \(seatName(seat))")
        .onTapGesture {
            if selectable {
                boardPick(seat)
            } else if seat == table.mySeat, !model.myRole.isEmpty {
                model.showRole = true
            }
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

    private var centerPanel: some View {
        let dawnBeat = beating
            && state.phase != WerewolfPhase.shared.NIGHT
            && state.phase != WerewolfPhase.shared.VOTE
            && state.phase != WerewolfPhase.shared.FINISHED
        let headline = dawnBeat
            ? String(localized: "Dawn", bundle: .app)
            : phaseHeadline
        // Tall: dedicated ring band; claims scroll under it (sim check buried the ring).
        let actionMax: CGFloat = tall ? 168 * s : 160 * s
        let ringMin: CGFloat = tall ? 140 * s : 120 * s
        return ZStack(alignment: .bottomTrailing) {
            VStack(spacing: 6 * s) {
                // One header line so the village gets the height.
                HStack(spacing: 8 * s) {
                    Text(headline).font(Theme.font(20 * s, .black))
                    Text("·").font(Theme.font(13 * s, .bold)).foregroundStyle(boardMuted)
                    Text(String(localized: "Day \(state.day)", bundle: .app))
                        .font(Theme.font(13 * s, .bold))
                        .foregroundStyle(boardMuted)
                }
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                GeometryReader { geo in
                    ZStack {
                        RealityBoardHost(view: village.scene.view)
                            .allowsHitTesting(false)
                        ForEach(Array(labelPoints.enumerated()), id: \.offset) { seat, point in
                            if seat < Int(state.players) {
                                let picks = boardPickSeats
                                let canPick = picks?.contains(seat) == true
                                // Grow up from the head, stopping at the village's top edge
                                // so role and vote rows cannot cover the phase heading.
                                let anchorY = point.y - 4 * s
                                seatNameplate(
                                    seat,
                                    selectable: canPick,
                                    selected: model.selectedTarget == seat,
                                    dimmed: picks != nil && !canPick,
                                    showEliminated: !(state.alive.indices.contains(seat) && state.alive[seat].boolValue)
                                        && !holdEliminated.contains(seat)
                                )
                                .fixedSize()
                                .alignmentGuide(.bottom) { min($0.height, anchorY) }
                                .frame(width: 0, height: 0, alignment: .bottom)
                                .position(x: point.x, y: anchorY)
                            }
                        }
                    }
                    .onAppear { village.scene.projectLabels() }
                    .onChange(of: geo.size) { _, _ in village.scene.projectLabels() }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .frame(minHeight: ringMin)
                // Kept in layout during beats (hidden) so the village never changes size mid-beat.
                ScrollView {
                    VStack(spacing: 6 * s) {
                        if let body = phaseBody {
                            Text(body)
                                .font(Theme.font(14 * s, .semibold))
                                .foregroundStyle(boardMuted)
                                .multilineTextAlignment(.center)
                        }
                        dawnBanner
                        actionArea
                    }
                }
                // Fixed band so short phases do not grow the village (FOV would zoom in/out).
                .frame(height: actionMax)
                .opacity(beating ? 0 : 1)
                .allowsHitTesting(!beating)
            }
            .padding(16 * s)
            if beating {
                Button(action: skipVillageBeat) {
                    Text(String(localized: "Skip", bundle: .app))
                }
                .buttonStyle(SecondaryButtonStyle(height: 40 * s, tint: boardMuted))
                .padding(12 * s)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { if beating { skipVillageBeat() } }
        .background(
            LinearGradient(
                colors: [
                    night ? Color(hex: 0x1A2332) : Color(hex: 0xB9D4EF),
                    night ? Color(hex: 0x0F1520) : Color(hex: 0xF3E6D2),
                ],
                startPoint: .top,
                endPoint: .bottom
            ),
            in: RoundedRectangle(cornerRadius: 20 * s)
        )
        .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(boardLine, lineWidth: 1.5))
        .clipShape(RoundedRectangle(cornerRadius: 20 * s))
    }

    @ViewBuilder
    private var dawnBanner: some View {
        if !state.lastDeaths.isEmpty, state.phase != WerewolfPhase.shared.NIGHT {
            let names = state.lastDeaths.map { table.name($0.intValue) }.joined(separator: ", ")
            Text(String(localized: "Dawn · \(names) eliminated", bundle: .app))
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(Color.white)
                .padding(.horizontal, 12 * s)
                .padding(.vertical, 6 * s)
                .background(Color(hex: 0xC0392B), in: Capsule())
        } else if state.phase == WerewolfPhase.shared.DISCUSS, state.lastDeaths.isEmpty, state.day > 0 {
            Text(String(localized: "Peaceful night", bundle: .app))
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(boardInk)
                .padding(.horizontal, 12 * s)
                .padding(.vertical, 6 * s)
                .background(boardChip, in: Capsule())
        }
    }

    @ViewBuilder
    private var actionArea: some View {
        if !model.alive {
            Text(String(localized: "You died", bundle: .app)).font(Theme.font(16 * s, .black))
        } else if state.phase == WerewolfPhase.shared.DISCUSS {
            let living = (0..<Int(state.players)).filter {
                state.alive.indices.contains($0) && state.alive[$0].boolValue
            }
            let readyCount = living.filter { state.isDiscussReady(seat: Int32($0)) }.count
            Text(String(localized: "Use claim chips and emotes. Tap Ready when you are done talking — vote opens early if everyone living is ready, or when time ends.", bundle: .app))
                .font(Theme.font(14 * s, .semibold))
                .foregroundStyle(boardMuted)
                .multilineTextAlignment(.center)
            Text(String(localized: "Ready \(readyCount) / \(living.count)", bundle: .app))
                .font(Theme.font(12 * s, .bold))
                .foregroundStyle(boardMuted)
            if model.alive {
                if state.isDiscussReady(seat: Int32(model.me)) {
                    Text(String(localized: "You're ready", bundle: .app))
                        .font(Theme.font(14 * s, .bold))
                } else {
                    Button(String(localized: "Ready", bundle: .app)) { model.markDiscussReady() }
                        .buttonStyle(PrimaryButtonStyle(height: 44))
                }
            }
            if table.canClaim, model.alive {
                ClaimChipsView(table: table, me: model.me, ink: boardInk, muted: boardMuted, chip: boardChip, line: boardLine, s: s)
            }
        } else if state.phase == WerewolfPhase.shared.VOTE || state.phase == WerewolfPhase.shared.SHERIFF_ELECT {
            let living = (0..<Int(state.players)).filter {
                state.alive.indices.contains($0) && state.alive[$0].boolValue
            }
            let cast = living.filter { seatHasVoted($0) }.count
            Text(String(localized: "Voted \(cast) / \(living.count)", bundle: .app))
                .font(Theme.font(12 * s, .bold))
                .foregroundStyle(boardMuted)
            if model.acting {
                Text(actionPrompt).font(Theme.font(14 * s, .bold))
                Text(String(localized: "Tap a name on the board to choose.", bundle: .app))
                    .font(Theme.font(12 * s, .semibold))
                    .foregroundStyle(boardMuted)
                if canAbstain {
                    boardSecondary(String(localized: "Abstain", bundle: .app)) { model.abstain() }
                }
            } else {
                Text(String(localized: "Waiting for others…", bundle: .app))
                    .font(Theme.font(14 * s, .semibold))
                    .foregroundStyle(boardMuted)
            }
        } else if !model.acting {
            Text(String(localized: "Waiting for others…", bundle: .app))
                .font(Theme.font(14 * s, .semibold))
                .foregroundStyle(boardMuted)
        } else if model.myRole == WerewolfRole.shared.WITCH && state.phase == WerewolfPhase.shared.NIGHT {
            witchActions
        } else {
            Text(actionPrompt).font(Theme.font(14 * s, .bold))
            Text(String(localized: "Tap a name on the board to choose.", bundle: .app))
                .font(Theme.font(12 * s, .semibold))
                .foregroundStyle(boardMuted)
            HStack(spacing: 10 * s) {
                if canAbstain {
                    boardSecondary(String(localized: "Abstain", bundle: .app)) { model.abstain() }
                }
                if state.phase == WerewolfPhase.shared.NIGHT {
                    boardSecondary(String(localized: "Pass tonight", bundle: .app)) { model.skipNight() }
                }
            }
        }
    }

    private func boardSecondary(_ title: String, action: @escaping () -> Void) -> some View {
        Button(title, action: action)
            .font(Theme.font(16 * s))
            .foregroundStyle(boardInk)
            .padding(.horizontal, 18 * s)
            .frame(height: 44 * s)
            .background(boardChip, in: RoundedRectangle(cornerRadius: 14 * s))
            .overlay(RoundedRectangle(cornerRadius: 14 * s).stroke(boardLine, lineWidth: 1.5))
    }

    private var witchActions: some View {
        let needHeal = state.witchHealLeft && model.witchHealChoice == nil
        return VStack(spacing: 8 * s) {
            if needHeal {
                Text(String(localized: "Heal the victim", bundle: .app)).font(Theme.font(13 * s, .bold))
                HStack(spacing: 10 * s) {
                    boardSecondary(String(localized: "Heal the victim", bundle: .app)) {
                        model.setWitchHeal(true)
                        if !state.witchPoisonLeft { model.confirmWitch() }
                    }
                    boardSecondary(String(localized: "Skip heal", bundle: .app)) {
                        model.setWitchHeal(false)
                        if !state.witchPoisonLeft { model.confirmWitch() }
                    }
                }
            } else if state.witchPoisonLeft {
                Text(String(localized: "Poison someone", bundle: .app)).font(Theme.font(13 * s, .bold))
                Text(String(localized: "Tap a name on the board to choose.", bundle: .app))
                    .font(Theme.font(12 * s, .semibold))
                    .foregroundStyle(boardMuted)
                boardSecondary(String(localized: "Skip poison", bundle: .app)) {
                    model.witchPoisonTarget = -1
                    model.confirmWitch()
                }
            } else {
                boardSecondary(String(localized: "Pass tonight", bundle: .app)) { model.skipNight() }
            }
        }
    }

    /// Claim feed labels always include the seat number (bots keep their picked name).
    private func shortSeatName(_ seat: Int) -> String {
        if seat == table.mySeat { return seatName(seat) }
        return namedSeat(seatName(seat), seat)
    }

    private var rightColumn: some View {
        VStack(alignment: tall ? .center : .trailing, spacing: 8 * s) {
            if !tall {
                HStack(spacing: 8 * s) {
                    SoundToggles()
                    CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                }
                .zIndex(1)
                if table.canEmote {
                    EmoteHud(canEmote: true, emotes: table.emotes, playerName: seatName, onSend: table.sendEmote, s: s)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                }
            }
            claimFeed
                .frame(maxHeight: tall ? 120 * s : .infinity)
            TurnTimer(
                seconds: model.phaseSeconds,
                total: model.phaseTotal(),
                auto: model.auto,
                size: 44,
                ink: boardInk,
                onResume: model.resumeManual
            )
            .clearPunchHole(hole, .bottomTrailing, already: 24 * s)
        }
        .frame(width: tall ? nil : 136 * s)
        .frame(maxWidth: tall ? .infinity : nil)
    }

    @ViewBuilder
    private var claimFeed: some View {
        if table.claims.isEmpty {
            // Tall: give the free height to the village instead of an empty feed.
            if tall { Color.clear.frame(height: 0) } else { Spacer(minLength: 0) }
        } else {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .trailing, spacing: 4 * s) {
                        ForEach(table.claims) { event in
                            let speaker = shortSeatName(event.seat)
                            let target = event.target.map(shortSeatName)
                            let bot = table.botSeats.contains(event.seat)
                            let avatar = table.players.avatar(of: event.seat)
                            HStack(alignment: .top, spacing: 4 * s) {
                                if bot {
                                    BotFace(avatar: avatar, size: 16)
                                } else if let avatar {
                                    AvatarBadge(avatar: avatar, size: 16)
                                }
                                Text(seatTagged("\(speaker): \(claimLine(event.claimId, target: target))", muted: boardMuted))
                                    .font(Theme.font(11 * s, .bold))
                                    .foregroundStyle(boardInk)
                                    .multilineTextAlignment(.leading)
                            }
                            .padding(.horizontal, 8 * s)
                            .padding(.vertical, 6 * s)
                            .background(boardSurface, in: RoundedRectangle(cornerRadius: 10 * s))
                            .id(event.id)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                .onAppear {
                    if let id = table.claims.last?.id {
                        proxy.scrollTo(id, anchor: .bottom)
                    }
                }
                .onChange(of: table.claims.last?.n) { _, _ in
                    if let id = table.claims.last?.id {
                        withAnimation(.easeOut(duration: 0.2)) {
                            proxy.scrollTo(id, anchor: .bottom)
                        }
                    }
                }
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
        .padding(.top, 12 * s)
    }

    private var roleCard: some View {
        ZStack {
            Color.black.opacity(0.35).ignoresSafeArea()
            VStack(spacing: 10 * s) {
                Text(String(localized: "Your role", bundle: .app)).font(Theme.font(20 * s, .black))
                Text(roleName(model.myRole)).font(Theme.font(18 * s, .bold))
                Text(roleBlurb(model.myRole))
                    .font(Theme.font(13 * s, .semibold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                Button(String(localized: "Done", bundle: .app)) { model.showRole = false }
                    .buttonStyle(PrimaryButtonStyle())
            }
            .padding(24 * s)
            .frame(maxWidth: 360 * s)
            // Theme.surface + Theme.ink (not boardInk): finished/day ink is dark and vanishes on a dark card.
            .foregroundStyle(Theme.ink)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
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
            me: state.teamOf(seat: Int32(model.me)) == winner
        )]
    }

    private var finaleBanner: String {
        state.winnerSide == "town"
            ? String(localized: "Town wins", bundle: .app)
            : String(localized: "Wolves win", bundle: .app)
    }

    private var resultCard: some View {
        let town = state.winnerSide == "town"
        let mine = ResultFeel.shared.werewolfMine(state: state, mySeat: Int32(model.me))
        let title = town
            ? String(localized: "Town wins", bundle: .app)
            : String(localized: "Wolves win", bundle: .app)
        let detail = String(format: String(localized: "Day %d", bundle: .app), Int(state.day))
        let note = GameRecords.finish(
            gameId: "werewolf", mySeat: model.me,
            place: mine ? 1 : 2, score: nil, won: mine
        )
        let places = Ranked.shared.placesForTeam(
            seats: Int32(state.alive.count),
            winning: state.alive.indices.filter { state.teamOf(seat: Int32($0)) == (state.winnerSide ?? "") }
                .map { KotlinInt(int: Int32($0)) }
        ).map(\.intValue)
        return ResultPanel(title: title, won: mine, detail: detail, note: note, gameId: "werewolf", mySeat: table.mySeat, online: table.canEmote, grantKey: "werewolf", places: places) {
            Text(mine ? String(localized: "You won", bundle: .app) : String(localized: "You lost", bundle: .app))
                .font(Theme.font(15 * s, .bold))
                .foregroundStyle(Theme.muted)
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

    private var canAbstain: Bool {
        state.phase == WerewolfPhase.shared.VOTE
    }

    private var actionPrompt: LocalizedStringKey {
        switch state.phase {
        case WerewolfPhase.shared.NIGHT: roleActionPrompt
        case WerewolfPhase.shared.VOTE: "Vote to lynch"
        case WerewolfPhase.shared.SHERIFF_ELECT: "Vote for Sheriff"
        case WerewolfPhase.shared.HUNTER: "Shoot someone"
        case WerewolfPhase.shared.SUCCESSOR: "Name a successor"
        default: "Pick a target"
        }
    }

    private var roleActionPrompt: LocalizedStringKey {
        switch model.myRole {
        case WerewolfRole.shared.WEREWOLF: "Pick a victim"
        case WerewolfRole.shared.SEER: "Peek at someone"
        case WerewolfRole.shared.DOCTOR: "Protect someone"
        default: "Pick a target"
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
        default: ""
        }
    }

    private var phaseHeadline: String { phaseTitle }

    private var phaseBody: String? { nil }

    /// Role shown under a nameplate: own card, or a seat this Seer has peeked.
    private func knownRole(on seat: Int) -> String? {
        if seat == table.mySeat, !model.myRole.isEmpty { return model.myRole }
        if state.seerPeekTarget?.intValue == seat,
           let role = state.seerPeekRole, !role.isEmpty {
            return role
        }
        return nil
    }
}

private func roleName(_ id: String) -> String {
    switch id {
    case WerewolfRole.shared.WEREWOLF: String(localized: "Werewolf", bundle: .app)
    case WerewolfRole.shared.SEER: String(localized: "Seer", bundle: .app)
    case WerewolfRole.shared.DOCTOR: String(localized: "Doctor", bundle: .app)
    case WerewolfRole.shared.HUNTER: String(localized: "Hunter", bundle: .app)
    case WerewolfRole.shared.WITCH: String(localized: "Witch", bundle: .app)
    default: String(localized: "Villager", bundle: .app)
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

private func roleBlurb(_ id: String) -> String {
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

private struct ClaimChipsView: View {
    @ObservedObject var table: WerewolfTable
    let me: Int
    let ink: Color
    let muted: Color
    let chip: Color
    let line: Color
    let s: CGFloat
    @State private var pending: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            Text(String(localized: "Claims", bundle: .app))
                .font(Theme.font(12 * s, .bold))
                .foregroundStyle(muted)
            if let pending, WerewolfClaims.shared.needsTarget(id: pending) {
                Text(String(localized: "Who?", bundle: .app))
                    .font(Theme.font(12 * s, .bold))
                targetRow(for: pending)
                Button(String(localized: "Done", bundle: .app)) { self.pending = nil }
                    .font(Theme.font(16 * s))
                    .foregroundStyle(ink)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44 * s)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 14 * s))
                    .overlay(RoundedRectangle(cornerRadius: 14 * s).stroke(line, lineWidth: 1.5))
            } else {
                chipFlow
            }
        }
    }

    private var chipFlow: some View {
        let items = Array(WerewolfClaims.shared.ALL)
        let rows = stride(from: 0, to: items.count, by: 2).map { Array(items[$0..<min($0 + 2, items.count)]) }
        return VStack(alignment: .leading, spacing: 6 * s) {
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack(spacing: 6 * s) {
                    ForEach(row, id: \.id) { item in
                        Button {
                            if item.needsTarget {
                                pending = item.id
                            } else {
                                table.sendClaim(item.id)
                            }
                        } label: {
                            Text(claimLine(item.id, target: "…"))
                                .font(Theme.font(11 * s, .bold))
                                .foregroundStyle(ink)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                                .padding(.horizontal, 10 * s)
                                .padding(.vertical, 8 * s)
                                .frame(maxWidth: .infinity)
                                .background(chip, in: RoundedRectangle(cornerRadius: 10 * s))
                                .overlay(RoundedRectangle(cornerRadius: 10 * s).stroke(line, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private func targetRow(for claimId: String) -> some View {
        let living = (0..<Int(table.latest.players)).filter { seat in
            guard table.latest.alive.indices.contains(seat), table.latest.alive[seat].boolValue else { return false }
            return seat != me
        }
        return SeatChipGrid(table: table, seats: living, ink: ink, muted: muted, chip: chip, line: line, s: s) { seat in
            table.sendClaim(claimId, target: seat)
            pending = nil
        } label: { seat in
            if seat == me {
                String(localized: "You", bundle: .app)
            } else if table.botSeats.contains(seat) {
                "\(seat + 1)"
            } else {
                namedSeat(table.name(seat), seat)
            }
        }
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

/// Face + short label chips that pack across Claims “Who?”, votes, and night.
private struct SeatChipGrid: View {
    let table: WerewolfTable
    let seats: [Int]
    let ink: Color
    let muted: Color
    let chip: Color
    let line: Color
    let s: CGFloat
    let onChoose: (Int) -> Void
    let label: (Int) -> String

    var body: some View {
        LazyVGrid(
            columns: [GridItem(.adaptive(minimum: 56 * s), spacing: 6 * s)],
            spacing: 6 * s
        ) {
            ForEach(seats, id: \.self) { seat in
                Button {
                    onChoose(seat)
                } label: {
                    HStack(spacing: 4 * s) {
                        chipFace(seat)
                        Text(seatTagged(label(seat), muted: muted))
                            .font(Theme.font(12 * s, .bold))
                            .foregroundStyle(ink)
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, 8 * s)
                    .padding(.vertical, 6 * s)
                    .background(chip, in: RoundedRectangle(cornerRadius: 10 * s))
                    .overlay(RoundedRectangle(cornerRadius: 10 * s).stroke(line, lineWidth: 1.5))
                }
                .buttonStyle(.plain)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private func chipFace(_ seat: Int) -> some View {
        let avatar = table.players.avatar(of: seat)
        if table.botSeats.contains(seat) {
            BotFace(avatar: avatar, size: 18)
        } else if let avatar {
            AvatarBadge(avatar: avatar, size: 18)
        }
    }
}
