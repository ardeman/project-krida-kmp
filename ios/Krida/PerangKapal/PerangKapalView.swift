import RealityKit
import Shared
import SwiftUI

/// Perang kapal on voxel grids, driven by a `PerangKapalTable`: place the fleet on your ocean
/// (tap or drag the ships; tap a placed ship to turn it), then fire at the radar one shot a
/// turn. Two people on one phone pass it for each turn behind a cover. Same flow as Android's
/// `PerangKapalScreen`.
@MainActor
final class PerangKapalGameModel: ObservableObject {
    /// Latest snapshot from the table: this seat's view, or everything when passing the phone.
    @Published private(set) var state: PerangKapalState
    @Published private(set) var viewFrame: CGRect = .zero
    /// The seat whose side of the game is on screen.
    @Published private(set) var viewer: Int
    /// Passing the phone: the seat to hand it to; the cover hides the board until they continue.
    @Published private(set) var cover: Int?
    /// Ship kind the next tap on an empty ocean cell places; nil once all are placed.
    @Published private(set) var selectedKind: Int? = 0
    /// A ship dragged from the tray that is not over the ocean yet, under the finger.
    @Published private(set) var ghost: (kind: Int, point: CGPoint)?
    /// Seconds left to place the fleet (`Krida.PLACE_FLEET_MS`); 0 when not counting.
    @Published private(set) var placeSeconds = 0
    /// Seconds left to fire (`Krida.PLAY_TURN_MS`); 0 when not counting.
    @Published private(set) var fireSeconds = 0

    let table: PerangKapalTable
    let scene = PerangKapalScene()
    /// The loading screen still covers the board; computers wait for it.
    var loading = true
    private let sounds = Sounds.shared
    private let game = PerangKapalGame.shared
    private let lifetime = GameLifetime()
    /// Finger down on the ocean: the ship under it (if any) and whether it has become a drag.
    private var grab: (kind: Int?, dragging: Bool)?
    private var dragCell: Int?
    /// The seat whose placement countdown runs, nil when none does.
    private var placeKey: Int?
    /// The firing countdown's seat and snapshot, nil when none runs.
    private var fireKey: String?
    /// Counts snapshots, so each new shot to make restarts the firing countdown.
    private var version = 0
    /// Seats on this phone whose timer ran out: the phone fires for them after a short pause
    /// (`Krida.AUTO_PLAY_MS`) instead of a countdown, until that player fires themselves or
    /// taps the autopilot button in the timer slot.
    @Published private(set) var autoSeats = Set<Int>()

    /// Placement uses the same thinking pause as the other games; battle waits for shot VO to finish.
    private static let botPlaceFirst: Double = 1.2
    private static let botPlaceNext: Double = 1.2
    private static let botBattleFirst: Double = 1.6
    private static let botBattleNext: Double = 1.4
    /// How long the result of a shot stays up before the phone is passed on.
    private static let passPause: Double = 1.5
    /// A finger that moved less than this tapped.
    private static let slop: CGFloat = 10

    init(table: PerangKapalTable) {
        self.table = table
        state = table.latest
        viewer = table.mySeat ?? 0
        scene.onViewFrame = { [weak self] frame in self?.viewFrame = frame }
        table.onUpdate = { [weak self] update in
            guard let self, self.lifetime.active else { return }
            let before = self.state
            self.show(update.state)
            if update.fresh { self.announce(before: before, after: update.state) }
        }
        show(table.latest)
    }

    /// Two people share this phone.
    var passing: Bool { table.mySeat == nil }
    var turn: Int { Int(state.turn) }

    private func isReady(_ seat: Int) -> Bool {
        state.ready.indices.contains(seat) ? state.ready[seat].boolValue : true
    }
    private var myFleet: [PerangKapalShip] {
        state.fleets.indices.contains(viewer) ? state.fleets[viewer] : []
    }
    /// Ship kinds already on the ocean.
    var placedKinds: Set<Int> { Set(myFleet.map { Int($0.kind) }) }

    var canPlace: Bool {
        // Wait until the dice card is gone — opening flips false as the last throw arrives,
        // while that die is still tumbling; place-ships VO must not talk over it.
        lifetime.active && cover == nil && !diceCoverUp && state.placing && !state.opening && !state.finished &&
            table.isLocal(viewer) && !isReady(viewer)
    }
    var canReady: Bool { canPlace && game.fleetComplete(fleet: myFleet) }
    var canFire: Bool {
        lifetime.active && cover == nil && !state.placing && !state.finished && viewer == turn && table.isLocal(turn)
    }
    /// Ship kinds of `seat`'s fleet that the other side has sunk.
    func lost(_ seat: Int) -> Set<Int> {
        let foe = 1 - seat
        guard state.shots.indices.contains(foe) else { return [] }
        return Set(state.shots[foe].compactMap { $0.sunk?.intValue })
    }

    /// The seat still has something to do: its fleet while placing, its shot in battle.
    func acting(_ seat: Int) -> Bool {
        if state.finished { return false }
        return state.placing ? !isReady(seat) : seat == turn
    }

