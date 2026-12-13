import Foundation
import Shared
import SwiftUI

/// Active cup table: posts consensus results when the match ends (Android twin).
@MainActor
final class CupMatchRoom: ObservableObject {
    static let shared = CupMatchRoom()

    struct Outcome: Equatable {
        let status: String
        let winnerId: String?
    }

    private(set) var matchId: String?
    private(set) var gameId: String?
    private(set) var active = false
    @Published private(set) var outcome: Outcome?

    func arm(matchId: String, gameId: String) {
        self.matchId = matchId
        self.gameId = gameId
        active = true
        outcome = nil
    }

    func clear() {
        matchId = nil
        gameId = nil
        active = false
        outcome = nil
    }

    func report(mySeat: Int, places: [Int]) {
        guard active,
              let matchId,
              let gameId,
              let token = Account.shared.sessionToken,
              places.count >= 2,
              places.indices.contains(mySeat) else { return }
        let digest = Ranked.shared.digest(game: gameId, places: places.map { KotlinInt(int: Int32($0)) })
        let body: [String: Any] = [
            "digest": digest,
            "mySeat": mySeat,
            "humans": places.count,
            "places": places,
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: body),
              let encoded = matchId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
              let url = URL(string: "\(Account.api)/v1/cups/matches/\(encoded)/report") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = data
        Task {
            guard let (respData, response) = try? await URLSession.shared.data(for: req),
                  let http = response as? HTTPURLResponse,
                  (200..<300).contains(http.statusCode),
                  let json = try? JSONSerialization.jsonObject(with: respData) as? [String: Any] else { return }
            let status = json["status"] as? String ?? ""
            let winner = json["winnerId"] as? String
            await MainActor.run {
                outcome = Outcome(status: status, winnerId: winner)
            }
        }
    }
}
