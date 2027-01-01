import RealityKit
import Shared
import SwiftUI

/// Gaple on the voxel table, driven by a `GapleTable`: your hand along the bottom, tap a tile
/// that fits (and an end when it fits both), 15 s a turn, then the result. Same
/// flow as Android's `GapleScreen`.
@MainActor
final class GapleGameModel: ObservableObject {
    @Published private(set) var state: GapleState
    @Published private(set) var animating = false
    @Published private(set) var viewFrame: CGRect = .zero
    /// A tile that fits both open ends, waiting for the player to tap one.
    @Published private(set) var picking: GapleTile? {
        didSet { syncEndHighlight() }
    }
    @Published private(set) var turnSeconds = 0
    @Published private(set) var roundSeconds = 0
    /// Passing the phone: the person to hand it to; the cover hides the board until they take it.
    @Published private(set) var cover: Int?

    let table: GapleTable
    let renderer = GapleRenderer()
    /// The loading screen still covers the board; computers wait for it.
    var loading = true
    private let sounds = Sounds.shared
    private let game = GapleGame.shared
    private let lifetime = GameLifetime()
    private var queue: [GapleUpdate] = []
    private var turnKey: String?
    private var roundKey: String?
    /// Set once this round end deals (button or countdown), so an ad never shows twice.
    @Published private(set) var dealing = false

    private static let botPause: Double = 1.2
    private static let settle: Double = 0.25
    /// How long "Pas!" and the round-end lines run, so the next line waits for them.
    private static let passLineMs = 900
    private static let roundLineMs = 3700

    /// Seconds for a turn and for the round card (`Krida.PLAY_TURN_MS`).
    var total: Int { Int(Krida.shared.PLAY_TURN_MS / 1000) }

    init(table: GapleTable) {
        self.table = table
        state = table.latest
        table.onUpdate = { [weak self] update in
            guard let self, self.lifetime.active else { return }
            self.queue.append(update)
            self.drain()
        }
        queue.append(GapleUpdate(state: table.latest, fresh: false))
        drain()
    }

    var me: Int { table.mySeat }
    var settled: Bool { !animating && queue.isEmpty }
    var myTurn: Bool {
        lifetime.active && settled && cover == nil && !state.roundOver && !state.finished && Int(state.turn) == me
    }
    var playable: [GapleTile] { myTurn ? game.playable(state: state, seat: Int32(me)) : [] }
    var hand: [GapleTile] { state.hands.indices.contains(me) ? state.hands[me] : [] }
    var roundCard: Bool { settled && state.roundOver && !state.finished }

    func layout(size: CGSize, free: CGRect) {
        viewFrame = renderer.layout(size: size, free: free)
    }

    // MARK: Updates

    private func drain() {
        guard lifetime.active, !animating else { return }
        guard !queue.isEmpty else {
            syncCover()
            idle()
            syncTimers()
            return
        }
        let next = queue.removeFirst()
        animating = true
        // Clear pick before the tile flies in.
        picking = nil
        syncTimers()
        lifetime.launch("animation") { [self] in
            renderer.apply(next.state, viewer: me, animate: next.fresh)
            if next.fresh {
                sounds.play(.domino)
                try await Task.sleep(for: .seconds(GapleRenderer.flightSeconds + Self.settle))
            }
            let before = state
            if next.state.round > before.round { sounds.play(.shuffle) }
            state = next.state
            var lines: [(Sounds.Line, Int)] = []
            // Seats that couldn't play after this move passed: "Pas!".
            if next.fresh && !next.state.lastPasses.isEmpty { lines.append((.pass, Self.passLineMs)) }
            if next.state.roundOver && !before.roundOver {
                lines.append((next.state.roundEnd == "gaple" ? .gapleBlock : .domino, Self.roundLineMs))
            }
            if next.state.finished && !before.finished {
                // People sharing the phone: the win is somebody's here.
                let mine = table.passing || next.state.winner.map { next.state.team(seat: $0.int32Value) == next.state.team(seat: Int32(me)) } ?? false
                sounds.play(mine ? .win : .lose)
                lines.append((mine ? .win : .lose, 0))
            } else if !next.state.roundOver && Int(next.state.turn) == me && Int(before.turn) != me {
                lines.append((.yourTurn, 0))
            }
            speak(lines)
            animating = false
            syncEndHighlight()
            drain()
        }
    }

