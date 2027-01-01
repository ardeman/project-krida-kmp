import RealityKit
import Shared
import SwiftUI

/// Pawn color `color` (below `UlarTanggaBoard.PALETTE`), for the HUD.
func pawnColor(_ color: Int) -> Color {
    let c = UlarTanggaBoard.shared.pieceColor(color: Int32(color))
    return Color(red: Double(c.get(index: 0)), green: Double(c.get(index: 1)), blue: Double(c.get(index: 2)))
}

/// Ular tangga on a voxel board, driven by an `UlarTanggaTable`. Every snapshot is animated in
/// order: a roll is replayed from the shown state (die throw, a hop per square, then the snake
/// or ladder), then the pawns settle; a new game starts with the dice-off for the play order.
/// Same flow as Android's `UlarTanggaScreen`.
@MainActor
final class UlarTanggaGameModel: ObservableObject {
    @Published private(set) var state: UlarTanggaState
    @Published private(set) var animating = false
    /// Just after the dice-off: everyone's throws stay on the tiles for a moment.
    @Published private(set) var offHold = false
    @Published private(set) var viewFrame: CGRect = .zero
    /// Seconds left on the throw countdown (`Krida.ROLL_TURN_MS`); 0 when not counting.
    @Published private(set) var rollSeconds = 0

    let table: UlarTanggaTable
    let scene = UlarTanggaScene()
    var playerOrigins: [Int: CGPoint] = [:]
    private let sounds = Sounds.shared
    private let game = UlarTanggaGame.shared
    private let board = UlarTanggaBoard.shared
    private var queue: [UlarTanggaUpdate] = []
    private let lifetime = GameLifetime()
    /// How the local player threw the die, for the roll the table hasn't sent back yet.
    private var pendingToss: UlarTanggaScene.Toss?
    /// The loading screen still covers the board; computers wait for it.
    var loading = true
    /// Total seconds for the roll countdown (`Krida.ROLL_TURN_MS`).
    var rollTotal: Int { Int(Krida.shared.ROLL_TURN_MS / 1000) }

    private static let hop: Double = 0.23
    private static let jumpUnitsPerSecond: Float = 9
    private static let settle: Double = 0.18
    private static let botPause: Double = 1.2

    init(table: UlarTanggaTable) {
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
        // The first state runs through the queue too, so the pawns are placed.
        queue.append(UlarTanggaUpdate(state: table.latest, fresh: false))
        drain()
    }

    var players: Int { state.positions.count }
    var turn: Int { Int(state.turn) }
    var queueEmpty: Bool { queue.isEmpty }

    var canRoll: Bool { lifetime.active && !animating && queue.isEmpty && !state.finished && table.isLocal(turn) }
    var ready: Bool { canRoll && !offHold && !loading }

    func stop() {
        guard lifetime.active else { return }
        lifetime.stop()
        table.onUpdate = nil
        scene.onDieBounce = nil
        scene.holdDie(false)
        scene.dieReady = false
        queue.removeAll()
        pressing = false
        pendingToss = nil
        rollSeconds = 0
        table.leave()
        sounds.stopGameAudio()
    }

    /// Landscape puts the start pad on the left of the board; upright keeps it under squares 1–2.
    private var startOnLeft = false

    func layout(size: CGSize, room: CGRect, obstacles: [CGRect], dieSpot: CGRect) {
        scene.onViewFrame = { [weak self] frame in self?.viewFrame = frame }
        let onLeft = size.width > size.height
        let moved = scene.setStartOnLeft(onLeft)
        startOnLeft = onLeft
        viewFrame = scene.layout(size: size, room: room, obstacles: obstacles)
        scene.dieSpot = (CGPoint(x: dieSpot.midX, y: dieSpot.midY), dieSpot.width * 0.45)
        // Pawns still on square 0 follow the pad, including during a dice-off. A hop in
        // progress keeps its path; skipping the whole place while animating left them on
        // the other pad, past the edge.
        if moved { parkOnPad() }
    }

