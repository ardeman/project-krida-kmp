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
        if let saved = PreviewStore.picture("balok", size) {
            image = saved.0
            onReady()
            return
        }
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
        board.focus(cells: [9, 10, 11, 12, 19, 20, 27, 28, 34, 42, 43], size: size)
        scene = board
        let token = shots.bump()
        PreviewShots.capture(board.view, tries: 8, still: { shots.matches(token) }) { shot in
            PreviewStore.keep("balok", size, shot, frame: CGRect(origin: .zero, size: size))
            Self.cached = (size, shot)
            image = shot
            onReady()
        }
    }
}

struct BalokView: View {
    @ObservedObject var table: BalokTable
    let onExit: () -> Void
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall
    @Environment(\.punchHole) private var hole
    /// Safe area of the stage. Same source the other boards use for the island side.
    @State private var sideInsets = EdgeInsets()
    @State private var state: BalokState
    @State private var display: [Int]
    @State private var burst: BalokState?
    /// When the current shatter started, so the shards share one clock.
    @State private var burstStart = Date()
    @State private var outSeat: Int?
    @State private var selected: Int?
    @State private var ghost: Set<Int> = []
    /// Piece being dragged, and the finger in the "balok" space. Nil when the finger is still.
    @State private var dragSlot: Int?
    @State private var dragPoint: CGPoint?
    /// Last legal placement under the finger. Release uses this, because the end point can jump.
    @State private var pendingRow: Int?
    @State private var pendingCol: Int?
    @State private var showRules = false
    @State private var finale = FinaleClock()
    @State private var auto = false
    @State private var seconds = 0
    /// Built after the loading screen has painted. Nil until then.
    @State private var scene: BalokScene?
    @State private var loading = true
    @State private var knownOut: [Bool]
    /// Portrait tray width, so a wide window can grow the three pieces. 0 until laid out.
    @State private var contentWidth: CGFloat = 0

    init(table: BalokTable, onExit: @escaping () -> Void) {
        self.table = table
        self.onExit = onExit
        _state = State(initialValue: table.latest)
        _display = State(initialValue: balokInts(table.latest.board))
        _knownOut = State(initialValue: balokBools(table.latest.out))
    }

    private var game: BalokGame { BalokGame.shared }

    /// Portrait tray slot. A phone stays 108×72; a wide window grows the three pieces.
    private var portraitSlot: CGSize {
        guard contentWidth > 1 else { return CGSize(width: 108 * s, height: 72 * s) }
        let raw = (contentWidth - 20 * s) / 3
        let slotW = raw < 120 * s ? 108 * s : min(raw, 180 * s)
        let slotH = slotW <= 108 * s + 0.5 ? 72 * s : min(slotW * 72 / 108, 120 * s)
        return CGSize(width: slotW, height: slotH)
    }
    private var myTurn: Bool {
        burst == nil && !state.finished && !state.opening && !diceCoverUp && table.isLocal(Int(state.turn))
    }

    var body: some View {
        ZStack {
            if scene != nil {
                GeometryReader { outer in
                    screen
                        .onAppear {
                            sideInsets = outer.safeAreaInsets
                            scene?.whenDrawn { finishLoading() }
                        }
                        .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
                }
            }
            if loading { LoadingScreen().transition(.opacity) }
        }
        .task {
            // Let the loading screen reach the screen, then build the board under it.
            try? await Task.sleep(for: .milliseconds(50))
            guard !Task.isCancelled else { return }
            let board = BalokScene()
            board.colors = table.colors
            board.piecesBySeat = table.players.balokPiecesList()
            scene = board
            try? await Task.sleep(for: .seconds(4))
            finishLoading()
        }
    }

    private func finishLoading() {
        guard loading else { return }
        withAnimation(.easeOut(duration: 0.25)) { loading = false }
        if ProcessInfo.processInfo.arguments.contains("-demoBalokShatter") {
            Task { await playDemoShatter() }
        }
    }

    /// Simulator / screenshot helper: show a filled cross, then the 3D shatter. Not for real play.
    private func playDemoShatter() async {
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled, let scene else { return }
        let next = game.demoLineClear()
        let size = Int(game.SIZE)
        var filled = balokInts(next.board)
        let seat = next.lastSeat?.intValue ?? 0
        for row in balokInts(next.lastRows) {
            for col in 0..<size { filled[row * size + col] = seat }
        }
        for col in balokInts(next.lastCols) {
            for row in 0..<size { filled[row * size + col] = seat }
        }
        state = next
        display = filled
        scene.show(filled)
        try? await Task.sleep(for: .milliseconds(550))
        guard !Task.isCancelled else { return }
        var holes = filled
        for row in balokInts(next.lastRows) {
            for col in 0..<size { holes[row * size + col] = -1 }
        }
        for col in balokInts(next.lastCols) {
            for row in 0..<size { holes[row * size + col] = -1 }
        }
        display = holes
        burstStart = Date()
        // `playBurst` owns shatter + cleanup once `burst` is set.
        burst = next
    }