    /// Speaks `lines` in order, each followed by its pause, beside the board animation.
    private func speak(_ lines: [(Sounds.Line, Int)]) {
        guard !lines.isEmpty else { return }
        lifetime.launch("voice") { [self] in
            for (line, pause) in lines {
                sounds.say(line)
                try await Task.sleep(for: .milliseconds(pause))
            }
        }
    }

    /// Passing the phone: when another person on it has to play, the cover goes up. Computers'
    /// turns keep the last holder's view.
    private func syncCover() {
        guard table.passing else { return }
        let turn = Int(state.turn)
        cover = state.roundOver || state.finished || turn == me || table.botSeats.contains(turn) ? nil : turn
    }

    /// The next person took the phone: show their hand and start their turn.
    func continuePass() {
        guard lifetime.active, let next = cover else { return }
        sounds.play(.tap)
        auto = false
        picking = nil
        table.handTo(next)
        renderer.apply(state, viewer: next, animate: false)
        cover = nil
        syncEndHighlight()
        syncTimers()
    }

    /// Lets a computer play once the table is still.
    private func idle() {
        lifetime.launch("bot") { [self] in
            while loading { try await Task.sleep(for: .milliseconds(100)) }
            try await Task.sleep(for: .seconds(Self.botPause))
            if settled { table.stepBot() }
        }
    }

    /// A dropped guest handed to the computer may have to act right away.
    func botsChanged() { if settled { idle() } }

    /// Once your timer runs out, the phone plays your turns after a short pause
    /// (`Krida.AUTO_PLAY_MS`) instead of a countdown, until you tap a tile or autopilot.
    @Published private(set) var auto = false

    /// Leave autopilot without playing: the next local turn gets a normal countdown again.
    func resumeManual() {
        guard auto else { return }
        auto = false
        guard myTurn else { return }
        turnKey = nil
        syncTimers()
    }

    /// The turn countdown (at 0 the phone plays what the easy computer would,
    /// `GapleGame.timeoutMove`) and the round card's (at 0 the host deals on by itself).
    private func syncTimers() {
        let turn = myTurn ? "\(state.turn)-\(state.line.count)-\(state.round)" : nil
        if turn != turnKey {
            turnKey = turn
            lifetime.cancel("turn")
            turnSeconds = 0
            if turn != nil {
                let wasAuto = auto
                turnSeconds = wasAuto ? 0 : total
                lifetime.launch("turn") { [self] in
                    if wasAuto {
                        try await Task.sleep(for: .seconds(Double(Krida.shared.AUTO_PLAY_MS) / 1000))
                    } else {
                        while turnSeconds > 0 {
                            try await Task.sleep(for: .seconds(1))
                            guard myTurn else { turnSeconds = 0; return }
                            turnSeconds -= 1
                        }
                        auto = true
                    }
                    guard myTurn, auto else { return }
                    picking = nil
                    if let move = game.timeoutMove(state: state, seat: Int32(me), random: KotlinRandom.companion), let tile = move.tile {
                        _ = table.play(tile, end: move.end?.intValue)
                    }
                }
            }
        }
        let round = roundCard ? "\(state.round)" : nil
        if round != roundKey {
            roundKey = round
            dealing = false
            lifetime.cancel("round")
            roundSeconds = 0
            if round != nil {
                roundSeconds = total
                lifetime.launch("round") { [self] in
                    while roundSeconds > 0 {
                        try await Task.sleep(for: .seconds(1))
                        roundSeconds -= 1
                    }
                    nextRound()
                }
            }
        }
    }

    // MARK: Playing

    func play(_ tile: GapleTile) {
        let legal = myTurn && playable.contains(tile)
        // Autopilot ignores the hand until the phone's own turn. A tap on your tile leaves
        // it immediately, including while someone else is playing, so the next turn is yours.
        if auto && !legal {
            resumeManual()
            sounds.play(.tap)
            return
        }
        guard legal else { return }
        auto = false
        // Opening tile, or a tile that fits only one end: play straight away.
        if state.line.isEmpty {
            picking = nil
            if table.play(tile, end: nil) { sounds.play(.tap) }
            return
        }
        // Fits one end, or both ends show the same number: no choice to make.
        if let end = game.autoEnd(state: state, tile: tile) {
            picking = nil
            sounds.play(.tap)
            _ = table.play(tile, end: end.intValue)
            return
        }
        // Fits two different ends: pick / unpick, then tap the lit ring.
        picking = picking == tile ? nil : tile
        if picking != nil { sounds.play(.tap) }
    }

