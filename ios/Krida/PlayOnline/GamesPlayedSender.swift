import Foundation
import Shared

/// Sends the games this phone hosted to the relay for the "played" counter ("Players online
/// and games played" in docs/protocol.md). Starts are kept on the phone until the relay takes
/// them, so offline games count once the phone is back online. Only game ids and counts are
/// sent. Debug builds and simulators count nothing: those are tests. Same as Android
/// (`online/GamesPlayedSender.kt`).
@MainActor
final class GamesPlayedSender {
    static let shared = GamesPlayedSender()

    private static let key = "gamesPlayed"
    /// Same as PLAYED_MAX_PER_GAME in relay/src/stats.ts.
    private static let maxPerGame = 50
    private var sending = false
    #if DEBUG || targetEnvironment(simulator)
    private static let isTest = true
    #else
    private static let isTest = false
    #endif

    func start() {
        guard !Self.isTest else { return }
        GamesPlayed.shared.onStarted = { game in
            Task { @MainActor in
                GamesPlayedSender.shared.started(game)
            }
        }
        send()
    }

    private var waiting: [String: Int] {
        get { UserDefaults.standard.dictionary(forKey: Self.key) as? [String: Int] ?? [:] }
        set { UserDefaults.standard.set(newValue, forKey: Self.key) }
    }

    private func started(_ game: String) {
        waiting[game, default: 0] += 1
        send()
    }

    /// Sends what is waiting.
    func send() {
        guard !Self.isTest, !sending else { return }
        let batch = waiting.filter { $0.value > 0 }.mapValues { min($0, Self.maxPerGame) }
        guard !batch.isEmpty else { return }
        sending = true
        Task {
            let status = await post(batch)
            sending = false
            switch status {
            case 200:
                taken(batch)
                send()
            // The relay does not know these games (an older relay or a test game): drop them.
            case 400: taken(batch)
            default: break
            }
        }
    }

    private func post(_ batch: [String: Int]) async -> Int? {
        let base = Krida.shared.RELAY_URL.replacingOccurrences(of: "wss://", with: "https://")
        guard let url = URL(string: base + "/v1/played") else { return nil }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try? JSONEncoder().encode(["games": batch])
        guard let (_, response) = try? await URLSession.shared.data(for: request) else { return nil }
        return (response as? HTTPURLResponse)?.statusCode
    }

    private func taken(_ batch: [String: Int]) {
        var left = waiting
        for (game, n) in batch {
            let rest = (left[game] ?? 0) - n
            left[game] = rest > 0 ? rest : nil
        }
        waiting = left
    }
}