    private func show(_ next: PerangKapalState) {
        state = next
        version += 1
        draw()
        syncViewer()
        syncPlaceTimer()
        syncFireTimer()
        scheduleBot()
    }

    /// Voice for whose turn it is. Pass-and-play gets the chime only. A computer's turn
    /// stays quiet — the next shot result (then "your turn") carries the beat without
    /// stacking "opponent" on top of miss/hit.
    private func announceTurn(_ seat: Int) {
        if let me = table.mySeat {
            if seat == me {
                sounds.say(.yourTurn)
            } else if !table.botSeats.contains(seat) {
                sounds.say(.theirTurn)
            }
        } else {
            sounds.play(.turn)
        }
    }

    /// After a snapshot: shot SFX, then result VO, then whose turn; or the result when the
    /// game ends. Lines are spaced so miss/hit and turn don't talk over each other.
    private func announce(before: PerangKapalState, after: PerangKapalState) {
        let me = table.mySeat
        let beforeShots = before.shots.reduce(0) { $0 + $1.count }
        let afterShots = after.shots.reduce(0) { $0 + $1.count }
        let shot = !after.placing && after.lastHit != nil && (
            after.lastCell?.intValue != before.lastCell?.intValue ||
            after.lastHit?.boolValue != before.lastHit?.boolValue ||
            after.lastSunk?.intValue != before.lastSunk?.intValue ||
            afterShots > beforeShots
        )
        if after.finished && !before.finished {
            let won = me == nil || after.winner?.intValue == me
            sounds.play(won ? .win : .lose)
            lifetime.launch("announce") { [self] in
                try await Task.sleep(for: .seconds(0.4))
                if me != nil { sounds.say(won ? .win : .lose) }
            }
            return
        }
        if shot {
            lifetime.launch("announce") { [self] in
                if after.lastSunk != nil {
                    sounds.play(.sunk)
                    try await Task.sleep(for: .seconds(0.45))
                    sounds.say(.sunk)
                    try await Task.sleep(for: .seconds(1.45))
                } else if after.lastHit?.boolValue == true {
                    sounds.play(.hit)
                    try await Task.sleep(for: .seconds(0.35))
                    sounds.say(.hit)
                    try await Task.sleep(for: .seconds(0.9))
                } else {
                    sounds.play(.miss)
                    try await Task.sleep(for: .seconds(0.35))
                    sounds.say(.miss)
                    try await Task.sleep(for: .seconds(1.2))
                }
                if !after.finished {
                    try await Task.sleep(for: .seconds(0.25))
                    announceTurn(Int(after.turn))
                }
            }
            return
        }
        if before.placing && !after.placing && !after.finished {
            announceTurn(Int(after.turn))
        }
    }

    // MARK: Placement timer

    /// Seconds to place the fleet (`Krida.PLACE_FLEET_MS`).
    var placeTotal: Int { Int(Krida.shared.PLACE_FLEET_MS / 1000) }

    /// While a player on this phone places their fleet a countdown runs; at 0 the phone places
    /// the ships still missing (`PerangKapalGame.timeoutFleet`) and taps Ready. The pass cover
    /// and waiting on the other side stop it; each placing turn starts afresh.
    private func syncPlaceTimer() {
        let key = canPlace ? viewer : nil
        guard key != placeKey else { return }
        placeKey = key
        lifetime.cancel("place")
        placeSeconds = 0
        guard let seat = key else { return }
        // Placement: tell the local player to drag ships onto their ocean.
        sounds.say(.placeShips)
        placeSeconds = placeTotal
        lifetime.launch("place") { [self] in
            while placeSeconds > 0 {
                try await Task.sleep(for: .seconds(1))
                guard canPlace, viewer == seat else { placeSeconds = 0; return }
                placeSeconds -= 1
            }
            let latest = table.latest
            guard let fleet = game.timeoutFleet(state: latest, seat: Int32(seat), random: KotlinRandom.companion) else { return }
            ghost = nil
            grab = nil
            dragCell = nil
            let placed = latest.fleets.indices.contains(seat) ? latest.fleets[seat] : []
            if !game.fleetComplete(fleet: placed) { _ = table.setFleet(seat: seat, fleet: fleet) }
            if table.ready(seat: seat) { sounds.play(.tap) }
            autoSeats.insert(seat)
        }
    }

    // MARK: Firing timer

    /// Seconds to fire (`Krida.PLAY_TURN_MS`).
    var fireTotal: Int { Int(Krida.shared.PLAY_TURN_MS / 1000) }

    /// On a local player's shot a countdown runs; at 0 the phone fires the easy computer's shot
    /// (`PerangKapalGame.timeoutMove`), and keeps firing for that player after a short pause
    /// until they tap the radar or the autopilot button.
    private func syncFireTimer() {
        let key = canFire ? "\(viewer)-\(version)" : nil
        guard key != fireKey else { return }
        fireKey = key
        lifetime.cancel("fire")
        fireSeconds = 0
        guard key != nil else { return }
        let seat = viewer
        let auto = autoSeats.contains(seat)
        fireSeconds = auto ? 0 : fireTotal
        lifetime.launch("fire") { [self] in
            if auto {
                try await Task.sleep(for: .seconds(Double(Krida.shared.AUTO_PLAY_MS) / 1000))
            } else {
                while fireSeconds > 0 {
                    try await Task.sleep(for: .seconds(1))
                    guard canFire, viewer == seat else { fireSeconds = 0; return }
                    fireSeconds -= 1
                }
                autoSeats.insert(seat)
            }
            guard canFire, viewer == seat, autoSeats.contains(seat),
                  let cell = game.timeoutMove(state: table.latest, seat: Int32(seat), random: KotlinRandom.companion)?.fire
            else { return }
            if table.fire(seat: seat, cell: Int(cell.int32Value)) { sounds.play(.tap) }
        }
    }