    func playEnd(_ end: Int) {
        guard myTurn, let tile = picking else { return }
        let ends = game.endsFor(state: state, tile: tile).map(\.intValue)
        guard ends.contains(end) else { return }
        picking = nil
        if table.play(tile, end: end) { sounds.play(.tap) }
    }

    /// Only the ends this tile can join light up while picking.
    private func syncEndHighlight() {
        let ends = picking.map { game.endsFor(state: state, tile: $0).map(\.intValue) } ?? []
        renderer.highlightEnds(ends)
        renderer.highlightHand(playable: playable, picking: picking)
    }

    /// A tap on your voxel hand, or near a lit end ring while picking.
    func tapBoard(_ point: CGPoint, reach: CGFloat) {
        if picking != nil {
            let hit = (0..<2).compactMap { end in renderer.endOnScreen(end).map { (end, $0) } }
                .min { hypot($0.1.x - point.x, $0.1.y - point.y) < hypot($1.1.x - point.x, $1.1.y - point.y) }
            if let hit, hypot(hit.1.x - point.x, hit.1.y - point.y) <= reach {
                playEnd(hit.0)
                return
            }
        }
        if let tile = renderer.handTileAt(point, reach: reach) {
            play(tile)
            return
        }
        if table.canEmote, let index = renderer.lineTileAt(point, reach: reach) {
            table.sendPoint(index)
        }
    }

    /// Deals the next round; against computers an interstitial may run first when one is ready.
    func nextRound() {
        guard lifetime.active, table.isHost, !dealing else { return }
        dealing = true
        let deal = { [weak self] in
            guard let self, self.lifetime.active else { return }
            _ = self.table.nextRound()
        }
        if table.isLocal { Ads.shared.afterGame(then: deal) } else { deal() }
    }

    func restart() {
        guard lifetime.active else { return }
        table.restart()
    }

    func stop() {
        guard lifetime.active else { return }
        lifetime.stop()
        table.onUpdate = nil
        queue.removeAll()
        picking = nil
        turnSeconds = 0
        roundSeconds = 0
        renderer.stop()
        table.leave()
        sounds.stopGameAudio()
    }
}

/// The game screen: the loading screen goes up first, the table is built under it, and the
/// loading screen fades out once its first frames are drawn (as perang kapal).
struct GapleView: View {
    let table: GapleTable
    let onExit: () -> Void
    @State private var mounted = false
    @State private var loading = true

