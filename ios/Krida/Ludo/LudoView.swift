import RealityKit
import Shared
import SwiftUI

/// Ludo on a voxel board, driven by a `LudoTable`. Every snapshot is animated in order: a roll
/// throws the die, then a token hops along its path and captures fly home. Same flow as
/// Android's `LudoScreen`. The board fits the free space around the HUD the way ular tangga does.
@MainActor
final class LudoGameModel: ObservableObject {
    @Published private(set) var state: LudoState
    @Published private(set) var animating = false
    @Published private(set) var viewFrame: CGRect = .zero
    /// Seconds left to throw while it is the local player's roll; 0 when not counting.
    @Published private(set) var rollSeconds = 0
    /// Seconds left to pick a token after a roll (`Krida.PLAY_TURN_MS`); 0 when not counting.
    @Published private(set) var pickSeconds = 0

    let table: LudoTable
    let scene = LudoScene()
    var playerOrigins: [Int: CGPoint] = [:]
    private let sounds = Sounds.shared
    private let game = LudoGame.shared
    private let board = LudoBoard.shared
    private var queue: [LudoUpdate] = []
    private let lifetime = GameLifetime()
    /// How the local player threw the die, for the roll the table hasn't sent back yet.
    private var pendingToss: LudoScene.Toss?
    /// The loading screen still covers the board; computers wait for it.
    var loading = true
    /// Total seconds for the roll countdown (`Krida.ROLL_TURN_MS`).
    var rollTotal: Int { Int(Krida.shared.ROLL_TURN_MS / 1000) }
    /// Total seconds for the pick countdown (`Krida.PLAY_TURN_MS`).
    var pickTotal: Int { Int(Krida.shared.PLAY_TURN_MS / 1000) }
    private var pickKey: String?
    /// Counts state changes, so a new pick (even by the same seat) restarts the countdown.
    private var version = 0

    private static let hop: Double = 0.2
    private static let botPause: Double = 1.2

    init(table: LudoTable) {
        self.table = table
        state = table.latest
        scene.onDieBounce = { [weak self] in
            guard let self, self.lifetime.active else { return }
            self.sounds.play(.die)
        }
        table.onUpdate = { [weak self] update in
            guard let self, self.lifetime.active else { return }
            self.queue.append(update)
            self.drain()
        }
        queue.append(LudoUpdate(state: table.latest, fresh: false))
        drain()
    }

    var players: Int { state.tokens.count }
    var turn: Int { Int(state.turn) }
    var queueEmpty: Bool { queue.isEmpty }

    var canRoll: Bool {
        lifetime.active && !animating && queue.isEmpty && !state.finished && state.roll == nil && table.isLocal(turn)
    }
    var canPick: Bool {
        lifetime.active && !animating && queue.isEmpty && !state.finished && state.roll != nil && table.isLocal(turn)
    }
    var legal: [Int] {
        guard let roll = state.roll?.intValue else { return [] }
        return game.legalPawns(state: state, seat: Int32(turn), roll: Int32(roll)).map(\.intValue)
    }

    func stop() {
        guard lifetime.active else { return }
        lifetime.stop()
        table.onUpdate = nil
        scene.onDieBounce = nil
        scene.showPickRings([])
        scene.holdDie(false)
        scene.dieReady = false
        queue.removeAll()
        pressing = false
        pendingToss = nil
        rollSeconds = 0
        table.leave()
        sounds.stopGameAudio()
    }

    func layout(size: CGSize, room: CGRect, obstacles: [CGRect], dieSpot: CGRect) {
        scene.onViewFrame = { [weak self] frame in self?.viewFrame = frame }
        viewFrame = scene.layout(size: size, room: room, obstacles: obstacles)
        scene.dieSpot = (CGPoint(x: dieSpot.midX, y: dieSpot.midY), dieSpot.width * 0.45)
    }

    func updateReady() { scene.dieReady = canRoll }

    /// Same-colour tokens on one square stack into a tower; colours sharing a square sit apart.
    private func spot(_ s: LudoState, _ seat: Int, _ pawn: Int) -> SIMD3<Float> {
        LudoScene.vec(board.tokenSpot(state: s, seat: Int32(seat), pawn: Int32(pawn)))
    }

    private func placeAll(_ s: LudoState) {
        // Your colour (or seat 0 when passing the phone) sits bottom-left.
        let viewSeat = table.mySeat ?? 0
        let clamped = min(max(viewSeat, 0), s.tokens.count - 1)
        scene.setViewColor(Int(s.color(seat: Int32(clamped))))
        scene.setSeats(
            (0..<s.tokens.count).map { Int(s.color(seat: Int32($0))) },
            clayBySeat: (0..<s.tokens.count).map {
                table.players.ludoPawns(of: $0) == "ludo_pawn_clay"
            }
        )
        for seat in 0..<s.tokens.count {
            for pawn in 0..<Int(game.PAWNS) { scene.place(seat, pawn, spot(s, seat, pawn)) }
        }
    }

