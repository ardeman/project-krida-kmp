import Shared
import SwiftUI

/// The opening throw, in place of a wheel. The snakes-and-ladders die tumbles while it waits;
/// tap it and it spins, hops and lands with the host's face toward you.
struct DiceOffCover: View {
    let face: Int
    let tie: Bool
    let yours: Bool
    let name: String
    let enabled: Bool
    let onThrow: () -> Void
    /// Who made the latest throw; empty before anyone has thrown.
    let rolledName: String
    /// False for the moment after the order is set, while the last roll is still on screen.
    let waiting: Bool
    @Environment(\.uiScale) private var s
    /// How many faces have been filled, so a repeated face still tumbles.
    let spin: Int
    @State private var landed = false
    /// Clock for the idle tumble.
    @State private var clock = Date()
    /// When the latest throw started, and the pose it left from; nil while the die waits.
    @State private var thrownAt: Date?
    @State private var from = DieSketch.shared.idle(seconds: 0)
    @State private var sent = false
    /// Seconds left to throw; at 0 the phone throws for this seat. Same as ludo and ular tangga.
    @State private var seconds = 0
    private var total: Int { Int(Krida.shared.ROLL_TURN_MS / 1000) }
    private var canThrow: Bool { enabled && waiting && yours && !sent && settled }
    /// The next line (a tie, whose throw) and the timer wait until the last throw has landed.
    private var settled: Bool { face == 0 || landed }

    var body: some View {
        ZStack {
            // The dim lets taps through so the header (back, settings, help) still works; the
            // boards ignore moves while the card is up.
            Color.black.opacity(0.28)
                .ignoresSafeArea()
                .allowsHitTesting(false)
            VStack(spacing: 14 * s) {
                if landed && !rolledName.isEmpty && face > 0 {
                    Text(String(format: String(localized: "%@ rolled %d", bundle: .app), rolledName, face))
                        .font(Theme.font(16 * s, .bold))
                        .foregroundStyle(Theme.ink)
                        .multilineTextAlignment(.center)
                }
                if waiting && settled {
                    Text(line)
                        .font(Theme.font(16 * s, .bold))
                        .foregroundStyle(Theme.ink)
                        .multilineTextAlignment(.center)
                }
                TimelineView(.animation) { context in
                    CardDie(rotation: pose(at: context.date), hop: hop(at: context.date))
                }
                    .frame(width: 104 * s, height: 116 * s)
                    .contentShape(Rectangle())
                    .onTapGesture { throwDie() }
                TurnTimer(seconds: seconds, total: total, auto: false, size: 36, onResume: {})
            }
            .padding(24 * s)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
            .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(Theme.line, lineWidth: 1.5))
        }
        .task(id: spin) { await tumble() }
        .onChange(of: spin) { _, _ in sent = false }
        .task(id: "\(spin)-\(canThrow)") { await countdown() }
        .task(id: "\(spin)-\(waiting && yours && settled)") { await callThrow() }
    }

    /// Asks this seat to throw: the opening call, or "roll again" once a tie's face was spoken.
    private func callThrow() async {
        guard waiting, yours, settled else { return }
        if tie {
            try? await Task.sleep(for: .milliseconds(900))
            guard !Task.isCancelled else { return }
            Sounds.shared.say(.rollAgain)
        } else if face == 0 {
            Sounds.shared.say(.diceOff)
        }
    }

    private func throwDie() {
        guard canThrow else { return }
        sent = true
        Sounds.shared.play(.tap)
        onThrow()
    }

    private func countdown() async {
        guard canThrow else { seconds = 0; return }
        seconds = total
        while seconds > 0 {
            try? await Task.sleep(for: .seconds(1))
            if Task.isCancelled { return }
            seconds -= 1
        }
        throwDie()
    }

    private var line: String {
        if tie && yours { return String(localized: "A tie · throw again", bundle: .app) }
        if tie { return String(localized: "A tie · \(name) throws again", bundle: .app) }
        if yours { return String(localized: "Throw the die to set the playing order", bundle: .app) }
        return String(localized: "\(name), throw the die to set the playing order", bundle: .app)
    }

    private func progress(at date: Date) -> Float? {
        guard let thrownAt, face > 0 else { return nil }
        return Float(min(1, date.timeIntervalSince(thrownAt) / Self.throwSeconds))
    }

    private func pose(at date: Date) -> KotlinFloatArray {
        guard let t = progress(at: date) else {
            return DieSketch.shared.idle(seconds: Float(date.timeIntervalSince(clock)))
        }
        return DieSketch.shared.thrown(from: from, value: Int32(face), seed: Int32(spin), t: t)
    }

    private func hop(at date: Date) -> Float {
        progress(at: date).map { DieSketch.shared.hop(t: $0) } ?? 0
    }

    private static let throwSeconds = 1.1

    private func tumble() async {
        landed = false
        guard face > 0 else { thrownAt = nil; return }
        // Leave from the pose on screen.
        from = pose(at: Date())
        thrownAt = Date()
        try? await Task.sleep(for: .seconds(Self.throwSeconds))
        guard !Task.isCancelled else { return }
        landed = true
        Sounds.shared.play(.die)
        Sounds.shared.sayDie(face)
    }
}