    var body: some View {
        ZStack {
            if mounted { GapleBoardView(table: table, onExit: onExit, loading: loading, onDrawn: finishLoading) }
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

/// Rows of the round table: per seat, or per team with partners.
private struct ScoreRow {
    let seats: [Int]
    let pips: Int
    let points: Int
    let total: Int
}

private func scoreRows(_ state: GapleState) -> [ScoreRow] {
    let n = Int(state.players)
    let groups = state.partners ? [[0, 2], [1, 3]] : (0..<n).map { [$0] }
    func at(_ list: [KotlinInt], _ i: Int) -> Int { list.indices.contains(i) ? list[i].intValue : 0 }
    return groups.map { g in
        ScoreRow(
            seats: g,
            pips: g.reduce(0) { $0 + at(state.roundPips, $1) },
            points: at(state.roundPoints, g[0]),
            total: at(state.scores, g[0])
        )
    }
}

private struct GapleBoardView: View {
    @ObservedObject private var table: GapleTable
    @StateObject private var model: GapleGameModel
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

    init(table: GapleTable, onExit: @escaping () -> Void, loading: Bool, onDrawn: @escaping () -> Void) {
        self.table = table
        _model = StateObject(wrappedValue: GapleGameModel(table: table))
        self.onExit = onExit
        self.loading = loading
        self.onDrawn = onDrawn
    }

    private static let space = "gaple"

    var body: some View {
        GeometryReader { outer in
            board
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
    }

    private var state: GapleState { model.state }
    /// The draw rule is on and this table has face-down tiles (2–3 seats).
    private var drawing: Bool { state.options.draw && state.players < 4 }

    private var board: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                hud
                // Full-height centre taps (hand sits on the near rim); inset past side chrome.
                Color.clear
                    .contentShape(Rectangle())
                    .padding(.leading, 128 * s + 24 * s)
                    .padding(.trailing, 136 * s + 24 * s)
                    .padding(.leading, max(sideInsets.leading - 24 * s, 0))
                    .padding(.trailing, max(sideInsets.trailing - 24 * s, 0))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .onTapGesture(coordinateSpace: .named(Self.space)) { model.tapBoard($0, reach: 110 * s) }
                    .accessibilityElement()
                    .accessibilityLabel(Text("Board"))
                    .accessibilityAction(named: Text("Left end")) { model.playEnd(Int(GapleGame.shared.LEFT)) }
                    .accessibilityAction(named: Text("Right end")) { model.playEnd(Int(GapleGame.shared.RIGHT)) }
                BoardPoints(
                    points: table.points,
                    players: table.players,
                    nameOf: { seat in
                        seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
                    },
                    colorOf: { pawnColor(table.colorOf($0)) },
                    at: { model.renderer.lineTileOnScreen($0) },
                )
                notices
                if let next = model.cover {
                    PassCover(name: table.name(next), color: pawnColor(table.colorOf(next)), onContinue: model.continuePass)
                }
                if model.roundCard { roundCard }
                if model.settled && state.finished {
                    WinFinaleGate(clock: finale, entries: finaleEntries, banner: finaleBanner) { resultCard }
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
                RealityBoardHost(view: model.renderer.view)
                    .frame(width: model.viewFrame.width, height: model.viewFrame.height)
                    .offset(x: model.viewFrame.minX, y: model.viewFrame.minY)
                    .allowsHitTesting(false)
            }
            .finalePush(finale)
            .coordinateSpace(name: Self.space)
            .onAppear {
                model.renderer.whenDrawn(onDrawn)
                size = geo.size
            }
            .onChange(of: geo.size) { _, new in size = new }
        }
        .ignoresSafeArea()
        .background(Theme.backdropGradient)
        .gameMusic(.gaple)
        .onGameRemoval { model.stop() }
        .onChange(of: boxes) { _, _ in relayout() }
        .onChange(of: size) { _, _ in relayout() }
        .onChange(of: loading) { _, now in model.loading = now }
        .onChange(of: table.players.filter(\.bot).count) { _, _ in model.botsChanged() }
        .sheet(isPresented: $showRules) { GapleRulesSheet(partners: state.partners, drawing: drawing, match: state.options.match) }
    }

    /// The table fills the strip between the side columns. Your hand is voxels on the rim.
    private func relayout() {
        guard size.width > 0, let room = boxes["room"],
              let left = boxes["left"], left.width > 0,
              let right = boxes["right"], right.width > 0 else { return }
        let margin = 4 * s
        let x0 = left.maxX + margin
        let y0 = room.minY + margin
        let x1 = right.minX - margin
        let y1 = room.maxY
        guard x1 > x0, y1 > y0 else { return }
        model.layout(size: size, free: CGRect(x: x0, y: y0, width: x1 - x0, height: y1 - y0))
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
        if table.isHost && table.canEmote { confirmingLeave = true } else { exit() }
    }

    private func hudBox(_ key: String) -> some ViewModifier {
        GapleFrameReader(space: Self.space, frame: Binding(get: { boxes[key] ?? .zero }, set: { boxes[key] = $0 }))
    }

    /// "You" or a player's name.
    private func seatName(_ seat: Int) -> String {
        seat == table.you ? String(localized: "You", bundle: .app) : table.name(seat)
    }

    private func teamLetter(_ seat: Int) -> String { state.team(seat: Int32(seat)) == 0 ? "A" : "B" }

    private func seatOn(_ seat: Int) -> Bool {
        seat == Int(state.turn) && !state.roundOver && !state.finished
    }

    // MARK: HUD

    /// Left-column tiles for every seat count (2, 3 or 4), two a row like ular tangga / ludo.
    private var hud: some View {
        let count = Int(state.players)
        let rows = stride(from: 0, to: count, by: 2).map { Array($0..<min($0 + 2, count)) }
        return HStack(alignment: .top, spacing: 0) {
            VStack(alignment: .leading, spacing: 8 * s) {
                CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
                    .clearPunchHole(hole, .topLeading, already: 24 * s)
                // Under the back button, so the cover's corner camera reaches it too.
                // Beside the cover's camera the column is narrow: shrink, never wrap.
                Text("Gaple").font(Theme.font(18 * s, .black))
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .clearPunchHole(hole, .topLeading, already: 24 * s)
                if state.options.match {
                    Text(String(format: String(localized: "Round %1$lld · to %2$lld", bundle: .app), Int64(state.round), Int64(GapleGame.shared.MATCH)))
                        .font(Theme.font(12 * s, .bold))
                        .foregroundStyle(Theme.muted)
                        .lineLimit(1)
                }
                if drawing {
                    Text("\(Int(GapleGame.shared.asideCount(state: state))) face down")
                        .font(Theme.font(12 * s, .bold))
                        .foregroundStyle(Theme.muted)
                        .lineLimit(1)
                }
                pills
                VStack(spacing: 8 * s) {
                    ForEach(rows, id: \.self) { pair in
                        HStack(spacing: 8 * s) {
                            ForEach(pair, id: \.self) { seat in
                                playerTile(seat, on: seatOn(seat))
                            }
                            if pair.count == 1 { Spacer(minLength: 0) }
                        }
                    }
                }
                Spacer(minLength: 0)
            }
            .frame(width: 128 * s)
            .frame(maxHeight: .infinity)
            .modifier(hudBox("left"))
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 0) {
                HStack(spacing: 8 * s) {
                    SoundToggles()
                    CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
                }
                .zIndex(1)
                if table.canEmote { Spacer().frame(height: 8 * s) }
                EmoteHud(
                    canEmote: table.canEmote,
                    emotes: table.emotes,
                    playerName: seatName,
                    onSend: table.sendEmote,
                    s: s
                )
                .frame(maxWidth: .infinity, alignment: .trailing)
                Spacer(minLength: 0)
                HStack(spacing: 8 * s) {
                    // Only while it's your seat, even when the phone plays for you.
                    if seatOn(table.mySeat) {
                        Text("Your turn").font(Theme.font(13 * s, .bold))
                            .fixedSize()
                    }
                    TurnTimer(
                        seconds: model.myTurn ? model.turnSeconds : 0,
                        total: model.total,
                        auto: model.auto,
                        size: 40,
                        onResume: model.resumeManual
                    )
                }
                .padding(.top, 10 * s)
                .liftAbovePunchHole(hole, already: 14 * s)
            }
            .frame(width: 136 * s)
            .frame(maxHeight: .infinity)
            .modifier(hudBox("right"))
        }
        .modifier(hudBox("room"))
        .padding(.horizontal, 24 * s)
        .padding(.vertical, 14 * s)
        .gameHudSafePadding(tall: tall, scale: s, horizontal: 24 * s, vertical: 14 * s, geometry: sideInsets)
        .foregroundStyle(Theme.ink)
    }

    /// Status pills in the left column: whose turn it is and the last thing that happened.
    private var pills: some View {
        let turn: String? = if state.roundOver || state.finished {
            nil
        } else if model.picking != nil {
            String(localized: "Tap an end", bundle: .app)
        } else if model.myTurn {
            // "Your turn" itself sits by the countdown ring.
            state.mustPlay.map { String(localized: "Open with \(Int($0.a))|\(Int($0.b))", bundle: .app) }
        } else if Int(state.turn) == table.mySeat {
            // Your seat while the phone plays for you: the ring's label already says so.
            nil
        } else {
            String(localized: "\(table.name(Int(state.turn)))'s turn", bundle: .app)
        }
        let played: String? = state.lastSeat.flatMap { seat in
            state.lastTile.map { t in
                Int(seat.int32Value) == table.you
                    ? String(localized: "You play \(Int(t.left))|\(Int(t.right))", bundle: .app)
                    : String(localized: "\(table.name(Int(seat.int32Value))) plays \(Int(t.left))|\(Int(t.right))", bundle: .app)
            }
        }
        let draws = state.lastDraws.enumerated().filter { $0.element.intValue > 0 }
            .map { String(localized: "\(seatName($0.offset)) drew \($0.element.intValue)", bundle: .app) }
        let passes = draws + state.lastPasses.map { String(localized: "\(seatName($0.intValue)): Pass", bundle: .app) }
        let events = Array(([played].compactMap { $0 } + passes).suffix(2))
        return VStack(alignment: .leading, spacing: 4 * s) {
            ForEach(events.indices, id: \.self) { pill(events[$0], color: Theme.muted) }
            if let turn { pill(turn, color: Theme.ink) }
        }
    }

    private func pill(_ text: String, color: Color) -> some View {
        Text(text)
            .font(Theme.font(12 * s, .bold))
            .foregroundStyle(color)
            // Long names wrap to a second line instead of being clipped.
            .lineLimit(2)
            .truncationMode(.tail)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 12 * s)
            .padding(.vertical, 6 * s)
            .background(Theme.surface.opacity(0.9), in: RoundedRectangle(cornerRadius: 14 * s))
            .overlay(RoundedRectangle(cornerRadius: 14 * s).stroke(Theme.line, lineWidth: 1))
    }