    private func draw() {
        scene.apply(game.viewFor(state: state, seat: Int32(viewer)), mySeat: viewer)
    }

    // MARK: Passing the phone

    /// The seat that has to act on this phone now.
    private var wanted: Int {
        state.placing ? (0..<2).first { !isReady($0) } ?? viewer : turn
    }

    /// When the other person has to act, the cover goes up; after a shot its result shows first.
    private func syncViewer() {
        guard passing, !state.finished, wanted != viewer else {
            lifetime.cancel("pass")
            if !passing || state.finished { cover = nil }
            return
        }
        if cover != nil || state.placing || state.lastHit == nil {
            cover = wanted
        } else {
            lifetime.launch("pass") { [self] in
                try await Task.sleep(for: .seconds(Self.passPause))
                if passing, !state.finished, wanted != viewer { cover = wanted }
            }
        }
    }

    /// The next person holds the phone: show their side.
    func continuePass() {
        guard lifetime.active, let next = cover else { return }
        sounds.play(.tap)
        viewer = next
        cover = nil
        selectNext()
        draw()
        syncPlaceTimer()
        syncFireTimer()
    }

    // MARK: Computers

    /// The dice card is still up, including the pause after the last roll.
    var diceCoverUp = false

    func noteDiceCover(_ up: Bool) {
        diceCoverUp = up
        // Placement VO / timer arm when the card finally drops after the last tumble.
        syncPlaceTimer()
        scheduleBot()
    }

    /// Computers place and fire a moment after each change, one step at a time.
    /// Battle waits for shot VO; placement uses the thinking pause. A dice-off throw waits so everyone sees it.
    func scheduleBot() {
        guard lifetime.active, !state.finished else { return lifetime.cancel("bot") }
        if diceCoverUp && !state.opening { return lifetime.cancel("bot") }
        lifetime.launch("bot") { [self] in
            while loading { try await Task.sleep(for: .milliseconds(100)) }
            if state.opening {
                try await Task.sleep(for: .seconds(1.5))
                guard lifetime.active, state.opening, botToMove else { return }
                table.stepBot()
                return
            }
            guard !diceCoverUp else { return }
            let battle = !state.placing
            try await Task.sleep(for: .seconds(battle ? Self.botBattleFirst : Self.botPlaceFirst))
            var steps = 0
            while lifetime.active, botToMove, steps < 40 {
                steps += 1
                table.stepBot()
                try await Task.sleep(for: .seconds(state.placing ? Self.botPlaceNext : Self.botBattleNext))
            }
        }
    }

    private var botToMove: Bool {
        let bots = table.botSeats
        return game.actingSeats(state: table.latest).contains { bots.contains($0.intValue) }
    }

    func layout(size: CGSize, room: CGRect, obstacles: [CGRect]) {
        viewFrame = scene.layout(size: size, room: room, obstacles: obstacles)
    }

    // MARK: Placing and firing

    private func ship(at cell: Int) -> PerangKapalShip? {
        myFleet.first { $0.cells.contains { $0.intValue == cell } }
    }

    /// A placed ship keeps its direction when moved; a new one starts across.
    private func horizontal(_ kind: Int) -> Bool {
        myFleet.first { Int($0.kind) == kind }?.horizontal ?? true
    }

    /// Sends the placement if the rules allow it here (checked first, so a guest's drag over
    /// another ship is not a refused move).
    private func place(_ kind: Int, bow: Int, horizontal: Bool) -> Bool {
        let move = PerangKapalMove(kind: KotlinInt(int: Int32(kind)), cell: KotlinInt(int: Int32(bow)),
                                   horizontal: horizontal, ready: false, fire: nil, fleet: nil)
        guard game.validate(state: table.latest, seat: Int32(viewer), move: move) == nil else { return false }
        return table.place(seat: viewer, kind: kind, cell: bow, horizontal: horizontal)
    }

    /// On to the first ship that is not on the ocean yet.
    private func selectNext(placed extra: Int? = nil) {
        var placed = placedKinds
        if let extra { placed.insert(extra) }
        selectedKind = (0..<Int(game.KINDS)).first { !placed.contains($0) }
    }

