import Shared
import SwiftUI

/// The secret word: always with its label, never by colour alone.
private let wordFill = Color(hex: 0x3B8551)
private let wordInk = Color(light: 0x2F7344, dark: 0x6DC28C)
private let nightTop = Color(hex: 0x1D1536)
private let nightBottom = Color(hex: 0x50386F)
private let nightInk = Color(hex: 0xF6EADC)
private let plateFace = Color(hex: 0x241A3D)

/// The market's sky, behind the clear 3D view.
let penyusupSky = LinearGradient(colors: [nightTop, nightBottom], startPoint: .top, endPoint: .bottom)

private func tr(_ key: String.LocalizationValue) -> String { String(localized: key, bundle: .app) }

private func text(_ t: PenyusupText) -> String { t.forLanguage(language: Language.shared.code.rawValue) }

private extension PenyusupPack {
    /// The word at `index`, or nil for a hidden or missing one.
    func word(_ index: Int?) -> String? {
        guard let index, words.indices.contains(index) else { return nil }
        return text(words[index])
    }
}

private extension PenyusupState {
    var seats: Range<Int> { 0..<Int(players) }
    func ready(_ seat: Int) -> Bool { isReady(seat: Int32(seat)) }
    func voted(_ seat: Int) -> Bool { hasVoted(seat: Int32(seat)) }
    var acting: [Int] { penyusupRules.actingSeats(state: self).map(\.intValue) }
    func score(_ seat: Int) -> Int { scores[seat].intValue }
    var voting: Bool { phase == PenyusupPhase.shared.VOTE || phase == PenyusupPhase.shared.REVOTE }
    /// Everyone looks or reads; the host may close these phases for all.
    var reading: Bool { phase == PenyusupPhase.shared.LOOK || phase == PenyusupPhase.shared.RESULT }

    /// Seats that can be voted for or accused right now.
    func pickable(_ me: Int) -> [Int] {
        if phase == PenyusupPhase.shared.TALK { return Array(seats) }
        guard voting, me >= 0, !voted(me) else { return [] }
        return penyusupRules.voteTargets(state: self, seat: Int32(me)).map(\.intValue)
    }

    /// Clues this seat gave, in the app's language.
    func clueTexts(_ seat: Int, _ pack: PenyusupPack) -> [String] {
        cluesOf(seat: Int32(seat)).map { text(pack.clues[$0.intValue].text) }
    }
}

/// Timers, computers and motions of one Penyusup table.
@MainActor
final class PenyusupGameModel: ObservableObject {
    @Published private(set) var state: PenyusupState
    /// Results wait for the motion, so they never show before it.
    @Published private(set) var beating = false
    @Published private(set) var picked: Int?
    /// Quick-talk chip waiting for the player it is about.
    @Published var asking: String?
    @Published private(set) var auto = false
    @Published private(set) var seconds = 0
    @Published private(set) var talking: ClaimEvent?
    /// Seat whose newest clue plate is lit.
    @Published private(set) var speaking = -1
    @Published private(set) var spots: [SeatSpot] = []
    /// Saved once per match; the card redraws more often than that.
    @Published private(set) var note: GameRecords.Note?

    let table: PenyusupTable
    let scene: PenyusupScene
    private let sounds = Sounds.shared
    private let lifetime = GameLifetime()
    private var timerKey: String?
    private var autoResume = 0
    private var shownClaim: Int
    /// Motions are off (reduced, or skipped this match), so a reveal is heard at once.
    private var still = UIAccessibility.isReduceMotionEnabled
    /// Cues still waiting, and whether the next one should play now.
    private var waiting = false
    private var hurry = false

    init(table: PenyusupTable) {
        self.table = table
        scene = PenyusupScene(colors: table.colors)
        state = table.latest
        shownClaim = table.claims.last?.n ?? -1
        scene.onSpots = { [weak self] in self?.spots = $0 }
        scene.onBeatEnded = { [weak self] in
            guard let self, self.lifetime.active else { return }
            self.beating = false
            self.scheduleBots()
        }
        table.onUpdate = { [weak self] next in self?.update(next) }
        stage()
        syncTimer()
        scheduleBots()
        scheduleTalk()
        play(PenyusupCues.shared.opening(state: state))
    }

    var me: Int { table.mySeat }
    var passing: Bool { me < 0 }
    var acting: Bool { !passing && state.acting.contains(me) }
    /// Passed around, only a clue is timed: looking and voting wait for the phone to arrive.
    private var timed: Bool { acting && (!table.passing || state.phase == PenyusupPhase.shared.CLUE) }
    var finished: Bool { penyusupRules.isFinished(state: state) }
    var pack: PenyusupPack { PenyusupPacks.shared.byId(id: state.pack) ?? PenyusupPacks.shared.ALL[0] }

    private func update(_ next: PenyusupState) {
        guard lifetime.active else { return }
        let before = state
        if penyusupRules.isFinished(state: before) { still = UIAccessibility.isReduceMotionEnabled }
        play(PenyusupCues.shared.between(before: before, after: next, me: Int32(me), still: still))
        state = next
        if next.phase != before.phase || next.round != before.round {
            picked = nil
            asking = nil
        }
        if next.round != before.round || table.passing { auto = false }
        if next.clues.count != before.clues.count { lightSpeaker(next.clues.last.map { Int($0.seat) }) }
        stage()
        if finished, !penyusupRules.isFinished(state: before) { saveRecord() }
        syncTimer()
        scheduleBots()
        if next.phase != before.phase { scheduleTalk() }
    }

    private func stage() {
        scene.applyBoard(state, mySeat: me, focusSeat: picked)
        beating = scene.beating
    }

    private func lightSpeaker(_ seat: Int?) {
        speaking = seat ?? -1
        guard seat != nil else { return }
        lifetime.launch("speaking") { [self] in
            try await Task.sleep(for: .milliseconds(2500))
            speaking = -1
        }
    }

