import RealityKit
import Shared
import SwiftUI
import UIKit

/// `urut.<key>` from the string catalog, with its arguments filled in.
func urutText(_ key: String, _ args: CVarArg...) -> String {
    let format = Bundle.app.localizedString(forKey: "urut." + key, value: nil, table: nil)
    return args.isEmpty ? format : String(format: format, arguments: args)
}

@MainActor
private func seatName(_ table: UrutTable, _ seat: Int) -> String {
    seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
}

private extension UrutState {
    var openPlaces: [Int] { self.open.map(\.intValue) }
    var placeList: [Int] { places().map(\.intValue) }
    /// Seats from first to last place.
    var ranking: [Int] {
        let p = placeList
        return p.indices.sorted { p[$0] != p[$1] ? p[$0] < p[$1] : $0 < $1 }
    }
    var faces: [Int] { numbers.indices.map { Int(faceUp(place: Int32($0))) } }
    var marked: Int? { shown?.intValue ?? (phase == UrutPhase.shared.PLAY ? openPlaces.last : nil) }
    var missed: Bool { phase == UrutPhase.shared.MISS }
    func furthest(_ seat: Int) -> String {
        let n = best[seat].intValue
        return urutText("best", n == 0 ? "–" : "\(n)")
    }
}

/// The real table, for the menu card.
struct UrutPreview: View {
    var onReady: () -> Void = {}
    @State private var image: UIImage?
    @State private var scene: UrutScene?
    @State private var shots = PreviewShotGate()

    var body: some View {
        GeometryReader { geo in
            ZStack {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                } else if let scene {
                    BalokStage(view: scene.view)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
            .clipped()
            .onAppear { draw(geo.size) }
            .onChange(of: geo.size) { _, size in draw(size) }
        }
        .background(Theme.backdropGradient)
        .accessibilityHidden(true)
    }

    private func draw(_ size: CGSize) {
        guard size.width > 1, size.height > 1 else { return }
        if let saved = PreviewStore.picture("urut", size) {
            image = saved.0
            onReady()
            return
        }
        let table = scene ?? UrutScene(grid: UrutBoard.shared.grid(cards: 12, wide: true))
        table.show([1, 2, 3, 0, 0, 7, 0, 5, 0, 0, 4, 0], marked: 2, wrong: false, snap: true)
        table.view.frame = CGRect(origin: .zero, size: size)
        table.cover(size: size)
        scene = table
        let token = shots.bump()
        PreviewShots.capture(table.view, tries: 8, still: { shots.matches(token) }) { shot in
            PreviewStore.keep("urut", size, shot, frame: CGRect(origin: .zero, size: size))
            image = shot
            onReady()
        }
    }
}

/// The clock, computers and sounds of one urut angka table.
@MainActor
final class UrutGameModel: ObservableObject {
    @Published private(set) var seconds = 0
    /// Seats on this phone that let the timer run out; the host plays them until they tap.
    @Published private var auto: Set<Int> = []
    /// A guest's tap is on its way to the host; a second one would open another card.
    @Published private var sent: String?
    /// Saved once per match; the card redraws more often than that.
    @Published private(set) var note: GameRecords.Note?
    /// The game waits for the board and the dice card.
    var loading = true { didSet { sync() } }
    @Published var diceUp: Bool { didSet { sync() } }

    /// How long a computer looks for its next card.
    private static let botMs = 1_200

    let table: UrutTable
    let lifetime = GameLifetime()
    private let sounds = Sounds.shared
    private var before: UrutState
    private var clockKey: String?
    private var spokenTurn: Int32?

    init(table: UrutTable) {
        self.table = table
        before = table.state
        diceUp = table.state.opening
        table.onUpdate = { [weak self] in self?.update() }
    }

    private var state: UrutState { table.state }
    var me: Int { table.mySeat }
    private var playing: Bool { state.phase == UrutPhase.shared.PLAY && !diceUp && !loading }
    var mine: Bool { playing && table.isMine(table.turn) && lifetime.active }
    var onAuto: Bool { playing && table.isMine(table.turn) && auto.contains(table.turn) }
    /// The autopilot button stays through other players' turns, but gives way to a person's own clock.
    var autopilot: Bool {
        !diceUp && !loading && !state.opening && !state.finished && !auto.isEmpty && (auto.contains(table.turn) || !mine)
    }

    /// Changes with every card and every turn, never while a player is still thinking.
    private var turnKey: String { "\(state.turns)-\(state.open.count)-\(state.phase)-\(table.refusals)" }

