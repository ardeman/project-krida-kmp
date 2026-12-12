import Foundation
import Shared

/// The online room in play, and the last ranked report for the result card.
@MainActor
final class RankedRoom: ObservableObject {
    static let shared = RankedRoom()

    struct Outcome {
        var status: String
        var rating: Int
        var delta: Int
        var tier: String
    }

    @Published var outcome: Outcome?
    private(set) var code: String?
    private(set) var active = false

    func arm(code: String, ranked: Bool) {
        self.code = code
        active = ranked
        outcome = nil
    }

    func clear() {
        code = nil
        active = false
        outcome = nil
    }

    func report(game: String, mySeat: Int, places: [Int]) {
        guard active, let code, let token = Account.shared.sessionToken, places.count >= 2, places.indices.contains(mySeat) else { return }
        let digest = Ranked.shared.digest(game: game, places: places.map { KotlinInt(int: Int32($0)) })
        let body: [String: Any] = [
            "roomId": code, "game": game, "digest": digest, "mySeat": mySeat, "humans": places.count, "places": places,
        ]
        var req = URLRequest(url: URL(string: "\(Krida.shared.RELAY_URL)/v1/ranked/report")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        URLSession.shared.dataTask(with: req) { data, response, _ in
            guard let data, let http = response as? HTTPURLResponse, http.statusCode == 200,
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let status = json["status"] as? String else { return }
            let outcome = Outcome(
                status: status,
                rating: (json["rating"] as? NSNumber)?.intValue ?? 0,
                delta: (json["delta"] as? NSNumber)?.intValue ?? 0,
                tier: json["tier"] as? String ?? ""
            )
            Task { @MainActor in self.outcome = outcome }
        }.resume()
    }
}
