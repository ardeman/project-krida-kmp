import Foundation
import Shared
import SwiftUI

/// Tells the relay about a player without an account, for the owner's user list ("Players without
/// an account" in docs/protocol.md): a random id made here, the phone, and finished matches per
/// game. Signing in removes it from the relay. Same as Android (`online/InstallReport.kt`).
@MainActor
final class InstallReport: ObservableObject {
    static let shared = InstallReport()

    /// On for the release after 1.0.25 (owner, 2026-12-31), which goes out with both stores' data
    /// forms and the privacy pages updated (docs/signed-out-data.md). Off: no id is made, nobody is
    /// asked and nothing is sent while signed out.
    private static let signedOutReports = true

    private static let idKey = "install.id"
    /// Matches from before the last sign-out; they belong to that account.
    private static let beforeKey = "install.before"
    /// The answer where the player must be asked first; not set until then.
    private static let consentKey = "install.consent"
    /// With nothing new, the relay hears again only after this long.
    private static let step: Duration = .seconds(10 * 60)

    private struct Report: Encodable {
        let id: String
        var games: [String: Int]?
        var gone: Bool?
    }

    private let defaults = UserDefaults.standard
    private var sending = false
    private var again = false
    private var told: (games: [String: Int], at: ContinuousClock.Instant)?

    /// The phone is somewhere the player must agree first (EU, EEA, UK, Switzerland). The region
    /// is the phone's own, not the language picked in the app.
    private let mustAsk = UsageConsent.shared.needed(
        countries: [Locale.current.region?.identifier ?? ""], timeZone: TimeZone.current.identifier)
    /// nil: not answered yet.
    @Published private var consent = UserDefaults.standard.object(forKey: consentKey) as? Bool
    @Published private var reopened = false

    /// Settings offers a way to change the answer.
    var canChange: Bool { Self.signedOutReports && mustAsk && Account.shared.sessionToken == nil }
    /// The question belongs on screen: unanswered, or opened again from Settings.
    var asking: Bool { canChange && (consent == nil || reopened) }

    func reopen() { reopened = true }

    /// Closing the question without choosing counts as no.
    func answer(_ yes: Bool) {
        defaults.set(yes, forKey: Self.consentKey)
        consent = yes
        reopened = false
        told = nil
        sync()
    }

    /// After a launch, a finished match, a sign-in and now and then on the menu.
    func sync() {
        if sending { again = true; return }
        let saved = defaults.string(forKey: Self.idKey)
        // Signed in, or the player said no: the relay forgets this phone.
        if Account.shared.sessionToken != nil || (mustAsk && consent == false) {
            guard let saved else { return }
            post(Report(id: saved, gone: true)) { [defaults] in defaults.removeObject(forKey: Self.idKey) }
            return
        }
        guard Self.signedOutReports, !mustAsk || consent == true else { return }
        let games = matches(before: defaults.dictionary(forKey: Self.beforeKey) as? [String: Int] ?? [:])
        if saved != nil, let told, told.games == games, .now - told.at < Self.step { return }
        let id = saved ?? UUID().uuidString.lowercased()
        if saved == nil { defaults.set(id, forKey: Self.idKey) }
        post(Report(id: id, games: games)) { [weak self] in self?.told = (games, .now) }
    }

    /// The account's matches stay the account's: only later ones count for the signed-out phone.
    func signedOut() {
        defaults.set(matches(before: [:]), forKey: Self.beforeKey)
        told = nil
        sync()
    }

    private func matches(before: [String: Int]) -> [String: Int] {
        ProgressEngine.shared.matchesByGame(state: ProgressStore.shared.state, before: before.mapValues { KotlinInt(int: Int32($0)) })
            .mapValues { $0.intValue }
    }

    private func post(_ report: Report, taken: @escaping () -> Void) {
        guard let url = URL(string: Account.api + "/v1/install") else { return }
        sending = true
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(Account.device, forHTTPHeaderField: "X-Krida-Device")
        request.httpBody = try? JSONEncoder().encode(report)
        Task {
            let reply = try? await URLSession.shared.data(for: request)
            sending = false
            if (reply?.1 as? HTTPURLResponse)?.statusCode == 200 { taken() }
            if again {
                again = false
                sync()
            }
        }
    }
}

/// Asks a player without an account, where the law wants it, before anything about their use is
/// sent (docs/signed-out-data.md). The age comes first: under 16
/// counts as no, and the age itself is neither kept nor sent. Both answers look the same on
/// purpose, and closing means no.
struct UsageConsentCard: View {
    let onAnswer: (Bool) -> Void
    let onPolicy: () -> Void
    @Environment(\.uiScale) private var s
    @State private var oldEnough = false

    var body: some View {
        ZStack {
            Color.black.opacity(0.45).ignoresSafeArea().contentShape(Rectangle()).onTapGesture { onAnswer(false) }
            VStack(spacing: 12 * s) {
                Text(oldEnough ? "Share how you play?" : "How old are you?")
                    .font(Theme.font(22 * s, .black))
                    .multilineTextAlignment(.center)
                Text(oldEnough ? "If you agree, Krida sends us a random ID, your device model, system and app version, and how many matches you finish per game. It shows us what to support and improve. It isn't used for ads. You can change this in Settings." : "Your age isn't saved or sent.")
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                if oldEnough {
                    Button(action: onPolicy) {
                        Text("Privacy policy")
                            .font(Theme.font(14 * s, .black))
                            .foregroundStyle(Theme.accent)
                            .padding(.horizontal, 12 * s)
                            .padding(.vertical, 10 * s)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
                HStack(spacing: 10 * s) {
                    Button { onAnswer(false) } label: { Text(oldEnough ? "No thanks" : "Under 16").frame(maxWidth: .infinity) }
                    Button { if oldEnough { onAnswer(true) } else { oldEnough = true } } label: { Text(oldEnough ? "I agree" : "16 or over").frame(maxWidth: .infinity) }
                }
                .buttonStyle(SecondaryButtonStyle())
                .padding(.top, 6 * s)
            }
            .padding(.horizontal, 24 * s)
            .padding(.vertical, 22 * s)
            .frame(maxWidth: 420 * s)
            .nearbyCard(s)
            .foregroundStyle(Theme.ink)
            .padding(24 * s)
        }
    }
}