    /// Seats on this phone whose timer ran out: the phone plays their turns after a short pause
    /// (`Krida.AUTO_PLAY_MS`) instead of a countdown, until that player rolls/picks or taps autopilot.
    @Published private(set) var autoSeats = Set<Int>()
    private var autoPause: Double { Double(Krida.shared.AUTO_PLAY_MS) / 1000 }

    /// True while any seat on this phone is on autopilot (stays up during opponents' turns).
    var onAutopilot: Bool { autoSeats.contains { table.isLocal($0) } }

    /// Leave autopilot without rolling/picking: the next local turn gets a normal countdown again.
    func resumeManual() {
        let local = autoSeats.filter { table.isLocal($0) }
        guard !local.isEmpty else { return }
        autoSeats.subtract(local)
        if canRoll {
            syncRollTimer()
        } else if picking {
            pickKey = nil
            syncPickTimer()
        }
    }

    func roll(_ toss: LudoScene.Toss, byPlayer: Bool = true) {
        guard canRoll, pendingToss == nil else { scene.holdDie(false); return }
        if byPlayer { autoSeats.remove(turn) }
        rollSeconds = 0
        lifetime.cancel("rollTurn")
        pendingToss = toss
        scene.holdDie(true, shake: toss == .long)
        if !table.roll(seat: turn) {
            pendingToss = nil
            scene.holdDie(false)
        }
        updateReady()
        lifetime.launch("rollTimeout") { [self] in
            try await Task.sleep(for: .seconds(4))
            if pendingToss == toss && !animating {
                pendingToss = nil
                scene.holdDie(false)
            }
        }
    }

    /// Starts or clears the throw countdown whenever roll availability changes.
    func syncRollTimer() {
        lifetime.cancel("rollTurn")
        guard canRoll else {
            rollSeconds = 0
            return
        }
        // Recover if a prior recall raced the throw frame and left the die on the board.
        recallDie(for: state)
        if autoSeats.contains(turn) {
            rollSeconds = 0
            lifetime.launch("rollTurn") { [self] in
                try await Task.sleep(for: .seconds(autoPause))
                if lifetime.active, canRoll, !pressing, autoSeats.contains(turn) { roll(.short, byPlayer: false) }
            }
            return
        }
        rollSeconds = rollTotal
        lifetime.launch("rollTurn") { [self] in
            while rollSeconds > 0 {
                try await Task.sleep(for: .seconds(1))
                guard lifetime.active, canRoll else {
                    rollSeconds = 0
                    return
                }
                // The first player's time starts once the board shows.
                if pressing || loading { continue }
                let next = rollSeconds - 1
                rollSeconds = next
                if next == 0, canRoll, !pressing {
                    autoSeats.insert(turn)
                    roll(.short, byPlayer: false)
                    return
                }
            }
        }
    }

    /// A player on this device is picking a token after a roll.
    var picking: Bool { canPick && !legal.isEmpty }

    /// The pick countdown: at 0 the phone moves the easy computer's pick for the player
    /// (`LudoGame.timeoutMove`). Animating or waiting on the host stops it.
    func syncPickTimer() {
        let key = picking ? "\(turn)-\(version)" : nil
        guard key != pickKey else { return }
        pickKey = key
        lifetime.cancel("pickTurn")
        pickSeconds = 0
        guard key != nil else { return }
        let auto = autoSeats.contains(turn)
        pickSeconds = auto ? 0 : pickTotal
        if !auto { sounds.say(.pick) }
        lifetime.launch("pickTurn") { [self] in
            if auto {
                try await Task.sleep(for: .seconds(autoPause))
            } else {
                while pickSeconds > 0 {
                    try await Task.sleep(for: .seconds(1))
                    guard lifetime.active, picking else { pickSeconds = 0; return }
                    pickSeconds -= 1
                }
                autoSeats.insert(turn)
            }
            guard lifetime.active, picking, autoSeats.contains(turn) else { return }
            if let pawn = game.timeoutMove(state: state, seat: state.turn, random: KotlinRandom.companion)?.pawn?.intValue {
                movePawn(pawn, byPlayer: false)
            }
        }
    }

    func movePawn(_ pawn: Int, byPlayer: Bool = true) {
        guard canPick, legal.contains(pawn) else { return }
        if byPlayer { autoSeats.remove(turn) }
        _ = table.movePawn(seat: turn, pawn: pawn)
    }

    /// Gold rings under legal tokens.
    func syncPickRings() {
        guard !animating else { return }
        if canPick, !legal.isEmpty {
            scene.showPickRings(legal.map { spot(state, turn, $0) })
        } else {
            scene.showPickRings([])
        }
    }