    /// Finger on the board at `point`, down since `start`. The gold ring follows the cell
    /// under the finger while placing so a mistap next to a ship is clear.
    func boardTouch(_ point: CGPoint, start: CGPoint) {
        if canPlace {
            scene.setHover(scene.pickCell(at: point, onRadar: false))
        }
        guard canPlace else { return }
        if grab == nil {
            let under = scene.pickCell(at: start, onRadar: false).flatMap { ship(at: $0) }
            grab = (under.map { Int($0.kind) }, false)
        }
        guard let kind = grab?.kind else { return }
        if grab?.dragging != true && hypot(point.x - start.x, point.y - start.y) < Self.slop { return }
        grab?.dragging = true
        drag(kind, to: point)
    }

    func boardRelease(start: CGPoint) {
        scene.setHover(nil)
        let dragged = grab?.dragging == true
        grab = nil
        if dragged { endDrag() } else { tap(at: start) }
    }

    /// Finger that went down on tray ship `kind` is at `point`, `moved` from where it started.
    func trayTouch(_ kind: Int, at point: CGPoint, moved: CGFloat) {
        guard canPlace, dragCell != nil || ghost != nil || moved >= Self.slop else { return }
        selectedKind = kind
        let cell = scene.pickCell(at: point, onRadar: false)
        scene.setHover(cell)
        ghost = cell == nil ? (kind, point) : nil
        drag(kind, to: point)
    }

    func trayRelease(_ kind: Int) {
        scene.setHover(nil)
        if dragCell != nil || ghost != nil { endDrag() } else { select(kind) }
    }

    /// The dragged ship follows the finger cell by cell, wherever it fits.
    private func drag(_ kind: Int, to point: CGPoint) {
        guard canPlace, let cell = scene.pickCell(at: point, onRadar: false), cell != dragCell else { return }
        dragCell = cell
        let across = horizontal(kind)
        _ = place(kind, bow: Int(game.bowFor(cell: Int32(cell), kind: Int32(kind), horizontal: across)), horizontal: across)
    }

    private func endDrag() {
        ghost = nil
        guard dragCell != nil else { return }
        dragCell = nil
        sounds.play(.tap)
        selectNext()
    }

    /// Leave autopilot without firing: the next local turn gets a normal countdown again.
    func resumeManual() {
        guard autoSeats.contains(viewer) else { return }
        autoSeats.remove(viewer)
        guard canFire else { return }
        fireKey = nil
        syncFireTimer()
    }

    private func tap(at point: CGPoint) {
        if canFire {
            guard let cell = scene.pickCell(at: point, onRadar: true) else { return }
            if table.fire(seat: viewer, cell: cell) {
                sounds.play(.tap)
                autoSeats.remove(viewer)
            }
        } else if canPlace {
            guard let cell = scene.pickCell(at: point, onRadar: false) else { return }
            if let ship = ship(at: cell) {
                // A tap on a placed ship turns it: around its middle, or on another of its
                // cells when the middle is crowded.
                guard let bow = game.turnedBow(fleet: myFleet, ship: ship, tapped: Int32(cell)) else { return }
                if place(Int(ship.kind), bow: Int(bow.int32Value), horizontal: !ship.horizontal) { sounds.play(.tap) }
            } else if let kind = selectedKind {
                let across = horizontal(kind)
                guard place(kind, bow: Int(game.bowFor(cell: Int32(cell), kind: Int32(kind), horizontal: across)), horizontal: across) else { return }
                sounds.play(.tap)
                selectNext(placed: kind)
            }
        } else if table.canEmote, !state.placing, cover == nil, !diceCoverUp {
            guard let cell = scene.pickCell(at: point, onRadar: true) else { return }
            table.sendPoint(cell)
        }
    }

    func select(_ kind: Int) {
        guard canPlace else { return }
        sounds.play(.tap)
        selectedKind = kind
    }

    func ready() {
        if canReady && table.ready(seat: viewer) { sounds.play(.tap) }
    }

    func restart() {
        guard lifetime.active else { return }
        selectedKind = 0
        table.restart()
    }

    func stop() {
        guard lifetime.active else { return }
        lifetime.stop()
        table.onUpdate = nil
        scene.onViewFrame = nil
        grab = nil
        dragCell = nil
        ghost = nil
        table.leave()
        sounds.stopGameAudio()
    }
}

/// The game screen: the loading screen goes up first, the board is built under it, and the
/// loading screen fades out once the board's first frames are drawn (as ludo).
struct PerangKapalView: View {
    let table: PerangKapalTable
    let onExit: () -> Void
    @State private var mounted = false
    @State private var loading = true

