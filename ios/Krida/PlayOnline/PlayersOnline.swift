import Foundation
import Shared

/// People connected to online rooms, per game id, for the home game cards ("Players online"
/// in docs/protocol.md). Same endpoint as Android (`online/PlayersOnline.kt`).
@MainActor
final class PlayersOnline: ObservableObject {
    static let shared = PlayersOnline()

    /// Game id to people online; empty until the first answer or when the relay is out of reach.
    @Published private(set) var counts: [String: Int] = [:]

    private struct Stats: Decodable {
        let games: [String: Int]
    }

    func refresh() async {
        let base = Krida.shared.RELAY_URL.replacingOccurrences(of: "wss://", with: "https://")
        guard let url = URL(string: base + "/v1/stats"),
              let (data, response) = try? await URLSession.shared.data(from: url),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let stats = try? JSONDecoder().decode(Stats.self, from: data) else { return }
        counts = stats.games
    }
}