    /// Pick the nearest legal token under `point` (screen / named space coords).
    /// A nearby/online tap that is not a move points at the nearest cell.
    func tapToken(at point: CGPoint) {
        let reach: CGFloat = 72
        if canPick {
            let hit = legal
                .map { pawn in (pawn, scene.tokenOnScreen(turn, pawn)) }
                .min { a, b in
                    hypot(a.1.x - point.x, a.1.y - point.y) < hypot(b.1.x - point.x, b.1.y - point.y)
                }
            if let hit, hypot(hit.1.x - point.x, hit.1.y - point.y) <= reach {
                movePawn(hit.0)
                return
            }
        }
        guard table.canEmote else { return }
        let grid = Int(LudoBoard.shared.GRID)
        let hit = (0..<(grid * grid)).compactMap { spot -> (Int, CGPoint)? in
            scene.cellOnScreen(spot).map { (spot, $0) }
        }.min { a, b in
            hypot(a.1.x - point.x, a.1.y - point.y) < hypot(b.1.x - point.x, b.1.y - point.y)
        }
        guard let hit else { return }
        let cellReach: CGFloat
        if let a = scene.cellOnScreen(0), let b = scene.cellOnScreen(1) {
            cellReach = hypot(b.x - a.x, b.y - a.y) * 0.7
        } else {
            cellReach = reach
        }
        if hypot(hit.1.x - point.x, hit.1.y - point.y) <= cellReach { table.sendPoint(hit.0) }
    }

    // MARK: Holding the die

    private var pressing = false
    private var spinning = false

    func pressDie() {
        guard !pressing, canRoll, pendingToss == nil else { return }
        pressing = true
        autoSeats.remove(turn)
        scene.holdDie(true)
        lifetime.launch("hold") { [self] in
            try await Task.sleep(for: .seconds(0.5))
            guard !Task.isCancelled, pressing else { return }
            spinning = true
            scene.holdDie(true, shake: true)
            sounds.play(.tap)
        }
    }

    func moveDie(_ offset: CGSize) {
        guard pressing, canRoll, pendingToss == nil else { return }
        scene.moveHeldDie(offset)
    }

    func releaseDie(completed: Bool) {
        guard pressing else { return }
        pressing = false
        lifetime.cancel("hold")
        let long = spinning
        spinning = false
        guard canRoll, pendingToss == nil else { scene.holdDie(false); return }
        guard completed else { scene.holdDie(false); return }
        roll(long ? .long : .short)
    }

    /// Call after state / animation changes that affect `canRoll`.
    func afterReadyChange() {
        updateReady()
        syncRollTimer()
        syncPickTimer()
        syncPickRings()
    }

    func restart() { if lifetime.active { table.restart() } }

    /// The first turn of a game (or a restart) is announced once, as soon as the board shows.
    private var startSaid = false

    private func announceStart(_ s: LudoState) {
        guard s.lastSeat == nil, !s.finished else { startSaid = false; return }
        guard !startSaid else { return }
        startSaid = true
        if s.opening {
            if table.isLocal(Int(s.turn)) { sounds.say(.diceOff) } else { sounds.play(.turn) }
        } else {
            announceTurn(Int(s.turn))
        }
    }

    private func idle() {
        afterReadyChange()
        lifetime.launch("start") { [self] in
            while loading { try await Task.sleep(for: .milliseconds(100)) }
            if !animating && queue.isEmpty { announceStart(state) }
        }
        lifetime.launch("bot") { [self] in
            while loading { try await Task.sleep(for: .milliseconds(100)) }
            try await Task.sleep(for: .seconds(Self.botPause))
            if !animating && queue.isEmpty { table.stepBot() }
        }
    }

    private func toss(for seat: Int) -> LudoScene.Toss {
        defer { pendingToss = nil }
        return table.isLocal(seat) ? pendingToss ?? .short : .short
    }

    private func recallDie(for next: LudoState) {
        let seat = Int(next.turn)
        scene.recallDie(origin: table.isLocal(seat) ? nil : playerOrigins[seat])
    }

