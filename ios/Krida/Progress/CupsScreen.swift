import Shared
import SwiftUI

/// Weekly and Plus cups catalogue from the relay. Same layout as Android's `CupsScreen`.
struct CupsScreen: View {
    let onBack: () -> Void
    @State private var selectedId: String?
    @Environment(\.uiScale) private var s

    var body: some View {
        if let selectedId {
            CupDetailScreen(id: selectedId, onBack: { self.selectedId = nil })
        } else {
            CupsHubScreen(onBack: onBack, onOpen: { selectedId = $0 })
        }
    }
}

private struct CupsHubScreen: View {
    let onBack: () -> Void
    let onOpen: (String) -> Void
    @State private var weekly: [String: Any]?
    @State private var plusFirst: [String: Any]?
    @Environment(\.uiScale) private var s

    var body: some View {
        NearbyFrame(
            title: Text("Cups"),
            subtitle: Text("Weekly and Plus cups"),
            online: true,
            backLabel: "Back",
            onBack: onBack
        ) {
            ScrollView {
                VStack(alignment: .leading, spacing: 12 * s) {
                    if let weekly {
                        cupCard(weekly)
                    } else {
                        Text("Loading cups…")
                            .font(Theme.font(14 * s, .bold))
                            .foregroundStyle(Theme.muted)
                    }
                    if let plusFirst {
                        cupCard(plusFirst)
                    }
                }
            }
            .padding(16 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .task { await load() }
    }

    private func cupCard(_ cup: [String: Any]) -> some View {
        let id = cup["id"] as? String ?? ""
        let kind = cup["kind"] as? String ?? ""
        let title = cup["title"] as? String ?? ""
        let entryStars = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let prizes = cup["prizes"] as? [[String: Any]] ?? []
        let prize0 = prizes.first?["label"] as? String
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text(kind == "weekly" ? "Weekly cup" : "Plus cup")
                .font(Theme.font(12 * s, .heavy))
                .foregroundStyle(Theme.muted)
            Text(title).font(Theme.font(18 * s, .heavy))
            Text(statusLine(cup)).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
            if let prize0 {
                Text(prize0).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.accent)
            }
            Button(entryStars > 0
                   ? String(format: String(localized: "Enter · %lld ★", bundle: .app), Int64(entryStars))
                   : String(localized: "Enter", bundle: .app)) {
                onOpen(id)
            }
            .buttonStyle(PrimaryButtonStyle(height: 44 * s))
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .nearbyCard(s)
    }

    private func load() async {
        guard let url = URL(string: "\(Krida.shared.RELAY_URL)/v1/cups"),
              let (data, _) = try? await URLSession.shared.data(from: url),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            weekly = nil
            plusFirst = nil
            return
        }
        weekly = json["weekly"] as? [String: Any]
        let plus = json["plus"] as? [[String: Any]] ?? []
        plusFirst = plus.first
    }
}

private struct CupDetailScreen: View {
    let id: String
    let onBack: () -> Void
    @State private var cup: [String: Any]?
    @ObservedObject private var account = Account.shared
    @ObservedObject private var progress = ProgressStore.shared
    @ObservedObject private var plusStore = PlusStore.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        NearbyFrame(
            title: Text(cup?["title"] as? String ?? "Cups"),
            subtitle: Text("Prizes before you enter"),
            online: true,
            backLabel: "Back",
            onBack: onBack
        ) {
            Group {
                if let cup {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12 * s) {
                            scheduleCard(cup)
                            prizesCard(cup)
                            HStack(spacing: 10 * s) {
                                Button("Rules") {}
                                    .buttonStyle(SecondaryButtonStyle(height: 48 * s))
                                Button(enterActionLabel(cup)) {}
                                    .buttonStyle(PrimaryButtonStyle(height: 48 * s))
                                    .disabled(true)
                            }
                        }
                    }
                } else {
                    Text("Loading cups…")
                        .font(Theme.font(14 * s, .bold))
                        .foregroundStyle(Theme.muted)
                }
            }
            .padding(16 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .task(id: id) { await load() }
    }

    private func scheduleCard(_ cup: [String: Any]) -> some View {
        let start = (cup["checkInAt"] as? NSNumber)?.doubleValue ?? 0
        let end = (cup["checkInEnd"] as? NSNumber)?.doubleValue ?? 0
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text("Schedule").font(Theme.font(12 * s, .heavy)).foregroundStyle(Theme.muted)
            Text(String(
                format: String(localized: "Check-in %@ – %@", bundle: .app),
                formatTime(start), formatTime(end)
            ))
            .font(Theme.font(15 * s, .bold))
            Text(statusLine(cup)).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
            Text("Apple and Google are not sponsors.")
                .font(Theme.font(12 * s, .bold))
                .foregroundStyle(Theme.muted)
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .nearbyCard(s)
    }

    private func prizesCard(_ cup: [String: Any]) -> some View {
        let prizes = cup["prizes"] as? [[String: Any]] ?? []
        let kind = cup["kind"] as? String ?? ""
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text("Prizes").font(Theme.font(12 * s, .heavy)).foregroundStyle(Theme.muted)
            ForEach(prizes.indices, id: \.self) { i in
                let p = prizes[i]
                let place = (p["place"] as? NSNumber)?.intValue ?? 0
                let label = p["label"] as? String ?? ""
                Text("\(place). \(label)").font(Theme.font(15 * s, .bold))
            }
            if kind == "plus" {
                Text("Redeem for Krida merch on the website")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .nearbyCard(s)
    }

    private func enterActionLabel(_ cup: [String: Any]) -> String {
        let kind = cup["kind"] as? String ?? ""
        let need = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let stars = Int(progress.state.stars)
        let plusOk = plusStore.status == .active || plusStore.status == .grace
        if account.user == nil { return String(localized: "Sign in", bundle: .app) }
        if kind == "plus" && !plusOk { return String(localized: "Krida Plus required", bundle: .app) }
        if kind == "weekly" && stars < need {
            return String(format: String(localized: "Need %lld ★", bundle: .app), Int64(need))
        }
        return String(localized: "Opens at check-in", bundle: .app)
    }

    private func load() async {
        let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
        guard let url = URL(string: "\(Krida.shared.RELAY_URL)/v1/cups/\(encoded)"),
              let (data, _) = try? await URLSession.shared.data(from: url),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            cup = nil
            return
        }
        cup = json
    }
}

private func statusLine(_ cup: [String: Any]) -> String {
    switch cup["status"] as? String {
    case "check_in": return String(localized: "Check-in open", bundle: .app)
    case "live": return String(localized: "Live", bundle: .app)
    case "ended": return String(localized: "Ended", bundle: .app)
    default: return String(localized: "Upcoming", bundle: .app)
    }
}

private func formatTime(_ ms: Double) -> String {
    guard ms > 0 else { return "—" }
    let f = DateFormatter()
    f.dateStyle = .medium
    f.timeStyle = .short
    return f.string(from: Date(timeIntervalSince1970: ms / 1000))
}