    private var screen: some View {
        ZStack {
            Theme.backdropGradient.ignoresSafeArea()
            Group {
                if tall {
                    // The board takes the height left, so the tray stays on screen when the
                    // window is only a little taller than wide (Duo cover); a phone is
                    // width-bound and sees no change.
                    VStack(alignment: .leading, spacing: 10 * s) {
                        header
                            .clearTopCamera(hole, already: 24 * s)
                        playerSeats
                            .clearTopCamera(hole, already: 24 * s)
                        statusLine(timer: false)
                        board.aspectRatio(1, contentMode: .fit)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                        tray(stacked: false, piece: portraitSlot)
                    }
                    .background {
                        GeometryReader { geo in
                            Color.clear.preference(key: BalokContentWidth.self, value: geo.size.width)
                        }
                    }
                    .onPreferenceChange(BalokContentWidth.self) { contentWidth = $0 }
                } else {
                    VStack(alignment: .leading, spacing: 8 * s) {
                        header
                        GeometryReader { geo in
                            let gap = 12 * s
                            let phoneSide = 168 * s
                            let boardAtPhoneSide = min(geo.size.height, geo.size.width - phoneSide * 2 - gap * 2)
                            let grown = boardAtPhoneSide >= 400 * s
                            let side = grown
                                ? min(240 * s, phoneSide + max(0, geo.size.width - boardAtPhoneSide - phoneSide * 2 - gap * 2) / 2)
                                : phoneSide
                            let boardSide = max(0, min(geo.size.height, geo.size.width - side * 2 - gap * 2))
                            let slotH = grown ? min(180 * s, max(72 * s, (boardSide - 20 * s) / 3)) : 72 * s
                            let slotW = grown ? max(108 * s, side - 12 * s) : 108 * s
                            HStack(alignment: .center, spacing: gap) {
                                VStack(alignment: .leading, spacing: 8 * s) {
                                    // Duo cover: the corner camera reaches below the header
                                    // (screen padding, back button, spacing above this column).
                                    scoreColumn
                                        .dropBelowPunchHole(hole, already: (14 + 44 + 8) * s)
                                        .frame(maxWidth: .infinity, maxHeight: grown ? .infinity : nil, alignment: grown ? .center : .top)
                                    if !grown { Spacer(minLength: 0) }
                                    statusLine(timer: true)
                                }
                                .frame(width: side, height: boardSide, alignment: .top)
                                board.frame(width: boardSide, height: boardSide)
                                tray(stacked: true, piece: CGSize(width: slotW, height: slotH))
                                    .frame(width: side, height: boardSide)
                            }
                            .frame(width: geo.size.width, height: geo.size.height, alignment: grown ? .center : .leading)
                        }
                    }
                }
            }
            .padding(.horizontal, 24 * s)
            .padding(.vertical, 14 * s)
            .gameHudSafePadding(tall: tall, scale: s, horizontal: 24 * s, vertical: 14 * s, geometry: sideInsets)
            .finalePush(finale)
            if let dragPoint, let dragSlot {
                let piece = balokInts(state.tray).indices.contains(dragSlot) ? balokInts(state.tray)[dragSlot] : -1
                let step = boardFrame.width / CGFloat(game.SIZE)
                BalokDragLift(point: dragPoint, piece: piece, cell: step > 1 ? step : 14 * s)
                    .allowsHitTesting(false)
            }
            if !ProcessInfo.processInfo.arguments.contains("-demoBalokShatter") {
                DiceOffGate(opening: state.opening, rounds: state.openingRolls, onVisible: { diceCoverUp = $0 }) { waiting in
                    let seat = Int(state.turn)
                    let rolls = state.openingRolls
                    let thrown = diceOffLastThrow(rolls)?.seat
                    let nameOf: (Int) -> String = { s in
                        s == table.mySeat ? String(localized: "You", bundle: .app) : table.name(s)
                    }
                    DiceOffCover(
                        face: diceOffFace(rolls),
                        tie: rolls.count > 1,
                        yours: table.isLocal(seat),
                        name: nameOf(seat),
                        enabled: burst == nil,
                        onThrow: { _ = table.place(seat: seat, slot: 0, row: 0, col: 0) },
                        rolledName: thrown.map(nameOf) ?? "",
                        waiting: waiting,
                        spin: diceOffSpin(rolls)
                    )
                }
            }
            if state.finished && burst == nil {
                WinFinaleGate(clock: finale, entries: finaleEntries, insidePush: false) { result }
            }
            if showRules { rules }
        }
        .onAppear { bind() }
        .gameMusic(.balok)
        .onGameRemoval {
            table.leave()
            scene?.destroy()
            Sounds.shared.stopGameAudio()
        }
        .onChange(of: display) { _, next in scene?.show(next) }
        .onChange(of: table.players.count) { _, _ in
            scene?.piecesBySeat = table.players.balokPiecesList()
            scene?.show(display)
        }
        .task(id: burstToken) { await playBurst() }
        .task(id: outSeat) { await clearOut() }
        .task(id: botToken) { await stepBot() }
        .task(id: turnToken) { await turnTimer() }
        .task(id: "\(myTurn)-\(Int(state.turn))") { await sayYourTurn() }
        .task(id: "\(state.finished)-\(burst == nil)") { await sayResult() }
    }