    private func drain() {
        guard lifetime.active, !animating else { return }
        guard !queue.isEmpty else { return idle() }
        let update = queue.removeFirst()
        lifetime.cancel("bot")
        lifetime.cancel("start")
        animating = true
        afterReadyChange()
        lifetime.launch("animation") { [self] in
            defer {
                animating = false
                if lifetime.active { drain() }
            }
            let before = state
            let next = update.state
            if update.fresh, let off = game.diceOffThrowBetween(before: before, after: next) {
                let seat = Int(off.first?.int32Value ?? 0)
                let roll = Int(off.second?.int32Value ?? 0)
                let origin = table.isLocal(seat) ? nil : playerOrigins[seat]
                let seconds = scene.throwDie(roll, toss: toss(for: seat), origin: origin, seat: seat)
                try await Task.sleep(for: .seconds(Double(seconds) + 0.2))
                sounds.sayDie(roll)
                if roll == 6 {
                    Haptics.light()
                    if seat == table.mySeat { ProgressStore.shared.rolledSix() }
                }
                placeAll(next)
                recallDie(for: next)
                try await Task.sleep(for: .seconds(0.18))
                state = next
                version += 1
                announce(next)
            } else if update.fresh, let seat = next.lastSeat?.intValue, let roll = next.lastRoll?.intValue {
                scene.showPickRings([])
                let origin = table.isLocal(seat) ? nil : playerOrigins[seat]
                // A pick after a multi-choice roll keeps lastRoll; only throw when this update is
                // the roll itself (or an auto-move that applied the roll in one step).
                let throwNow = before.roll == nil
                if throwNow {
                    let seconds = scene.throwDie(roll, toss: toss(for: seat), origin: origin, seat: seat)
                    // Small buffer so the last throw frame can mark landed before we hop (and recall).
                    try await Task.sleep(for: .seconds(Double(seconds) + 0.2))
                    sounds.sayDie(roll)
                    if roll == 6 {
                        Haptics.light()
                        if seat == table.mySeat { ProgressStore.shared.rolledSix() }
                    }
                } else {
                    _ = toss(for: seat)
                }
                if let pawn = next.lastPawn?.intValue, let from = next.lastFrom?.intValue, let to = next.lastTo?.intValue {
                    let color = next.color(seat: Int32(seat))
                    // Hop square by square; the last hop lands on top of a tower or beside another colour.
                    let hops = game.walk(from: Int32(from), to: Int32(to)).map { pos in
                        LudoScene.vec(board.tokenAnchor(color: color, pawn: Int32(pawn), pos: pos.int32Value))
                    }
                    let path = Array(hops.dropLast()) + [spot(next, seat, pawn)]
                    try await Task.sleep(for: .seconds(0.18))
                    scene.move(seat, pawn, path, seconds: Float(Double(path.count) * Self.hop), hop: 0.35)
                    // Tokens the mover leaves or joins settle (a tower shrinks, a colour moves aside).
                    let captured = Set(next.lastCaptures.map { "\($0.seat)-\($0.pawn)" })
                    for s in 0..<next.tokens.count {
                        for p in 0..<Int(game.PAWNS) where !(s == seat && p == pawn) && !captured.contains("\(s)-\(p)") {
                            let settled = spot(next, s, p)
                            if settled != spot(before, s, p) { scene.move(s, p, [settled], seconds: 0.25, hop: 0.15) }
                        }
                    }
                    // The same tok on each square as ular tangga.
                    for _ in path {
                        sounds.play(.step)
                        try await Task.sleep(for: .seconds(Self.hop))
                    }
                    let home = to == Int(game.FINISH)
                    if home { sounds.say(.home) }
                    try await Task.sleep(for: .seconds(0.08))
                    for cap in next.lastCaptures {
                        let back = spot(next, Int(cap.seat), Int(cap.pawn))
                        scene.move(Int(cap.seat), Int(cap.pawn), [back], seconds: 0.35, hop: 0.5)
                    }
                    if !next.lastCaptures.isEmpty {
                        sounds.play(.capture)
                        sounds.say(.captured)
                        let me = table.mySeat
                        if let me, next.lastCaptures.contains(where: { Int($0.seat) == me }) {
                            Haptics.softDouble()
                        } else {
                            Haptics.light()
                        }
                        // Missions count this player's own captures only.
                        if next.lastSeat?.intValue == me { ProgressStore.shared.captured() }
                        try await Task.sleep(for: .seconds(0.4))
                    }
                    // Let "Kena!" / "Masuk rumah!" finish before the turn line cuts in.
                    if !next.lastCaptures.isEmpty || home { try await Task.sleep(for: .seconds(0.5)) }
                }
                placeAll(next)
                recallDie(for: next)
                try await Task.sleep(for: .seconds(0.18))
                try await Task.sleep(for: .seconds(0.28))
                state = next
                version += 1
                announce(next)
            } else {
                state = next
                version += 1
                placeAll(next)
                recallDie(for: next)
            }
        }
    }

    /// Voice for whose turn it is; pass-and-play gets the chime only.
    private func announceTurn(_ seat: Int) {
        if let me = table.mySeat { sounds.say(seat == me ? .yourTurn : .theirTurn) } else { sounds.play(.turn) }
    }

    private func announce(_ after: LudoState) {
        let me = table.mySeat
        if after.opening {
            if table.isLocal(Int(after.turn)) { sounds.say(.diceOff) } else { sounds.play(.turn) }
        } else if after.finished {
            let won = me == nil || after.winner?.intValue == me
            sounds.play(won ? .win : .lose)
            if me != nil { sounds.say(won ? .win : .lose) }
        } else if after.roll != nil {
            // A roll with a choice: the pick prompt says "tap a token".
        } else if after.turn == after.lastSeat?.int32Value {
            // Same seat again (a 6, a capture or a token home): roll again.
            if table.isLocal(Int(after.turn)) { sounds.say(.rollAgain) }
        } else {
            announceTurn(Int(after.turn))
        }
    }
}