    /// Seat tile for every seat count, two a row like ludo / ular tangga: avatar large, score in the corner.
    private func playerTile(_ seat: Int, on: Bool) -> some View {
        let count = state.handCounts.indices.contains(seat) ? state.handCounts[seat].intValue : 0
        let score = state.scores.indices.contains(seat) ? state.scores[seat].intValue : 0
        let tiles = String(localized: "\(count) tiles", bundle: .app)
        let team = state.partners ? " · \(teamLetter(seat))" : ""
        return PlayerSeat(
            name: seatName(seat),
            color: pawnColor(table.colorOf(seat)),
            avatar: table.players.avatar(of: seat),
            bot: table.botSeats.contains(seat),
            live: on,
            mark: "\(score)",
            detail: tiles + team,
            linkBars: table.canEmote ? (table.linkBySeat[seat] ?? 0) : nil,
            frameId: table.players.frame(of: seat)
        )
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
        .padding(.top, 16 * s)
        .allowsHitTesting(false)
    }

    // MARK: Cards

    private func cardFrame<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        ZStack {
            Color.black.opacity(0.28).ignoresSafeArea()
            VStack(spacing: 10 * s) { content() }
                .padding(20 * s)
                .frame(maxWidth: 520 * s)
                .clay(RoundedRectangle(cornerRadius: 20 * s))
                .padding(.horizontal, 24 * s)
                .foregroundStyle(Theme.ink)
                .accessibilityElement(children: .contain)
                .accessibilityAddTraits(.isModal)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .transition(.opacity)
    }

