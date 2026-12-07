import Shared
import SwiftUI

/// The opening throw, in place of a wheel. Tap the die; it tumbles, then shows the host's face.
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
    @State private var angle = 0.0
    @State private var landed = false
    @State private var sent = false

    var body: some View {
        ZStack {
            Color.black.opacity(0.28)
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture {}
            VStack(spacing: 14 * s) {
                if landed && !rolledName.isEmpty && face > 0 {
                    Text(String(format: String(localized: "%@ rolled %d", bundle: .app), rolledName, face))
                        .font(Theme.font(16 * s, .bold))
                        .foregroundStyle(Theme.ink)
                        .multilineTextAlignment(.center)
                }
                if waiting {
                    Text(line)
                        .font(Theme.font(16 * s, .bold))
                        .foregroundStyle(Theme.ink)
                        .multilineTextAlignment(.center)
                }
                SpinningDie(angle: angle)
                    .frame(width: 88 * s, height: 88 * s)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        guard enabled && waiting && yours && !sent else { return }
                        sent = true
                        Sounds.shared.play(.tap)
                        onThrow()
                    }
                if landed && face > 0 {
                    Text("\(face)")
                        .font(Theme.font(28 * s, .black))
                        .foregroundStyle(Theme.ink)
                }
            }
            .padding(24 * s)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
            .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(Theme.line, lineWidth: 1.5))
        }
        .task(id: spin) { await tumble() }
        .onChange(of: spin) { _, _ in sent = false }
    }

    private var line: String {
        if tie && yours { return String(localized: "A tie · throw again", bundle: .app) }
        if tie { return String(localized: "A tie · \(name) throws again", bundle: .app) }
        if yours { return String(localized: "Throw the die to set the playing order", bundle: .app) }
        return String(localized: "\(name), throw the die to set the playing order", bundle: .app)
    }

    private func tumble() async {
        landed = false
        guard face > 0 else { angle = 0; return }
        for step in 0..<18 {
            angle = Double(step) / 18 * 2 * .pi
            try? await Task.sleep(for: .milliseconds(28))
        }
        angle = 0
        landed = true
        Sounds.shared.sayDie(face)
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