/// The snakes-and-ladders die, drawn flat from [DieSketch]'s quads.
private struct CardDie: View {
    let rotation: KotlinFloatArray
    /// Height above its rest, in die half-edges.
    let hop: Float

    var body: some View {
        Canvas { ctx, size in
            let scale = min(size.width, size.height) / CGFloat(2 * DieSketch.shared.REACH)
            // Rest low in the frame so a hop stays inside it.
            let cx = size.width / 2
            let cy = size.height - CGFloat(DieSketch.shared.REACH) * scale - CGFloat(hop) * scale
            for quad in DieSketch.shared.quads(rotation: rotation) {
                var path = Path()
                for k in 0..<4 {
                    let p = CGPoint(
                        x: cx + CGFloat(quad.points.get(index: Int32(2 * k))) * scale,
                        y: cy - CGFloat(quad.points.get(index: Int32(2 * k + 1))) * scale
                    )
                    if k == 0 { path.move(to: p) } else { path.addLine(to: p) }
                }
                path.closeSubpath()
                let color = Color(red: Double(quad.r), green: Double(quad.g), blue: Double(quad.b))
                ctx.fill(path, with: .color(color))
                // A hairline in the same color closes the seams between faces.
                ctx.stroke(path, with: .color(color), lineWidth: 0.6)
            }
        }
    }
}

/// Last face filled in the dice-off rounds, or 0 before anyone has thrown.
func diceOffFace<Rounds: Sequence>(_ rolls: Rounds) -> Int
    where Rounds.Element: Sequence, Rounds.Element.Element == KotlinInt {
    var face = 0
    for round in rolls {
        for value in round where value.intValue > 0 { face = Int(value.intValue) }
    }
    return face
}

/// How many throws are filled in, so the die tumbles again even when the face repeats.
func diceOffSpin<Rounds: Sequence>(_ rolls: Rounds) -> Int
    where Rounds.Element: Sequence, Rounds.Element.Element == KotlinInt {
    var n = 0
    for round in rolls { for value in round where value.intValue > 0 { n += 1 } }
    return n
}

/// Who just threw, and the face. Throws in a round fill from the lowest seat.
func diceOffLastThrow<Rounds: Sequence>(_ rolls: Rounds) -> (seat: Int, face: Int)?
    where Rounds.Element: Sequence, Rounds.Element.Element == KotlinInt {
    var found: (Int, Int)?
    for round in rolls {
        var seat = 0
        var hit: (Int, Int)?
        for value in round {
            let n = Int(value.intValue)
            if n > 0 { hit = (seat, n) }
            seat += 1
        }
        if let hit { found = hit }
    }
    return found.map { (seat: $0.0, face: $0.1) }
}

/// Keeps the dice card up through the last throw, so every seat is seen to roll.
struct DiceOffGate<Rounds: Sequence, Cover: View>: View
    where Rounds.Element: Sequence, Rounds.Element.Element == KotlinInt {
    let opening: Bool
    let rounds: Rounds
    let onVisible: (Bool) -> Void
    @ViewBuilder let cover: (Bool) -> Cover
    @State private var shown = false
    @State private var waiting = false

    private var token: String { "\(opening)-\(diceOffSpin(rounds))" }

    var body: some View {
        // A ZStack, not a Group: a Group hands its modifiers to its children, so with the
        // cover hidden there is no child and the task that reveals it never runs.
        ZStack {
            if shown { cover(waiting) }
        }
        .task(id: token) { await reveal() }
        .onChange(of: shown) { _, up in onVisible(up) }
    }

    private func reveal() async {
        if opening {
            shown = true
            waiting = true
            return
        }
        guard shown, diceOffSpin(rounds) > 0 else { return }
        waiting = false
        try? await Task.sleep(for: .seconds(1.6))
        if !Task.isCancelled { shown = false }
    }
}