    /// After the shatter, with room for a clear call that is still finishing.
    private func sayYourTurn() async {
        guard myTurn else { return }
        try? await Task.sleep(for: .milliseconds(1200))
        guard !Task.isCancelled else { return }
        Sounds.shared.say(.yourTurn)
    }

    private func sayResult() async {
        guard state.finished, burst == nil, let winner = state.winner?.intValue else { return }
        let won = table.isLocal(winner)
        Sounds.shared.play(won ? .win : .lose)
        try? await Task.sleep(for: .milliseconds(400))
        guard !Task.isCancelled else { return }
        Sounds.shared.say(won ? .win : .lose)
    }

    private var burstToken: String {
        guard let burst else { return "" }
        return "\(burst.lastRows.map(\.intValue))-\(burst.lastCols.map(\.intValue))-\(Int(burst.turn))"
    }

    @State private var diceCoverUp = false
    private var botToken: String {
        "\(loading)-\(Int(state.turn))-\(state.finished)-\(burst != nil)-\(diceCoverUp)-\(state.opening)-\(balokInts(state.tray))"
    }
    // The tray changes on every placement, so a player who goes again gets a fresh timer.
    private var turnToken: String { "\(loading)-\(myTurn)-\(Int(state.turn))-\(auto)-\(balokInts(state.tray))" }

