import Shared
import SwiftUI
import UIKit

/// `kata.<key>` from the string catalog, with its arguments filled in.
func kataText(_ key: String, _ args: CVarArg...) -> String {
    let format = Bundle.app.localizedString(forKey: "kata." + key, value: nil, table: nil)
    return args.isEmpty ? format : String(format: format, arguments: args)
}

/// The words a room takes, readable without the setting's label: "Both" is spelled out.
func kataLangName(_ lang: String) -> String {
    kataText(lang == KataLang.shared.BOTH ? "lang_mixed" : "lang_" + lang)
}

/// "Words: Indonesian", for the lobby and the rules.
func kataLangLine(_ lang: String) -> String { kataText("lang") + ": " + kataLangName(lang) }

@MainActor
private func categoryTitle(_ id: String) -> String {
    KataWords.shared.byId(id: id)?.title.forLanguage(language: Language.shared.code.rawValue) ?? ""
}

@MainActor
private func seatName(_ table: KataTable, _ seat: Int) -> String {
    seat == table.mySeat ? String(localized: "You", bundle: .app) : table.name(seat)
}

private extension KataState {
    func livesOf(_ seat: Int) -> Int { lives[seat].intValue }
    var placeList: [Int] { places().map(\.intValue) }
    var winnerList: [Int] { winners().map(\.intValue) }
}

/// `word` with its last letter (and the first when `first`) in the accent colour.
private func linked(_ word: String, first: Bool = false) -> AttributedString {
    var out = AttributedString(word)
    if first, let end = out.characters.indices.dropFirst().first {
        out[out.startIndex..<end].foregroundColor = Theme.accent
    }
    if let last = out.characters.indices.last {
        out[last..<out.endIndex].foregroundColor = Theme.accent
    }
    return out
}

/// The menu card's picture: three words linked by their letters. Drawn, so no renderer runs.
struct KataPreview: View {
    var onReady: () -> Void = {}
    @Environment(\.uiScale) private var s

    var body: some View {
        let words = ["kucing", "gajah", "harimau"]
        // One staggered row: the Start button covers the lower part of the card. It is an
        // overlay, so on a narrow card it runs off the right edge instead of widening the
        // card, which would then be cut on both sides and cover its neighbour.
        Theme.backdropGradient
            .overlay(alignment: .topLeading) {
                HStack(alignment: .top, spacing: 6 * s) {
                    ForEach(words.indices, id: \.self) { i in
                        Text(linked(words[i], first: i > 0))
                            .font(Theme.font(19 * s, .black))
                            .foregroundStyle(Theme.ink)
                            .lineLimit(1)
                            .fixedSize()
                            .padding(.horizontal, 12 * s)
                            .padding(.vertical, 5 * s)
                            .clay(RoundedRectangle(cornerRadius: 12 * s))
                            .padding(.top, CGFloat(i) * 8 * s)
                    }
                }
                .padding(.leading, 14 * s)
                .padding(.top, 12 * s)
            }
            .clipped()
            .accessibilityHidden(true)
            .onAppear(perform: onReady)
    }
}

/// The clock, computers and sounds of one kata berantai table.
@MainActor
final class KataGameModel: ObservableObject {
    @Published var typed = ""
    @Published private(set) var seconds = 0
    /// One phone passed around: the clock waits until the next player has it.
    @Published private(set) var ready: Bool
    /// Saved once per match; the card redraws more often than that.
    @Published private(set) var note: GameRecords.Note?

    /// The last seconds of one's own turn are heard.
    private static let hurrySeconds = 5

    let table: KataTable
    private let lifetime = GameLifetime()
    private let sounds = Sounds.shared
    private var before: KataState
    private var turnKey: String
    private var clockKey: String?
    private var botKey: String?

    init(table: KataTable) {
        self.table = table
        before = table.state
        ready = table.mySeat >= 0 || table.isBot(table.turn)
        turnKey = Self.key(table.state)
        table.onUpdate = { [weak self] in self?.update() }
        sync()
        play(KataCues.shared.opening(state: table.state), category: table.state.category)
    }

    private var state: KataState { table.state }
    var me: Int { table.mySeat }
    var passing: Bool { me < 0 }
    var finished: Bool { state.phase == KataPhase.shared.FINISHED }
    var playing: Bool { state.phase == KataPhase.shared.PLAY }
    var mine: Bool { playing && table.isMine(table.turn) }
    var covered: Bool { passing && playing && !ready }
    var canSend: Bool { mine && ready && lifetime.active }

