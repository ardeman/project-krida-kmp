import Foundation
import Shared

/// Tells the relay about a player without an account, for the owner's user list ("Players without
/// an account" in docs/protocol.md): a random id made here, the phone, and finished matches per
/// game. Signing in removes it from the relay. Same as Android (`online/InstallReport.kt`).
@MainActor
final class InstallReport {
    static let shared = InstallReport()

    /// Off (owner, 2026-12-30) until both stores' data forms and the EU/UK consent question are
    /// settled: no id is made and nothing is sent while signed out. See docs/status.md.
    private static let signedOutReports = false

    private static let idKey = "install.id"
    /// Matches from before the last sign-out; they belong to that account.
    private static let beforeKey = "install.before"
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

    /// After a launch, a finished match, a sign-in and now and then on the menu.
    func sync() {
        if sending { again = true; return }
        let saved = defaults.string(forKey: Self.idKey)
        if Account.shared.sessionToken != nil {
            guard let saved else { return }
            post(Report(id: saved, gone: true)) { [defaults] in defaults.removeObject(forKey: Self.idKey) }
            return
        }
        guard Self.signedOutReports else { return }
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