    private func bind() {
        scene?.show(display)
        table.onUpdate = { update in
            // Demo launch owns the board; ignore the live table so dice-off cannot clobber it.
            if ProcessInfo.processInfo.arguments.contains("-demoBalokShatter") { return }
            let next = update.state
            let previous = knownOut
            let now = balokBools(next.out)
            let newly = now.indices.filter { now[$0] && !(previous.indices.contains($0) && previous[$0]) }
            knownOut = now
            if let seat = newly.last { outSeat = seat }
            if update.fresh && !next.opening && !next.lastCells.isEmpty { Sounds.shared.play(.place) }
            if update.fresh && (!next.lastRows.isEmpty || !next.lastCols.isEmpty) {
                var pre = display
                if let seat = next.lastSeat?.intValue {
                    for cell in balokInts(next.lastCells) where pre.indices.contains(cell) {
                        pre[cell] = seat
                    }
                }
                // The shards stand in for these blocks, so the board shows the holes underneath.
                let size = Int(game.SIZE)
                for row in balokInts(next.lastRows) {
                    for col in 0..<size {
                        let cell = row * size + col
                        if pre.indices.contains(cell) { pre[cell] = -1 }
                    }
                }
                for col in balokInts(next.lastCols) {
                    for row in 0..<size {
                        let cell = row * size + col
                        if pre.indices.contains(cell) { pre[cell] = -1 }
                    }
                }
                display = pre
                burstStart = Date()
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
        guard let clearing = burst else {
            scene?.stopShatter()
            return
        }
        Sounds.shared.play(.shatter)
        Haptics.medium()
        Sounds.shared.say(clearing.lastRows.count + clearing.lastCols.count > 1 ? .combo : .lineClear)
        let seat = clearing.lastSeat?.intValue ?? Int(clearing.turn)
        // Missions count this player's own lines only.
        if seat == table.mySeat {
            ProgressStore.shared.clearedLines(Int32(clearing.lastRows.count + clearing.lastCols.count))
        }
        scene?.playShatter(
            rows: balokInts(clearing.lastRows),
            cols: balokInts(clearing.lastCols),
            seatColor: table.colorOf(seat),
            piecesId: table.players.balokPieces(of: seat)
        )
        let ms = Int(BalokShatter.companion.DURATION * 1000)
        try? await Task.sleep(for: .milliseconds(ms))
        guard !Task.isCancelled, burst != nil else { return }
        scene?.stopShatter()
        display = balokInts(clearing.board)
        burst = nil
    }

    private func clearOut() async {
        guard outSeat != nil else { return }
        Sounds.shared.play(.out)
        Sounds.shared.say(.noRoom)
        try? await Task.sleep(for: .milliseconds(1600))
        outSeat = nil
    }

    private func stepBot() async {
        if ProcessInfo.processInfo.arguments.contains("-demoBalokShatter") { return }
        guard !loading, !state.finished, burst == nil, table.botSeats.contains(Int(state.turn)) else { return }
        if diceCoverUp && !state.opening { return }
        try? await Task.sleep(for: .milliseconds(state.opening ? 1500 : 1200))
        guard !Task.isCancelled, burst == nil, !(diceCoverUp && !state.opening) else { return }
        table.stepBot()
    }

    private func turnTimer() async {
        guard !loading, myTurn else { seconds = 0; return }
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
        _ = table.place(seat: Int(state.turn), slot: slot, row: row, col: col)
    }

    private func exit() {
        table.leave()
        scene?.destroy()
        Sounds.shared.stopGameAudio()
        Ads.shared.afterGame(then: onExit)
    }

    private var header: some View {
        HStack {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: exit)
                .clearPunchHole(hole, .topLeading, already: 24 * s)
            Text("Balok").font(Theme.font(20 * s, .black)).foregroundStyle(Theme.ink).lineLimit(1)
                .padding(.leading, 12 * s)
            Spacer(minLength: 0)
            HStack(spacing: 8 * s) {
                SoundToggles()
                CircleIconButton(systemImage: "questionmark", label: "How to play") { showRules = true }
            }
        }
        // Settings menu is an overlay; without this the seat row paints over it (timer on the music row).
        .zIndex(1)
    }

    /// Portrait: two tiles a row under the header, the timer under each person. Same as Ludo.
    private var playerSeats: some View {
        let seats = Array(balokInts(state.scores).indices)
        let rows = stride(from: 0, to: seats.count, by: 2).map { Array(seats[$0..<min($0 + 2, seats.count)]) }
        return VStack(spacing: 8 * s) {
            ForEach(rows, id: \.self) { pair in
                HStack(alignment: .top, spacing: 8 * s) {
                    ForEach(pair, id: \.self) { seat in
                        VStack(spacing: 6 * s) {
                            seatTile(seat)
                            ZStack {
                                Color.clear.frame(width: 36 * s, height: 36 * s)
                                if table.isLocal(seat) {
                                    let onSeat = seat == Int(state.turn) && myTurn
                                    TurnTimer(
                                        seconds: auto || !onSeat ? 0 : seconds,
                                        total: Int(Krida.shared.PLAY_TURN_MS / 1000),
                                        auto: auto,
                                        size: 36,
                                        onResume: { auto = false }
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
    }

    private func seatTile(_ seat: Int) -> some View {
        let scores = balokInts(state.scores)
        let gone = balokBools(state.out).indices.contains(seat) && balokBools(state.out)[seat]
        let name = seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
        return PlayerSeat(
            name: name,
            color: pawnColor(table.colorOf(seat)),
            avatar: table.players.avatar(of: seat),
            bot: table.botSeats.contains(seat),
            live: seat == Int(state.turn) && !state.finished,
            mark: "\(scores.indices.contains(seat) ? scores[seat] : 0)",
            linkBars: table.linked ? (table.linkBySeat[seat] ?? 0) : nil,
            dimmed: gone,
            frameId: table.players.frame(of: seat)
        )
    }

    private var scoreColumn: some View {
        VStack(spacing: 8 * s) {
            ForEach(balokInts(state.scores).indices, id: \.self) { chip($0) }
        }
    }

    private func chip(_ seat: Int) -> some View { seatTile(seat) }

    private func statusLine(timer: Bool) -> some View {
        let text: String = {
            if let away = table.waiting { return away.text }
            if let notice = table.notice { return notice }
            if burst != nil { return String(localized: "Line!", bundle: .app) }
            if let outSeat {
                if outSeat == table.mySeat { return String(localized: "No piece fits, you are out.", bundle: .app) }
                return String(format: String(localized: "No piece fits, %@ is out.", bundle: .app), table.name(outSeat))
            }
            if myTurn { return String(localized: "Your turn · place a block", bundle: .app) }
            if state.finished { return "" }
            let seat = Int(state.turn)
            let who = seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
            // The dice card covers the opening and says whose throw it is once the die has landed.
            if state.opening || diceCoverUp { return "" }
            return String(format: String(localized: "%@'s turn", bundle: .app), who)
        }()
        return HStack(spacing: 8 * s) {
            if timer && (myTurn || auto) {
                TurnTimer(seconds: auto || !myTurn ? 0 : seconds, total: Int(Krida.shared.PLAY_TURN_MS / 1000), auto: auto) { auto = false }
            }
            if !text.isEmpty {
                Text(text).font(Theme.font(14 * s, .bold)).foregroundStyle(burst != nil ? Color(hex: 0xF0B429) : Theme.ink).lineLimit(2)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 40 * s, alignment: .leading)
    }

    private var board: some View {
        GeometryReader { geo in
            let step = geo.size.width / CGFloat(BalokGame.shared.SIZE)
            ZStack(alignment: .topLeading) {
                if let scene { BalokStage(view: scene.view) }
                ForEach(Array(ghost), id: \.self) { cell in
                    let row = cell / Int(game.SIZE)
                    let col = cell % Int(game.SIZE)
                    Rectangle().fill(pawnColor(table.colorOf(Int(state.turn))).opacity(0.55))
                        .frame(width: step, height: step)
                        .offset(x: step * CGFloat(col), y: step * CGFloat(row))
                }
                if let burst { burstOverlay(burst, step: step, width: geo.size.width, height: geo.size.height) }
                BoardPoints(
                    points: table.points,
                    players: table.players,
                    nameOf: { seat in
                        seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
                    },
                    colorOf: { pawnColor(table.colorOf($0)) },
                    at: { spot in
                        let size = Int(game.SIZE)
                        guard step > 0, (0..<(size * size)).contains(spot) else { return nil }
                        return CGPoint(x: (CGFloat(spot % size) + 0.5) * step, y: (CGFloat(spot / size) + 0.5) * step)
                    },
                )
            }
            .contentShape(Rectangle())
            .gesture(boardTap(step: step))
        }
        .background {
            BalokWindowFrame { boardFrame = $0 }
        }
    }

    private func boardTap(step: CGFloat) -> some Gesture {
        SpatialTapGesture().onEnded { value in
            guard step > 0 else { return }
            let col = Int(value.location.x / step)
            let row = Int(value.location.y / step)
            if myTurn, let slot = selected {
                tryPlace(slot: slot, row: row, col: col)
                return
            }
            let size = Int(game.SIZE)
            guard table.linked, (0..<size).contains(row), (0..<size).contains(col) else { return }
            table.sendPoint(row * size + col)
        }
    }

    /// Gold line flash and floating +8. The cubes themselves shatter in RealityKit.
    private func burstOverlay(_ burst: BalokState, step: CGFloat, width: CGFloat, height: CGFloat) -> some View {
        let rows = balokInts(burst.lastRows)
        let cols = balokInts(burst.lastCols)
        let size = Int(game.SIZE)
        let seat = burst.lastSeat?.intValue ?? Int(burst.turn)
        let color = pawnColor(table.colorOf(seat))
        let started = burstStart
        let duration = Double(BalokShatter.companion.DURATION)
        return TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { context in
            let t = min(1, context.date.timeIntervalSince(started) / duration)
            let fly = max(0, min(1, (t - 0.12) / 0.88))
            let travel = fly * fly
            let fade = t < 0.62 ? 1 : (1 - t) / 0.38
            ZStack(alignment: .topLeading) {
                ForEach(rows, id: \.self) { row in
                    Rectangle().fill(Color(hex: 0xF0B429))
                        .frame(width: width, height: step)
                        .scaleEffect(x: 1, y: 1 + (1 - t) * 0.14, anchor: .center)
                        .opacity(pow(1 - t, 2) * 0.8)
                        .offset(y: step * CGFloat(row))
                    Text("+\(Int(game.LINE))")
                        .font(Theme.font(16 * s, .black))
                        .foregroundStyle(color)
                        .shadow(color: .black.opacity(0.35), radius: 0, x: 1, y: 1)
                        .opacity(fade)
                        .offset(x: step * CGFloat(size / 2), y: step * CGFloat(row) - step * travel * 0.7)
                }
                ForEach(cols, id: \.self) { col in
                    Rectangle().fill(Color(hex: 0xF0B429))
                        .frame(width: step, height: height)
                        .scaleEffect(x: 1 + (1 - t) * 0.14, y: 1, anchor: .center)
                        .opacity(pow(1 - t, 2) * 0.8)
                        .offset(x: step * CGFloat(col))
                    Text("+\(Int(game.LINE))")
                        .font(Theme.font(16 * s, .black))
                        .foregroundStyle(color)
                        .shadow(color: .black.opacity(0.35), radius: 0, y: 1)
                        .opacity(fade)
                        .offset(x: step * CGFloat(col), y: step * CGFloat(size / 2) - step * travel * 0.7)
                }
            }
        }
        .allowsHitTesting(false)
    }

    private func tray(stacked: Bool, piece: CGSize) -> some View {
        let slots = balokInts(state.tray)
        let row = HStack(spacing: 10 * s) { pieces(slots, piece) }
        let column = VStack(spacing: 10 * s) { pieces(slots, piece) }
        return Group { if stacked { column } else { row.frame(maxWidth: .infinity) } }
    }

    @ViewBuilder private func pieces(_ slots: [Int], _ size: CGSize) -> some View {
        ForEach(slots.indices, id: \.self) { slot in
            pieceSlot(slots[slot], slot: slot, size: size)
        }
    }

    @ViewBuilder private func pieceSlot(_ piece: Int, slot: Int, size: CGSize) -> some View {
        let on = selected == slot
        let slotView = ZStack {
            if piece >= 0 { BalokWoodPiece(piece: piece, unit: min(size.width, size.height) / 5.15) }
        }
        .frame(width: size.width, height: size.height)
        .background(Color(hex: 0x6B3F24), in: RoundedRectangle(cornerRadius: 12 * s))
        .overlay(RoundedRectangle(cornerRadius: 12 * s).stroke(on ? Theme.accent : Color(hex: 0x8F552A), lineWidth: on ? 2 : 1.5))
        .opacity(dragSlot == slot ? 0.35 : 1)
        .contentShape(Rectangle())
        .accessibilityLabel(Text("Place a block"))
        .overlay {
            if myTurn && piece >= 0 {
                BalokPanCapture(
                    onTap: { selected = slot },
                    onMove: { point in movePiece(slot: slot, to: point) },
                    onDrop: { dropPiece(slot: slot) }
                )
                .frame(width: size.width, height: size.height)
            }
        }
        slotView
    }

    /// Finger and board are both in window coordinates, so a drop lands on the highlighted cells.
    private func movePiece(slot: Int, to point: CGPoint) {
        if dragSlot != slot {
            ghost = []
            pendingRow = nil
            pendingCol = nil
        }
        selected = slot
        dragSlot = slot
        dragPoint = point
        if let place = placement(slot: slot, at: point) {
            ghost = place.cells
            pendingRow = place.row
            pendingCol = place.col
        } else if !overBoard(point) {
            // Back in the tray: letting go cancels. A slip on the board keeps the last fit.
            ghost = []
            pendingRow = nil
            pendingCol = nil
        }
    }

    private func overBoard(_ point: CGPoint) -> Bool {
        let frame = boardFrame.insetBy(dx: -boardFrame.width / CGFloat(game.SIZE), dy: -boardFrame.width / CGFloat(game.SIZE))
        return frame.contains(point)
    }

    private func dropPiece(slot: Int) {
        let row = pendingRow
        let col = pendingCol
        dragSlot = nil
        dragPoint = nil
        ghost = []
        pendingRow = nil
        pendingCol = nil
        if let row, let col { tryPlace(slot: slot, row: row, col: col) }
    }

    /// Board rectangle in window coordinates, the same space as the finger.
    @State private var boardFrame: CGRect = .zero

    /// Where the piece lands if it is centered on the finger. `row` and `col` are its top-left.
    private func placement(slot: Int, at: CGPoint) -> (cells: Set<Int>, row: Int, col: Int)? {
        let frame = boardFrame
        guard frame.width > 1 else { return nil }
        let step = frame.width / CGFloat(game.SIZE)
        let fingerCol = Int((at.x - frame.minX) / step)
        let fingerRow = Int((at.y - frame.minY) / step)
        guard let piece = balokInts(state.tray).indices.contains(slot) ? balokInts(state.tray)[slot] : nil else { return nil }
        guard let anchor = game.centered(piece: Int32(piece), fingerRow: Int32(fingerRow), fingerCol: Int32(fingerCol)) else { return nil }
        let row = Int(anchor.get(index: 0))
        let col = Int(anchor.get(index: 1))
        guard let cells = game.placed(piece: Int32(piece), row: Int32(row), col: Int32(col))?.map(\.intValue) else { return nil }
        let board = balokInts(state.board)
        guard cells.allSatisfy({ board.indices.contains($0) && board[$0] < 0 }) else { return nil }
        return (Set(cells), row, col)
    }

    private var finaleEntries: [FinaleEntry] {
        let scores = balokInts(state.scores)
        let winner = state.winner?.intValue
        return scores.indices.sorted { a, b in
            if scores[a] != scores[b] { return scores[a] > scores[b] }
            return a == winner && b != winner
        }.map { seat in
            FinaleEntry(name: table.name(seat), color: pawnColor(table.colorOf(seat)), me: seat == table.mySeat)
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
        let won = you != nil && winner == you
        let soClose = ResultFeel.shared.balokSoClose(state: state, mySeat: you.map { KotlinInt(value: Int32($0)) })
        let title: String = {
            if won { return String(localized: "You win!", bundle: .app) }
            if soClose { return String(localized: "So close!", bundle: .app) }
            if let winner { return String(format: String(localized: "%@ wins!", bundle: .app), table.name(winner)) }
            return "Balok"
        }()
        let focus = you ?? ranking.first
        let score = focus.map { Int(ResultFeel.shared.balokScore(state: state, seat: Int32($0))) }
        let detail = score.map { String(format: String(localized: "%d points", bundle: .app), $0) }
        let note = GameRecords.finish(
            gameId: "balok", mySeat: you,
            place: you.flatMap { ResultFeel.shared.balokPlace(state: state, seat: Int32($0)).map { Int($0.intValue) } },
            score: you.map { Int(ResultFeel.shared.balokScore(state: state, seat: Int32($0))) },
            won: won
        )
        return ResultPanel(title: title, won: won, detail: detail, note: note, gameId: "balok", mySeat: you, online: table.linked, grantKey: "balok", places: Ranked.shared.placesFromOrder(order: ranking.map { KotlinInt(int: Int32($0)) }, seats: Int32(ranking.count)).map(\.intValue)) {
            ForEach(Array(ranking.enumerated()), id: \.offset) { index, seat in
                HStack(spacing: 10 * s) {
                    Text("\(index + 1). \(seat == you ? String(localized: "You", bundle: .app) : table.name(seat))")
                        .font(Theme.font(16 * s, .bold)).foregroundStyle(Theme.ink)
                    Spacer(minLength: 0)
                    CountUp(target: scores[seat]).font(Theme.font(16 * s, .black)).foregroundStyle(Theme.ink)
                }
                .resultMine(seat == you)
            }
        } buttons: {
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
    }

    private var rules: some View {
        ZStack {
            Color.black.opacity(0.4).ignoresSafeArea().onTapGesture { showRules = false }
            VStack(alignment: .leading, spacing: 10 * s) {
                HStack {
                    Text("How to play").font(Theme.font(20 * s, .black)).foregroundStyle(Theme.ink)
                    Spacer()
                    CircleIconButton(systemImage: "xmark", label: "Close", action: { showRules = false })
                }
                Text("Place one piece from the tray onto empty cells. Pieces do not rotate.")
                Text("A full row or column clears. You score 1 for each block and 8 for each line.")
                if state.clearPlaysAgain {
                    Text("Line, go again: clearing a row or column gives you another turn.")
                }
                Text("If none of your pieces fit, you are out. The biggest score wins. A tie goes to the last player still in.")
            }
            .font(Theme.font(16 * s, .semibold))
            .foregroundStyle(Theme.ink)
            .padding(20 * s)
            .frame(maxWidth: 520 * s)
            .clay(RoundedRectangle(cornerRadius: 20 * s))
            .padding(24 * s)
        }
    }
}

/// "How to play" for a guest in the lobby, with the host's options. Same lines as the game's own sheet.
struct BalokRulesSheet: View {
    let options: BalokOptions
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    rule("Place one piece from the tray onto empty cells. Pieces do not rotate.")
                    rule("A full row or column clears. You score 1 for each block and 8 for each line.")
                    if options.clearPlaysAgain {
                        rule("Line, go again: clearing a row or column gives you another turn.")
                    }
                    rule("If none of your pieces fit, you are out. The biggest score wins. A tie goes to the last player still in.")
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

/// The piece under the finger, at board-cell size. It follows the finger; the ghost shows
/// where a drop will land.
private struct BalokDragLift: View {
    let point: CGPoint
    let piece: Int
    let cell: CGFloat

    var body: some View {
        GeometryReader { geo in
            if piece >= 0, cell > 1 {
                let box = geo.frame(in: .global).origin
                BalokWoodPiece(piece: piece, unit: cell, gap: max(1, cell * 0.08))
                    .position(x: point.x - box.x, y: point.y - box.y)
            }
        }
        .allowsHitTesting(false)
    }
}

private struct BalokWoodPiece: View {
    let piece: Int
    let unit: CGFloat
    var gap: CGFloat = 1

    var body: some View {
        let cells = balokPiece(piece)
        let rows = (cells.map(\.0).max() ?? 0) + 1
        let cols = (cells.map(\.1).max() ?? 0) + 1
        VStack(spacing: 0) {
            ForEach(0..<rows, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(0..<cols, id: \.self) { col in
                        RoundedRectangle(cornerRadius: max(2, unit * 0.12))
                            .fill(cells.contains(where: { $0.0 == row && $0.1 == col }) ? Color(hex: 0xC4925A) : .clear)
                            .frame(width: max(1, unit - gap * 2), height: max(1, unit - gap * 2))
                            .padding(gap)
                    }
                }
            }
        }
    }
}

/// Reports the board's rectangle in window coordinates.
private struct BalokWindowFrame: UIViewRepresentable {
    var onFrame: (CGRect) -> Void

    func makeUIView(context: Context) -> BalokFrameView {
        let view = BalokFrameView()
        view.isUserInteractionEnabled = false
        view.backgroundColor = .clear
        return view
    }

    func updateUIView(_ uiView: BalokFrameView, context: Context) {
        uiView.onFrame = onFrame
        uiView.report()
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: BalokFrameView, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions()
    }
}

private final class BalokFrameView: UIView {
    var onFrame: ((CGRect) -> Void)?

    override func layoutSubviews() {
        super.layoutSubviews()
        report()
    }

    func report() {
        let frame = convert(bounds, to: nil)
        guard frame.width > 1 else { return }
        onFrame?(frame)
    }
}

/// The tray slot's drag. A pan owns the touch, so the portrait scroll view cannot take it,
/// and finger-up always drops.
private struct BalokPanCapture: UIViewRepresentable {
    var onTap: () -> Void
    var onMove: (CGPoint) -> Void
    var onDrop: () -> Void

    func makeUIView(context: Context) -> BalokPanView {
        let view = BalokPanView()
        view.backgroundColor = .clear
        return view
    }

    func updateUIView(_ uiView: BalokPanView, context: Context) {
        uiView.onTap = onTap
        uiView.onMove = onMove
        uiView.onDrop = onDrop
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: BalokPanView, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions()
    }
}

private final class BalokPanView: UIView, UIGestureRecognizerDelegate {
    var onTap: (() -> Void)?
    var onMove: ((CGPoint) -> Void)?
    var onDrop: (() -> Void)?
    private let pan = UIPanGestureRecognizer()
    private var hookedScroll = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        pan.addTarget(self, action: #selector(panned))
        pan.delegate = self
        pan.cancelsTouchesInView = true
        let tap = UITapGestureRecognizer(target: self, action: #selector(tapped))
        tap.require(toFail: pan)
        addGestureRecognizer(pan)
        addGestureRecognizer(tap)
    }

    required init?(coder: NSCoder) { nil }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        hookScroll()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        hookScroll()
    }

    /// The portrait scroll view waits for this pan, so a drag that starts on a piece is not a scroll.
    private func hookScroll() {
        guard !hookedScroll, window != nil else { return }
        var view = superview
        while let current = view {
            if let scroll = current as? UIScrollView {
                scroll.panGestureRecognizer.require(toFail: pan)
                hookedScroll = true
                return
            }
            view = current.superview
        }
    }

    @objc private func tapped() { onTap?() }

    @objc private func panned() {
        let translation = pan.translation(in: nil)
        let moved = hypot(translation.x, translation.y) > 8
        switch pan.state {
        case .began, .changed:
            guard moved else { return }
            onMove?(pan.location(in: nil))
        case .ended, .cancelled, .failed:
            onDrop?()
        default:
            break
        }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        false
    }
}

/// Hosts the RealityKit view. A plain host UIView forces `ARView` to the SwiftUI size each
/// layout pass. Returning the ARView alone leaves a stale drawable, so the board jumps or vanishes.
struct BalokStage: UIViewRepresentable {
    let view: ARView
    func makeUIView(context: Context) -> UIView {
        let host = StageHost()
        host.isUserInteractionEnabled = false
        host.backgroundColor = .clear
        host.addSubview(view)
        return host
    }
    func updateUIView(_ uiView: UIView, context: Context) {
        uiView.setNeedsLayout()
    }

    /// Sizes the 3D view to the host on every layout. Autoresizing alone left it at the
    /// portrait size after an iPad rotated mid-game, so the board ran off the screen.
    private final class StageHost: UIView {
        override func layoutSubviews() {
            super.layoutSubviews()
            subviews.forEach { $0.frame = bounds }
        }
    }
}

private struct BalokContentWidth: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = nextValue()
    }
}

func balokInts(_ values: [KotlinInt]) -> [Int] { values.map(\.intValue) }

func balokBools(_ values: [KotlinBoolean]) -> [Bool] { values.map(\.boolValue) }

func balokPiece(_ id: Int) -> [(Int, Int)] {
    let pieces = BalokGame.shared.pieces
    guard id >= 0, id < pieces.count else { return [] }
    let size = Int(BalokGame.shared.SIZE)
    return pieces[id].map(\.intValue).map { ($0 / size, $0 % size) }
}
