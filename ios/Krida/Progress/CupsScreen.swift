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
        guard let json = await cupsGet("\(Krida.shared.RELAY_URL)/v1/cups", token: Account.shared.sessionToken) else {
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
    @State private var busy = false
    @State private var now = Date()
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
                    let status = cup["status"] as? String ?? ""
                    let me = cup["me"] as? [String: Any]
                    let entered = me?["entered"] as? Bool == true
                    let checkedIn = me?["checkedIn"] as? Bool == true
                    let count = (cup["checkedInCount"] as? NSNumber)?.intValue ?? 0
                    let checkInAt = (cup["checkInAt"] as? NSNumber)?.doubleValue ?? 0
                    let checkInEnd = (cup["checkInEnd"] as? NSNumber)?.doubleValue ?? 0
                    let action = detailAction(cup)
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12 * s) {
                            scheduleCard(
                                cup,
                                entered: entered,
                                checkedIn: checkedIn,
                                status: status,
                                count: count,
                                checkInAt: checkInAt,
                                checkInEnd: checkInEnd
                            )
                            prizesCard(cup)
                            HStack(spacing: 10 * s) {
                                if entered && status != "ended" && status != "live" {
                                    Button("Cancel") { Task { await post("cancel") } }
                                        .buttonStyle(SecondaryButtonStyle(height: 48 * s))
                                        .disabled(busy)
                                } else {
                                    Button("Rules") {}
                                        .buttonStyle(SecondaryButtonStyle(height: 48 * s))
                                }
                                Button(action.label) {
                                    guard action.enabled, !busy else { return }
                                    if action.kind == .enter {
                                        Task { await post("enter") }
                                    } else if action.kind == .checkIn {
                                        Task { await post("check-in") }
                                    }
                                }
                                .buttonStyle(PrimaryButtonStyle(height: 48 * s))
                                .disabled(!action.enabled || busy)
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
        .task(id: cup?["status"] as? String) {
            guard (cup?["status"] as? String) == "check_in" else { return }
            while !Task.isCancelled {
                now = Date()
                try? await Task.sleep(nanoseconds: 1_000_000_000)
            }
        }
    }

    private func scheduleCard(
        _ cup: [String: Any],
        entered: Bool,
        checkedIn: Bool,
        status: String,
        count: Int,
        checkInAt: Double,
        checkInEnd: Double
    ) -> some View {
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text("Schedule").font(Theme.font(12 * s, .heavy)).foregroundStyle(Theme.muted)
            Text(String(
                format: String(localized: "Check-in %@ – %@", bundle: .app),
                formatTime(checkInAt), formatTime(checkInEnd)
            ))
            .font(Theme.font(15 * s, .bold))
            Text(statusLine(cup)).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
            if status == "check_in" {
                Text(String(
                    format: String(localized: "%@ left", bundle: .app),
                    formatLeft(checkInEnd / 1000 - now.timeIntervalSince1970)
                ))
                .font(Theme.font(14 * s, .bold))
                .foregroundStyle(Theme.accent)
                Text(String(
                    format: String(localized: "%lld checked in", bundle: .app),
                    Int64(count)
                ))
                .font(Theme.font(14 * s, .bold))
                .foregroundStyle(Theme.muted)
            }
            if entered && !checkedIn && status == "upcoming" {
                Text(String(
                    format: String(localized: "You're in · check-in %@", bundle: .app),
                    formatTime(checkInAt)
                ))
                .font(Theme.font(14 * s, .bold))
                .foregroundStyle(Theme.accent)
            }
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

    private enum Kind { case muted, enter, checkIn }
    private struct Action { let label: String; let enabled: Bool; let kind: Kind }

    private func detailAction(_ cup: [String: Any]) -> Action {
        let kind = cup["kind"] as? String ?? ""
        let need = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let status = cup["status"] as? String ?? ""
        let me = cup["me"] as? [String: Any]
        let entered = me?["entered"] as? Bool == true
        let checkedIn = me?["checkedIn"] as? Bool == true
        let stars = Int(progress.state.stars)
        let plusOk = plusStore.status == .active || plusStore.status == .grace
        if account.user == nil {
            return Action(label: String(localized: "Sign in", bundle: .app), enabled: false, kind: .muted)
        }
        if kind == "plus" && !plusOk && !entered {
            return Action(label: String(localized: "Krida Plus required", bundle: .app), enabled: false, kind: .muted)
        }
        if kind == "weekly" && !entered && stars < need {
            return Action(
                label: String(format: String(localized: "Need %lld ★", bundle: .app), Int64(need)),
                enabled: false,
                kind: .muted
            )
        }
        if entered && checkedIn {
            return Action(label: String(localized: "Checked in", bundle: .app), enabled: false, kind: .muted)
        }
        if entered && status == "check_in" {
            return Action(label: String(localized: "Check in", bundle: .app), enabled: true, kind: .checkIn)
        }
        if entered {
            return Action(label: String(localized: "You're in", bundle: .app), enabled: false, kind: .muted)
        }
        if status == "ended" || status == "live" {
            return Action(label: String(localized: "Ended", bundle: .app), enabled: false, kind: .muted)
        }
        let entryStars = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let label = entryStars > 0
            ? String(format: String(localized: "Enter · %lld ★", bundle: .app), Int64(entryStars))
            : String(localized: "Enter", bundle: .app)
        return Action(label: label, enabled: true, kind: .enter)
    }

    private func load() async {
        let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
        cup = await cupsGet(
            "\(Krida.shared.RELAY_URL)/v1/cups/\(encoded)",
            token: account.sessionToken
        )
    }

    private func post(_ action: String) async {
        busy = true
        defer { busy = false }
        let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
        guard let token = account.sessionToken,
              let url = URL(string: "\(Krida.shared.RELAY_URL)/v1/cups/\(encoded)/\(action)") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = Data("{}".utf8)
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let http = response as? HTTPURLResponse,
              (200..<300).contains(http.statusCode),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        if let stars = json["stars"] as? NSNumber {
            await MainActor.run { progress.setStarsFromRelay(stars.int32Value) }
        }
        await MainActor.run { cup = json }
    }
}

private func cupsGet(_ urlString: String, token: String?) async -> [String: Any]? {
    guard let url = URL(string: urlString) else { return nil }
    var req = URLRequest(url: url)
    if let token {
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
    }
    guard let (data, _) = try? await URLSession.shared.data(for: req),
          let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
    return json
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

private func formatLeft(_ seconds: TimeInterval) -> String {
    let total = max(0, Int(seconds))
    return String(format: "%d:%02d", total / 60, total % 60)
}
