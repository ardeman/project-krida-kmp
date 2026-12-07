import RealityKit
import Shared
import SwiftUI

/// The real board, for the menu card.
struct BalokPreview: View {
    var onReady: () -> Void = {}
    @State private var image: UIImage?
    @State private var scene: BalokScene?
    @State private var shots = PreviewShotGate()
    @MainActor private static var cached: (size: CGSize, image: UIImage)?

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
        if let cached = Self.cached, cached.size == size, !PreviewShots.isBlank(cached.image) {
            image = cached.image
            onReady()
            return
        }
        let board = scene ?? BalokScene()
        var cells = Array(repeating: -1, count: Int(BalokGame.shared.CELLS))
        for cell in [9, 10, 11, 12] { cells[cell] = 0 }
        for cell in [19, 20, 27, 28] { cells[cell] = 1 }
        for cell in [34, 42, 43] { cells[cell] = 2 }
        board.show(cells)
        board.view.frame = CGRect(origin: .zero, size: size)
        scene = board
        let token = shots.bump()
        PreviewShots.capture(board.view, tries: 6, still: { shots.matches(token) }) { shot in
            Self.cached = (size, shot)
            image = shot
            onReady()
        }
    }
}

struct BalokView: View {
    let table: BalokTable
    let onExit: () -> Void
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall
    @Environment(\.punchHole) private var hole
    @State private var state: BalokState
    @State private var display: [Int]
    @State private var burst: BalokState?
    @State private var outSeat: Int?
    @State private var selected: Int?
    @State private var ghost: Set<Int> = []
    @State private var showRules = false
    @State private var auto = false
    @State private var seconds = 0
    @State private var scene = BalokScene()
    @State private var knownOut: [Bool]

    init(table: BalokTable, onExit: @escaping () -> Void) {
        self.table = table
        self.onExit = onExit
        _state = State(initialValue: table.latest)
        _display = State(initialValue: balokInts(table.latest.board))
        _knownOut = State(initialValue: balokBools(table.latest.out))
    }

    private var game: BalokGame { BalokGame.shared }
    private var myTurn: Bool {
        burst == nil && !state.finished && table.isLocal(Int(state.turn))
    }