    private func scoreTable(_ rows: [ScoreRow]) -> some View {
        func cell(_ text: String, bold: Bool = false, color: Color = Theme.ink) -> some View {
            Text(verbatim: text)
                .font(Theme.font(13 * s, bold ? .black : .bold))
                .foregroundStyle(color)
                .frame(width: 52 * s, alignment: .trailing)
        }
        return VStack(spacing: 2 * s) {
            HStack(spacing: 6 * s) {
                Spacer(minLength: 0)
                cell(String(localized: "Pips", bundle: .app), color: Theme.muted)
                cell(String(localized: "Points", bundle: .app), color: Theme.muted)
                cell(String(localized: "Total", bundle: .app), color: Theme.muted)
            }
            .padding(.horizontal, 8 * s)
            ForEach(rows.indices, id: \.self) { i in
                let row = rows[i]
                let won = state.roundWinner.map { row.seats.contains($0.intValue) } ?? false
                let name = state.partners
                    ? String(localized: "Team \(teamLetter(row.seats[0]))", bundle: .app) + " · " + row.seats.map(seatName).joined(separator: " + ")
                    : seatName(row.seats[0])
                HStack(spacing: 6 * s) {
                    ForEach(row.seats, id: \.self) { Circle().fill(pawnColor(table.colorOf($0))).frame(width: 12 * s, height: 12 * s) }
                    Text(verbatim: name).font(Theme.font(13 * s, .bold)).lineLimit(1)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    cell("\(row.pips)")
                    cell(row.points > 0 ? "+\(row.points)" : "0")
                    cell("\(row.total)", bold: true)
                }
                .padding(.horizontal, 8 * s)
                .padding(.vertical, 5 * s)
                .background(won ? Theme.gold.opacity(0.28) : .clear, in: RoundedRectangle(cornerRadius: 10 * s))
                .accessibilityElement(children: .combine)
            }
        }
    }