    /// Changes with every accepted word and every round, never while a player is still thinking.
    private static func key(_ s: KataState) -> String {
        "\(s.round)-\(s.chain.count)-\(s.phase)-\(s.lives.map { "\($0.intValue)" }.joined())"
    }

    private func update() {
        guard lifetime.active else { return }
        let old = before, next = state
        before = next
        let key = Self.key(next)
        if key != turnKey {
            turnKey = key
            // Computers play on their own; only the next person needs the phone.
            ready = !passing || table.isBot(table.turn)
        }
        sound(old, next)
        if finished, old.phase != KataPhase.shared.FINISHED { saveRecord() }
        sync()
    }

    private func sound(_ old: KataState, _ next: KataState) {
        if next.round != old.round || (next.chain.count > old.chain.count && table.isMine(Int(old.turn))) { typed = "" }
        play(KataCues.shared.between(before: old, after: next, me: Int32(me)), category: next.category)
    }

    /// Plays the shared cues on time; a newer state cancels the ones still waiting.
    private func play(_ cues: [KataTimedCue], category: String) {
        lifetime.cancel("cues")
        guard !cues.isEmpty else { return }
        lifetime.launch("cues") { [self] in
            var now: Int64 = 0
            for timed in cues {
                if timed.atMs > now { try await Task.sleep(for: .milliseconds(Int(timed.atMs - now))) }
                now = timed.atMs
                guard lifetime.active else { return }
                sound(timed.cue, category: category)
            }
        }
    }

    private func sound(_ cue: KataCue, category: String) {
        switch cue {
        case .deal: sounds.play(.card)
        case .turn: sounds.play(.turn)
        case .link: sounds.play(.link)
        case .life: sounds.play(.life)
        case .sayTurn: sounds.say(.yourTurn)
        case .sayLife: sounds.say(.kataLife)
        case .sayOut: sounds.say(.kataOut)
        // A category from a newer app version has no line.
        case .sayCategory: if let line = Sounds.Line(rawValue: "vo_kata_\(category)") { sounds.say(line) }
        case .sayWin: sounds.say(.win)
        case .sayLose: sounds.say(.lose)
        default: break
        }
    }

    private func saveRecord() {
        guard !passing else { return }
        note = GameRecords.finish(
            gameId: KataSettings.gameId, mySeat: me, place: state.placeList[me], score: nil,
            won: state.winnerList.contains(me)
        )
    }

    var total: Int {
        Int((playing ? Krida.shared.KATA_TURN_MS : Krida.shared.KATA_INTRO_MS) / 1000)
    }

    private func sync() {
        syncClock()
        syncBot()
    }

    /// The turn clock. The host's also opens rounds and ends the turn of a phone that stays silent.
    private func syncClock() {
        let connected = table.isConnected(table.turn)
        let key = "\(turnKey)-\(ready)-\(connected)-\(table.isBot(table.turn))"
        guard key != clockKey else { return }
        clockKey = key
        lifetime.cancel("clock")
        seconds = 0
        guard lifetime.active, !finished, !covered else { return }
        seconds = total
        lifetime.launch("clock") { [self] in
            while seconds > 0 {
                try await Task.sleep(for: .seconds(1))
                seconds -= 1
                if mine, (1...Self.hurrySeconds).contains(seconds) { sounds.play(.step) }
            }
            guard lifetime.active else { return }
            if !playing {
                table.openRound()
            } else if mine {
                table.giveUp()
            } else if table.isHost, !table.isBot(table.turn), connected {
                // Computers move on their own; a dropped player gets the usual 15 seconds to return.
                try await Task.sleep(for: .milliseconds(Int(Krida.shared.KATA_LATE_MS)))
                if lifetime.active { table.endLateTurn() }
            }
        }
    }

    private func syncBot() {
        let on = playing && table.isHost && table.isBot(table.turn)
        let key = "\(turnKey)-\(on)"
        guard key != botKey else { return }
        botKey = key
        lifetime.cancel("bot")
        guard on, lifetime.active else { return }
        lifetime.launch("bot") { [self] in
            try await Task.sleep(for: .milliseconds(Int.random(in: 1800...5500)))
            if lifetime.active { table.stepBot() }
        }
    }

