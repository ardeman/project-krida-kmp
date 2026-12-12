import Shared
import SwiftUI

/// Per-game leaderboard from the relay. Same layout as Android's `RanksScreen`.
struct RanksScreen: View {
    let game: String
    let onBack: () -> Void
    @State private var scope = "global"
    @State private var period = "season"
    @State private var rows: [[String: Any]] = []
    @State private var you: [String: Any]?
    @ObservedObject private var account = Account.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        NearbyFrame(title: Text("Ranks"), subtitle: gameTitle(game), online: true, backLabel: "Back", onBack: onBack) {
            VStack(alignment: .leading, spacing: 10 * s) {
                Segmented(
                    options: [("global", "Global", nil), ("friends", "Friends", nil)],
                    selection: $scope, label: "Ranks"
                )
                Segmented(
                    options: [("week", "This week", nil), ("season", "Season", nil)],
                    selection: $period, label: "Season"
                )
                if account.user == nil {
                    Text("Sign in to play ranked").font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 8 * s) {
                            if rows.isEmpty {
                                Text(scope == "friends" ? "Add friends to compare" : "No ranked games yet")
                                    .font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                            } else {
                                ForEach(rows.indices, id: \.self) { i in
                                    rankRow(rows[i])
                                }
                            }
                        }
                    }
                    if let you { rankRow(you, forceYou: true) }
                    if period == "season" {
                        let days = Int64(Season.shared.daysLeft(epochMs: Int64(Date().timeIntervalSince1970 * 1000)))
                        Text(String(
                            format: String(localized: "Season ends in %lldd · Gold frame for top 100", bundle: .app),
                            days
                        ))
                        .font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted)
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(16 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .nearbyCard(s)
        }
        .task(id: "\(game)-\(scope)-\(period)-\(account.user != nil)") { await load() }
    }

    private func rankRow(_ row: [String: Any], forceYou: Bool = false) -> some View {
        let place = (row["place"] as? NSNumber)?.intValue ?? 0
        let name = forceYou ? String(localized: "You", bundle: .app) : (row["name"] as? String ?? "")
        let score = (row["score"] as? NSNumber)?.intValue ?? 0
        let mine = forceYou || (row["you"] as? Bool) == true
        let title = (row["title"] as? String) == "title_top100"
            ? " · \(String(localized: "Top 100", bundle: .app))" : ""
        return HStack {
            Text("\(place > 0 ? "\(place)" : "–")  \(name)\(title)")
                .font(Theme.font(15 * s, mine ? .black : .bold))
            Spacer()
            Text("\(score)").font(Theme.font(15 * s, .black)).foregroundStyle(mine ? Theme.accent : Theme.muted)
        }
    }

    private func load() async {
        guard let token = account.sessionToken,
              let url = URL(string: "\(Krida.shared.RELAY_URL)/v1/ranked?game=\(game)&scope=\(scope)&period=\(period)") else {
            rows = []
            you = nil
            return
        }
        var req = URLRequest(url: url)
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let http = response as? HTTPURLResponse, http.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            rows = []
            you = nil
            return
        }
        rows = json["rows"] as? [[String: Any]] ?? []
        you = json["you"] as? [String: Any]
    }
}