    private func update() {
        guard lifetime.active else { return }
        let old = before, next = state
        before = next
        sound(old, next)
        if next.finished, !old.finished, me >= 0 {
            note = GameRecords.finish(
                gameId: UrutSettings.gameId, mySeat: me, place: next.placeList[me], score: nil,
                won: next.winner?.intValue == me
            )
        }
        sync()
    }

    private func sound(_ old: UrutState, _ next: UrutState) {
        let mine: (KotlinInt) -> KotlinBoolean = { [table] in KotlinBoolean(bool: table.isMine($0.intValue)) }
        for cue in UrutCues.shared.between(before: old, after: next, mine: mine) {
            switch cue {
            case .flip: sounds.play(.card)
            case .right: sounds.play(.link, rate: UrutCues.shared.pitch(number: Int32(next.open.count), cards: next.cards))
            case .wrong:
                sounds.play(.out)
                // Said for people only: computers miss too often to hear it each time.
                if table.isMine(table.turn) {
                    Haptics.medium()
                    lifetime.launch("say") { [self] in
                        try await Task.sleep(for: .milliseconds(Int(UrutCues.shared.WRONG_SAY_MS)))
                        if lifetime.active { sounds.say(.urutWrong) }
                    }
                }
            case .timeUp:
                sounds.play(.out)
                if table.isMine(table.turn) { sounds.say(.urutTime) }
            case .hint:
                sounds.play(.peek)
                sounds.say(.urutHint)
            case .win:
                sounds.play(.win)
                sounds.say(.win)
            case .lose:
                sounds.play(.lose)
                // With several people on this phone, nobody is told off.
                if me >= 0 { sounds.say(.lose) }
            default: break // The turn is said in `sync`, once the dice card is gone.
            }
        }
    }

    /// A person's ten seconds per card and a computer's pause; on the host also the moment everyone
    /// sees a wrong card, and the end of a phone's turn that stays silent.
    private func sync() {
        if mine, state.open.isEmpty, spokenTurn != state.turns {
            spokenTurn = state.turns
            sounds.say(.yourTurn)
        }
        let turn = table.turn
        let bot = table.isBot(turn), connected = table.isConnected(turn)
        let key = "\(turnKey)-\(turn)-\(playing)-\(onAuto)-\(bot)-\(connected)-\(loading)-\(diceUp)-\(state.openingRolls.count)"
        guard key != clockKey else { return }
        clockKey = key
        lifetime.cancel("clock")
        seconds = 0
        guard lifetime.active, !loading, !state.finished else { return }
        if state.opening {
            guard table.isHost, bot else { return }
            after(1_500) { $0.table.stepBot() }
        } else if diceUp {
            return
        } else if !playing {
            if table.isHost { after(Int(Krida.shared.URUT_SHOW_MS)) { $0.table.advance() } }
        } else if bot {
            if table.isHost { after(Self.botMs) { $0.table.stepBot() } }
        } else if onAuto {
            after(Int(Krida.shared.AUTO_PLAY_MS)) { $0.table.autoPlay() }
        } else if mine {
            seconds = total
            lifetime.launch("clock") { [self] in
                while seconds > 0 {
                    try await Task.sleep(for: .seconds(1))
                    seconds -= 1
                }
                guard lifetime.active else { return }
                auto.insert(turn)
                table.timeUp()
            }
        } else if table.isHost, connected {
            after(Int(Krida.shared.URUT_CARD_MS + Krida.shared.KATA_LATE_MS)) { $0.table.endLateTurn() }
        }
    }

    private func after(_ ms: Int, _ work: @escaping @MainActor (UrutGameModel) -> Void) {
        lifetime.launch("clock") { [self] in
            try await Task.sleep(for: .milliseconds(ms))
            if lifetime.active { work(self) }
        }
    }

    var total: Int { Int(Krida.shared.URUT_CARD_MS / 1000) }

    func tap(_ card: Int) {
        if mine, sent != turnKey, !state.openPlaces.contains(card) {
            auto.remove(table.turn)
            sent = turnKey
            table.open(card)
            return
        }
        if table.canEmote { table.sendPoint(card) }
    }

    func resume() {
        if auto.contains(table.turn) { auto.remove(table.turn) } else { auto = [] }
        sync()
    }

    func restart() {
        guard lifetime.active else { return }
        note = nil
        auto = []
        sent = nil
        spokenTurn = nil
        table.restart()
    }