    private func saveRecord() {
        guard !table.passing else { return }
        let points = state.score(me)
        note = GameRecords.finish(
            gameId: "penyusup", mySeat: me, place: place, score: points > 0 ? points : nil,
            won: state.leaders().contains { $0.intValue == me }
        )
    }

    private var place: Int { 1 + state.scores.filter { $0.intValue > state.score(me) }.count }

    /// Computers: one move at a time, never over a motion, and slower while people still talk.
    func scheduleBots() {
        lifetime.cancel("bot")
        guard lifetime.active, !finished, !beating, table.isHost else { return }
        lifetime.launch("bot") { [self] in
            while lifetime.active {
                let phase = PenyusupPhase.shared
                let pause = switch state.phase {
                case phase.CLUE: 2400
                case phase.VOTE: me < 0 || state.voted(me) ? 900 : 3000
                case phase.GUESS: 2000
                default: 700
                }
                try await Task.sleep(for: .milliseconds(pause))
                if !table.stepBot() { break }
            }
        }
    }

    /// Computers' quick talk while voting.
    private func scheduleTalk() {
        lifetime.cancel("talk")
        guard state.phase == PenyusupPhase.shared.VOTE, table.isHost, !state.spoken else { return }
        lifetime.launch("talk") { [self] in
            try await Task.sleep(for: .milliseconds(1500))
            while lifetime.active {
                table.stepClaim()
                try await Task.sleep(for: .milliseconds(4200))
            }
        }
    }

    var total: Int {
        let phase = PenyusupPhase.shared, times = Krida.shared
        let ms: Int64 = switch state.phase {
        case phase.LOOK, phase.RESULT: times.PENYUSUP_LOOK_MS
        case phase.CLUE: times.PENYUSUP_CLUE_MS
        case phase.VOTE: times.PENYUSUP_VOTE_MS
        case phase.REVOTE, phase.GUESS: times.PENYUSUP_SHORT_MS
        default: 0
        }
        return Int(ms / 1000)
    }

    /// My own timer. The host's also closes the look and result phases for everyone.
    private func syncTimer() {
        let on = timed && total > 0
        let key = "\(on)-\(state.phase)-\(state.round)-\(state.clues.count)-\(autoResume)"
        guard key != timerKey else { return }
        timerKey = key
        lifetime.cancel("timer")
        seconds = 0
        guard on, lifetime.active else { return }
        let reading = state.reading
        if !auto || reading { seconds = total }
        lifetime.launch("timer") { [self] in
            if auto && !reading {
                try await Task.sleep(for: .milliseconds(Int(Krida.shared.AUTO_PLAY_MS)))
            } else {
                while seconds > 0 {
                    try await Task.sleep(for: .seconds(1))
                    seconds -= 1
                }
                if !reading { auto = true }
                // The host closes this phase for all; a "done" sent at the same moment is refused.
                if reading && !table.isHost { try await Task.sleep(for: .seconds(2)) }
            }
            guard lifetime.active else { return }
            if reading && table.isHost {
                table.advance()
            } else if let move = penyusupRules.timeoutMove(
                state: table.latest, seat: Int32(me), random: KotlinRandom.companion
            ) {
                table.play(move)
            }
        }
    }

    func resumeManual() {
        guard auto else { return }
        auto = false
        autoResume += 1
        syncTimer()
    }

    func act(_ move: PenyusupMove) {
        auto = false
        table.play(move)
    }

    func tapSeat(_ seat: Int) {
        if let ask = asking {
            guard seat != me else { return }
            table.sendClaim(ask, target: seat)
            asking = nil
        } else if state.pickable(me).contains(seat) {
            picked = seat
            stage()
        } else if table.canEmote {
            table.sendPoint(seat)
            return
        } else {
            return
        }
        sounds.play(.tap)
    }

    /// A new quick-talk line: the speaker hops and their plate says it for a while.
    func showClaim(_ claim: ClaimEvent?) {
        guard let claim, claim.n != shownClaim, lifetime.active else { return }
        shownClaim = claim.n
        scene.claim(seat: claim.seat, target: claim.target)
        talking = claim
        lifetime.launch("claim") { [self] in
            try await Task.sleep(for: .seconds(4))
            talking = nil
        }
    }

    func skipBeat() {
        scene.skipBeat()
        beating = false
        still = true
        hurry = waiting
        scheduleBots()
    }

    func restart() {
        guard lifetime.active else { return }
        auto = false
        note = nil
        table.restart()
    }

    func stop() {
        lifetime.stop()
        scene.destroy()
        table.leave()
        sounds.stopGameAudio()
    }

    /// Plays the shared cues on time; a new line replaces what was still waiting.
    private func play(_ cues: [PenyusupTimedCue]) {
        guard cues.contains(where: \.cue.spoken) else {
            cues.forEach { sound($0.cue) }
            return
        }
        hurry = false
        lifetime.launch("cues") { [self] in
            waiting = true
            var now: Int64 = 0
            for timed in cues {
                while now < timed.atMs && !hurry {
                    try await Task.sleep(for: .milliseconds(50))
                    now += 50
                }
                if hurry {
                    hurry = false
                    now = max(now, timed.atMs)
                }
                sound(timed.cue)
            }
            waiting = false
        }
    }

    private func sound(_ cue: PenyusupCue) {
        switch cue {
        case .deal: sounds.play(.card)
        case .turn: sounds.play(.turn)
        case .clue: sounds.play(.place)
        case .vote: sounds.play(.vote)
        case .unmask: sounds.play(.unmask)
        case .escape: sounds.play(.escape)
        case .sayLook: sounds.say(.look)
        case .sayClue: sounds.say(.clue)
        case .sayWho: sounds.say(.who)
        case .sayRevote: sounds.say(.revote)
        case .sayCaught: sounds.say(.caught)
        case .sayEscaped: sounds.say(.escaped)
        case .sayGuess: sounds.say(.guess)
        case .sayWin: sounds.say(.win)
        case .sayLose: sounds.say(.lose)
        default: break
        }
    }
}

