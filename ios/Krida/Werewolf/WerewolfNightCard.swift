import Shared
import SwiftUI

private func tr(_ key: String.LocalizationValue) -> String { String(localized: key, bundle: .app) }

/// One person's night on a shared phone, behind the pass cover. Every role gets the same layout and
/// colours, and everyone picks somebody: seen from across the table, no turn looks different.
struct WerewolfNightCardView: View {
    let table: WerewolfTable
    let card: WerewolfNightCard
    let onDone: (Int, Bool) -> Void
    @State private var open = false
    @State private var pick: Int?
    @State private var heal = false
    @State private var held = false
    @Environment(\.uiScale) private var s

    /// Every role keeps the phone at least this long, so a quick turn does not give a villager away.
    private static let hold: Duration = .seconds(5)

    private var seat: Int { Int(card.seat) }
    private var seer: Bool { card.acts && card.role == WerewolfRole.shared.SEER }
    private var witch: Bool { card.acts && card.role == WerewolfRole.shared.WITCH }
    /// The seer learns the role at the first tap, so that pick stands.
    private var choosable: Bool { !(seer && pick != nil) && !(witch && !card.canPoison) }

    var body: some View {
        if open {
            turn.task {
                guard (try? await Task.sleep(for: Self.hold)) != nil else { return }
                held = true
            }
        } else {
            PassCover(name: table.name(seat), color: table.seatColor(seat), note: tr("Don't peek, everyone else.")) { open = true }
        }
    }

    private var turn: some View {
        ZStack {
            Theme.backdropGradient.ignoresSafeArea()
            VStack(alignment: .leading, spacing: 10 * s) {
                ViewThatFits(in: .vertical) {
                    details
                    ScrollView { details }
                }
                let ready = held && (pick != nil || !card.needsPick)
                Button { onDone(pick ?? -1, heal) } label: { Text(tr("Done")).frame(maxWidth: .infinity) }
                    .buttonStyle(PrimaryButtonStyle(height: 48))
                    .opacity(ready ? 1 : 0.5)
                    .disabled(!ready)
            }
            .padding(18 * s)
            .frame(maxWidth: 460 * s)
            .clay(RoundedRectangle(cornerRadius: 20 * s))
            .padding(.horizontal, 16 * s)
            .safeAreaPadding(.vertical, 12 * s)
            .foregroundStyle(Theme.ink)
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(.isModal)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var details: some View {
        VStack(alignment: .leading, spacing: 10 * s) {
            line("\(table.name(seat)) · \(tr("Your role"))")
            Text(werewolfRoleName(card.role)).font(Theme.font(24 * s, .black)).lineLimit(1)
            line(werewolfRoleBlurb(card.role)).frame(minHeight: 58 * s, alignment: .topLeading)
            // A stack, not a group: an empty group would drop the space and show who has nothing here.
            ZStack(alignment: .leading) {
                Color.clear
                if card.canHeal {
                    choice(tr("Heal the victim"), on: heal) { heal.toggle() }
                } else if card.role == WerewolfRole.shared.WEREWOLF {
                    line(mates)
                }
            }
            .frame(height: 44 * s)
            Text(question).font(Theme.font(17 * s, .black)).lineLimit(2)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8 * s), count: 2), spacing: 8 * s) {
                ForEach(card.targets.map(\.intValue), id: \.self) { target in
                    choice("\(target + 1)  \(table.name(target))", on: pick == target) {
                        pick = witch && pick == target ? nil : target
                    }
                    .disabled(!choosable)
                }
            }
            // Some roles may not pick everyone; the card keeps one height so that does not show.
            .frame(height: CGFloat(rows) * 52 * s - 8 * s, alignment: .top)
            Text(answer).font(Theme.font(15 * s, .black)).lineLimit(1).frame(height: 24 * s)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var rows: Int { (table.latest.living().count + 1) / 2 }

    private var question: String {
        guard card.acts else { return tr("Who do you suspect?") }
        switch card.role {
        case WerewolfRole.shared.WEREWOLF: return tr("Pick a victim")
        case WerewolfRole.shared.SEER: return tr("Peek at someone")
        case WerewolfRole.shared.WITCH: return tr("Poison someone")
        default: return tr("Protect someone")
        }
    }

    private var answer: String {
        guard let pick else { return " " }
        return seer ? "\(table.name(pick)): \(werewolfRoleName(table.peek(pick)))" : tr("Your pick: \(table.name(pick))")
    }

    private var mates: String {
        if card.mates.isEmpty { return tr("You are the only wolf.") }
        let names = zip(card.mates.map(\.intValue), card.matePicks.map(\.intValue)).map { mate, chosen in
            chosen < 0 ? table.name(mate) : "\(table.name(mate)) → \(table.name(chosen))"
        }
        return tr("Fellow wolves: \(names.joined(separator: ", "))")
    }

    private func line(_ text: String) -> some View {
        Text(text).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func choice(_ text: String, on: Bool, action: @escaping () -> Void) -> some View {
        let shape = RoundedRectangle(cornerRadius: 12 * s)
        return Button {
            Sounds.shared.play(.tap)
            action()
        } label: {
            Text(text).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.ink).lineLimit(1).minimumScaleFactor(0.75)
                .padding(.horizontal, 10 * s)
                .frame(maxWidth: .infinity, minHeight: 44 * s, maxHeight: 44 * s, alignment: .leading)
                .background(Theme.chip, in: shape)
                .overlay(shape.strokeBorder(on ? Theme.accent : .clear, lineWidth: 2))
                .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