    func stop() {
        guard lifetime.active else { return }
        lifetime.stop()
        table.onUpdate = nil
        table.leave()
        sounds.stopGameAudio()
    }
}

/// Urut angka: face-down cards on a wood table, opened in order. Same as Android's `UrutScreen`.
struct UrutView: View {
    @ObservedObject var table: UrutTable
    let onExit: () -> Void
    @StateObject private var model: UrutGameModel
    @ObservedObject private var ads = Ads.shared
    /// Built after the loading screen has painted. Its grid then stays: turning the phone must not
    /// move a card someone remembers.
    @State private var scene: UrutScene?
    @State private var loading = true
    @State private var showRules = false
    @State private var confirmingLeave = false
    @State private var finale = FinaleClock()
    @State private var sideInsets = EdgeInsets()
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall

    init(table: UrutTable, onExit: @escaping () -> Void) {
        self.table = table
        self.onExit = onExit
        _model = StateObject(wrappedValue: UrutGameModel(table: table))
    }

    private var state: UrutState { table.state }
    private var side: CGFloat { (tall ? 16 : 24) * s }

    var body: some View {
        ZStack {
            if let scene {
                GeometryReader { outer in
                    screen(scene)
                        .onAppear {
                            sideInsets = outer.safeAreaInsets
                            scene.whenDrawn { finishLoading() }
                        }
                        .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
                }
            }
            if loading { LoadingScreen().transition(.opacity) }
        }
        .task {
            // Let the loading screen reach the screen, then build the board under it.
            try? await Task.sleep(for: .milliseconds(50))
            guard !Task.isCancelled, scene == nil else { return }
            let built = UrutScene(grid: UrutBoard.shared.grid(cards: state.cards, wide: !tall))
            built.show(state.faces, marked: state.marked, wrong: state.missed, snap: true)
            scene = built
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled else { return }
            finishLoading()
        }
        .gameMusic(.urutAngka)
        .onGameRemoval {
            model.stop()
            scene?.destroy()
        }
    }

    private func finishLoading() {
        guard loading, model.lifetime.active else { return }
        withAnimation(.easeOut(duration: 0.25)) { loading = false }
        model.loading = false
    }