/// The game screen: the loading screen goes up first, the board is built under it, and the
/// loading screen fades out once the board's first frames are drawn (as ular tangga).
struct LudoView: View {
    let table: LudoTable
    let onExit: () -> Void
    @State private var mounted = false
    @State private var loading = true

    var body: some View {
        ZStack {
            if mounted { LudoBoardView(table: table, onExit: onExit, loading: loading, onDrawn: finishLoading) }
            if loading { LoadingScreen().transition(.opacity) }
        }
        .task {
            do { try await Task.sleep(for: .milliseconds(50)) }
            catch { return }
            mounted = true
            do { try await Task.sleep(for: .seconds(4)) }
            catch { return }
            finishLoading()
        }
    }

    private func finishLoading() {
        guard loading else { return }
        withAnimation(.easeOut(duration: 0.25)) { loading = false }
    }
}

private struct LudoBoardView: View {
    @ObservedObject private var table: LudoTable
    @StateObject private var model: LudoGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var confirmingLeave = false
    @State private var finale = FinaleClock()
    @State private var size: CGSize = .zero
    @State private var boxes: [String: CGRect] = [:]
    @GestureState private var dieDown = false
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall
    let onExit: () -> Void
    let loading: Bool
    let onDrawn: () -> Void

    init(table: LudoTable, onExit: @escaping () -> Void, loading: Bool, onDrawn: @escaping () -> Void) {
        self.table = table
        _model = StateObject(wrappedValue: LudoGameModel(table: table))
        self.onExit = onExit
        self.loading = loading
        self.onDrawn = onDrawn
    }

    private static let space = "ludo"

    @State private var sideInsets = EdgeInsets()

    var body: some View {
        GeometryReader { outer in
            board
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
    }

    private var board: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                // Full-screen ARView (Congklak-style): Metal drawable aspect matches the phone.
                // Framing pans the camera; do not offset/enlarge this view.
                LudoBoardContainer(view: model.scene.view)
                    .frame(width: geo.size.width, height: geo.size.height)
                    .allowsHitTesting(false)
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture(coordinateSpace: .named(Self.space)) { model.tapToken(at: $0) }
                    .allowsHitTesting(model.canPick || table.canEmote)
                BoardPoints(
                    points: table.points,
                    players: table.players,
                    nameOf: { seat in
                        seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
                    },
                    colorOf: { pawnColor(Int(model.state.color(seat: Int32($0)))) },
                    at: { model.scene.cellOnScreen($0) },
                )
                hud
                if model.state.finished && !model.animating {
                    WinFinaleGate(clock: finale, entries: finaleEntries) { gameOver }
                }
                if confirmingLeave {
                    HostLeaveConfirm(
                        onCancel: { confirmingLeave = false },
                        onConfirm: { confirmingLeave = false; exit() }
                    )
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .finalePush(finale)
            .coordinateSpace(name: Self.space)
            .onAppear {
                model.scene.whenDrawn(onDrawn)
                size = geo.size
            }
            .onChange(of: geo.size) { _, new in size = new }
        }
        .ignoresSafeArea()
        .background(Theme.backdropGradient)
        .gameMusic(.ludo)
        .onGameRemoval { model.stop() }
        .onChange(of: boxes) { _, _ in relayout() }
        .onChange(of: size) { _, _ in relayout() }
        .onChange(of: model.canPick) { _, _ in
            model.syncPickTimer()
            model.syncPickRings()
            relayout()
        }
        .onChange(of: model.legal) { _, _ in
            model.syncPickTimer()
            model.syncPickRings()
        }
        .onChange(of: dieDown) { _, down in
            if !down { DispatchQueue.main.async { model.releaseDie(completed: false) } }
        }
        .onChange(of: loading) { _, now in
            model.loading = now
            model.afterReadyChange()
        }
        .onChange(of: model.animating) { _, _ in
            model.afterReadyChange()
        }
        .onChange(of: model.canRoll) { _, _ in
            model.syncRollTimer()
        }
        .sheet(isPresented: $showRules) { LudoRulesSheet(options: model.state.options) }
    }

    private static let hudKeys = ["back", "players", "buttons", "die", "status"]

    private func relayout() {
        guard size.width > 0, let room = boxes["room"], let die = boxes["die"], die.width > 0,
              Self.hudKeys.allSatisfy({ boxes[$0] != nil }) else { return }
        let margin = 12 * s
        var keys = Self.hudKeys
        if table.waiting != nil || table.notice != nil { keys.append("notice") }
        if table.canEmote { keys.append("emote") }
        let obstacles = keys.compactMap { boxes[$0]?.insetBy(dx: -margin, dy: -margin) }
        model.layout(size: size, room: room, obstacles: obstacles, dieSpot: die)
        for seat in 0..<model.players {
            if let tile = boxes["seat-\(seat)"] {
                model.playerOrigins[seat] = CGPoint(x: tile.midX, y: tile.midY)
            }
        }
    }