    func updateReady() { scene.dieReady = ready }

    private func spot(_ s: UlarTanggaState, _ seat: Int) -> SIMD3<Float> {
        let square = s.positions[seat]
        let sharing = s.positions.filter { $0 == square }.count > 1
        return UlarTanggaScene.vec(board.pieceSpot(square: square.int32Value, seat: Int32(seat), shared: sharing, landscape: startOnLeft))
    }

    private func placeAll(_ s: UlarTanggaState) {
        scene.setSeats((0..<s.positions.count).map { Int(s.color(seat: Int32($0))) })
        for seat in 0..<s.positions.count { scene.place(seat, spot(s, seat)) }
    }

    /// Square 0 follows whichever start pad is showing. Pawns already hopping stay on their path.
    private func parkOnPad() {
        for seat in 0..<state.positions.count {
            guard state.positions[seat].intValue == 0, !scene.isMoving(seat) else { continue }
            scene.place(seat, spot(state, seat))
        }
    }

    /// Throws the die for the local player whose turn it is; it stays pressed (spinning, for a
    /// long throw) until the roll comes back.
    func roll(_ toss: UlarTanggaScene.Toss, byPlayer: Bool = true) {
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

    /// Seats on this phone whose timer ran out: the phone throws for them after a short pause
    /// (`Krida.AUTO_PLAY_MS`) instead of a countdown, until that player throws or taps autopilot.
    @Published private(set) var autoSeats = Set<Int>()

    /// True while any seat on this phone is on autopilot (stays up during opponents' turns).
    var onAutopilot: Bool { autoSeats.contains { table.isLocal($0) } }

    /// Leave autopilot without throwing: the next local turn gets a normal countdown again.
    func resumeManual() {
        let local = autoSeats.filter { table.isLocal($0) }
        guard !local.isEmpty else { return }
        autoSeats.subtract(local)
        if ready { syncRollTimer() }
    }

    /// Starts or clears the throw countdown whenever roll availability changes (same as ludo).
    func syncRollTimer() {
        lifetime.cancel("rollTurn")
        guard ready else {
            rollSeconds = 0
            return
        }
        if autoSeats.contains(turn) {
            rollSeconds = 0
            lifetime.launch("rollTurn") { [self] in
                try await Task.sleep(for: .seconds(Double(Krida.shared.AUTO_PLAY_MS) / 1000))
                if lifetime.active, ready, !pressing, autoSeats.contains(turn) { roll(.short, byPlayer: false) }
            }
            return
        }
        rollSeconds = rollTotal
        lifetime.launch("rollTurn") { [self] in
            while rollSeconds > 0 {
                try await Task.sleep(for: .seconds(1))
                guard lifetime.active, ready else {
                    rollSeconds = 0
                    return
                }
                if pressing { continue }
                let next = rollSeconds - 1
                rollSeconds = next
                if next == 0, ready, !pressing {
                    autoSeats.insert(turn)
                    roll(.short, byPlayer: false)
                    return
                }
            }
        }
    }

    /// Last dice-off prompt key, so a layout/loading refresh does not re-speak the same throw.
    private var diceOffSaidFor: String?

    /// Call after state / animation changes that affect `ready`.
    func afterReadyChange() {
        updateReady()
        syncRollTimer()
        // Dice-off: ask the local player to throw for the play order.
        let key = ready && state.opening ? "\(turn)-\(state.openingRolls.count)" : nil
        if let key, key != diceOffSaidFor {
            diceOffSaidFor = key
            sounds.say(.diceOff)
        } else if key == nil {
            diceOffSaidFor = nil
        }
    }

    // MARK: Holding the die

    private var pressing = false
    private var spinning = false

    /// A finger went down on the die: press it, and after a moment start spinning it.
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

    /// The finger lifted: a quick release tosses, a hold throws long; cancellation lets go.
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

    func restart() { if lifetime.active { table.restart() } }

    /// Once the board is still, give a computer player its turn after a short pause.
    private func idle() {
        afterReadyChange()
        lifetime.launch("bot") { [self] in
            while loading { try await Task.sleep(for: .milliseconds(100)) }
            try await Task.sleep(for: .seconds(Self.botPause))
            if !animating && queue.isEmpty { table.stepBot() }
        }
    }

    private func toss(for seat: Int) -> UlarTanggaScene.Toss {
        defer { pendingToss = nil }
        return table.isLocal(seat) ? pendingToss ?? .short : .short
    }

    private func recallDie(for next: UlarTanggaState) {
        let seat = Int(next.turn)
        scene.recallDie(origin: table.isLocal(seat) ? nil : playerOrigins[seat])
    }

    private func drain() {
        guard lifetime.active, !animating else { return }
        guard !queue.isEmpty else { return idle() }
        let update = queue.removeFirst()
        lifetime.cancel("bot")
        animating = true
        afterReadyChange()
        lifetime.launch("animation") { [self] in
            defer {
                animating = false
                if lifetime.active { drain() }
            }
            let next = update.state
            let offThrow = update.fresh ? game.diceOffThrowBetween(before: state, after: next) : nil
            if let offThrow, let thrower = offThrow.first?.intValue, let value = offThrow.second?.intValue {
                // A dice-off throw: the die lands on the throw, which shows on the seat's tile.
                let origin = table.isLocal(thrower) ? nil : playerOrigins[thrower]
                let seconds = scene.throwDie(value, toss: toss(for: thrower), origin: origin, seat: thrower)
                try await Task.sleep(for: .seconds(Double(seconds) + 0.15))
                sounds.sayDie(value)
                state = next
                try await Task.sleep(for: .seconds(0.45))
                recallDie(for: next)
                if !next.opening {
                    // The order is set: show every throw a moment, then the tiles line up in order.
                    offHold = true
                    try await Task.sleep(for: .seconds(1.8))
                    offHold = false
                    announceTurn(Int(next.turn))
                }
            } else if update.fresh, let seat = next.lastSeat?.intValue, let roll = next.lastRoll?.intValue {
                let origin = table.isLocal(seat) ? nil : playerOrigins[seat]
                let seconds = scene.throwDie(roll, toss: toss(for: seat), origin: origin, seat: seat)
                try await Task.sleep(for: .seconds(Double(seconds) + 0.2))
                sounds.sayDie(roll)
                if roll == 6 {
                    Haptics.light()
                    if seat == table.mySeat { ProgressStore.shared.rolledSix() }
                }
                let play = game.play(state: state, seat: Int32(seat), roll: Int32(roll))
                for square in play.steps {
                    let to = UlarTanggaScene.vec(board.pieceSpot(square: square.int32Value, seat: Int32(seat), shared: false))
                    scene.move(seat, [to], seconds: Float(Self.hop * 0.9), hop: 0.7)
                    sounds.play(.step)
                    try await Task.sleep(for: .seconds(Self.hop))
                }
                let landed = play.steps.last?.int32Value
                if let landed, play.jumpTo != nil {
                    try await Task.sleep(for: .seconds(0.16))
                    let ladder = game.LADDERS[KotlinInt(int: landed)] != nil
                    let path = (ladder ? board.ladderPath(foot: landed) : board.snakePath(head: landed)).map { UlarTanggaScene.vec($0) }
                    let seconds = Self.length(path) / Self.jumpUnitsPerSecond + 0.2
                    sounds.play(ladder ? .store : .capture)
                    sounds.say(ladder ? .ladder : .snake)
                    if ladder { Haptics.light() } else { Haptics.softDouble() }
                    scene.move(seat, Array(path.dropFirst()), seconds: seconds)
                    try await Task.sleep(for: .seconds(Double(seconds) + 0.08))
                }
                for s in 0..<next.positions.count { scene.move(s, [spot(next, s)], seconds: Float(Self.settle)) }
                try await Task.sleep(for: .seconds(Self.settle))
                recallDie(for: next)
                try await Task.sleep(for: .seconds(0.28))
                // Let "Ular!" / "Tangga!" finish before "Lempar lagi" cuts in.
                if play.jumpTo != nil, play.state.turn == play.state.lastSeat?.int32Value {
                    try await Task.sleep(for: .seconds(0.5))
                }
                state = next
                let last = game.LAST
                announce(play.state, reached: landed == last || play.jumpTo?.int32Value == last)
            } else {
                // A new game (or the screen's first state): pawns to the start; the dice-off
                // waits for the players' throws.
                state = next
                placeAll(next)
                recallDie(for: next)
            }
        }
    }

    private static func length(_ path: [SIMD3<Float>]) -> Float {
        zip(path, path.dropFirst()).reduce(0) { $0 + hypot($1.1.x - $1.0.x, $1.1.z - $1.0.z) }
    }

    /// Voice for whose turn it is; pass-and-play gets the chime only.
    private func announceTurn(_ seat: Int) {
        if let me = table.mySeat { sounds.say(seat == me ? .yourTurn : .theirTurn) } else { sounds.play(.turn) }
    }

    /// After a roll: the result when the game ends, a fanfare when someone reaches 100, else the next turn.
    private func announce(_ after: UlarTanggaState, reached: Bool) {
        let me = table.mySeat
        if after.finished {
            let won = me == nil || after.winner?.intValue == me
            sounds.play(won ? .win : .lose)
            if me != nil { sounds.say(won ? .win : .lose) }
        } else if reached {
            sounds.play(.win)
        } else if after.turn == after.lastSeat?.int32Value {
            // Same seat again (a six with "roll again"): same line as ludo.
            if table.isLocal(Int(after.turn)) { sounds.say(.rollAgain) }
        } else {
            announceTurn(Int(after.turn))
        }
    }
}

/// The game screen: the loading screen goes up first, the board is built under it, and the
/// loading screen fades out once the board's first frames are drawn (as congklak).
struct UlarTanggaView: View {
    let table: UlarTanggaTable
    let onExit: () -> Void
    @State private var mounted = false
    @State private var loading = true