    private var roundCard: some View {
        let winner = state.roundWinner?.intValue
        let title: String = if state.roundEnd == "gaple" {
            String(localized: "Gaple! Nobody can play", bundle: .app)
        } else if let winner, winner == table.you {
            String(localized: "Domino! You went out", bundle: .app)
        } else if let winner {
            String(localized: "Domino! \(table.name(winner)) went out", bundle: .app)
        } else {
            ""
        }
        return cardFrame {
            Text(title).font(Theme.font(20 * s, .black)).multilineTextAlignment(.center)
            scoreTable(scoreRows(state))
            if state.roundDoubled {
                Text("The last tile fit both ends, so the points are doubled.")
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
            }
            HStack(spacing: 12 * s) {
                if !model.dealing {
                    CountdownRing(seconds: model.roundSeconds, total: model.total, size: 40)
                }
                if !table.isHost {
                    Text("Waiting for the host").font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                } else if model.dealing {
                    // Ad (if any) then next deal — no second tap after the interstitial closes.
                    Text("Starting next round…").font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                } else {
                    Button(action: model.nextRound) { Text("Next round").frame(maxWidth: .infinity) }
                        .buttonStyle(PrimaryButtonStyle(height: 44))
                        .frame(width: 200 * s)
                }
            }
            // The card covers the HUD back button; leave without waiting for the next deal.
            Button(action: requestExit) { Text("Menu").frame(maxWidth: .infinity) }
                .buttonStyle(SecondaryButtonStyle(height: 44, tint: Theme.muted))
        }
    }

    private var finaleEntries: [FinaleEntry] {
        guard let winner = state.winner?.intValue else { return [] }
        let me = table.you
        return scoreRows(state)
            .sorted { a, b in
                let aw = a.seats.contains(winner), bw = b.seats.contains(winner)
                if aw != bw { return aw }
                return a.total > b.total
            }
            .map { row in
                FinaleEntry(
                    name: row.seats.map { table.name($0) }.joined(separator: " & "),
                    color: pawnColor(table.colorOf(row.seats[0])),
                    me: me >= 0 && row.seats.contains(me)
                )
            }
    }

    private var finaleBanner: String? {
        guard let winner = state.winner?.intValue, state.partners else { return nil }
        let me = table.you
        if me >= 0, state.team(seat: Int32(winner)) == state.team(seat: Int32(me)) {
            return String(localized: "Your team wins!", bundle: .app)
        }
        return String(localized: "Team \(teamLetter(winner)) wins", bundle: .app)
    }