    func takePhone() {
        ready = true
        sync()
    }

    func send() {
        guard canSend else { return }
        table.playWord(typed.trimmingCharacters(in: .whitespaces))
        if table.refused != nil { sounds.play(.miss) }
    }

    func giveUp() {
        if canSend { table.giveUp() }
    }

    func restart() {
        guard lifetime.active else { return }
        note = nil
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

/// Kata berantai: everyone's lives, the word to continue from and one text field. Drawn cards,
/// no 3D scene, because the keyboard covers half the screen. Same as Android's `KataScreen`.
struct KataView: View {
    @ObservedObject var table: KataTable
    let onExit: () -> Void
    @StateObject private var model: KataGameModel
    @ObservedObject private var ads = Ads.shared
    @State private var showRules = false
    @State private var confirmingLeave = false
    @State private var finale = FinaleClock()
    @State private var sideInsets = EdgeInsets()
    /// The stage ignores the keyboard safe area, so this screen keeps its height free itself.
    @State private var keyboard: CGFloat = 0
    @FocusState private var typing: Bool
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall

    init(table: KataTable, onExit: @escaping () -> Void) {
        self.table = table
        self.onExit = onExit
        _model = StateObject(wrappedValue: KataGameModel(table: table))
    }

    private var state: KataState { table.state }
    private var side: CGFloat { (tall ? 16 : 24) * s }
    private var bottomInset: CGFloat { tall ? max(sideInsets.bottom, PortraitEars.windowSafeBottom) : 0 }

    var body: some View {
        GeometryReader { outer in
            screen
                .onAppear { sideInsets = outer.safeAreaInsets }
                .onChange(of: outer.safeAreaInsets) { _, new in sideInsets = new }
        }
        .ignoresSafeArea(.keyboard)
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
            let next = KeyboardCover.height(note)
            if next != keyboard { withAnimation(.easeOut(duration: 0.25)) { keyboard = next } }
        }
    }

    private var screen: some View {
        ZStack(alignment: .top) {
            Theme.backdropGradient
            GeometryReader { geo in
                // A phone on its side with the keyboard up leaves room for one row and the word.
                content(tight: geo.size.height < 260 * s, roomy: geo.size.height >= 420 * s)
                    .frame(width: geo.size.width, height: geo.size.height)
            }
            .padding(.horizontal, side)
            .padding(.vertical, 10 * s)
            .gameHudSafePadding(tall: tall, scale: s, horizontal: side, vertical: 10 * s, geometry: sideInsets)
            .padding(.bottom, keyboard > 0 ? max(0, keyboard - bottomInset) + (tall ? 10 * s : 0) : 0)
            notices
            if model.covered {
                PassCover(name: table.name(table.turn), color: table.seatColor(table.turn), onContinue: model.takePhone)
            }
            if model.finished {
                WinFinaleGate(
                    clock: finale, entries: finaleEntries,
                    banner: state.winnerList.count > 1 ? String(localized: "A shared win!", bundle: .app) : nil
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
        .onAppear { focus() }
        .onChange(of: model.canSend) { _, _ in focus() }
        .onChange(of: model.covered) { _, covered in if covered { typing = false } }
        .onChange(of: model.finished) { _, done in if done { typing = false } }
        .onChange(of: model.typed) { _, new in
            // The keyboard stays up between turns, but only the player whose turn it is types.
            guard model.canSend else {
                if !new.isEmpty { model.typed = "" }
                return
            }
            let limit = Int(KataWords.shared.MAX_WORD_LENGTH)
            if new.count > limit { model.typed = String(new.prefix(limit)) }
            if table.refused != nil { table.refused = nil }
        }
        .gameMusic(.kataBerantai)
        .onGameRemoval { model.stop() }
        .sheet(isPresented: $showRules) { KataRulesSheet(lang: state.lang) }
    }

    private func focus() {
        if model.canSend, !showRules, !confirmingLeave { typing = true }
    }

    private func exit() {
        model.stop()
        ads.afterGame(then: onExit)
    }

    private func requestExit() {
        typing = false
        if table.isHost && table.canEmote { confirmingLeave = true } else { exit() }
    }

    private func content(tight: Bool, roomy: Bool) -> some View {
        VStack(spacing: 8 * s) {
            if !tight {
                header
                    .clearPunchHole(hole, .topLeading, already: side)
                    .clearTopCamera(hole, already: side)
                    .zIndex(1)
                KataSeats(table: table, perRow: tall && state.players > 5 ? 4 : 8)
            }
            KataWordCard(table: table, seconds: model.seconds, total: model.total, tight: tight, roomy: roomy, onBack: requestExit)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            if !model.finished {
                if !model.passing && !state.isAlive(seat: Int32(model.me)) {
                    Text(kataText("you_out"))
                        .font(Theme.font(14 * s, .bold))
                        .foregroundStyle(Theme.muted)
                        .multilineTextAlignment(.center)
                        .padding(.vertical, 10 * s)
                } else {
                    entry
                }
            }
        }
    }

    private var header: some View {
        HStack(spacing: 8 * s) {
            CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: requestExit)
            VStack(alignment: .leading, spacing: 0) {
                Text(kataText("title")).font(Theme.font(18 * s, .black)).minimumScaleFactor(0.7)
                Text(verbatim: kataText("round", Int(state.round), categoryTitle(state.category)) + "\u{00a0}· " + kataLangName(state.lang))
                    .font(Theme.font(12 * s, .bold))
                    .lineLimit(2)
                    .foregroundStyle(Theme.muted)
                    .minimumScaleFactor(0.8)
            }
            .lineLimit(1)
            .padding(.leading, 4 * s)
            .frame(maxWidth: .infinity, alignment: .leading)
            EmoteHud(
                canEmote: table.canEmote, emotes: table.emotes,
                playerName: { seatName(table, $0) }, onSend: table.sendEmote, s: s
            )
            SoundToggles()
            CircleIconButton(systemImage: "questionmark", label: "How to play") {
                typing = false
                showRules = true
            }
        }
    }

    private var refusal: String? {
        guard let refused = table.refused else { return nil }
        let r = KataRefusal.shared
        switch refused.reason {
        case r.EMPTY: return kataText("refused_empty")
        case r.LETTER: return kataText("refused_letter", refused.word, state.letter.uppercased())
        case r.USED: return kataText("refused_used", refused.word)
        case r.CATEGORY: return kataText("refused_category", refused.word)
        case r.UNKNOWN: return kataText("refused_unknown", refused.word)
        // A second tap or a word that crossed the end of the turn: the table already shows why.
        default: return nil
        }
    }

    /// The text field stays up between turns so the keyboard does not jump; what is
    /// typed outside one's own turn is ignored.
    private var entry: some View {
        let shape = RoundedRectangle(cornerRadius: 14 * s)
        let letter = state.letter.uppercased()
        let sendable = model.canSend && !model.typed.trimmingCharacters(in: .whitespaces).isEmpty
        return VStack(alignment: .leading, spacing: 2 * s) {
            Text(refusal ?? " ")
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(Theme.error)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .frame(height: 18 * s)
                .accessibilityHidden(refusal == nil)
            HStack(spacing: 8 * s) {
                Button(action: model.giveUp) { Text(kataText("give_up")) }
                    .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    .opacity(model.canSend ? 1 : 0.45)
                    .disabled(!model.canSend)
                TextField("", text: $model.typed, prompt: Text(verbatim: model.playing ? "\(letter)…" : ""))
                    .focused($typing)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.send)
                    .onSubmit {
                        model.send()
                        // Return closes the keyboard; the player may need another try.
                        DispatchQueue.main.async { if !model.covered && !model.finished { typing = true } }
                    }
                    .font(Theme.font(18 * s, .bold))
                    .tint(Theme.accent)
                    .accessibilityLabel(Text(kataText("placeholder", letter)))
                    .padding(.horizontal, 12 * s)
                    .frame(height: 48 * s)
                    .clayInset(shape, fill: Theme.chip)
                    .overlay(shape.stroke(Theme.accent, lineWidth: typing && model.canSend ? 2 : 0))
                Button(action: model.send) { Text(kataText("send")) }
                    .buttonStyle(PrimaryButtonStyle())
                    .opacity(sendable ? 1 : 0.5)
                    .disabled(!sendable)
            }
        }
        .onChange(of: table.refused) { _, _ in
            if let refusal { UIAccessibility.post(notification: .announcement, argument: refusal) }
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
        let places = state.placeList
        let order = places.indices.sorted {
            places[$0] != places[$1] ? places[$0] < places[$1] : $0 == model.me || ($1 != model.me && $0 < $1)
        }
        return order.prefix(3).map {
            FinaleEntry(name: seatName(table, $0), color: table.seatColor($0), me: $0 == model.me)
        }
    }

    private var resultTitle: String {
        let winners = state.winnerList
        let won = winners.contains(model.me)
        if winners.count > 1 {
            if won { return String(localized: "A shared win!", bundle: .app) }
            let names = winners.map(table.name).joined(separator: ", ")
            return String(localized: "\(names) share the win!", bundle: .app)
        }
        if won { return String(localized: "You win!", bundle: .app) }
        return String(format: String(localized: "%@ wins!", bundle: .app), table.name(winners.first ?? 0))
    }

    private var resultCard: some View {
        let mine: Int? = model.passing ? nil : model.me
        return ResultPanel(
            title: resultTitle, won: state.winnerList.contains(model.me),
            detail: kataText("result_detail", Int(state.round)),
            note: model.note, gameId: KataSettings.gameId, mySeat: mine, online: table.canEmote,
            grantKey: KataSettings.gameId, places: state.placeList
        ) {
            KataPlaces(table: table)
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

private struct KataHearts: View {
    let lives: Int
    let total: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        HStack(spacing: 1 * s) {
            ForEach(0..<total, id: \.self) { i in
                Image(systemName: "heart.fill")
                    .font(.system(size: 10 * s))
                    .foregroundStyle(i < lives ? Theme.error : Theme.muted.opacity(0.3))
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(kataText("lives", lives)))
    }
}

private struct KataSeats: View {
    @ObservedObject var table: KataTable
    let perRow: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        let count = Int(table.state.players)
        VStack(spacing: 6 * s) {
            ForEach(Array(stride(from: 0, to: count, by: perRow)), id: \.self) { start in
                HStack(spacing: 6 * s) {
                    ForEach(start..<min(start + perRow, count), id: \.self) { seat($0) }
                }
            }
        }
    }

    private func seat(_ seat: Int) -> some View {
        let state = table.state
        return VStack(spacing: 3 * s) {
            PlayerSeat(
                name: seatName(table, seat),
                color: table.seatColor(seat),
                avatar: table.players.avatar(of: seat),
                bot: table.isBot(seat),
                live: seat == table.turn && state.phase != KataPhase.shared.FINISHED,
                linkBars: table.canEmote ? table.linkBySeat[seat] ?? 0 : nil,
                dimmed: state.livesOf(seat) == 0,
                frameId: table.players.frame(of: seat)
            )
            KataHearts(lives: state.livesOf(seat), total: Int(KataRules.companion.startLives(players: state.players)))
        }
        .frame(maxWidth: .infinity)
        .overlay {
            GeometryReader { geo in
                BoardPoints(
                    points: table.points,
                    players: table.players,
                    nameOf: { seatName(table, $0) },
                    colorOf: { table.seatColor($0) },
                    at: { spot in
                        spot == seat ? CGPoint(x: geo.size.width / 2, y: geo.size.height / 2) : nil
                    },
                )
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { if table.canEmote { table.sendPoint(seat) } }
    }
}

/// The word to continue from, whose turn it is and the clock; between rounds, the new category.
private struct KataWordCard: View {
    @ObservedObject var table: KataTable
    let seconds: Int
    let total: Int
    let tight: Bool
    let roomy: Bool
    let onBack: () -> Void
    @Environment(\.uiScale) private var s

    private var state: KataState { table.state }
    private var mine: Bool { table.turn == table.mySeat }

    var body: some View {
        HStack(spacing: 10 * s) {
            // The header is gone in a tight window, so the way out moves here.
            if tight { CircleIconButton(systemImage: "chevron.left", label: "Back to menu", action: onBack) }
            ViewThatFits(in: .vertical) {
                words
                ScrollView { words }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            TurnTimer(seconds: seconds, total: total, auto: false, size: 44, onResume: {})
        }
        .padding(.horizontal, 14 * s)
        .padding(.vertical, (tight ? 4 : 10) * s)
        .clay(RoundedRectangle(cornerRadius: 20 * s))
    }

    private var words: some View {
        VStack(spacing: (roomy ? 6 : 2) * s) {
            if state.phase == KataPhase.shared.INTRO { intro } else { turn }
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private var intro: some View {
        if state.ended != nil {
            Text(endedLine).font(Theme.font(14 * s, .black)).foregroundStyle(Theme.error)
            if let example = state.example {
                Text(kataText("example", example)).font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted)
            }
        }
        Text(verbatim: kataText("new_category") + (tight ? " · " + kataLangName(state.lang) : "")).font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted)
        Text(categoryTitle(state.category)).font(Theme.font((roomy ? 26 : 20) * s, .black)).foregroundStyle(Theme.accent)
        Text(kataText("first_word", state.opener)).font(Theme.font(15 * s, .bold))
        Text(mine ? kataText("you_start") : kataText("starts", table.name(table.turn)))
            .font(Theme.font(13 * s, .bold))
            .foregroundStyle(Theme.muted)
    }

    private var endedLine: String {
        guard state.ended == KataEnd.shared.MISS, let seat = state.endedSeat?.intValue else { return kataText("dead_end") }
        return seat == table.mySeat ? kataText("you_missed") : kataText("missed", table.name(seat))
    }

    private var trail: String {
        let words = [state.opener] + state.chain.map(\.word)
        return words.dropLast().suffix(4).joined(separator: " → ")
    }

    @ViewBuilder
    private var turn: some View {
        if roomy && !state.chain.isEmpty {
            Text(trail).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted).lineLimit(2)
        }
        if tight {
            Text(verbatim: categoryTitle(state.category) + " · " + kataLangName(state.lang)).font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted).lineLimit(1)
        }
        Text(linked(state.word)).font(Theme.font((roomy ? 34 : 26) * s, .black)).minimumScaleFactor(0.6)
        Text(kataText("next_letter", state.letter.uppercased())).font(Theme.font(15 * s, .black)).foregroundStyle(Theme.accent)
        if !tight {
            Text(mine ? kataText("your_turn") : kataText("their_turn", table.name(table.turn)))
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(mine ? Theme.ink : Theme.muted)
                .lineLimit(1)
        }
    }
}

private struct KataPlaces: View {
    @ObservedObject var table: KataTable
    @Environment(\.uiScale) private var s

    var body: some View {
        let places = table.state.placeList
        let order = places.indices.sorted { places[$0] != places[$1] ? places[$0] < places[$1] : $0 < $1 }
        VStack(spacing: 4 * s) {
            ForEach(Array(stride(from: 0, to: order.count, by: 2)), id: \.self) { row in
                HStack(spacing: 6 * s) {
                    tile(order[row], place: places[order[row]])
                    if row + 1 < order.count {
                        tile(order[row + 1], place: places[order[row + 1]])
                    } else {
                        Color.clear.frame(maxWidth: .infinity, maxHeight: 1)
                    }
                }
            }
        }
    }

    private func tile(_ seat: Int, place: Int) -> some View {
        let lives = table.state.livesOf(seat)
        return HStack(spacing: 5 * s) {
            Text(verbatim: "\(place)").font(Theme.font(14 * s, .black))
            SeatAvatar(avatar: table.players.avatar(of: seat), color: table.seatColor(seat), size: 18, bot: table.isBot(seat))
            Text(seatName(table, seat)).font(Theme.font(12 * s, .bold)).lineLimit(1)
                .frame(maxWidth: .infinity, alignment: .leading)
            KataHearts(lives: lives, total: lives)
        }
        .padding(.horizontal, 6 * s)
        .padding(.vertical, 5 * s)
        .background(Theme.chip, in: RoundedRectangle(cornerRadius: 10 * s))
        .accessibilityElement(children: .combine)
    }
}

/// "How to play"; the lobby shows it too. `lang` adds which words this room takes.
struct KataRulesSheet: View {
    var lang: String?
    @Environment(\.dismiss) private var dismiss
    @Environment(\.uiScale) private var s

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10 * s) {
                    if let lang {
                        Text(verbatim: kataLangLine(lang)).foregroundStyle(Theme.accent)
                    }
                    ForEach(["rule_word", "rule_category", "rule_time", "rule_round", "rule_win", "rule_list"], id: \.self) {
                        Text(kataText($0))
                    }
                }
                .font(Theme.font(14 * s, .semibold))
                .foregroundStyle(Theme.muted)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
            }
            .navigationTitle(Text(kataText("rules_title")))
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}