/// Penyusup: the market with everyone's plates, and one panel for what to do now. The clue
/// board (my turn) and the peek card (one phone) take the whole space. Same as Android's
/// `PenyusupScreen`.
struct PenyusupView: View {
    @ObservedObject var table: PenyusupTable
    let onExit: () -> Void
    @StateObject private var model: PenyusupGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var confirmingLeave = false
    @State private var finale = FinaleClock()
    @State private var sideInsets = EdgeInsets()
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall

    init(table: PenyusupTable, onExit: @escaping () -> Void) {
        self.table = table
        self.onExit = onExit
        _model = StateObject(wrappedValue: PenyusupGameModel(table: table))
    }

    private var state: PenyusupState { model.state }
    private var myClue: Bool { state.phase == PenyusupPhase.shared.CLUE && model.acting }
    private var peeking: Bool { model.passing && state.phase == PenyusupPhase.shared.LOOK && !table.lookers.isEmpty }
    private var side: CGFloat { (tall ? 16 : 24) * s }

    var body: some View {
        GeometryReader { outer in
            screen
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
    }

    private var screen: some View {
        ZStack(alignment: .top) {
            Theme.backdropGradient
            VStack(spacing: 8 * s) {
                header
                    .clearPunchHole(hole, .topLeading, already: side)
                    .clearTopCamera(hole, already: side)
                    .zIndex(1)
                ZStack {
                    // Kept (hidden) under the clue board, so the scene never starts over.
                    game
                        .opacity(myClue || peeking ? 0 : 1)
                        .allowsHitTesting(!(myClue || peeking))
                        .accessibilityHidden(myClue || peeking)
                    if myClue {
                        ClueBoard(table: table, state: state, pack: model.pack, tall: tall) { model.act(.make(clue: $0)) }
                            .id("\(state.round)-\(state.clues.count)")
                    }
                    if peeking, let seat = table.lookers.first {
                        PeekCard(table: table, state: state, pack: model.pack, seat: seat)
                            .id("\(state.round)-\(seat)")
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
            if model.finished, !model.beating {
                WinFinaleGate(
                    clock: finale, entries: finaleEntries,
                    banner: state.leaders().count > 1 ? tr("A shared win!") : nil
                ) { resultCard }
            }
            if confirmingLeave {
                HostLeaveConfirm(
                    onCancel: { confirmingLeave = false },
                    onConfirm: { confirmingLeave = false; exit() }
                )
            }
        }
        .ignoresSafeArea()
        .finalePush(finale)
        .foregroundStyle(Theme.ink)
        .onChange(of: table.claims.last?.n) { _, _ in model.showClaim(table.claims.last) }
        // A computer took over a seat: it may be its turn.
        .onChange(of: table.botSeats) { _, _ in model.scheduleBots() }
        .gameMusic(.penyusup)
        .onGameRemoval { model.stop() }
        .sheet(isPresented: $showRules) { PenyusupRulesSheet() }
    }

    private func exit() {
        model.stop()
        ads.afterGame(then: onExit)
    }

    private func requestExit() {
        if table.isHost && table.canEmote { confirmingLeave = true } else { exit() }
    }

    private var header: some View {
        HStack(spacing: 8 * s) {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
            VStack(alignment: .leading, spacing: 0) {
                Text(tr("Impostor")).font(Theme.font(18 * s, .black)).minimumScaleFactor(0.7)
                Text(tr("Round \(Int(state.round)) of \(Int(PenyusupRules.companion.ROUNDS)) · \(text(model.pack.title))"))
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .minimumScaleFactor(0.8)
            }
            .lineLimit(1)
            .padding(.leading, 4 * s)
            .frame(maxWidth: .infinity, alignment: .leading)
            let autoNow = model.auto && model.acting && !state.reading
            if model.seconds > 0 || autoNow {
                TurnTimer(seconds: model.seconds, total: model.total, auto: autoNow, size: 44, onResume: model.resumeManual)
            }
            EmoteHud(
                canEmote: table.canEmote, emotes: table.emotes,
                playerName: { seatName(table, $0) }, onSend: table.sendEmote, s: s
            )
            SoundToggles()
            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
        }
    }

    @ViewBuilder
    private var game: some View {
        if tall {
            VStack(spacing: 8 * s) {
                MarketPanel(table: table, model: model)
                panel.frame(maxWidth: .infinity).frame(height: 312 * s)
            }
        } else {
            HStack(spacing: 10 * s) {
                MarketPanel(table: table, model: model)
                panel.frame(maxHeight: .infinity).frame(width: 282 * s)
            }
        }
    }

    private var panel: some View {
        SidePanel(table: table, model: model)
            .padding(14 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .clay(RoundedRectangle(cornerRadius: 20 * s))
    }

    @ViewBuilder
    private var notices: some View {
        Group {
            if let away = table.waiting {
                CountdownNotice(text: away.text, seconds: away.seconds, total: Int(Krida.shared.HANDOFF_WAIT_MS / 1000), fontSize: 14)
            } else if let notice = table.notice {
                Text(notice).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.error)
            }
        }
        .padding(.horizontal, 14 * s)
        .padding(.vertical, 8 * s)
        .background(Theme.surface.opacity(table.waiting == nil && table.notice == nil ? 0 : 0.92), in: RoundedRectangle(cornerRadius: 12 * s))
        .padding(.top, 12 * s + (tall ? PortraitEars.band(geometryTop: sideInsets.top, scale: s) : 0))
        .allowsHitTesting(false)
    }

    private var finaleEntries: [FinaleEntry] {
        // On equal points this player's own figure goes on top.
        let order = state.seats.sorted {
            state.score($0) != state.score($1) ? state.score($0) > state.score($1)
                : $0 == model.me || ($1 != model.me && $0 < $1)
        }
        return order.prefix(3).map {
            FinaleEntry(name: seatName(table, $0), color: table.seatColor($0), me: table.isMe($0))
        }
    }

    private var resultCard: some View {
        let leaders = state.leaders().map(\.intValue)
        let mine: Int? = table.passing ? nil : model.me
        let won = mine.map(leaders.contains) ?? false
        let title = if leaders.count > 1 {
            won ? tr("A shared win!") : tr("\(leaders.map(table.name).joined(separator: ", ")) share the win!")
        } else {
            won ? tr("You win!") : String(format: tr("%@ wins!"), table.name(leaders.first ?? 0))
        }
        let places = Ranked.shared.placesForTeam(
            seats: state.players, winning: leaders.map { KotlinInt(int: Int32($0)) }
        ).map(\.intValue)
        return ResultPanel(
            title: title, won: won, detail: mine.map { String(format: tr("%d points"), state.score($0)) },
            note: model.note, gameId: "penyusup", mySeat: mine, online: table.canEmote,
            grantKey: "penyusup", places: places
        ) {
            Scores(table: table, state: state, showGain: false)
        } buttons: {
            HStack(spacing: 10 * s) {
                Button(action: requestExit) { Text("Menu").frame(maxWidth: .infinity) }
                    .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                if table.canRestart {
                    Button { ads.afterGame(then: model.restart) } label: { Text("Play again").frame(maxWidth: .infinity) }
                        .buttonStyle(PrimaryButtonStyle())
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
}

@MainActor
private func seatName(_ table: PenyusupTable, _ seat: Int) -> String {
    table.isMe(seat) ? tr("You") : table.name(seat)
}

// MARK: The scene

private struct MarketPanel: View {
    @ObservedObject var table: PenyusupTable
    @ObservedObject var model: PenyusupGameModel
    @Environment(\.uiScale) private var s

    var body: some View {
        let state = model.state
        let selectable = model.asking != nil ? state.seats.filter { $0 != model.me } : state.pickable(model.me)
        let canPoint = table.canEmote
        let crowded = state.players >= 7
        ZStack(alignment: .bottomTrailing) {
            RealityBoardHost(view: model.scene.view).allowsHitTesting(false)
            if model.beating {
                Button(action: model.skipBeat) { Text(tr("Skip")) }
                    .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    .padding(10 * s)
            } else {
                PlateLayout(edge: 4 * s, aside: crowded ? 40 * s : 0) {
                    ForEach(Array(model.spots.enumerated()), id: \.offset) { seat, spot in
                        if seat < Int(state.players) {
                            let said = model.talking.flatMap { $0.seat == seat ? $0 : nil }
                            SeatPlate(
                                table: table, state: state, pack: model.pack, seat: seat, said: said,
                                selected: model.picked == seat, selectable: selectable.contains(seat) || canPoint,
                                speaking: model.speaking == seat || said != nil
                            ) { model.tapSeat(seat) }
                                .zIndex(said != nil ? 1 : 0)
                                .layoutValue(key: PlateSpot.self, value: spot)
                                .layoutValue(key: PlateWidth.self, value: (said != nil ? 130 : crowded ? 72 : state.players == 6 ? 88 : 104) * s)
                        }
                    }
                }
            }
            BoardPoints(
                points: table.points,
                players: table.players,
                nameOf: { seatName(table, $0) },
                colorOf: { table.seatColor($0) },
                at: { seat in model.spots.indices.contains(seat) ? model.spots[seat].point : nil },
            )
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(penyusupSky)
        .clipShape(RoundedRectangle(cornerRadius: 20 * s))
        .contentShape(Rectangle())
        .onTapGesture { if model.beating { model.skipBeat() } }
    }
}

private struct SeatPlate: View {
    @ObservedObject var table: PenyusupTable
    let state: PenyusupState
    let pack: PenyusupPack
    let seat: Int
    let said: ClaimEvent?
    let selected: Bool
    let selectable: Bool
    let speaking: Bool
    let onTap: () -> Void
    @Environment(\.uiScale) private var s

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 10 * s)
        let turn = state.phase == PenyusupPhase.shared.CLUE && state.acting.contains(seat)
        let ink = selected ? Color.white : speaking ? Theme.inkOnLight : nightInk
        VStack(spacing: 0) {
            HStack(spacing: 4 * s) {
                if state.players < 7 { Face(table: table, seat: seat, size: 16) }
                Text(seatName(table, seat)).font(Theme.font(11 * s, .black)).lineLimit(1)
                if state.voting, state.voted(seat) {
                    Text(verbatim: "✓").font(Theme.font(11 * s, .black))
                        .foregroundStyle(speaking || selected ? ink : Theme.gold)
                        .accessibilityLabel(tr("Voted"))
                }
            }
            if let line = line(turn) {
                Text(line).font(Theme.font(10 * s, .bold)).lineLimit(3).multilineTextAlignment(.center)
            }
            if table.canEmote { LinkDots(bars: table.linkBySeat[seat] ?? 0, s: s) }
        }
        .foregroundStyle(ink)
        .padding(.horizontal, 6 * s)
        .padding(.vertical, 3 * s)
        .background(selected ? Theme.accent : speaking ? .white : plateFace.opacity(0.9), in: shape)
        .overlay(shape.strokeBorder(
            selected ? .white : selectable || turn ? Theme.gold : .white.opacity(0.35),
            lineWidth: selected || selectable || turn ? 2 : 1
        ))
        .contentShape(shape)
        .onTapGesture { if selectable { onTap() } }
        .allowsHitTesting(selectable)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(selectable ? .isButton : [])
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityAction { if selectable { onTap() } }
    }

    private func line(_ turn: Bool) -> String? {
        if let said { return claimText(said, table) }
        if turn { return tr("Picking…") }
        let clues = state.clueTexts(seat, pack)
        return clues.isEmpty ? nil : clues.joined(separator: "\n")
    }
}

/// The seat's picture, or its number on the seat colour.
private struct Face: View {
    @ObservedObject var table: PenyusupTable
    let seat: Int
    let size: CGFloat

    var body: some View {
        let avatar = table.players.avatar(of: seat)
        if table.players.isBot(seat) {
            BotFace(avatar: avatar, size: size)
        } else if let avatar {
            SeatAvatar(avatar: avatar, color: table.seatColor(seat), size: size)
        } else {
            SeatNumber(table: table, seat: seat, size: size)
        }
    }
}

private struct SeatNumber: View {
    let table: PenyusupTable
    let seat: Int
    let size: CGFloat
    @Environment(\.uiScale) private var s

    var body: some View {
        Text(verbatim: "\(seat + 1)")
            .font(Theme.font(size * 0.6 * s, .black))
            .foregroundStyle(.white)
            .frame(width: size * s, height: size * s)
            .background(table.seatColor(seat), in: Circle())
    }
}

// MARK: The panel beside (or under) the scene

private struct SidePanel: View {
    @ObservedObject var table: PenyusupTable
    @ObservedObject var model: PenyusupGameModel
    @Environment(\.uiScale) private var s

    private var state: PenyusupState { model.state }
    private var pack: PenyusupPack { model.pack }
    private var me: Int { model.me }

    var body: some View {
        let phase = PenyusupPhase.shared
        VStack(alignment: .leading, spacing: 0) {
            // Nothing about the outcome while its motion still runs.
            if state.caught != nil && model.beating {
                Heading(text: tr("Who is the impostor?"))
            } else {
                switch state.phase {
                case phase.LOOK: look
                case phase.CLUE: othersClue
                case phase.TALK: talk
                case phase.VOTE, phase.REVOTE: vote
                case phase.GUESS:
                    GuessPanel(table: table, state: state, pack: pack, onGuess: { model.act(.make(guess: $0)) })
                        .id(state.round)
                default: result
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private var waiting: String {
        tr("Waiting for the others · \(state.seats.filter { state.ready($0) }.count) of \(Int(state.players))")
    }

    @ViewBuilder
    private var look: some View {
        Spacer(minLength: 0)
        if me >= 0 { WordCard(view: state, pack: pack, seat: me) }
        Spacer(minLength: 0)
        if me >= 0, !state.ready(me) {
            Wide(tr("Got it")) { model.act(.make(done: true)) }
        } else {
            Note(text: waiting)
        }
    }

    @ViewBuilder
    private var othersClue: some View {
        Heading(text: tr("\(seatName(table, state.acting.first ?? 0)) is picking a clue"))
        if !table.passing { MyWord(state: state, pack: pack, me: me) }
        WordGrid(pack: pack, marked: Int(state.word)).padding(.top, 8 * s)
    }

    @ViewBuilder
    private var talk: some View {
        Heading(text: tr("Who is the impostor?"))
        Note(text: tr("\(seatName(table, Int(state.starter))) starts. Take turns giving a clue out loud, then agree on one player."))
        WordGrid(pack: pack).padding(.vertical, 8 * s)
        HStack(spacing: 8 * s) {
            Button { model.act(.make(accuse: -1)) } label: { ButtonLabel(tr("We can't agree")) }
                .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
            Button { if let seat = model.picked { model.act(.make(accuse: seat)) } } label: {
                ButtonLabel(model.picked.map { tr("Accuse \(seatName(table, $0))") } ?? tr("Tap a player"))
            }
            .buttonStyle(PrimaryButtonStyle())
            .opacity(model.picked == nil ? 0.5 : 1)
            .disabled(model.picked == nil)
        }
    }

    @ViewBuilder
    private var vote: some View {
        Heading(text: state.phase == PenyusupPhase.shared.REVOTE ? tr("It's a tie. Vote again.") : tr("Who is the impostor?"))
        if !table.passing {
            MyWord(state: state, pack: pack, me: me)
        } else if me >= 0 {
            Note(text: tr("Talk it over first, then vote in turn."))
            HStack(spacing: 8 * s) {
                Face(table: table, seat: me, size: 28)
                Heading(text: tr("\(table.name(me)) votes"))
            }
            .padding(.top, 8 * s)
        }
        if table.canClaim { QuickTalk(table: table, asking: $model.asking).padding(.top, 8 * s) }
        Spacer(minLength: 0)
        Note(text: tr("\(state.seats.filter { state.voted($0) }.count) of \(Int(state.players)) have voted"))
        if me >= 0, !state.voted(me) {
            HStack(spacing: 8 * s) {
                Button { model.act(.make(vote: -1)) } label: { Text(tr("Abstain")) }
                    .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    .fixedSize()
                Button { if let seat = model.picked { model.act(.make(vote: seat)) } } label: {
                    ButtonLabel(model.picked.map { tr("Vote for \(seatName(table, $0))") } ?? tr("Tap a player"))
                }
                .buttonStyle(PrimaryButtonStyle())
                .opacity(model.picked == nil ? 0.5 : 1)
                .disabled(model.picked == nil)
            }
            .padding(.top, 6 * s)
        }
    }

    @ViewBuilder
    private var result: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 3 * s) {
                let caught = state.caught?.boolValue == true
                Heading(text: caught ? tr("Impostor caught!") : tr("The impostor got away!"))
                Text(tr("Impostor: \(seatName(table, Int(state.impostor)))"))
                    .font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.accent).lineLimit(1)
                if let word = pack.word(Int(state.word)) {
                    Text(tr("Word: \(word)")).font(Theme.font(14 * s, .bold)).foregroundStyle(wordInk).lineLimit(1)
                }
                if caught {
                    if let guess = pack.word(state.guess?.intValue) {
                        Note(text: state.guess?.intValue == Int(state.word) ? tr("Guessed the word: \(guess)") : tr("Wrong guess: \(guess)"))
                    } else {
                        Note(text: tr("No guess"))
                    }
                }
                Scores(table: table, state: state, showGain: true).padding(.top, 4 * s)
            }
        }
        if state.phase == PenyusupPhase.shared.RESULT {
            Group {
                if model.passing {
                    Wide(tr("penyusup.next_round")) { table.advance() }
                } else if !state.ready(me) {
                    Wide(tr("penyusup.next_round")) { model.act(.make(done: true)) }
                } else {
                    Note(text: waiting)
                }
            }
            .padding(.top, 6 * s)
        }
    }
}

/// The caught impostor's last chance; everyone else watches.
private struct GuessPanel: View {
    @ObservedObject var table: PenyusupTable
    let state: PenyusupState
    let pack: PenyusupPack
    let onGuess: (Int) -> Void
    @State private var chosen: Int?
    @Environment(\.uiScale) private var s

    var body: some View {
        let impostor = Int(state.impostor)
        let theirs = tr("\(seatName(table, impostor)) is guessing the word")
        VStack(alignment: .leading, spacing: 0) {
            Heading(text: tr("Impostor caught!"))
            if state.spoken || impostor == table.mySeat {
                Note(text: table.passing ? theirs : tr("One last chance for a point."))
                WordGrid(pack: pack, chosen: chosen) { chosen = $0 }.padding(.vertical, 8 * s)
                Wide(pack.word(chosen).map { tr("Guess: \($0)") } ?? tr("Guess the word"), enabled: chosen != nil) {
                    if let chosen { onGuess(chosen) }
                }
            } else {
                Note(text: theirs)
                if !table.passing { MyWord(state: state, pack: pack, me: table.mySeat) }
                WordGrid(pack: pack, marked: Int(state.word)).padding(.top, 8 * s)
            }
        }
    }
}

private struct Heading: View {
    let text: String
    @Environment(\.uiScale) private var s
    var body: some View { Text(text).font(Theme.font(17 * s, .black)).lineLimit(2) }
}

private struct Note: View {
    let text: String
    @Environment(\.uiScale) private var s
    var body: some View {
        Text(text).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted).lineLimit(4)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// A label that fills its button, shrinking for a long name.
private struct ButtonLabel: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        // Two buttons share a narrow panel on a wide screen: wrap before cutting a name.
        Text(text).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
    }
}

/// The panel's one full-width action.
private struct Wide: View {
    let text: String
    let enabled: Bool
    let action: () -> Void

    init(_ text: String, enabled: Bool = true, action: @escaping () -> Void) {
        self.text = text
        self.enabled = enabled
        self.action = action
    }

    var body: some View {
        Button(action: action) { ButtonLabel(text) }
            .buttonStyle(PrimaryButtonStyle())
            .opacity(enabled ? 1 : 0.5)
            .disabled(!enabled)
    }
}

/// "Word: Bakso", or that this player is the impostor.
private struct MyWord: View {
    let state: PenyusupState
    let pack: PenyusupPack
    let me: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        if me >= 0 {
            let word = pack.word(Int(state.word))
            Text(word.map { tr("Word: \($0)") } ?? tr("You are the impostor"))
                .font(Theme.font(14 * s, .black))
                .foregroundStyle(word != nil ? wordInk : Theme.accent)
                .lineLimit(1)
        }
    }
}

/// What `seat` learns at the start of a round, from that seat's own view.
private struct WordCard: View {
    let view: PenyusupState
    let pack: PenyusupPack
    let seat: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        let word = Int(view.impostor) == seat ? nil : pack.word(Int(view.word))
        VStack(spacing: 6 * s) {
            if let word {
                Text(tr("Secret word")).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                Text(word).font(Theme.font(28 * s, .black)).foregroundStyle(wordInk)
            } else {
                Text(tr("You are the impostor")).font(Theme.font(24 * s, .black)).foregroundStyle(Theme.accent)
            }
            Text(word != nil ? tr("Give a true clue, but not too obvious.") : tr("You don't know the word. Pretend you do."))
                .font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
    }
}

/// The 12 words of the category. `marked` is the secret one, `chosen` the one being guessed.
private struct WordGrid: View {
    let pack: PenyusupPack
    var marked: Int = -1
    var chosen: Int?
    var onPick: ((Int) -> Void)?
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(spacing: 5 * s) {
            ForEach(Array(stride(from: 0, to: pack.words.count, by: 3)), id: \.self) { row in
                HStack(spacing: 5 * s) {
                    ForEach(row..<min(row + 3, pack.words.count), id: \.self) { i in
                        if let onPick {
                            Button {
                                Sounds.shared.play(.tap)
                                onPick(i)
                            } label: { cell(i) }
                                .buttonStyle(.plain)
                                .accessibilityAddTraits(i == chosen ? .isSelected : [])
                        } else {
                            cell(i)
                        }
                    }
                }
            }
        }
    }

    private func cell(_ i: Int) -> some View {
        let on = i == marked || i == chosen
        return ChipText(text: text(pack.words[i]), ink: on ? .white : Theme.ink)
            .padding(.horizontal, 3 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(i == marked ? wordFill : on ? Theme.accent : Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
            .contentShape(Rectangle())
    }
}

private struct ChipText: View {
    let text: String
    let ink: Color
    @Environment(\.uiScale) private var s

    var body: some View {
        Text(text).font(Theme.font(12 * s, .bold)).foregroundStyle(ink)
            .multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
    }
}

private struct QuickTalk: View {
    @ObservedObject var table: PenyusupTable
    @Binding var asking: String?
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 5 * s) {
            Text(asking == nil ? tr("Quick talk") : tr("About whom? Tap a player."))
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(asking == nil ? Theme.muted : Theme.accent)
            FlowRow(spacing: 6 * s) {
                ForEach(PenyusupClaims.shared.ALL, id: \.id) { item in
                    let on = asking == item.id
                    Button {
                        Sounds.shared.play(.tap)
                        asking = item.needsTarget && !on ? item.id : nil
                        if !item.needsTarget { table.sendClaim(item.id) }
                    } label: {
                        Text(label(item.id))
                            .font(Theme.font(12 * s, .bold))
                            .foregroundStyle(on ? .white : Theme.ink)
                            .lineLimit(1)
                            .padding(.horizontal, 10 * s)
                            .frame(minHeight: 36 * s)
                            .background(on ? Theme.accent : Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func label(_ id: String) -> String {
        switch id {
        case "suspect": tr("I suspect…")
        case "trust": tr("I trust…")
        case "odd_clue": tr("Your clue is odd")
        case "too_vague": tr("Too vague")
        default: tr("I know the word!")
        }
    }
}

@MainActor
private func claimText(_ claim: ClaimEvent, _ table: PenyusupTable) -> String {
    guard let target = claim.target.map({ seatName(table, $0) }) else { return tr("I know the word!") }
    return switch claim.claimId {
    case "suspect": tr("I suspect \(target)")
    case "trust": tr("I trust \(target)")
    case "odd_clue": tr("\(target), your clue is odd")
    default: tr("\(target), too vague")
    }
}

/// Every player's points, best first, two a row.
private struct Scores: View {
    @ObservedObject var table: PenyusupTable
    let state: PenyusupState
    let showGain: Bool
    @Environment(\.uiScale) private var s

    var body: some View {
        let order = state.seats.sorted { state.score($0) != state.score($1) ? state.score($0) > state.score($1) : $0 < $1 }
        VStack(spacing: 4 * s) {
            ForEach(Array(stride(from: 0, to: order.count, by: 2)), id: \.self) { row in
                HStack(spacing: 6 * s) {
                    tile(order[row])
                    if row + 1 < order.count { tile(order[row + 1]) } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                }
            }
        }
    }

    private func tile(_ seat: Int) -> some View {
        let gain = state.gained.indices.contains(seat) ? state.gained[seat].intValue : 0
        return HStack(spacing: 5 * s) {
            Face(table: table, seat: seat, size: 18)
            Text(seatName(table, seat)).font(Theme.font(12 * s, .bold)).lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            if showGain && gain > 0 {
                Text(verbatim: "+\(gain)").font(Theme.font(12 * s, .black)).foregroundStyle(wordInk)
            }
            Text(verbatim: "\(state.score(seat))").font(Theme.font(14 * s, .black))
        }
        .padding(.horizontal, 6 * s)
        .padding(.vertical, 5 * s)
        .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
        .accessibilityElement(children: .combine)
    }
}

// MARK: My clue turn: words and chips take the whole board

private struct ClueBoard: View {
    @ObservedObject var table: PenyusupTable
    let state: PenyusupState
    let pack: PenyusupPack
    let tall: Bool
    let onGive: (Int) -> Void
    @State private var chosen: Int?
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(spacing: 8 * s) {
            SeatStrip(table: table, state: state, pack: pack, perRow: !tall ? 8 : state.players <= 4 ? 2 : state.players <= 6 ? 3 : 4)
            GeometryReader { geo in
                if tall {
                    let gap = 8 * s
                    VStack(spacing: gap) {
                        words.frame(height: (geo.size.height - gap) * 0.465)
                        chips
                    }
                } else {
                    let gap = 10 * s
                    HStack(spacing: gap) {
                        words.frame(width: (geo.size.width - gap) * 0.42)
                        chips
                    }
                }
            }
        }
    }

    private var words: some View {
        VStack(spacing: 6 * s) {
            HStack(spacing: 6 * s) {
                Text(text(pack.title)).font(Theme.font(14 * s, .black)).lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if table.passing {
                    PeekWord(table: table, pack: pack, seat: table.mySeat).id("\(state.round)-\(state.clues.count)")
                } else {
                    MyWord(state: state, pack: pack, me: table.mySeat).layoutPriority(1)
                }
            }
            WordGrid(pack: pack, marked: Int(state.word))
        }
        .padding(10 * s)
        .clay(RoundedRectangle(cornerRadius: 18 * s))
    }

    private var chips: some View {
        VStack(spacing: 6 * s) {
            ForEach(Array(stride(from: 0, to: pack.clues.count, by: 4)), id: \.self) { row in
                HStack(spacing: 6 * s) {
                    ForEach(row..<min(row + 4, pack.clues.count), id: \.self) { chip($0) }
                }
            }
            Wide(chosen.map { tr("Give clue: \(text(pack.clues[$0].text))") } ?? tr("Your turn · pick a clue"), enabled: chosen != nil) {
                if let chosen { onGive(chosen) }
            }
        }
    }

    @ViewBuilder
    private func chip(_ i: Int) -> some View {
        let shape = RoundedRectangle(cornerRadius: 12 * s)
        let label = text(pack.clues[i].text)
        if let by = state.clues.first(where: { Int($0.clue) == i }).map({ Int($0.seat) }) {
            // Used: flat and faded, with the number of the seat that gave it.
            ChipText(text: label, ink: Theme.muted)
                .padding(.horizontal, 4 * s)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .overlay(shape.strokeBorder(Theme.border, lineWidth: 1))
                .overlay(alignment: .topTrailing) { SeatNumber(table: table, seat: by, size: 15).padding(2 * s) }
        } else {
            let on = chosen == i
            Button {
                Sounds.shared.play(.tap)
                chosen = i
            } label: {
                ChipText(text: label, ink: on ? .white : Theme.ink)
                    .padding(.horizontal, 4 * s)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clay(shape, fill: on ? Theme.accent : Theme.surface, size: .tile)
                    .contentShape(shape)
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(on ? .isSelected : [])
        }
    }
}

/// Everyone and the clues they gave, `perRow` to a row.
private struct SeatStrip: View {
    @ObservedObject var table: PenyusupTable
    let state: PenyusupState
    let pack: PenyusupPack
    let perRow: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        let count = Int(state.players)
        VStack(spacing: 6 * s) {
            ForEach(Array(stride(from: 0, to: count, by: perRow)), id: \.self) { row in
                HStack(spacing: 6 * s) {
                    ForEach(row..<min(row + perRow, count), id: \.self) { tile($0) }
                    if count > perRow {
                        ForEach(0..<max(0, row + perRow - count), id: \.self) { _ in
                            Color.clear.frame(maxWidth: .infinity, maxHeight: 1)
                        }
                    }
                }
            }
        }
    }

    private func tile(_ seat: Int) -> some View {
        let turn = state.acting.first == seat
        let clues = state.clueTexts(seat, pack)
        return HStack(spacing: 5 * s) {
            // The number that marks this seat's used chips.
            SeatNumber(table: table, seat: seat, size: 20)
            VStack(alignment: .leading, spacing: 0) {
                Text(seatName(table, seat)).font(Theme.font(11 * s, .black)).lineLimit(1)
                Text(clues.isEmpty ? (turn ? tr("Picking…") : "–") : clues.joined(separator: " · "))
                    .font(Theme.font(10 * s, .bold)).foregroundStyle(Theme.muted)
                    .lineLimit(2).minimumScaleFactor(0.85)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 6 * s)
        .frame(height: (perRow == 8 ? 46 : 50) * s)
        .clay(RoundedRectangle(cornerRadius: 12 * s), size: .tile, border: turn ? table.seatColor(seat) : nil, borderWidth: 2)
        .accessibilityElement(children: .combine)
    }
}

// MARK: One phone passed around: each player peeks alone

private struct PeekCard: View {
    @ObservedObject var table: PenyusupTable
    let state: PenyusupState
    let pack: PenyusupPack
    let seat: Int
    /// Resets itself even when the system takes the touch away, so the word never stays.
    @GestureState private var pressing = false
    /// A screen reader can't hold, so its tap toggles.
    @State private var toggled = false
    @State private var seen = false
    @Environment(\.uiScale) private var s

    private var holding: Bool { pressing || toggled }

    var body: some View {
        let last = state.spoken && table.lookers.count == 1
        VStack(spacing: 10 * s) {
            HStack(spacing: 8 * s) {
                Face(table: table, seat: seat, size: 28)
                Text(tr("Give the phone to \(table.name(seat))")).font(Theme.font(20 * s, .black)).lineLimit(2)
            }
            Group {
                // Read on demand: the word is on screen only while the finger is down.
                if holding {
                    WordCard(view: table.peek(seat), pack: pack, seat: seat)
                } else {
                    Text(tr("Don't peek, everyone else.")).font(Theme.font(15 * s, .bold)).foregroundStyle(Theme.muted)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 118 * s)
            Text(tr("Hold to peek"))
                .font(Theme.font(16 * s, .black))
                .foregroundStyle(Theme.accent)
                .frame(maxWidth: .infinity)
                .frame(height: 52 * s)
                .clay(RoundedRectangle(cornerRadius: 14 * s), fill: holding ? Theme.chip : Theme.surface, size: .control)
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).updating($pressing) { _, on, _ in on = true })
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { toggled.toggle(); seen = true }
            Wide(last ? tr("Done, start talking") : tr("Done, pass it on"), enabled: seen && !holding) {
                table.playLocal(seat: seat, move: .make(done: true))
            }
        }
        .padding(18 * s)
        .frame(maxWidth: 460 * s)
        .clay(RoundedRectangle(cornerRadius: 20 * s))
        .onChange(of: pressing) { _, on in
            if on { Sounds.shared.play(.card) } else { seen = true }
        }
    }
}

/// The word stays off the open clue board; the player whose turn it is holds this to read it again.
private struct PeekWord: View {
    @ObservedObject var table: PenyusupTable
    let pack: PenyusupPack
    let seat: Int
    @GestureState private var pressing = false
    @State private var toggled = false
    @Environment(\.uiScale) private var s

    var body: some View {
        if seat >= 0 {
            Group {
                if pressing || toggled {
                    MyWord(state: table.peek(seat), pack: pack, me: seat)
                } else {
                    Text(tr("Hold: my word")).font(Theme.font(13 * s, .black)).foregroundStyle(Theme.accent).lineLimit(1)
                }
            }
            .padding(.horizontal, 12 * s)
            .frame(height: 36 * s)
            .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0).updating($pressing) { _, on, _ in on = true })
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { toggled.toggle() }
        }
    }
}

private struct PenyusupRulesSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.uiScale) private var s

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10 * s) {
                    Text(tr("Everyone sees the same secret word, except one player: the impostor."))
                    Text(tr("Take turns giving a clue about the word. With 3–4 players everyone gives two clues."))
                    Text(tr("Then vote for the impostor. A tie gets one more vote; a second tie lets the impostor escape."))
                    Text(tr("A caught impostor may guess the word for 1 point."))
                    Text(tr("Voting for the impostor: 1 point. Escaping: 2 points. Most points after 3 rounds wins."))
                }
                .font(Theme.font(14 * s, .semibold))
                .foregroundStyle(Theme.muted)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
            }
            .navigationTitle(Text(tr("How to play Impostor")))
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