    private func leave() {
        model.stop()
        onExit()
    }

    /// Back / Menu: stop the board (and its audio) first, then interstitial, then navigate.
    private func exit() {
        model.stop()
        ads.afterGame(then: onExit)
    }

    /// Host of a linked room: confirm before ending the game for every guest.
    private func requestExit() {
        if table.canRestart && table.canEmote { confirmingLeave = true } else { exit() }
    }

    private func hudBox(_ key: String) -> some ViewModifier {
        LudoFrameReader(space: Self.space, frame: Binding(get: { boxes[key] ?? .zero }, set: { boxes[key] = $0 }))
    }

    private func displayName(_ seat: Int) -> String {
        table.mySeat == seat ? String(localized: "You", bundle: .app) : table.name(seat)
    }

    private var status: String {
        let st = model.state
        if st.finished || model.animating { return "" }
        let seat = model.turn
        if st.opening {
            if st.openingRolls.count > 1 {
                if table.isLocal(seat) { return String(localized: "A tie · throw again", bundle: .app) }
                return String(localized: "A tie · \(displayName(seat)) throws again", bundle: .app)
            }
            if table.isLocal(seat) { return String(localized: "Throw the die to set the playing order", bundle: .app) }
            return String(localized: "\(displayName(seat)), throw the die to set the playing order", bundle: .app)
        }
        if st.burnedSix && st.lastSeat?.intValue == seat {
            return String(localized: "Three sixes · turn ends", bundle: .app)
        }
        if model.canPick { return String(localized: "Tap a token to move", bundle: .app) }
        if table.isLocal(seat) && st.roll == nil {
            return String(localized: "Your turn · roll the die", bundle: .app)
        }
        if st.lastRoll?.intValue == 6 && st.lastSeat?.intValue == seat {
            return String(localized: "A six · roll again", bundle: .app)
        }
        if !st.lastCaptures.isEmpty && st.lastSeat?.intValue == seat {
            return String(localized: "Capture · roll again", bundle: .app)
        }
        return String(localized: "\(displayName(seat))'s turn", bundle: .app)
    }