    var body: some View {
        ZStack {
            Theme.backdropGradient.ignoresSafeArea()
            Group {
                if tall {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 10 * s) {
                            header
                            scoreRow
                            status
                            board.aspectRatio(1, contentMode: .fit)
                            tray(stacked: false)
                        }
                    }
                } else {
                    VStack(alignment: .leading, spacing: 8 * s) {
                        header
                        HStack(spacing: 12 * s) {
                            VStack(alignment: .leading, spacing: 8 * s) {
                                scoreColumn
                                Spacer(minLength: 0)
                                status
                            }
                            .frame(width: 168 * s)
                            board.aspectRatio(1, contentMode: .fit)
                            tray(stacked: true).frame(width: 168 * s)
                        }
                    }
                }
            }
            .gameHudSafePadding(tall: tall, scale: s, horizontal: 16 * s, vertical: 12 * s)
            if state.finished && burst == nil { result }
            if showRules { rules }
        }
        .coordinateSpace(name: "balok")
        .onPreferenceChange(BalokBoardFrameKey.self) { boardFrame = $0 }
        .onAppear { bind() }
        .onDisappear {
            table.leave()
            scene.destroy()
            Sounds.shared.stopGameAudio()
        }
        .onChange(of: display) { _, next in scene.show(next) }
        .task(id: burstToken) { await playBurst() }
        .task(id: outSeat) { await clearOut() }
        .task(id: botToken) { await stepBot() }
        .task(id: turnToken) { await turnTimer() }
    }

    private var burstToken: String {
        guard let burst else { return "" }
        return "\(burst.lastRows.map(\.intValue))-\(burst.lastCols.map(\.intValue))-\(Int(burst.turn))"
    }

    private var botToken: String { "\(Int(state.turn))-\(state.finished)-\(burst != nil)-\(balokInts(state.tray))" }
    private var turnToken: String { "\(myTurn)-\(Int(state.turn))-\(auto)" }

    private func bind() {
        scene.show(display)
        table.onUpdate = { update in
            let next = update.state
            let previous = knownOut
            let now = balokBools(next.out)
            let newly = now.indices.filter { now[$0] && !(previous.indices.contains($0) && previous[$0]) }
            knownOut = now
            if let seat = newly.last { outSeat = seat }
            if update.fresh && (!next.lastRows.isEmpty || !next.lastCols.isEmpty) {
                var pre = display
                if let seat = next.lastSeat?.intValue {
                    for cell in balokInts(next.lastCells) where pre.indices.contains(cell) {
                        pre[cell] = seat
                    }
                }
                display = pre
                burst = next
            } else {
                display = balokInts(next.board)
                burst = nil
            }
            state = next
            selected = nil
            ghost = []
        }
    }

    private func playBurst() async {
        guard let clearing = burst else { return }
        Sounds.shared.play(.hit)
        try? await Task.sleep(for: .milliseconds(520))
        guard !Task.isCancelled, burst != nil else { return }
        display = balokInts(clearing.board)
        burst = nil
    }

    private func clearOut() async {
        guard outSeat != nil else { return }
        try? await Task.sleep(for: .milliseconds(1600))
        outSeat = nil
    }

    private func stepBot() async {
        guard !state.finished, burst == nil, table.botSeats.contains(Int(state.turn)) else { return }
        try? await Task.sleep(for: .milliseconds(420))
        guard !Task.isCancelled, burst == nil else { return }
        table.stepBot()
    }

    private func turnTimer() async {
        guard myTurn else { seconds = 0; return }
        let total = Int(Krida.shared.PLAY_TURN_MS / 1000)
        if auto {
            seconds = 0
            try? await Task.sleep(for: .seconds(Double(Krida.shared.AUTO_PLAY_MS) / 1000))
        } else {
            seconds = total
            while seconds > 0 {
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled || !myTurn { return }
                seconds -= 1
            }
            auto = true
        }
        guard !Task.isCancelled, myTurn, auto else { return }
        if let move = game.timeoutMove(state: state, seat: state.turn, random: KotlinRandom.companion) {
            _ = table.place(seat: Int(state.turn), slot: Int(move.slot), row: Int(move.row), col: Int(move.col))
        }
    }

    private func tryPlace(slot: Int, row: Int, col: Int) {
        guard myTurn else { return }
        let move = BalokMove(slot: Int32(slot), row: Int32(row), col: Int32(col))
        guard game.validate(state: state, seat: state.turn, move: move) == nil else { return }
        auto = false
        Sounds.shared.play(.tap)
        _ = table.place(seat: Int(state.turn), slot: slot, row: row, col: col)
    }

    private func exit() {
        table.leave()
        scene.destroy()
        Sounds.shared.stopGameAudio()
        Ads.shared.afterGame(then: onExit)
    }

    private var header: some View {
        HStack(spacing: 8 * s) {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: exit)
                .clearPunchHole(hole, .topLeading, already: 16 * s)
            Text("Balok").font(Theme.font(20 * s, .black)).foregroundStyle(Theme.ink).lineLimit(1)
            Spacer(minLength: 0)
            SoundToggles()
            CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
        }
    }

    private var scoreRow: some View {
        HStack(spacing: 8 * s) {
            ForEach(balokInts(state.scores).indices, id: \.self) { seat in
                chip(seat).frame(maxWidth: .infinity)
            }
        }
    }

    private var scoreColumn: some View {
        VStack(spacing: 8 * s) {
            ForEach(balokInts(state.scores).indices, id: \.self) { chip($0) }
        }
    }

    private func chip(_ seat: Int) -> some View {
        let live = seat == Int(state.turn) && !state.finished
        let scores = balokInts(state.scores)
        let gone = balokBools(state.out).indices.contains(seat) && balokBools(state.out)[seat]
        return VStack(alignment: .leading, spacing: 0) {
            Text(seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat))
                .font(Theme.font(12 * s, .bold)).foregroundStyle(pawnColor(seat)).lineLimit(1)
            Text("\(scores.indices.contains(seat) ? scores[seat] : 0)")
                .font(Theme.font(16 * s, .black)).foregroundStyle(Theme.ink)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 10 * s)
        .padding(.vertical, 6 * s)
        .opacity(gone ? 0.45 : 1)
        .background(Theme.surface, in: RoundedRectangle(cornerRadius: 14 * s))
        .overlay(RoundedRectangle(cornerRadius: 14 * s).stroke(live ? Color(hex: 0xF0B429) : Theme.line, lineWidth: live ? 2 : 1.5))
    }

    private var status: some View {
        let text: String = {
            if burst != nil { return String(localized: "Line!", bundle: .app) }
            if let outSeat {
                if outSeat == table.mySeat { return String(localized: "No piece fits, you are out.", bundle: .app) }
                return String(format: String(localized: "No piece fits, %@ is out.", bundle: .app), table.name(outSeat))
            }
            if myTurn { return String(localized: "Your turn · place a block", bundle: .app) }
            if state.finished { return "" }
            return String(format: String(localized: "%@'s turn", bundle: .app), table.name(Int(state.turn)))
        }()
        return HStack(spacing: 8 * s) {
            if myTurn {
                TurnTimer(seconds: seconds, total: Int(Krida.shared.PLAY_TURN_MS / 1000), auto: auto) { auto = false }
            }
            if !text.isEmpty {
                Text(text).font(Theme.font(14 * s, .bold)).foregroundStyle(burst != nil ? Color(hex: 0xF0B429) : Theme.ink).lineLimit(2)
            }
        }
    }

    private var board: some View {
        GeometryReader { geo in
            let step = geo.size.width / CGFloat(BalokGame.shared.SIZE)
            ZStack(alignment: .topLeading) {
                BalokStage(view: scene.view)
                ForEach(Array(ghost), id: \.self) { cell in
                    let row = cell / Int(game.SIZE)
                    let col = cell % Int(game.SIZE)
                    Rectangle().fill(pawnColor(Int(state.turn)).opacity(0.55))
                        .frame(width: step, height: step)
                        .offset(x: step * CGFloat(col), y: step * CGFloat(row))
                }
                if let burst { burstOverlay(burst, step: step, width: geo.size.width, height: geo.size.height) }
            }
            .contentShape(Rectangle())
            .gesture(boardTap(step: step))
            .preference(key: BalokBoardFrameKey.self, value: geo.frame(in: .named("balok")))
        }
    }

    private func boardTap(step: CGFloat) -> some Gesture {
        SpatialTapGesture().onEnded { value in
            guard let slot = selected, step > 0 else { return }
            let col = Int(value.location.x / step)
            let row = Int(value.location.y / step)
            tryPlace(slot: slot, row: row, col: col)
        }
    }

    private func burstOverlay(_ burst: BalokState, step: CGFloat, width: CGFloat, height: CGFloat) -> some View {
        let rows = balokInts(burst.lastRows)
        let cols = balokInts(burst.lastCols)
        return ZStack(alignment: .topLeading) {
            ForEach(rows, id: \.self) { row in
                Rectangle().fill(Color(hex: 0xF0B429).opacity(0.72))
                    .frame(width: width, height: step)
                    .offset(y: step * CGFloat(row))
                Text("+\(Int(game.LINE))").font(Theme.font(16 * s, .black)).foregroundStyle(.white)
                    .offset(x: step * CGFloat(Int(game.SIZE) / 2), y: step * CGFloat(row))
            }
            ForEach(cols, id: \.self) { col in
                Rectangle().fill(Color(hex: 0xF0B429).opacity(0.72))
                    .frame(width: step, height: height)
                    .offset(x: step * CGFloat(col))
                Text("+\(Int(game.LINE))").font(Theme.font(16 * s, .black)).foregroundStyle(.white)
                    .offset(x: step * CGFloat(col), y: step * CGFloat(Int(game.SIZE) / 2))
            }
        }
        .allowsHitTesting(false)
    }

    private func tray(stacked: Bool) -> some View {
        let slots = balokInts(state.tray)
        let row = HStack(spacing: 10 * s) { pieces(slots) }
        let column = VStack(spacing: 10 * s) { pieces(slots) }
        return Group { if stacked { column } else { row.frame(maxWidth: .infinity) } }
    }

    @ViewBuilder private func pieces(_ slots: [Int]) -> some View {
        ForEach(slots.indices, id: \.self) { slot in
            pieceSlot(slots[slot], slot: slot)
        }
    }

    private func pieceSlot(_ piece: Int, slot: Int) -> some View {
        let on = selected == slot
        return ZStack {
            if piece >= 0 { woodPiece(piece) }
        }
        .frame(width: 108 * s, height: 72 * s)
        .background(Color(hex: 0x6B3F24), in: RoundedRectangle(cornerRadius: 12 * s))
        .overlay(RoundedRectangle(cornerRadius: 12 * s).stroke(on ? Theme.accent : Color(hex: 0x8F552A), lineWidth: on ? 2 : 1.5))
        .gesture(pieceDrag(slot: slot, enabled: myTurn && piece >= 0))
        .onTapGesture { if myTurn && piece >= 0 { selected = slot } }
        .accessibilityLabel(Text("Place a block"))
    }

    private func pieceDrag(slot: Int, enabled: Bool) -> some Gesture {
        DragGesture(minimumDistance: 8, coordinateSpace: .named("balok"))
            .onChanged { value in
                guard enabled else { return }
                selected = slot
                ghost = ghostCells(slot: slot, at: value.location)
            }
            .onEnded { value in
                guard enabled else { return }
                let cells = ghostCells(slot: slot, at: value.location)
                ghost = []
                if let cell = cells.min() {
                    let size = Int(game.SIZE)
                    tryPlace(slot: slot, row: cell / size, col: cell % size)
                }
            }
    }

    /// Board frame is the drag space only when the finger is over the board. The tray sits
    /// outside it, so a drop uses the board's geometry reader via a global frame stored on drag.
    @State private var boardFrame: CGRect = .zero

    private func ghostCells(slot: Int, at: CGPoint) -> Set<Int> {
        let frame = boardFrame
        guard frame.width > 1 else { return [] }
        let step = frame.width / CGFloat(game.SIZE)
        let col = Int((at.x - frame.minX) / step)
        let row = Int((at.y - frame.minY) / step)
        guard let piece = balokInts(state.tray).indices.contains(slot) ? balokInts(state.tray)[slot] : nil else { return [] }
        guard let cells = game.placed(piece: Int32(piece), row: Int32(row), col: Int32(col))?.map(\.intValue) else { return [] }
        let board = balokInts(state.board)
        guard cells.allSatisfy({ board.indices.contains($0) && board[$0] < 0 }) else { return [] }
        return Set(cells)
    }

    private func woodPiece(_ piece: Int) -> some View {
        let cells = balokPiece(piece)
        let rows = (cells.map(\.0).max() ?? 0) + 1
        let cols = (cells.map(\.1).max() ?? 0) + 1
        let unit = 14 * s
        return VStack(spacing: 0) {
            ForEach(0..<rows, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(0..<cols, id: \.self) { col in
                        RoundedRectangle(cornerRadius: 2)
                            .fill(cells.contains(where: { $0.0 == row && $0.1 == col }) ? Color(hex: 0xC4925A) : .clear)
                            .frame(width: unit - 2, height: unit - 2)
                            .padding(1)
                    }
                }
            }
        }
    }

    private var result: some View {
        let scores = balokInts(state.scores)
        let winner = state.winner?.intValue
        let ranking = scores.indices.sorted { a, b in
            if scores[a] != scores[b] { return scores[a] > scores[b] }
            return a == winner && b != winner
        }
        let you = table.mySeat
        let title: String = {
            if let you, winner == you { return String(localized: "You win!", bundle: .app) }
            if let winner { return String(format: String(localized: "%@ wins!", bundle: .app), table.name(winner)) }
            return "Balok"
        }()
        return ZStack {
            Color.black.opacity(0.28).ignoresSafeArea()
            VStack(spacing: 12 * s) {
                Text(title).font(Theme.font(22 * s, .black)).foregroundStyle(Theme.ink)
                Text("Biggest score wins.").font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                ForEach(Array(ranking.enumerated()), id: \.offset) { index, seat in
                    HStack(spacing: 10 * s) {
                        Text("\(index + 1). \(seat == you ? String(localized: "You", bundle: .app) : table.name(seat))")
                            .font(Theme.font(16 * s, .bold)).foregroundStyle(Theme.ink)
                        Spacer(minLength: 0)
                        Text("\(scores[seat])").font(Theme.font(16 * s, .black)).foregroundStyle(Theme.ink)
                    }
                }
                HStack(spacing: 10 * s) {
                    Button("Menu", action: exit).buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    if table.canRestart {
                        Button("Play again") {
                            Ads.shared.afterGame { table.restart() }
                        }
                        .buttonStyle(PrimaryButtonStyle())
                    }
                }
            }
            .padding(24 * s)
            .frame(maxWidth: 480 * s)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
            .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(Theme.line, lineWidth: 1.5))
            .padding(.horizontal, 28 * s)
        }
    }

    private var rules: some View {
        ZStack {
            Color.black.opacity(0.4).ignoresSafeArea()
            VStack(alignment: .leading, spacing: 10 * s) {
                HStack {
                    Text("How to play").font(Theme.font(20 * s, .black)).foregroundStyle(Theme.ink)
                    Spacer()
                    CircleIconButton(systemImage: "xmark", label: "Close", action: { showRules = false })
                }
                Text("Place one piece from the tray onto empty cells. Pieces do not rotate.")
                Text("A full row or column clears. You score 1 for each block and 8 for each line.")
                Text("If none of your pieces fit, you are out. The biggest score wins. A tie goes to the last player still in.")
            }
            .font(Theme.font(16 * s, .semibold))
            .foregroundStyle(Theme.ink)
            .padding(20 * s)
            .frame(maxWidth: 520 * s)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
            .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(Theme.line, lineWidth: 1.5))
            .padding(24 * s)
        }
    }
}

private struct BalokBoardFrameKey: PreferenceKey {
    static var defaultValue: CGRect = .zero
    static func reduce(value: inout CGRect, nextValue: () -> CGRect) { value = nextValue() }
}

private struct BalokStage: UIViewRepresentable {
    let view: ARView
    func makeUIView(context: Context) -> ARView { view }
    func updateUIView(_ uiView: ARView, context: Context) {}
}

func balokInts(_ values: [KotlinInt]) -> [Int] { values.map(\.intValue) }

func balokBools(_ values: [KotlinBoolean]) -> [Bool] { values.map(\.boolValue) }

func balokPiece(_ id: Int) -> [(Int, Int)] {
    let pieces = BalokGame.shared.pieces
    guard id >= 0, id < pieces.count else { return [] }
    let size = Int(BalokGame.shared.SIZE)
    return pieces[id].map(\.intValue).map { ($0 / size, $0 % size) }
}