    private var resultCard: some View {
        let meOpt = table.you >= 0 ? table.you : nil
        let winner = state.winner?.intValue
        let won: Bool = {
            guard let winner, let meOpt else { return false }
            if state.partners { return state.team(seat: Int32(winner)) == state.team(seat: Int32(meOpt)) }
            return winner == meOpt
        }()
        let soClose = ResultFeel.shared.gapleSoClose(state: state, mySeat: meOpt.map { KotlinInt(value: Int32($0)) })
        let title: String = if let winner, won, state.partners {
            String(localized: "Your team wins!", bundle: .app)
        } else if won {
            String(localized: "You win!", bundle: .app)
        } else if soClose {
            String(localized: "So close!", bundle: .app)
        } else if let winner, state.partners {
            String(localized: "Team \(teamLetter(winner)) wins", bundle: .app)
        } else if let winner {
            String(localized: "\(table.name(winner)) wins", bundle: .app)
        } else {
            String(localized: "Gaple", bundle: .app)
        }
        let reason: String? = if state.roundEnd == "gaple" {
            String(localized: "Gaple! Nobody can play", bundle: .app)
        } else if let winner, let meOpt, winner == meOpt {
            String(localized: "Domino! You went out", bundle: .app)
        } else if let winner {
            String(localized: "Domino! \(table.name(winner)) went out", bundle: .app)
        } else {
            nil
        }
        let focus = meOpt ?? winner
        let points = focus.map { Int(ResultFeel.shared.gapleScore(state: state, seat: Int32($0))) }
        let detail = [reason, points.map { String(format: String(localized: "%d points", bundle: .app), $0) }]
            .compactMap { $0 }.joined(separator: " · ")
        let note = GameRecords.finish(
            gameId: "gaple", mySeat: meOpt,
            place: meOpt.flatMap { ResultFeel.shared.gaplePlace(state: state, seat: Int32($0)).map { Int($0.intValue) } },
            score: meOpt.map { Int(ResultFeel.shared.gapleScore(state: state, seat: Int32($0))) },
            won: won
        )
        let n = state.scores.count
        let places: [Int] = if state.partners, let winner {
            Ranked.shared.placesForTeam(
                seats: Int32(n),
                winning: state.scores.indices.filter { state.team(seat: Int32($0)) == state.team(seat: Int32(winner)) }
                    .map { KotlinInt(int: Int32($0)) }
            ).map(\.intValue)
        } else {
            Ranked.shared.placesForWinner(seats: Int32(n), winner: Int32(winner ?? -1)).map(\.intValue)
        }
        return ResultPanel(title: title, won: won, detail: detail.isEmpty ? nil : detail, note: note, gameId: "gaple", mySeat: meOpt, online: table.canEmote, grantKey: "gaple", places: places) {
            scoreTable(scoreRows(state).sorted { $0.total > $1.total })
            if state.roundDoubled {
                Text("The last tile fit both ends, so the points are doubled.")
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
            }
        } buttons: {
            HStack(spacing: 10 * s) {
                Button(action: requestExit) { Text("Menu").frame(maxWidth: .infinity) }
                    .buttonStyle(SecondaryButtonStyle(height: 48, tint: Theme.muted))
                if table.isHost {
                    Button { ads.afterGame(then: model.restart) } label: { Text("Play again").frame(maxWidth: .infinity) }
                        .buttonStyle(PrimaryButtonStyle(height: 48))
                }
            }
        }
    }
}

private struct GapleFrameReader: ViewModifier {
    let space: String
    @Binding var frame: CGRect

    func body(content: Content) -> some View {
        content.onGeometryChange(for: CGRect.self) { $0.frame(in: .named(space)) } action: { frame = $0 }
    }
}

/// "How to play". Same lines as Android's rules sheet.
struct GapleRulesSheet: View {
    let partners: Bool
    let drawing: Bool
    var match = false
    @Environment(\.dismiss) private var dismiss

    private var lines: [LocalizedStringKey] {
        var list: [LocalizedStringKey] = [
            "A double-six set of 28 tiles. Everyone gets 7; with 2 or 3 players the rest stay face down.",
            "The game opens with balak enam [6|6], or the highest double if nobody holds it.",
        ]
        if match { list.append("After the first hand, the winner of the previous hand opens the next hand with any tile.") }
        list.append("A tile must match an open end. Tap one that fits only one end to play it; if it fits both, the matching ends light up — tap the one you want.")
        list.append(drawing
            ? "No tile fits? You draw from the face-down tiles until one fits, and pass only when none are left."
            : "No tile fits? You pass. There is no drawing.")
        list.append(match
            ? "A hand ends when someone empties their hand (domino) or nobody can play (gaple): then the lowest pips in hand wins that hand."
            : "The game ends when someone empties their hand (domino) or nobody can play (gaple): then the lowest pips in hand wins.")
        list.append(partners
            ? "The winning team scores both teams' leftover pips added together."
            : "The winner scores the pips left in the other hands.")
        list.append("If the last tile fits both ends, those points are doubled.")
        if match { list.append("Scores add up. The first to 250 wins.") }
        if partners { list.append("Partners: seats across play as a team and share one score.") }
        list.append("15 seconds a turn: when time runs out, one of your fitting tiles is played for you.")
        return list
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    ForEach(lines.indices, id: \.self) { i in
                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                            Circle().fill(Theme.accent).frame(width: 7, height: 7)
                            Text(lines[i]).font(Theme.font(16, .semibold)).foregroundStyle(Theme.ink)
                        }
                    }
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
}