    @ViewBuilder
    private var playerSeats: some View {
        let count = model.players
        let rows = stride(from: 0, to: count, by: 2).map { Array($0..<min($0 + 2, count)) }
        VStack(spacing: 8 * s) {
            ForEach(rows, id: \.self) { pair in
                HStack(alignment: .top, spacing: 8 * s) {
                    ForEach(pair, id: \.self) { seat in
                        VStack(spacing: 6 * s) {
                            tile(seat, on: seat == model.turn && !model.state.finished && model.queueEmpty)
                                .modifier(hudBox("seat-\(seat)"))
                            ZStack {
                                Color.clear.frame(width: 36 * s, height: 36 * s)
                                if table.isLocal(seat) {
                                    let seatAuto = model.autoSeats.contains(seat)
                                    let onSeat = seat == model.turn
                                    TurnTimer(
                                        seconds: {
                                            if seatAuto { return 0 }
                                            guard onSeat else { return 0 }
                                            if model.picking { return model.pickSeconds }
                                            if model.canRoll { return model.rollSeconds }
                                            return 0
                                        }(),
                                        total: onSeat && model.picking ? model.pickTotal : model.rollTotal,
                                        auto: seatAuto,
                                        size: 36,
                                        onResume: model.resumeManual
                                    )
                                }
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                    if pair.count == 1 { Spacer(minLength: 0) }
                }
            }
        }
        .modifier(hudBox("players"))
    }

    private var dieColumn: some View {
        VStack(spacing: 0) {
            Color.clear
                .frame(width: 104 * s, height: 104 * s)
                .contentShape(Rectangle())
                .gesture(dieGesture)
                .modifier(hudBox("die"))
                .accessibilityElement()
                .accessibilityLabel(Text("Roll"))
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { model.roll(.short) }
            // An empty Text drops its reserved lines: keep a space so the box never collapses
            // and the die and the board don't move.
            Text(status.isEmpty ? " " : status)
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(Theme.ink)
                .multilineTextAlignment(tall ? .center : .trailing)
                .lineLimit(2, reservesSpace: true)
                .frame(maxWidth: .infinity, alignment: tall ? .center : .trailing)
                .modifier(hudBox("status"))
                .padding(.top, 8 * s)
            if let away = table.waiting {
                CountdownNotice(text: away.text, seconds: away.seconds, total: Int(Krida.shared.HANDOFF_WAIT_MS / 1000), fontSize: 13)
                    .frame(maxWidth: .infinity)
                    .modifier(hudBox("notice"))
                    .padding(.top, 8 * s)
            } else if let notice = table.notice {
                Text(notice)
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.error)
                    .multilineTextAlignment(.center)
                    .lineLimit(3)
                    .padding(.horizontal, 8 * s)
                    .padding(.vertical, 6 * s)
                    .background(Theme.surface.opacity(0.92), in: RoundedRectangle(cornerRadius: 12 * s))
                    .frame(maxWidth: .infinity)
                    .modifier(hudBox("notice"))
                    .padding(.top, 8 * s)
            }
        }
    }

    private var hud: some View {
        Group {
            if tall {
                VStack(alignment: .leading, spacing: 10 * s) {
                    HStack {
                        CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                            .clearPunchHole(hole, .topLeading, already: 24 * s)
                            .modifier(hudBox("back"))
                        Text("Ludo").font(Theme.font(20 * s, .black)).padding(.leading, 12 * s)
                        Spacer(minLength: 0)
                        HStack(spacing: 8 * s) {
                            SoundToggles()
                            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                        }
                        .modifier(hudBox("buttons"))
                    }
                    .zIndex(1)
                    .clearTopCamera(hole, already: 24 * s)
                    playerSeats
                        .clearTopCamera(hole, already: 24 * s)
                    if table.canEmote {
                        EmoteHud(
                            canEmote: table.canEmote,
                            emotes: table.emotes,
                            playerName: { seat in
                                if table.mySeat == seat { return String(localized: "You", bundle: .app) }
                                return table.name(seat)
                            },
                            onSend: table.sendEmote,
                            s: s,
                            opensRight: true
                        )
                        .modifier(hudBox("emote"))
                    }
                    Spacer(minLength: 0)
                    dieColumn
                        .frame(maxWidth: .infinity)
                        .clearPunchHole(hole, .bottomTrailing, already: 24 * s)
                }
            } else {
                HStack(alignment: .top, spacing: 0) {
                    VStack(alignment: .leading, spacing: 10 * s) {
                        CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                            .clearPunchHole(hole, .topLeading, already: 24 * s)
                            .modifier(hudBox("back"))
                        Spacer().frame(height: 4 * s)
                        playerSeats
                        Spacer(minLength: 0)
                    }
                    .frame(width: 136 * s)
                    .frame(maxHeight: .infinity)
                    Spacer(minLength: 0)
                    VStack(spacing: 0) {
                        HStack(spacing: 8 * s) {
                            SoundToggles()
                            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                        }
                        .modifier(hudBox("buttons"))
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .zIndex(1)
                        if table.canEmote { Spacer().frame(height: 8 * s) }
                        EmoteHud(
                            canEmote: table.canEmote,
                            emotes: table.emotes,
                            playerName: { seat in
                                if table.mySeat == seat { return String(localized: "You", bundle: .app) }
                                return table.name(seat)
                            },
                            onSend: table.sendEmote,
                            s: s
                        )
                        .modifier(hudBox("emote"))
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        Spacer(minLength: 0)
                        dieColumn
                            .liftAbovePunchHole(hole, already: 14 * s)
                    }
                    .frame(width: 148 * s)
                    .frame(maxHeight: .infinity)
                }
            }
        }
        .modifier(hudBox("room"))
        .padding(.horizontal, 24 * s)
        .padding(.vertical, 14 * s)
        .gameHudSafePadding(tall: tall, scale: s, horizontal: 24 * s, vertical: 14 * s, geometry: sideInsets)
        .foregroundStyle(Theme.ink)
    }

    private var dieGesture: some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .local)
            .updating($dieDown) { _, down, _ in down = true }
            .onChanged { value in
                model.pressDie()
                model.moveDie(value.translation)
            }
            .onEnded { _ in model.releaseDie(completed: true) }
    }

    private func tile(_ seat: Int, on: Bool) -> some View {
        let color = Int(model.state.color(seat: Int32(seat)))
        return PlayerSeat(
            name: displayName(seat),
            color: pawnColor(color),
            avatar: table.players.avatar(of: seat),
            bot: table.botSeats.contains(seat),
            live: on,
            linkBars: table.canEmote ? (table.linkBySeat[seat] ?? 0) : nil,
            frameId: table.players.frame(of: seat)
        )
    }

    private var finaleEntries: [FinaleEntry] {
        let st = model.state
        return LudoGame.shared.ranking(state: st).map(\.intValue).map { seat in
            FinaleEntry(name: table.name(seat), color: pawnColor(Int(st.color(seat: Int32(seat)))), me: seat == table.mySeat)
        }
    }