    var body: some View {
        ZStack {
            if mounted { UlarTanggaBoardView(table: table, onExit: onExit, loading: loading, onDrawn: finishLoading) }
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

private struct UlarTanggaBoardView: View {
    @ObservedObject private var table: UlarTanggaTable
    @StateObject private var model: UlarTanggaGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var finale = FinaleClock()
    @State private var confirmingLeave = false
    @State private var size: CGSize = .zero
    /// HUD boxes the board stays clear of, and "room" for where it may go, in `space`.
    @State private var boxes: [String: CGRect] = [:]
    /// True while a finger is on the die; resets on a cancelled gesture too, unlike `onEnded`.
    @GestureState private var dieDown = false
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall
    let onExit: () -> Void
    let loading: Bool
    let onDrawn: () -> Void

    init(table: UlarTanggaTable, onExit: @escaping () -> Void, loading: Bool, onDrawn: @escaping () -> Void) {
        self.table = table
        _model = StateObject(wrappedValue: UlarTanggaGameModel(table: table))
        self.onExit = onExit
        self.loading = loading
        self.onDrawn = onDrawn
    }

    private static let space = "ularTangga"

    /// Safe-area insets from the expanded board. Landscape sides come from here; portrait top
    /// often reads 0 once `LandscapeStage` has already reserved the status band, so the HUD
    /// falls back to `PortraitEars.band` (same as home).
    @State private var sideInsets = EdgeInsets()

    var body: some View {
        GeometryReader { outer in
            board
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
        // Expand under the status / island band so the peach board fills the screen; the HUD
        // re-applies the top inset as padding (home brand-row pattern).
        .ignoresSafeArea()
    }

    private var board: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                // Full-screen ARView (Congklak-style): Metal drawable aspect matches the phone.
                // Framing pans the camera; do not offset/enlarge this view.
                Theme.backdropGradient
                    .frame(width: geo.size.width, height: geo.size.height)
                BoardContainer(view: model.scene.view)
                    .frame(width: geo.size.width, height: geo.size.height)
                    .allowsHitTesting(false)
                Color.clear
                    .contentShape(Rectangle())
                    .onTapGesture(coordinateSpace: .named(Self.space)) { point in
                        guard table.canEmote else { return }
                        let hit = (1...100).compactMap { square -> (Int, CGPoint)? in
                            model.scene.squareOnScreen(square).map { (square, $0) }
                        }.min { a, b in
                            hypot(a.1.x - point.x, a.1.y - point.y) < hypot(b.1.x - point.x, b.1.y - point.y)
                        }
                        guard let hit else { return }
                        let reach: CGFloat
                        if let a = model.scene.squareOnScreen(1), let b = model.scene.squareOnScreen(2) {
                            reach = hypot(b.x - a.x, b.y - a.y) * 0.7
                        } else {
                            reach = 48
                        }
                        if hypot(hit.1.x - point.x, hit.1.y - point.y) <= reach { table.sendPoint(hit.0) }
                    }
                    .allowsHitTesting(table.canEmote)
                BoardPoints(
                    points: table.points,
                    players: table.players,
                    nameOf: { seat in
                        seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
                    },
                    colorOf: { pawnColor(Int(model.state.color(seat: Int32($0)))) },
                    at: { model.scene.squareOnScreen($0) },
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
        .background(Theme.backdropGradient.ignoresSafeArea())
        .gameMusic(.ularTangga)
        .onGameRemoval { model.stop() }
        .onChange(of: boxes) { _, _ in relayout() }
        .onChange(of: size) { _, _ in relayout() }
        .onChange(of: dieDown) { _, down in
            // A cancelled gesture never reaches onEnded: let go of the die without a throw.
            // After onEnded has had its turn, where it's a no-op.
            if !down { DispatchQueue.main.async { model.releaseDie(completed: false) } }
        }
        .onChange(of: loading) { _, now in
            model.loading = now
            model.afterReadyChange()
        }
        .onChange(of: model.animating) { _, _ in model.afterReadyChange() }
        .onChange(of: model.offHold) { _, _ in model.afterReadyChange() }
        .sheet(isPresented: $showRules) { UlarTanggaRulesSheet(options: model.state.options) }
    }

    private static let hudKeys = ["back", "players", "buttons", "die", "status"]

    /// The board takes the largest place in the room clear of every HUD box (with a margin);
    /// the die sits on its spot.
    private func relayout() {
        guard size.width > 0, let room = boxes["room"], let die = boxes["die"], die.width > 0,
              Self.hudKeys.allSatisfy({ boxes[$0] != nil }) else { return }
        let margin = 12 * s
        // The notice (a dropped player, the host lost) only while it shows.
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
        FrameReader(space: Self.space, frame: Binding(get: { boxes[key] ?? .zero }, set: { boxes[key] = $0 }))
    }

    // MARK: Seats

    private func displayName(_ seat: Int) -> String {
        table.mySeat == seat ? String(localized: "You", bundle: .app) : table.name(seat)
    }

    private var highlighted: Int? { model.state.finished || !model.queueEmpty ? nil : model.turn }
    private var off: Bool { model.state.opening || model.offHold }

    /// Seats throwing in this round of the dice-off.
    private var throwing: [Int] {
        guard model.state.opening else { return [] }
        let rounds = Array(model.state.openingRolls.dropLast())
        return UlarTanggaGame.shared.diceOffThrowers(rounds: rounds, players: Int32(model.players)).map(\.intValue)
    }

    /// During the dice-off (and a moment after) the tiles show throws: this round's for the
    /// seats throwing, the last one for seats already placed.
    private func offRoll(_ seat: Int) -> Int? {
        guard off else { return nil }
        let rounds = model.state.openingRolls
        if throwing.contains(seat) {
            let v = rounds.last?[seat].intValue ?? 0
            return v > 0 ? v : nil
        }
        return rounds.last { $0[seat].intValue > 0 }?[seat].intValue
    }

    /// Once the order is set, the tiles stand in play order.
    private var tileOrder: [Int] {
        off ? Array(0..<model.players) : model.state.playOrder.map(\.intValue)
    }

    /// What is happening, under the die.
    private var status: String {
        let st = model.state
        let seat = model.turn
        if model.offHold {
            if table.mySeat == seat { return String(localized: "Order set · you go first", bundle: .app) }
            return String(localized: "Order set · \(displayName(seat)) goes first", bundle: .app)
        }
        if st.finished || model.animating { return "" }
        let bot = table.botSeats.contains(seat)
        if st.opening {
            if bot { return String(localized: "thinking…", bundle: .app) }
            if st.openingRolls.count > 1 {
                if table.mySeat == seat { return String(localized: "A tie · throw again", bundle: .app) }
                return String(localized: "A tie · \(displayName(seat)) throws again", bundle: .app)
            }
            if table.mySeat == seat { return String(localized: "Throw the die to set the playing order", bundle: .app) }
            return String(localized: "\(table.name(seat)), throw the die to set the playing order", bundle: .app)
        }
        if st.lastSeat?.intValue == seat && st.lastRoll?.intValue == 6 && st.options.sixRollsAgain {
            return String(localized: "A six · roll again", bundle: .app)
        }
        if bot { return String(localized: "thinking…", bundle: .app) }
        if table.mySeat == seat { return String(localized: "Your turn · roll the die", bundle: .app) }
        return String(localized: "\(table.name(seat))'s turn", bundle: .app)
    }

    // MARK: HUD

    @ViewBuilder
    private var playerSeats: some View {
        let throwing = throwing
        let rows = stride(from: 0, to: tileOrder.count, by: 2).map { Array(tileOrder[$0..<min($0 + 2, tileOrder.count)]) }
        VStack(spacing: 8 * s) {
            ForEach(rows, id: \.self) { pair in
                HStack(alignment: .top, spacing: 8 * s) {
                    ForEach(pair, id: \.self) { seat in
                        VStack(spacing: 6 * s) {
                            tile(seat, on: seat == highlighted, roll: offRoll(seat), out: model.state.opening && !throwing.contains(seat))
                                .modifier(hudBox("seat-\(seat)"))
                            ZStack {
                                Color.clear.frame(width: 36 * s, height: 36 * s)
                                if table.isLocal(seat) {
                                    let seatAuto = model.autoSeats.contains(seat)
                                    TurnTimer(
                                        seconds: seatAuto ? 0 : (seat == model.turn && model.ready ? model.rollSeconds : 0),
                                        total: model.rollTotal,
                                        auto: seatAuto,
                                        size: 36,
                                        onResume: model.resumeManual
                                    )
                                }
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                    if pair.count == 1 { Color.clear.aspectRatio(1, contentMode: .fit) }
                }
            }
        }
        .modifier(hudBox("players"))
    }

    private var dieColumn: some View {
        VStack(spacing: 0) {
            // The die itself is 3D, drawn by the scene over this spot; tap it to toss it,
            // hold it to spin it and let go to throw it.
            Color.clear
                .frame(width: 104 * s, height: 104 * s)
                .contentShape(Rectangle())
                .gesture(dieGesture)
                .modifier(hudBox("die"))
                .accessibilityElement()
                .accessibilityLabel(Text("Roll"))
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { model.roll(.short) }
            // An empty Text drops its reserved lines: keep a space so the box never collapses.
            Text(status.isEmpty ? " " : status)
                .font(Theme.font(14 * s, .bold))
                .foregroundStyle(Theme.muted)
                .multilineTextAlignment(.center)
                // Two lines kept even for a short status, so the die and the board don't move.
                .lineLimit(2, reservesSpace: true)
                .frame(maxWidth: .infinity)
                .modifier(hudBox("status"))
                .padding(.top, 10 * s)
            if let away = table.waiting {
                CountdownNotice(text: away.text, seconds: away.seconds, total: Int(Krida.shared.HANDOFF_WAIT_MS / 1000), fontSize: 13)
                    .frame(maxWidth: .infinity)
                    .modifier(hudBox("notice"))
            } else if let notice = table.notice {
                Text(notice)
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.error)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity)
                    .modifier(hudBox("notice"))
            }
        }
    }

    private var hud: some View {
        Group {
            if tall {
                VStack(alignment: .leading, spacing: 10 * s) {
                    HStack(alignment: .center, spacing: 12 * s) {
                        CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                            .clearPunchHole(hole, .topLeading, already: 24 * s)
                            .modifier(hudBox("back"))
                        Text(String(localized: "Snakes & ladders", bundle: .app))
                            .font(Theme.font(20 * s, .black))
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        HStack(spacing: 8 * s) {
                            SoundToggles()
                            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                        }
                        .fixedSize(horizontal: true, vertical: false)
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
                    // Left: back, then the players, two tiles a row.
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
                    // Right: sound and rules, then the die and whose turn it is.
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
        // Status band in portrait, Dynamic Island's side in landscape. Punch hole stays corner-only.
        .gameHudSafePadding(tall: tall, scale: s, horizontal: 24 * s, vertical: 14 * s, geometry: sideInsets)
        .foregroundStyle(Theme.ink)
    }

    /// Down presses the die; up tosses it, or throws it long after a hold.
    private var dieGesture: some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .local)
            .updating($dieDown) { _, down, _ in down = true }
            .onChanged { value in
                model.pressDie()
                model.moveDie(value.translation)
            }
            .onEnded { _ in model.releaseDie(completed: true) }
    }

    /// A seat as a square tile: avatar (or bot) large, square / finish / dice-off in the corner.
    private func tile(_ seat: Int, on: Bool, roll: Int?, out: Bool) -> some View {
        let st = model.state
        let place = st.finishOrder.firstIndex { $0.intValue == seat }
        let square = st.positions[seat].intValue
        let color = Int(st.color(seat: Int32(seat)))
        let start = place == nil && square == 0 && roll == nil
        let mark: String = if let roll { "\(roll)" } else if let place { "#\(place + 1)" } else if start { String(localized: "Start", bundle: .app) } else { "\(square)" }
        return PlayerSeat(
            name: displayName(seat),
            color: pawnColor(color),
            avatar: table.players.avatar(of: seat),
            bot: table.botSeats.contains(seat),
            live: on,
            mark: mark,
            linkBars: table.canEmote ? (table.linkBySeat[seat] ?? 0) : nil,
            dimmed: out,
            frameId: table.players.frame(of: seat)
        )
    }

    // MARK: End of game

    private var finaleEntries: [FinaleEntry] {
        let st = model.state
        return UlarTanggaGame.shared.ranking(state: st).map(\.intValue).map { seat in
            FinaleEntry(name: displayName(seat), color: pawnColor(Int(st.color(seat: Int32(seat)))), me: table.mySeat == seat)
        }
    }

    private var gameOver: some View {
        let st = model.state
        let ranking = UlarTanggaGame.shared.ranking(state: st).map(\.intValue)
        let winner = ranking.first ?? 0
        let me = table.mySeat
        let won = me == winner
        let soClose = ResultFeel.shared.ularSoClose(state: st, mySeat: me.map { KotlinInt(value: Int32($0)) })
        let title: String = {
            if won { return String(localized: "You win!", bundle: .app) }
            if soClose { return String(localized: "So close!", bundle: .app) }
            return String(localized: "\(table.name(winner)) wins!", bundle: .app)
        }()
        let focus = me ?? winner
        let detail = String(format: String(localized: "square %d", bundle: .app), Int(ResultFeel.shared.ularSquare(state: st, seat: Int32(focus))))
        let note = GameRecords.finish(
            gameId: "ular_tangga", mySeat: me,
            place: me.flatMap { ResultFeel.shared.ularPlace(state: st, seat: Int32($0)).map { Int($0.intValue) } },
            score: nil, won: won
        )
        return ResultPanel(title: title, won: won, detail: detail, note: note, gameId: "ular_tangga", mySeat: me, online: table.canEmote, grantKey: "ular", places: Ranked.shared.placesFromOrder(order: ranking.map { KotlinInt(int: Int32($0)) }, seats: Int32(ranking.count)).map(\.intValue)) {
            VStack(spacing: 4 * s) {
                ForEach(Array(ranking.enumerated()), id: \.offset) { i, seat in
                    let square = st.positions[seat].intValue
                    HStack(spacing: 10 * s) {
                        Text("\(i + 1)").font(Theme.font(16 * s, .black)).foregroundStyle(Theme.muted).frame(width: 18 * s)
                        let avatar = table.players.avatar(of: seat)
                        SeatAvatar(avatar: avatar, color: pawnColor(Int(st.color(seat: Int32(seat)))), size: avatar != nil ? 22 : 14)
                        Text(displayName(seat)).font(Theme.font(16 * s)).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                        Text(square == 0 ? String(localized: "Start", bundle: .app) : "\(square)")
                            .font(Theme.font(15 * s, .bold)).foregroundStyle(Theme.muted)
                    }
                    .padding(.horizontal, 12 * s)
                    .padding(.vertical, 6 * s)
                    .resultMine(seat == me)
                    .background(i == 0 && seat != me ? Theme.highlight : Theme.surfaceSoft, in: RoundedRectangle(cornerRadius: 12 * s))
                }
            }
        } buttons: {
            HStack(spacing: 10 * s) {
                Button(action: requestExit) { Text("Menu").frame(maxWidth: .infinity) }
                    .buttonStyle(SecondaryButtonStyle(height: 48, tint: Theme.ink))
                if table.canRestart {
                    Button { ads.afterGame(then: model.restart) } label: { Text("Play again").frame(maxWidth: .infinity) }
                        .buttonStyle(PrimaryButtonStyle(height: 48))
                } else {
                    Text("Waiting for the host to start again…")
                        .font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity)
                }
            }
            .padding(.top, 4 * s)
        }
        .transition(.opacity)
    }
}

/// Reports a view's frame in a named coordinate space.
private struct FrameReader: ViewModifier {
    let space: String
    @Binding var frame: CGRect

    func body(content: Content) -> some View {
        content.onGeometryChange(for: CGRect.self) { $0.frame(in: .named(space)) } action: { frame = $0 }
    }
}

/// "How to play" with this game's options.
struct UlarTanggaRulesSheet: View {
    let options: UlarTanggaOptions
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    rule("Everyone throws the die to set the playing order, highest first; tied players throw again between themselves. Turns then go round in that order.")
                    if options.sixToEnter {
                        rule("You need a 6 to get on the board; it puts you on square 1.")
                    } else {
                        rule("Everyone starts off the board; a roll of 4 puts you on square 4.")
                    }
                    rule("Land on the foot of a ladder: climb to its top.")
                    rule("Land on a snake's head: slide down to its tail.")
                    if options.bounceBack {
                        rule("You must land on 100 exactly; a roll that goes past it walks back down the extra squares.")
                    } else {
                        rule("You must land on 100 exactly; a roll that goes past it leaves you where you are.")
                    }
                    if options.sixRollsAgain { rule("A 6 rolls again.") }
                    if options.firstFinishEnds {
                        rule("The first player to reach 100 wins and the game ends.")
                    } else {
                        rule("Players who reach 100 leave the board in order; play goes on until one player is left.")
                    }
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

    private func rule(_ text: LocalizedStringKey) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Circle().fill(Theme.accent).frame(width: 7, height: 7)
            Text(text).font(Theme.font(16, .semibold)).foregroundStyle(Theme.ink)
        }
    }
}

/// Hosts the RealityKit view owned by the model. A plain host UIView forces `ARView` to the
/// SwiftUI size each layout pass (returning the ARView alone can leave a stale Metal drawable).
private struct BoardContainer: UIViewRepresentable {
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
