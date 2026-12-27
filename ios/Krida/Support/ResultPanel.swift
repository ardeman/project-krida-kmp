import SwiftUI

/// Shared end-of-game card chrome: dim backdrop, soft confetti on a win, gold border,
/// trophy circle, title, detail / "new best!", body, history chip, buttons.
struct ResultPanel<Content: View, Buttons: View>: View {
    let title: String
    let won: Bool
    var detail: String? = nil
    var note: GameRecords.Note? = nil
    var draw: Bool = false
    var gameId: String? = nil
    var mySeat: Int? = nil
    var online: Bool = false
    var grantKey: String? = nil
    var places: [Int]? = nil
    var seatCount: Int = 0
    @ViewBuilder let content: () -> Content
    @ViewBuilder let buttons: () -> Buttons
    @Environment(\.uiScale) private var s
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Full height of the rows; the card is no taller than this.
    @State private var rowsHeight: CGFloat?

    var body: some View {
        ZStack {
            Theme.ink.opacity(0.45).ignoresSafeArea()
            if won && !reduceMotion { SoftConfetti() }
            VStack(spacing: 12 * s) {
                // A phone on its side is too low for a full card: its rows scroll, the buttons stay.
                ScrollView {
                    rows
                        .padding(.horizontal, 24 * s)
                        .padding(.top, 22 * s)
                        .background {
                            GeometryReader { geo in
                                Color.clear
                                    .onAppear { rowsHeight = geo.size.height }
                                    .onChange(of: geo.size.height) { _, height in rowsHeight = height }
                            }
                        }
                }
                .scrollBounceBehavior(.basedOnSize)
                .frame(maxHeight: rowsHeight)
                buttons().padding(.horizontal, 24 * s)
            }
            .padding(.bottom, 20 * s)
            .frame(width: 380 * s)
            .clay(
                RoundedRectangle(cornerRadius: 28 * s),
                fill: Theme.surface,
                size: .card,
                border: won ? Theme.gold : nil,
                borderWidth: won ? 2.5 * s : 0
            )
            .foregroundStyle(Theme.ink)
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(.isModal)
            .padding(.vertical, 10 * s)
        }
    }

    private var rows: some View {
        VStack(spacing: 12 * s) {
            ZStack {
                Circle()
                    .fill(won ? Theme.gold.opacity(0.35) : Theme.surfaceSoft)
                    .frame(width: 56 * s, height: 56 * s)
                if won {
                    Circle().stroke(Theme.gold, lineWidth: 2 * s)
                        .frame(width: 56 * s, height: 56 * s)
                }
                Image(systemName: draw ? "equal.circle" : "trophy")
                    .font(.system(size: 26 * s, weight: .semibold))
                    .foregroundStyle(Color(hex: 0xC98A1B))
            }
            Text(title).font(Theme.font(26 * s, .black))
            if let line = detailLine, !line.isEmpty {
                Text(line).font(Theme.font(15 * s, .bold)).foregroundStyle(Theme.muted)
            }
            content()
            if let gameId, let grantKey, mySeat != nil {
                ResultRewards(
                    gameId: gameId, mySeat: mySeat, won: won, online: online, grantKey: grantKey,
                    places: places, seatCount: seatCount, draw: draw
                )
            }
            if let chip = historyText {
                Text(chip)
                    .font(Theme.font(13 * s, .bold))
                    .padding(.horizontal, 12 * s)
                    .padding(.vertical, 6 * s)
                    .clay(RoundedRectangle(cornerRadius: 12 * s), fill: Theme.chip, size: .tile)
            }
        }
    }

    private var detailLine: String? {
        var parts: [String] = []
        if let detail, !detail.isEmpty { parts.append(detail) }
        if note?.newBest == true {
            parts.append(String(localized: "new best!", bundle: .app))
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    private var historyText: String? {
        guard let note else { return nil }
        if !won, let place = note.bestPlace, place > 1 {
            return String(format: String(localized: "Best: %@ · keep going", bundle: .app), placeLabel(place))
        }
        if note.wins > 0 {
            return String(format: String(localized: "%d wins so far", bundle: .app), note.wins)
        }
        return nil
    }

    private func placeLabel(_ place: Int) -> String {
        switch place {
        case 1: return String(localized: "1st", bundle: .app)
        case 2: return String(localized: "2nd", bundle: .app)
        case 3: return String(localized: "3rd", bundle: .app)
        default: return String(format: String(localized: "%dth", bundle: .app), place)
        }
    }
}

/// Counts from 0 to [target] in 0.6 s.
struct CountUp: View {
    let target: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var value = 0

    var body: some View {
        Text("\(value)")
            .onAppear {
                if reduceMotion || target <= 0 {
                    value = target
                    return
                }
                value = 0
                let steps = max(target, 1)
                let stepNs = 600_000_000 / UInt64(steps)
                Task { @MainActor in
                    for i in 1...target {
                        try? await Task.sleep(nanoseconds: stepNs)
                        value = i
                    }
                }
            }
    }
}

struct SoftConfetti: View {
    @State private var t: CGFloat = 0
    private let bits: [(CGFloat, CGFloat, CGFloat, CGFloat, Color, CGFloat)] = {
        (0..<28).map { i in
            var r = Seeded(i * 97 + 3)
            let colors: [Color] = [Theme.gold, Color(hex: 0xE85D4C), Color(hex: 0x4A90D9), .white]
            return (r.next(), r.next(), (r.next() - 0.5) * 0.04, 0.02 + r.next() * 0.03, colors[i % 4], 4 + r.next() * 5)
        }
    }()

    var body: some View {
        TimelineView(.animation) { timeline in
            let now = timeline.date.timeIntervalSinceReferenceDate
            Canvas { ctx, size in
                let phase = CGFloat(now.truncatingRemainder(dividingBy: 8) / 8)
                for b in bits {
                    let x = ((b.0 + b.2 * phase * 40).truncatingRemainder(dividingBy: 1) + 1)
                        .truncatingRemainder(dividingBy: 1) * size.width
                    let y = ((b.1 + b.3 * phase * 40).truncatingRemainder(dividingBy: 1)) * size.height
                    let wobble = sin((phase + b.0) * .pi * 2) * 8
                    let rect = CGRect(x: x + wobble, y: y, width: b.5, height: b.5)
                    ctx.fill(Path(ellipseIn: rect), with: .color(b.4.opacity(0.55)))
                }
            }
        }
        .allowsHitTesting(false)
        .ignoresSafeArea()
    }
}

private struct Seeded {
    private var state: UInt64
    init(_ seed: Int) { state = UInt64(seed) &* 0x9E3779B97F4A7C15 }
    mutating func next() -> CGFloat {
        state &+= 0x9E3779B97F4A7C15
        let z = state
        return CGFloat(Double(z % 10_000) / 10_000)
    }
}

extension View {
    /// Highlight for the local player's ranking row.
    func resultMine(_ mine: Bool) -> some View {
        Group {
            if mine {
                self
                    .padding(.horizontal, 8)
                    .padding(.vertical, 4)
                    .background(Theme.highlight, in: RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.gold.opacity(0.55), lineWidth: 1.5))
            } else {
                self
            }
        }
    }
}