    var body: some View {
        ZStack {
            if mounted { PerangKapalBoardView(table: table, onExit: onExit, loading: loading, onDrawn: finishLoading) }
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

/// Ship names by kind, with the length. Same lines as Android.
private let shipNames: [LocalizedStringKey] = [
    "Carrier · 5", "Battleship · 4", "Cruiser · 3", "Submarine · 3", "Destroyer · 2",
]

private func shipName(_ kind: Int) -> String {
    switch kind {
    case 0: String(localized: "Carrier · 5", bundle: .app)
    case 1: String(localized: "Battleship · 4", bundle: .app)
    case 2: String(localized: "Cruiser · 3", bundle: .app)
    case 3: String(localized: "Submarine · 3", bundle: .app)
    default: String(localized: "Destroyer · 2", bundle: .app)
    }
}

/// A ship seen from above, bow to the left: the tapered hull and rounded deck blocks of its
/// smooth model (`shipOutline` and `shipTopParts` in shared/). `unit` is the points one board
/// unit takes.
struct ShipPicture: View {
    let kind: Int
    let unit: CGFloat

    private static let board = PerangKapalBoard.shared
    private static func floats(_ a: KotlinFloatArray) -> [Float] {
        (0..<Int(a.size)).map { a.get(index: Int32($0)) }
    }
    /// Per kind: hull outline as (u, v) pairs.
    private static let outlines: [[Float]] = (0..<Int(PerangKapalGame.shared.KINDS)).map {
        floats(board.shipOutline(kind: Int32($0)))
    }
    /// Per kind: eight floats a rounded box, lowest first; see `PerangKapalBoard.shipTopParts`.
    private static let parts: [[Float]] = (0..<Int(PerangKapalGame.shared.KINDS)).map {
        floats(board.shipTopParts(kind: Int32($0)))
    }
    private static let hulls: [Color] = (0..<Int(PerangKapalGame.shared.KINDS)).map {
        let c = floats(board.shipHullColor(kind: Int32($0), shipsId: CosmeticsStore.shared.equipped(.kapalShips)))
        return Color(red: Double(c[0]), green: Double(c[1]), blue: Double(c[2]))
    }

    var body: some View {
        let outline = Self.outlines[kind]
        let parts = Self.parts[kind]
        let hull = Self.hulls[kind]
        Canvas { context, size in
            let mid = size.height / 2
            var path = Path()
            for i in stride(from: 0, to: outline.count, by: 2) {
                let point = CGPoint(x: CGFloat(outline[i]) * unit, y: mid + CGFloat(outline[i + 1]) * unit)
                if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
            }
            path.closeSubpath()
            context.fill(path, with: .color(hull))
            for i in stride(from: 0, to: parts.count, by: 8) {
                let rect = CGRect(
                    x: CGFloat(parts[i]) * unit, y: mid + CGFloat(parts[i + 2]) * unit,
                    width: CGFloat(parts[i + 1] - parts[i]) * unit, height: CGFloat(parts[i + 3] - parts[i + 2]) * unit)
                let color = Color(red: Double(parts[i + 5]), green: Double(parts[i + 6]), blue: Double(parts[i + 7]))
                context.fill(Path(roundedRect: rect, cornerRadius: CGFloat(parts[i + 4]) * unit), with: .color(color))
            }
        }
        .frame(width: CGFloat(Self.board.shipLength(kind: Int32(kind))) * unit, height: CGFloat(Self.board.CELL) * unit)
    }
}

private struct PerangKapalBoardView: View {
    @ObservedObject private var table: PerangKapalTable
    @StateObject private var model: PerangKapalGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var finale = FinaleClock()
    @State private var confirmingLeave = false
    @State private var size: CGSize = .zero
    @State private var boxes: [String: CGRect] = [:]
    @State private var sideInsets = EdgeInsets()
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall
    let onExit: () -> Void
    let loading: Bool
    let onDrawn: () -> Void

    init(table: PerangKapalTable, onExit: @escaping () -> Void, loading: Bool, onDrawn: @escaping () -> Void) {
        self.table = table
        _model = StateObject(wrappedValue: PerangKapalGameModel(table: table))
        self.onExit = onExit
        self.loading = loading
        self.onDrawn = onDrawn
    }

    private static let space = "perangKapal"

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
                Color.clear
                    .contentShape(Rectangle())
                    .gesture(boardGesture)
                    .allowsHitTesting(model.canPlace || model.canFire || (table.canEmote && !model.state.placing))
                BoardPoints(
                    points: table.points,
                    players: table.players,
                    nameOf: { seat in
                        seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
                    },
                    colorOf: { pawnColor(table.colorOf($0)) },
                    at: { model.state.placing ? nil : model.scene.cellOnScreen($0, onRadar: true) },
                )
                hud
                if let ghost = model.ghost {
                    ShipPicture(kind: ghost.kind, unit: trayUnit)
                        .position(ghost.point)
                        .allowsHitTesting(false)
                }
                if let next = model.cover { passCover(next) }
                DiceOffGate(opening: model.state.opening, rounds: model.state.openingRolls, onVisible: model.noteDiceCover) { waiting in
                    let seat = Int(model.state.turn)
                    let rolls = model.state.openingRolls
                    let thrown = diceOffLastThrow(rolls)?.seat
                    let nameOf: (Int) -> String = { s in
                        s == table.mySeat ? String(localized: "You", bundle: .app) : table.name(s)
                    }
                    DiceOffCover(
                        face: diceOffFace(rolls),
                        tie: rolls.count > 1,
                        yours: table.isLocal(seat),
                        name: nameOf(seat),
                        enabled: true,
                        onThrow: { _ = table.throwOff(seat: seat) },
                        rolledName: thrown.map(nameOf) ?? "",
                        waiting: waiting,
                        spin: diceOffSpin(rolls)
                    )
                }
                if model.state.finished {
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
            .background(alignment: .topLeading) {
                PerangKapalBoardContainer(view: model.scene.view)
                    .frame(width: model.viewFrame.width, height: model.viewFrame.height)
                    .offset(x: model.viewFrame.minX, y: model.viewFrame.minY)
                    .allowsHitTesting(false)
            }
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
        .gameMusic(.perangKapal)
        .onGameRemoval { model.stop() }
        .onChange(of: boxes) { _, _ in relayout() }
        .onChange(of: size) { _, _ in relayout() }
        .onChange(of: model.state.placing) { _, _ in relayout() }
        .onChange(of: loading) { _, now in model.loading = now }
        // A dropped guest handed to the computer may have to act right away.
        .onChange(of: table.botSeats) { _, _ in model.scheduleBot() }
        .sheet(isPresented: $showRules) { PerangKapalRulesSheet(hitPlaysAgain: model.state.hitPlaysAgain) }
    }

    /// A tap fires or places; a drag that starts on a placed ship moves it.
    private var boardGesture: some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named(Self.space))
            .onChanged { model.boardTouch($0.location, start: $0.startLocation) }
            .onEnded { model.boardRelease(start: $0.startLocation) }
    }

    /// Points per board unit in the tray: the longest ship fills the 148 pt column.
    private var trayUnit: CGFloat { 132 * s / CGFloat(PerangKapalBoard.shared.shipLength(kind: 0)) }

    /// Ludo-style: board fills the room and dodges discrete HUD boxes. In battle the left
    /// tiles are not obstacles, so in landscape the mini ocean may sit under them. Portrait
    /// draws that fleet under the radar instead.
    private func relayout() {
        guard size.width > 0, let room = boxes["room"], room.width > 0 else { return }
        let margin = 12 * s
        let keys = model.state.placing
            ? ["back", "players", "buttons", "emote", "placeTimer", "tray", "status"]
            : ["buttons", "emote", "fleet", "status"]
        let obstacles = keys.compactMap { boxes[$0]?.insetBy(dx: -margin, dy: -margin) }
        model.layout(size: size, room: room, obstacles: obstacles)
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
        PerangKapalFrameReader(space: Self.space, frame: Binding(get: { boxes[key] ?? .zero }, set: { boxes[key] = $0 }))
    }

    private func displayName(_ seat: Int) -> String {
        table.mySeat == seat ? String(localized: "You", bundle: .app) : table.name(seat)
    }

    /// Short line under the name on a seat tile.
    private func seatStatus(_ seat: Int) -> String {
        let st = model.state
        let on = model.acting(seat)
        let bot = table.botSeats.contains(seat)
        // Dice-off still owns the table; don't label seats as placing yet.
        if st.opening || model.diceCoverUp { return "" }
        if st.placing && !st.finished {
            if !on { return String(localized: "Ready", bundle: .app) }
            return bot ? String(localized: "thinking…", bundle: .app) : String(localized: "placing ships", bundle: .app)
        }
        if !on { return String(localized: "waiting", bundle: .app) }
        if bot { return String(localized: "thinking…", bundle: .app) }
        return table.isLocal(seat) ? String(localized: "Your turn", bundle: .app) : String(localized: "their turn", bundle: .app)
    }

    /// Under the board: what to do while placing, how the last shot went, or whose turn it is.
    private var shotLine: String {
        let st = model.state
        if st.finished { return "" }
        if st.opening || model.diceCoverUp { return "" }
        if st.placing {
            return model.canPlace
                ? String(localized: "Drag ships onto your ocean · tap one to turn it", bundle: .app)
                : String(localized: "Waiting for the other player…", bundle: .app)
        }
        if let hit = st.lastHit?.boolValue {
            if hit, let sunk = st.lastSunk?.intValue {
                return String(localized: "\(shipName(sunk)) sunk!", bundle: .app)
            }
            return hit ? String(localized: "Hit!", bundle: .app) : String(localized: "Miss", bundle: .app)
        }
        return model.canFire ? String(localized: "Your turn · tap a radar cell", bundle: .app) : ""
    }

    /// HUD like ludo: wide = left tiles / right controls; tall = seats under header, tray at bottom.
    @ViewBuilder
    private var playerSeats: some View {
        let near = model.viewer
        HStack(alignment: .top, spacing: 8 * s) {
            ForEach(0..<2, id: \.self) { seat in
                VStack(spacing: 6 * s) {
                    playerTile(seat, on: model.acting(seat))
                    ZStack {
                        Color.clear.frame(width: 36 * s, height: 36 * s)
                        if !model.state.placing && !model.state.finished && table.isLocal(seat) {
                            let seatAuto = model.autoSeats.contains(seat)
                            TurnTimer(
                                seconds: seatAuto ? 0 : (seat == near && model.acting(seat) ? model.fireSeconds : 0),
                                total: model.fireTotal,
                                auto: seatAuto,
                                size: 36,
                                onResume: model.resumeManual
                            )
                        }
                    }
                }
                .frame(maxWidth: .infinity)
            }
        }
        .modifier(hudBox("players"))
    }

    @ViewBuilder
    private var sideControls: some View {
        let near = model.viewer
        let far = 1 - model.viewer
        if model.canPlace {
            tray
                .modifier(hudBox("tray"))
        }
        if !model.state.placing {
            VStack(alignment: tall ? .center : .trailing, spacing: 8 * s) {
                fleetStatus("Enemy fleet", sunk: model.lost(far))
                fleetStatus("Your fleet", sunk: model.lost(near))
            }
            .modifier(hudBox("fleet"))
        }
        Spacer().frame(height: 8 * s)
        Group {
            if let away = table.waiting {
                CountdownNotice(text: away.text, seconds: away.seconds, total: Int(Krida.shared.HANDOFF_WAIT_MS / 1000), fontSize: 13)
            } else if let notice = table.notice {
                Text(notice).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.error)
            } else {
                // A space when there is nothing to say: an empty Text collapses and the
                // board, fitted around this box, would jump.
                Text(shotLine.isEmpty ? " " : shotLine).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted)
            }
        }
        .lineLimit(2, reservesSpace: true)
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .modifier(hudBox("status"))
    }

    private var hud: some View {
        Group {
            if tall {
                VStack(alignment: .leading, spacing: 10 * s) {
                    HStack {
                        CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                            .clearPunchHole(hole, .topLeading, already: 24 * s)
                            .modifier(hudBox("back"))
                        Text(String(localized: "Battleship", bundle: .app))
                            .font(Theme.font(20 * s, .black))
                            .padding(.leading, 12 * s)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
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
                            playerName: displayName,
                            onSend: table.sendEmote,
                            s: s,
                            opensRight: true
                        )
                        .modifier(hudBox("emote"))
                    }
                    Spacer(minLength: 0)
                    sideControls
                        .frame(maxWidth: .infinity)
                        .clearPunchHole(hole, .bottomTrailing, already: 24 * s)
                }
            } else {
                HStack(alignment: .top, spacing: 0) {
                    VStack(alignment: .leading, spacing: 8 * s) {
                        CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                            .clearPunchHole(hole, .topLeading, already: 24 * s)
                            .modifier(hudBox("back"))
                        Spacer().frame(height: 4 * s)
                        playerSeats
                        Spacer(minLength: 0)
                    }
                    .frame(width: 136 * s)
                    Spacer(minLength: 0)
                    VStack(alignment: .trailing, spacing: 0) {
                        HStack(spacing: 8 * s) {
                            SoundToggles()
                            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                        }
                        .modifier(hudBox("buttons"))
                        .zIndex(1)
                        if table.canEmote { Spacer().frame(height: 8 * s) }
                        EmoteHud(
                            canEmote: table.canEmote,
                            emotes: table.emotes,
                            playerName: displayName,
                            onSend: table.sendEmote,
                            s: s
                        )
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .modifier(hudBox("emote"))
                        Spacer(minLength: 0)
                        sideControls
                    }
                    .frame(width: 148 * s)
                    .frame(maxHeight: .infinity)
                    .liftAbovePunchHole(hole, already: 14 * s)
                }
            }
        }
        .modifier(hudBox("room"))
        .padding(.horizontal, 24 * s)
        .padding(.vertical, 14 * s)
        .gameHudSafePadding(tall: tall, scale: s, horizontal: 24 * s, vertical: 14 * s, geometry: sideInsets)
        .foregroundStyle(Theme.ink)
    }

    /// Seat tile: avatar large, ships left (or placed while setting up) in the corner.
    private func playerTile(_ seat: Int, on: Bool) -> some View {
        let st = model.state
        let ships = st.placing
            ? (st.fleets.indices.contains(seat) ? st.fleets[seat].count : 0)
            : shipNames.count - model.lost(seat).count
        let bot = table.botSeats.contains(seat)
        let avatar = table.players.avatar(of: seat)
        return PlayerSeat(
            name: displayName(seat),
            color: pawnColor(table.colorOf(seat)),
            avatar: avatar,
            bot: bot,
            live: on,
            mark: "\(ships)",
            detail: [table.botLevel.flatMap { bot ? $0 : nil }, seatStatus(seat)].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "),
            linkBars: table.canEmote ? (table.linkBySeat[seat] ?? 0) : nil,
            frameId: table.players.frame(of: seat)
        )
    }

    /// The five ships themselves: tap one then a cell, or drag it onto the ocean. Then Ready.
    private var tray: some View {
        let placed = model.placedKinds
        return VStack(alignment: .trailing, spacing: 4 * s) {
            HStack(spacing: 8 * s) {
                if model.placeSeconds > 0 {
                    CountdownRing(seconds: model.placeSeconds, total: model.placeTotal, size: 30 * s)
                }
                Text("Place your fleet")
                    .font(Theme.font(13 * s, .bold))
                    .lineLimit(1)
            }
            .modifier(hudBox("placeTimer"))
            ForEach(shipNames.indices, id: \.self) { kind in
                let on = kind == model.selectedKind
                let shape = RoundedRectangle(cornerRadius: 10 * s)
                ShipPicture(kind: kind, unit: trayUnit)
                    .opacity(placed.contains(kind) ? 0.35 : 1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 8 * s)
                    .padding(.vertical, 2 * s)
                    .clayChip(shape, on: on)
                    .contentShape(shape)
                    .gesture(
                        DragGesture(minimumDistance: 0, coordinateSpace: .named(Self.space))
                            .onChanged { model.trayTouch(kind, at: $0.location, moved: hypot($0.translation.width, $0.translation.height)) }
                            .onEnded { _ in model.trayRelease(kind) }
                    )
                    .accessibilityElement()
                    .accessibilityLabel(Text(shipNames[kind]))
                    .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
                    .accessibilityAction { model.select(kind) }
            }
            Button(action: model.ready) { Text("Ready").frame(maxWidth: .infinity) }
                .buttonStyle(PrimaryButtonStyle(height: 38))
                .disabled(!model.canReady)
                .padding(.top, 2 * s)
        }
    }

    /// How the battle stands for one side: its five ships, the sunk ones faded and struck out.
    private func fleetStatus(_ title: LocalizedStringKey, sunk: Set<Int>) -> some View {
        let unit = 13 * s
        return VStack(alignment: .trailing, spacing: 4 * s) {
            HStack(spacing: 4 * s) {
                Text(title)
                Text(verbatim: "\(shipNames.count - sunk.count)/\(shipNames.count)").foregroundStyle(Theme.muted)
            }
            .font(Theme.font(12 * s, .bold))
            .lineLimit(1)
            ForEach([[0, 1], [2, 3, 4]], id: \.self) { row in
                HStack(spacing: 6 * s) {
                    ForEach(row, id: \.self) { kind in
                        ShipPicture(kind: kind, unit: unit)
                            .opacity(sunk.contains(kind) ? 0.3 : 1)
                            .overlay {
                                if sunk.contains(kind) {
                                    Capsule().fill(Theme.error).frame(height: 2 * s)
                                }
                            }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .trailing)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(title))
        .accessibilityValue(Text(verbatim: "\(shipNames.count - sunk.count)/\(shipNames.count)"))
    }

    /// Two people on one phone: hides the board while it changes hands.
    private func passCover(_ seat: Int) -> some View {
        PassCover(name: table.name(seat), color: pawnColor(table.colorOf(seat)), onContinue: model.continuePass)
    }

    private var finaleEntries: [FinaleEntry] {
        let st = model.state
        guard let winner = st.winner?.intValue else { return [] }
        return ([winner] + st.fleets.indices.filter { $0 != winner }).map { seat in
            FinaleEntry(name: table.name(seat), color: pawnColor(table.colorOf(seat)), me: seat == table.mySeat)
        }
    }

    private var gameOver: some View {
        let st = model.state
        let winner = st.winner?.intValue
        let you = table.mySeat
        let won = you != nil && winner == you
        let soClose = ResultFeel.shared.perangSoClose(state: st, mySeat: you.map { KotlinInt(value: Int32($0)) })
        let title: String = if won {
            String(localized: "You win!", bundle: .app)
        } else if soClose {
            String(localized: "So close!", bundle: .app)
        } else if let winner {
            String(localized: "\(table.name(winner)) wins", bundle: .app)
        } else {
            String(localized: "Perang kapal", bundle: .app)
        }
        let focus = you ?? winner
        let detail = focus.map {
            String(
                format: String(localized: "%d ships · %d%% hits", bundle: .app),
                Int(ResultFeel.shared.perangShipsLeft(state: st, seat: Int32($0))),
                Int(ResultFeel.shared.perangHitRate(state: st, seat: Int32($0)))
            )
        }
        let note = GameRecords.finish(
            gameId: "perang_kapal", mySeat: you,
            place: won ? 1 : (you != nil ? 2 : nil),
            score: you.map { Int(ResultFeel.shared.perangHitRate(state: st, seat: Int32($0))) },
            won: won
        )
        return ResultPanel(title: title, won: won, detail: detail, note: note, gameId: "perang_kapal", mySeat: you, online: table.canEmote, grantKey: "kapal", seatCount: 2) {
            Text("Fleet sunk").font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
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

private struct PerangKapalFrameReader: ViewModifier {
    let space: String
    @Binding var frame: CGRect

    func body(content: Content) -> some View {
        content.onGeometryChange(for: CGRect.self) { $0.frame(in: .named(space)) } action: { frame = $0 }
    }
}

/// "How to play". Same lines as Android's rules sheet; the fire line follows the host's option.
struct PerangKapalRulesSheet: View {
    var hitPlaysAgain = false
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    rule("Each side has five ships: lengths 5, 4, 3, 3 and 2 on a 10×10 grid.")
                    rule("Place every ship before firing. Ships are straight, on the board, and may touch.")
                    if hitPlaysAgain {
                        rule("Hit, go again: a hit lets you fire again until you miss.")
                    } else {
                        rule("Players take turns firing one shot. A hit does not grant another shot.")
                    }
                    rule("Sink the whole enemy fleet to win.")
                }
                .frame(maxWidth: .infinity, alignment: .leading)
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

/// Hosts the RealityKit view. Returning the ARView alone leaves its Metal drawable at the
/// previous size after a rotation, so the ocean draws over the placement timer.
private struct PerangKapalBoardContainer: UIViewRepresentable {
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
