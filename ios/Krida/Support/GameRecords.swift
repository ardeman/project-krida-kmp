import Foundation

/// Device-only personal bests and win counts for the result card.
enum GameRecords {
    private static let defaults = UserDefaults.standard

    struct Note {
        let newBest: Bool
        let wins: Int
        let bestPlace: Int?
    }

    static func finish(gameId: String, mySeat: Int?, place: Int?, score: Int?, won: Bool) -> Note? {
        guard mySeat != nil else { return nil }
        let winsKey = "\(gameId).wins"
        let placeKey = "\(gameId).best_place"
        let scoreKey = "\(gameId).best_score"
        var wins = defaults.integer(forKey: winsKey)
        var bestPlace = defaults.object(forKey: placeKey) as? Int
        var bestScore = defaults.object(forKey: scoreKey) as? Int
        var newBest = false
        if won {
            wins += 1
            defaults.set(wins, forKey: winsKey)
        }
        if let place, place > 0, bestPlace.map({ place < $0 }) ?? true {
            bestPlace = place
            defaults.set(place, forKey: placeKey)
            if place == 1 { newBest = true }
        }
        if let score, bestScore.map({ score > $0 }) ?? true {
            bestScore = score
            defaults.set(score, forKey: scoreKey)
            newBest = true
        }
        return Note(newBest: newBest, wins: wins, bestPlace: bestPlace)
    }
}