    private var gameOver: some View {
        let st = model.state
        let ranking = LudoGame.shared.ranking(state: st).map(\.intValue)
        let you = table.mySeat
        let won = you != nil && ranking.first == you
        let soClose = ResultFeel.shared.ludoSoClose(state: st, mySeat: you.map { KotlinInt(value: Int32($0)) })
        let title: String = if won {
            String(localized: "You win!", bundle: .app)
        } else if soClose {
            String(localized: "So close!", bundle: .app)
        } else if let winner = ranking.first {
            String(localized: "\(table.name(winner)) wins", bundle: .app)
        } else {
            String(localized: "Ludo", bundle: .app)
        }
        let focus = you ?? ranking.first
        let home = focus.map { Int(ResultFeel.shared.ludoHome(state: st, seat: Int32($0))) }
        let detail = home.map { String(format: String(localized: "%d home", bundle: .app), $0) }
        let note = GameRecords.finish(
            gameId: "ludo", mySeat: you,
            place: you.flatMap { ResultFeel.shared.ludoPlace(state: st, seat: Int32($0)).map { Int($0.intValue) } },
            score: nil, won: won
        )
        return ResultPanel(title: title, won: won, detail: detail, note: note, gameId: "ludo", mySeat: you, online: table.canEmote, grantKey: "ludo", places: Ranked.shared.placesFromOrder(order: ranking.map { KotlinInt(int: Int32($0)) }, seats: Int32(ranking.count)).map(\.intValue)) {
            VStack(spacing: 6 * s) {
                ForEach(Array(ranking.enumerated()), id: \.offset) { i, seat in
                    HStack(spacing: 10 * s) {
                        SeatAvatar(
                            avatar: table.players.avatar(of: seat),
                            color: pawnColor(Int(st.color(seat: Int32(seat)))),
                            size: 18,
                            bot: table.botSeats.contains(seat)
                        )
                        Text("\(i + 1). \(displayName(seat))")
                            .font(Theme.font(16 * s, .bold))
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Text(String(format: String(localized: "%d home", bundle: .app), Int(ResultFeel.shared.ludoHome(state: st, seat: Int32(seat)))))
                            .font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                    }
                    .resultMine(seat == you)
                }
            }
        } buttons: {
            HStack(spacing: 10 * s) {
                Button(action: requestExit) { Text("Menu").frame(maxWidth: .infinity) }
                    .buttonStyle(SecondaryButtonStyle(height: 48, tint: Theme.muted))
                if table.canRestart {
                    Button { ads.afterGame(then: model.restart) } label: { Text("Play again").frame(maxWidth: .infinity) }
                        .buttonStyle(PrimaryButtonStyle(height: 48))
                }
            }
        }
        .transition(.opacity)
    }
}

private struct LudoFrameReader: ViewModifier {
    let space: String
    @Binding var frame: CGRect

    func body(content: Content) -> some View {
        content.onGeometryChange(for: CGRect.self) { $0.frame(in: .named(space)) } action: { frame = $0 }
    }
}

/// "How to play" with this game's options. Same lines as Android's rules sheet.
struct LudoRulesSheet: View {
    let options: LudoOptions
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    ForEach(lines.indices, id: \.self) { i in rule(lines[i]) }
                }
                .padding(24)
            }
            .background(Theme.surface)
            .navigationTitle(Text("How to play"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } }
            }
        }
    }

    private var lines: [LocalizedStringKey] {
        var lines: [LocalizedStringKey] = [
            options.sixToEnter
                ? "A 6 leaves the yard onto your colour's start square."
                : "Any roll can leave the yard and walk that many steps.",
            "Tokens walk clockwise around the board, then up your home stretch.",
            "Only that colour can stop on a coloured start square; others may pass over it.",
            "You must finish exactly; a roll that goes past stays put.",
            "Landing on a lone opponent sends it to the yard.",
            "Two of your tokens on one square are safe; others cannot land there.",
            "Three 6s in a row burn the third roll and end the turn.",
        ]
        if options.blocksStopPassing { lines.insert("Opponents cannot pass a tower; your own tokens can.", at: 6) }
        if options.sixRollsAgain { lines.append("A 6 rolls again.") }
        if options.captureRollsAgain { lines.append("A capture rolls again.") }
        lines.append(options.firstFinishEnds
            ? "The first player to get all four home wins and the game ends."
            : "Players who finish leave the board in order; play goes on until one is left.")
        return lines
    }

    private func rule(_ text: LocalizedStringKey) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Circle().fill(Theme.accent).frame(width: 7, height: 7)
            Text(text).font(Theme.font(16, .semibold)).foregroundStyle(Theme.ink)
        }
    }
}

/// Hosts the RealityKit view. A plain host UIView forces `ARView` to the SwiftUI size each
/// layout pass (returning the ARView alone can leave a stale Metal drawable).
private struct LudoBoardContainer: UIViewRepresentable {
    let view: ARView
    func makeUIView(context: Context) -> UIView {
        let host = UIView()
        host.isUserInteractionEnabled = false
        host.backgroundColor = .clear
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        host.addSubview(view)
        return host
    }
    func updateUIView(_ uiView: UIView, context: Context) {
        view.frame = uiView.bounds
    }
}