    private func screen(_ scene: UrutScene) -> some View {
        ZStack(alignment: .top) {
            Theme.backdropGradient
            content(scene)
                .padding(.horizontal, side)
                .padding(.vertical, 10 * s)
                .gameHudSafePadding(tall: tall, scale: s, horizontal: side, vertical: 10 * s, geometry: sideInsets)
            notices
            if state.finished {
                WinFinaleGate(clock: finale, entries: finaleEntries) { resultCard }
            }
            DiceOffGate(opening: state.opening, rounds: state.openingRolls, onVisible: { model.diceUp = $0 }) { waiting in
                let rolls = state.openingRolls
                DiceOffCover(
                    face: diceOffFace(rolls),
                    tie: rolls.count > 1,
                    yours: table.isMine(table.turn),
                    name: seatName(table, table.turn),
                    enabled: model.lifetime.active,
                    onThrow: table.roll,
                    rolledName: diceOffLastThrow(rolls).map { seatName(table, $0.seat) } ?? "",
                    waiting: waiting,
                    spin: diceOffSpin(rolls)
                )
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
        .onReceive(table.$state) { next in
            scene.show(next.faces, marked: next.marked, wrong: next.missed, snap: false)
        }
        .sheet(isPresented: $showRules) { UrutRulesSheet(cards: Int(state.cards)) }
    }

    private func exit() {
        model.stop()
        ads.afterGame(then: onExit)
    }

    private func requestExit() {
        if table.isHost && table.canEmote { confirmingLeave = true } else { exit() }
    }

    @ViewBuilder
    private func content(_ scene: UrutScene) -> some View {
        let players = Int(state.players)
        VStack(spacing: (tall ? 10 : 8) * s) {
            header
                .clearPunchHole(hole, .topLeading, already: side)
                .clearTopCamera(hole, already: side)
                .zIndex(1)
            if tall {
                UrutSeats(table: table, perRow: players > 4 ? 3 : players)
                target
                board(scene)
            } else {
                HStack(alignment: .top, spacing: 16 * s) {
                    VStack(spacing: 10 * s) {
                        target
                        UrutSeats(table: table, perRow: players > 4 ? 3 : 2)
                    }
                    .frame(width: 280 * s)
                    board(scene)
                }
            }
        }
    }

    private var target: some View {
        UrutTarget(table: table, seconds: model.seconds, total: model.total, auto: model.autopilot,
                   covered: model.diceUp, onResume: model.resume)
    }

    private func board(_ scene: UrutScene) -> some View {
        BalokStage(view: scene.view)
            .overlay {
                GeometryReader { geo in
                    ForEach(state.numbers.indices, id: \.self) { place in
                        cardButton(place, scene.grid, geo.size)
                    }
                    BoardPoints(
                        points: table.points,
                        players: table.players,
                        nameOf: { seatName(table, $0) },
                        colorOf: { table.seatColor($0) },
                        at: { spot in
                            guard state.numbers.indices.contains(spot) else { return nil }
                            let r = BoardScene.floats(scene.grid.rect(place: Int32(spot))).map { CGFloat($0) }
                            return CGPoint(x: (r[0] + r[2] / 2) * geo.size.width, y: (r[1] + r[3] / 2) * geo.size.height)
                        },
                    )
                }
            }
            .aspectRatio(CGFloat(scene.grid.aspect), contentMode: .fit)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    /// One button per card over the 3D table, so VoiceOver can play too.
    private func cardButton(_ place: Int, _ grid: UrutGrid, _ size: CGSize) -> some View {
        let r = BoardScene.floats(grid.rect(place: Int32(place))).map { CGFloat($0) }
        let number = Int(state.faceUp(place: Int32(place)))
        return Button { model.tap(place) } label: { Color.clear.contentShape(Rectangle()) }
            .buttonStyle(.plain)
            .disabled(!((model.mine && number == 0) || table.canEmote))
            .accessibilityLabel(Text(number > 0 ? urutText("card_open", place + 1, number) : urutText("card_closed", place + 1)))
            .accessibilityIdentifier("urutCard\(place + 1)")
            .frame(width: r[2] * size.width, height: r[3] * size.height)
            .position(x: (r[0] + r[2] / 2) * size.width, y: (r[1] + r[3] / 2) * size.height)
    }

    private var header: some View {
        HStack(spacing: 8 * s) {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
            Text(urutText("title"))
                .font(Theme.font(20 * s, .black))
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .padding(.leading, 4 * s)
                .frame(maxWidth: .infinity, alignment: .leading)
            EmoteHud(
                canEmote: table.canEmote, emotes: table.emotes,
                playerName: { seatName(table, $0) }, onSend: table.sendEmote, s: s
            )
            SoundToggles()
            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
        }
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
        state.ranking.prefix(3).map {
            FinaleEntry(name: seatName(table, $0), color: table.seatColor($0), me: $0 == model.me)
        }
    }

    private var resultCard: some View {
        let winner = state.winner?.intValue ?? 0
        let won = winner == model.me
        return ResultPanel(
            title: won ? String(localized: "You win!", bundle: .app)
                : String(format: String(localized: "%@ wins!", bundle: .app), table.name(winner)),
            won: won,
            detail: urutText("result_detail", Int(state.cards)),
            note: model.note, gameId: UrutSettings.gameId, mySeat: model.me < 0 ? nil : model.me, online: table.canEmote,
            grantKey: UrutSettings.gameId, places: state.placeList
        ) {
            UrutPlaces(table: table)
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

/// The number to find, whose turn it is and the clock; after a wrong card, what happened.
private struct UrutTarget: View {
    @ObservedObject var table: UrutTable
    let seconds: Int
    let total: Int
    let auto: Bool
    /// The dice card is up and says whose throw it is.
    let covered: Bool
    let onResume: () -> Void
    @Environment(\.uiScale) private var s

    private var state: UrutState { table.state }
    private var idle: Bool { covered || state.opening || state.finished }
    private var number: Int { Int(state.finished ? state.cards : state.target) }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 16 * s)
        let tile = RoundedRectangle(cornerRadius: 9 * s)
        HStack(spacing: 10 * s) {
            Text(verbatim: "\(number)")
                .font(Theme.font(22 * s, .black))
                .foregroundStyle(.white)
                .lineLimit(1)
                .frame(width: 42 * s, height: 42 * s)
                // The black of the cards.
                .background(Color(hex: 0x26211D), in: tile)
                .overlay(tile.stroke(Theme.border, lineWidth: 1.5))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text(title).font(Theme.font(16 * s, .black)).foregroundStyle(state.missed ? Theme.error : Theme.ink)
                if !detail.isEmpty {
                    Text(detail).font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted)
                }
            }
            .lineLimit(1)
            .minimumScaleFactor(0.8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            TurnTimer(seconds: seconds, total: total, auto: auto, onResume: onResume)
        }
        .padding(.horizontal, 10 * s)
        .frame(height: 60 * s)
        .clay(shape)
        .overlay(shape.stroke(Theme.error, lineWidth: state.missed ? 2 : 0))
        .onChange(of: title) { _, new in UIAccessibility.post(notification: .announcement, argument: new) }
    }

    private var title: String {
        let turn = table.turn
        if idle { return urutText("title") }
        if state.missed { return state.shown == nil ? urutText("time_up") : urutText("wrong", number) }
        if state.phase == UrutPhase.shared.HINT { return urutText("hint_shown") }
        if turn == table.mySeat { return urutText("your_turn", number) }
        return urutText(table.isMine(turn) ? "turn_of" : "their_turn", table.name(turn), number)
    }

    private var detail: String {
        let turn = table.turn
        if idle { return "" }
        if state.missed {
            let next = Int(state.next)
            return next == table.mySeat ? urutText("closing_you") : urutText("closing", table.name(next))
        }
        if state.phase == UrutPhase.shared.HINT {
            return turn == table.mySeat ? urutText("hint_next_you") : urutText("hint_next", table.name(turn))
        }
        return table.isMine(turn) ? urutText("tap") : ""
    }
}

private struct UrutSeats: View {
    @ObservedObject var table: UrutTable
    let perRow: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        let count = Int(table.state.players)
        VStack(spacing: 8 * s) {
            ForEach(Array(stride(from: 0, to: count, by: perRow)), id: \.self) { start in
                HStack(spacing: 8 * s) {
                    ForEach(start..<(start + perRow), id: \.self) { i in
                        if i < count { seat(i) } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                    }
                }
            }
        }
    }

    private func seat(_ seat: Int) -> some View {
        PlayerSeat(
            name: seatName(table, seat),
            color: table.seatColor(seat),
            avatar: table.players.avatar(of: seat),
            bot: table.isBot(seat),
            live: seat == table.turn && !table.state.finished,
            detail: table.state.furthest(seat),
            linkBars: table.canEmote ? table.linkBySeat[seat] ?? 0 : nil,
            frameId: table.players.frame(of: seat)
        )
        .frame(maxWidth: .infinity)
    }
}

private struct UrutPlaces: View {
    @ObservedObject var table: UrutTable
    @Environment(\.uiScale) private var s

    var body: some View {
        let places = table.state.placeList
        let order = table.state.ranking
        let perRow = order.count > 4 ? 2 : 1
        VStack(spacing: 4 * s) {
            ForEach(Array(stride(from: 0, to: order.count, by: perRow)), id: \.self) { start in
                HStack(spacing: 6 * s) {
                    ForEach(start..<(start + perRow), id: \.self) { i in
                        if i < order.count {
                            tile(order[i], place: places[order[i]])
                        } else {
                            Color.clear.frame(maxWidth: .infinity, maxHeight: 1)
                        }
                    }
                }
            }
        }
    }

    private func tile(_ seat: Int, place: Int) -> some View {
        HStack(spacing: 6 * s) {
            Text(verbatim: "\(place)").font(Theme.font(14 * s, .black))
            SeatAvatar(avatar: table.players.avatar(of: seat), color: table.seatColor(seat), size: 18, bot: table.isBot(seat))
            Text(seatName(table, seat)).font(Theme.font(12 * s, .bold)).lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(table.state.furthest(seat)).font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted).lineLimit(1)
        }
        .padding(.horizontal, 8 * s)
        .padding(.vertical, 5 * s)
        .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
        .accessibilityElement(children: .combine)
    }
}

/// "How to play"; the lobby shows it too, with the room's card count.
struct UrutRulesSheet: View {
    let cards: Int
    @Environment(\.dismiss) private var dismiss
    @Environment(\.uiScale) private var s

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10 * s) {
                    Text(urutText("lobby_cards", cards)).foregroundStyle(Theme.accent)
                    ForEach(["rule_order", "rule_wrong", "rule_win", "rule_time", "rule_hint"], id: \.self) {
                        Text(urutText($0))
                    }
                }
                .font(Theme.font(14 * s, .semibold))
                .foregroundStyle(Theme.muted)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
            }
            .navigationTitle(Text(urutText("rules_title")))
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
