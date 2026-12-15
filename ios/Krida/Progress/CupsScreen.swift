import Shared
import SwiftUI

struct CupMatchOpen: Equatable {
    let matchId: String
    let role: String
    let code: String
    let gameId: String
    let seats: Int
}

/// Weekly and Plus cups catalogue from the relay. Same layout as Android's `CupsScreen`.
struct CupsScreen: View {
    let onBack: () -> Void
    var onOpenMatch: (CupMatchOpen) -> Void = { _ in }
    /// Opened from the home strip or a reminder: straight to this cup, back leaves Cups.
    var initialCupId: String? = nil
    /// A reminder tap or the strip's Check in: check in as soon as the cup loads.
    var autoCheckIn = false
    @State private var selectedId: String?
    @State private var started = false
    @Environment(\.uiScale) private var s

    var body: some View {
        if let selectedId {
            CupDetailScreen(
                id: selectedId,
                autoCheckIn: autoCheckIn && selectedId == initialCupId,
                onBack: { if selectedId == initialCupId { onBack() } else { self.selectedId = nil } },
                onOpenMatch: onOpenMatch
            )
        } else if !started, let initialCupId {
            Color.clear.onAppear { started = true; selectedId = initialCupId }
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
    @ObservedObject private var progress = ProgressStore.shared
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
            // The frame's own scroll view already leaves room for clay shadows; this inner one
            // only scrolls, so it must not clip them.
            .scrollClipDisabled()
            .padding(16 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .task { await load() }
    }

    private func cupCard(_ cup: [String: Any]) -> some View {
        let id = cup["id"] as? String ?? ""
        let kind = cup["kind"] as? String ?? ""
        let title = cupGameName(cup["game"] as? String ?? "")
        let entryStars = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let prizes = cup["prizes"] as? [[String: Any]] ?? []
        let prize0 = prizes.isEmpty ? nil : prizeText(prizes[0])
        let status = cup["status"] as? String ?? ""
        let step = cupStep(cup)
        let start = cupMs(cup, "checkInAt")
        let short = kind == "weekly" && step == 0 && Int(progress.state.stars) < entryStars
        let open = step == 0 && (status == "upcoming" || status == "check_in")
        let chip: String = switch step {
        case 2: String(localized: "Checked in", bundle: .app)
        case 1: String(localized: "You're in", bundle: .app)
        default: String(localized: "Step 1 of 3", bundle: .app)
        }
        return VStack(alignment: .leading, spacing: 8 * s) {
            HStack {
                Text(kind == "weekly" ? "Weekly cup" : "Plus cup")
                    .font(Theme.font(12 * s, .heavy))
                    .foregroundStyle(Theme.muted)
                Spacer(minLength: 8 * s)
                if open || step > 0 {
                    Text(chip)
                        .font(Theme.font(11 * s, .heavy))
                        .foregroundStyle(step > 0 ? Theme.accent : Theme.muted)
                        .padding(.horizontal, 10 * s)
                        .frame(height: 22 * s)
                        .background(Theme.chip, in: Capsule())
                }
            }
            Text(title).font(Theme.font(18 * s, .heavy))
            Text(status == "upcoming" || status == "check_in" ? cupWhenIn(start) : statusLine(cup))
                .font(Theme.font(14 * s, .bold))
            if open {
                Text(String(format: String(localized: "Enter → check in %@ → play", bundle: .app), cupWhen(start)))
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            if let prize0 {
                Text(prize0).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.accent)
            }
            if short && open {
                Button { onOpen(id) } label: {
                    Text(String(format: String(localized: "Need %lld ★", bundle: .app), Int64(entryStars))).frame(maxWidth: .infinity)
                }
                .buttonStyle(SecondaryButtonStyle(height: 44 * s, tint: Theme.muted))
            } else if open {
                Button { onOpen(id) } label: {
                    Text(entryStars > 0
                         ? String(format: String(localized: "Enter · %lld ★", bundle: .app), Int64(entryStars))
                         : String(localized: "Enter", bundle: .app))
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(PrimaryButtonStyle(height: 44 * s))
            } else {
                Button { onOpen(id) } label: {
                    Text(String(localized: "Open", bundle: .app)).frame(maxWidth: .infinity)
                }
                .buttonStyle(SecondaryButtonStyle(height: 44 * s, tint: Theme.muted))
            }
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
    var autoCheckIn = false
    let onBack: () -> Void
    let onOpenMatch: (CupMatchOpen) -> Void
    @State private var cup: [String: Any]?
    @State private var standings: [String: Any]?
    @State private var busy = false
    @State private var now = Date()
    @State private var openedMatchId: String?
    @State private var autoDone = false
    @State private var refunded = 0
    @State private var adMissing = false
    @ObservedObject private var push = Push.shared
    @ObservedObject private var account = Account.shared
    @ObservedObject private var progress = ProgressStore.shared
    @ObservedObject private var plusStore = PlusStore.shared
    @ObservedObject private var language = Language.shared
    @Environment(\.uiScale) private var s
    @Environment(\.openURL) private var openURL

    var body: some View {
        NearbyFrame(
            title: cup.map { Text(cupName($0)) } ?? Text("Cups"),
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
                    let match = me?["match"] as? [String: Any]
                    let action = detailAction(cup)
                    let canCancel = entered && status != "ended" && status != "live"
                    let spent = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12 * s) {
                            CupSteps(cup: cup)
                            scheduleCard(
                                cup,
                                entered: entered,
                                checkedIn: checkedIn,
                                status: status,
                                count: count,
                                checkInAt: checkInAt,
                                checkInEnd: checkInEnd,
                                match: match
                            )
                            prizesCard(cup)
                            if let standings {
                                standingsCard(standings)
                            }
                            if canCancel {
                                Button(status == "upcoming" && spent > 0
                                       ? String(format: String(localized: "Cancel · %lld ★ back", bundle: .app), Int64(spent))
                                       : (status == "upcoming"
                                          ? String(localized: "Cancel", bundle: .app)
                                          : String(localized: "Leave cup", bundle: .app))) {
                                    Task { await post("cancel") }
                                }
                                .buttonStyle(SecondaryButtonStyle(height: 40 * s))
                                .disabled(busy)
                            }
                            if refunded > 0 {
                                Text(String(format: String(localized: "%lld ★ back", bundle: .app), Int64(refunded)))
                                    .font(Theme.font(13 * s, .bold))
                                    .foregroundStyle(Theme.accent)
                            }
                            HStack(spacing: 10 * s) {
                                Button("Rules") { openCupRules() }
                                    .buttonStyle(SecondaryButtonStyle(height: 48 * s))
                                if let match,
                                   (match["role"] as? String) != "bye",
                                   let code = match["code"] as? String, !code.isEmpty {
                                    Button("Open table") {
                                        openMatch(match, gameId: cup["game"] as? String ?? "")
                                    }
                                    .buttonStyle(PrimaryButtonStyle(height: 48 * s))
                                } else if action.kind == .short {
                                    shortOfStars(need: action.need)
                                } else {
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
                    }
                    .scrollClipDisabled()
                } else {
                    Text("Loading cups…")
                        .font(Theme.font(14 * s, .bold))
                        .foregroundStyle(Theme.muted)
                }
            }
            .padding(16 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .task(id: id) {
            await load()
            if autoCheckIn, !autoDone, let cup,
               cup["status"] as? String == "check_in", cupStep(cup) == 1 {
                autoDone = true
                await post("check-in")
            }
        }
        .task(id: cupStatusKey) {
            let status = cup?["status"] as? String ?? ""
            let checkedIn = (cup?["me"] as? [String: Any])?["checkedIn"] as? Bool == true
            if status == "check_in" {
                while !Task.isCancelled {
                    now = Date()
                    try? await Task.sleep(nanoseconds: 1_000_000_000)
                }
            } else if status == "live" || status == "ended" {
                if checkedIn {
                    while !Task.isCancelled {
                        await load()
                        await loadStandings()
                        try? await Task.sleep(nanoseconds: 3_000_000_000)
                    }
                } else {
                    await loadStandings()
                }
            }
        }
        .onChange(of: matchKey) { _, _ in
            guard let cup,
                  let match = (cup["me"] as? [String: Any])?["match"] as? [String: Any],
                  let matchId = match["matchId"] as? String,
                  matchId != openedMatchId,
                  (match["role"] as? String) != "bye",
                  let code = match["code"] as? String, !code.isEmpty else { return }
            openedMatchId = matchId
            openMatch(match, gameId: cup["game"] as? String ?? "")
        }
    }

    private var cupStatusKey: String {
        let status = cup?["status"] as? String ?? ""
        let checked = ((cup?["me"] as? [String: Any])?["checkedIn"] as? Bool) == true
        return "\(status)-\(checked)"
    }

    private var matchKey: String {
        ((cup?["me"] as? [String: Any])?["match"] as? [String: Any])?["matchId"] as? String ?? ""
    }

    private func scheduleCard(
        _ cup: [String: Any],
        entered: Bool,
        checkedIn: Bool,
        status: String,
        count: Int,
        checkInAt: Double,
        checkInEnd: Double,
        match: [String: Any]?
    ) -> some View {
        let spent = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text("When").font(Theme.font(12 * s, .heavy)).foregroundStyle(Theme.muted)
            if status == "upcoming" {
                Text(cupWhenIn(checkInAt, now: now)).font(Theme.font(15 * s, .bold))
                Text(entered
                     ? String(localized: "You're in. Come back then and tap Check in (20 min).", bundle: .app)
                     : String(localized: "Enter now, then come back and tap Check in (20 min).", bundle: .app))
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.muted)
                Label(push.remindersOff
                      ? String(localized: "Reminders off · turn on in Settings", bundle: .app)
                      : String(localized: "We'll send a reminder when it opens.", bundle: .app),
                      systemImage: push.remindersOff ? "bell.slash.fill" : "bell.fill")
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(entered ? Theme.accent : Theme.muted)
                if spent > 0 {
                    Text(String(
                        format: String(localized: "Cancel before %@ → %lld ★ back", bundle: .app),
                        cupClock(checkInAt), Int64(spent)
                    ))
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
                }
            } else if status == "check_in" {
                if checkedIn {
                    Text("You're checked in").font(Theme.font(18 * s, .heavy))
                    Text(String(
                        format: String(localized: "Tables are drawn at %@. Stay nearby — your first table opens here.", bundle: .app),
                        cupClock(checkInEnd)
                    ))
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.muted)
                } else {
                    Text(String(format: String(localized: "Check-in is open · closes %@", bundle: .app), cupClock(checkInEnd)))
                        .font(Theme.font(15 * s, .bold))
                }
                Text(String(
                    format: String(localized: "%@ left", bundle: .app),
                    formatLeft(checkInEnd / 1000 - now.timeIntervalSince1970)
                ))
                .font(Theme.font(14 * s, .bold))
                .foregroundStyle(Theme.accent)
                Text(String(format: String(localized: "%lld checked in", bundle: .app), Int64(count)))
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.muted)
            } else {
                Text(statusLine(cup)).font(Theme.font(15 * s, .bold))
            }
            let calledOff = cup["calledOff"] as? Bool == true
            let minPlayers = (cup["minPlayers"] as? NSNumber)?.intValue ?? 4
            if calledOff {
                Text("Not enough players")
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.accent)
                Text(String(format: String(localized: "Fewer than %lld players checked in, so no tables were drawn.", bundle: .app), Int64(minPlayers)))
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.muted)
                let back = ((cup["me"] as? [String: Any])?["refunded"] as? NSNumber)?.intValue ?? 0
                if back > 0 {
                    Text(String(format: String(localized: "Cup called off · %lld ★ back", bundle: .app), Int64(back)))
                        .font(Theme.font(14 * s, .bold))
                }
            } else if status == "upcoming" || status == "check_in" {
                Text(String(format: String(localized: "Runs with %lld or more players checked in.", bundle: .app), Int64(minPlayers)))
                    .font(Theme.font(13 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            if status == "live" && checkedIn && match == nil && !calledOff {
                Text("Finding table…")
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.accent)
            }
            if (match?["role"] as? String) == "bye" {
                Text("Bye this round")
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

    /// Enter muted with the stars you have, next to the reward ad (decisions: "Cups join flow").
    private func shortOfStars(need: Int) -> some View {
        let left = max(0, Int(Progression.shared.AD_PER_DAY) - Int(progress.state.dayAdStars))
        return HStack(spacing: 10 * s) {
            VStack(spacing: 2 * s) {
                Text(String(format: String(localized: "Need %lld ★", bundle: .app), Int64(need)))
                    .font(Theme.font(15 * s, .heavy))
                Text(String(format: String(localized: "You have %lld ★", bundle: .app), Int64(progress.state.stars)))
                    .font(Theme.font(12 * s, .bold))
            }
            .foregroundStyle(Theme.muted)
            .frame(maxWidth: .infinity, minHeight: 48 * s)
            .background(Theme.chip, in: RoundedRectangle(cornerRadius: 14 * s, style: .continuous))
            .accessibilityElement(children: .combine)
            if left > 0 {
                Button(String(format: String(localized: "Watch an ad · +%lld ★", bundle: .app), Int64(Progression.shared.AD_STARS))) {
                    Ads.shared.rewardedForStars {
                        _ = progress.watchAd()
                        adMissing = false
                    } onUnavailable: {
                        adMissing = true
                    }
                }
                .buttonStyle(PrimaryButtonStyle(height: 48 * s))
            } else {
                Text("Come back tomorrow")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
        }
        .overlay(alignment: .bottomTrailing) {
            if adMissing {
                Text("Ad isn't ready")
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .offset(y: 16 * s)
            }
        }
    }

    private func prizesCard(_ cup: [String: Any]) -> some View {
        let prizes = cup["prizes"] as? [[String: Any]] ?? []
        let kind = cup["kind"] as? String ?? ""
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text("Prizes").font(Theme.font(12 * s, .heavy)).foregroundStyle(Theme.muted)
            ForEach(prizes.indices, id: \.self) { i in
                let p = prizes[i]
                let place = (p["place"] as? NSNumber)?.intValue ?? 0
                Text("\(place). \(prizeText(p))").font(Theme.font(15 * s, .bold))
            }
            if kind == "weekly", (prizes.first?["points"] as? NSNumber)?.intValue ?? 0 > 0 {
                Text("Redeem for Krida merch on the website")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .nearbyCard(s)
    }

    private func standingsCard(_ standings: [String: Any]) -> some View {
        let format = standings["format"] as? String ?? "swiss"
        return VStack(alignment: .leading, spacing: 8 * s) {
            Text(format == "bracket" ? "Bracket" : "Standings")
                .font(Theme.font(12 * s, .heavy))
                .foregroundStyle(Theme.muted)
            if format == "bracket" {
                let rounds = standings["rounds"] as? [[String: Any]] ?? []
                ForEach(rounds.indices, id: \.self) { ri in
                    let matches = rounds[ri]["matches"] as? [[String: Any]] ?? []
                    ForEach(matches.indices, id: \.self) { i in
                        let m = matches[i]
                        let a = (m["a"] as? [String: Any])?["name"] as? String ?? "—"
                        let b = (m["b"] as? [String: Any])?["name"] as? String ?? "—"
                        let you = m["you"] as? Bool == true
                        let live = m["live"] as? Bool == true
                        let voided = m["void"] as? Bool == true
                        let suffix = voided
                            ? " · Match void · see Rules"
                            : (live ? " · Live" : (you ? " · You" : ""))
                        Text("\(a) vs \(b)\(suffix)")
                            .font(Theme.font(14 * s, .bold))
                            .foregroundStyle(you || live ? Theme.accent : Theme.ink)
                    }
                }
            } else {
                let rows = standings["rows"] as? [[String: Any]] ?? []
                if rows.isEmpty {
                    Text("No standings yet")
                        .font(Theme.font(14 * s, .bold))
                        .foregroundStyle(Theme.muted)
                }
                ForEach(rows.indices, id: \.self) { i in
                    let r = rows[i]
                    let rank = (r["rank"] as? NSNumber)?.intValue ?? 0
                    let name = r["name"] as? String ?? ""
                    let w = (r["w"] as? NSNumber)?.intValue ?? 0
                    let l = (r["l"] as? NSNumber)?.intValue ?? 0
                    let you = r["you"] as? Bool == true
                    Text("\(rank). \(name)  \(w)–\(l)")
                        .font(Theme.font(14 * s, .bold))
                        .foregroundStyle(you ? Theme.accent : Theme.ink)
                }
            }
            if standings["prizesAwarded"] as? Bool == true {
                Text("Prizes credited")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.accent)
            }
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .nearbyCard(s)
    }

    private enum Kind { case muted, enter, checkIn, short }
    private struct Action { let label: String; let enabled: Bool; let kind: Kind; var need = 0 }

    private func detailAction(_ cup: [String: Any]) -> Action {
        let kind = cup["kind"] as? String ?? ""
        let need = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let status = cup["status"] as? String ?? ""
        let me = cup["me"] as? [String: Any]
        let entered = me?["entered"] as? Bool == true
        let checkedIn = me?["checkedIn"] as? Bool == true
        let stars = Int(progress.state.stars)
        let plusOk = plusStore.status == .active || plusStore.status == .grace
        if cup["calledOff"] as? Bool == true {
            return Action(label: String(localized: "Cup called off", bundle: .app), enabled: false, kind: .muted)
        }
        if account.user == nil {
            return Action(label: String(localized: "Sign in", bundle: .app), enabled: false, kind: .muted)
        }
        if kind == "plus" && !plusOk && !entered {
            return Action(label: String(localized: "Krida Plus required", bundle: .app), enabled: false, kind: .muted)
        }
        if kind == "weekly" && !entered && stars < need && (status == "upcoming" || status == "check_in") {
            return Action(
                label: String(format: String(localized: "Need %lld ★", bundle: .app), Int64(need)),
                enabled: false,
                kind: .short,
                need: need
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

    private func openMatch(_ match: [String: Any], gameId: String) {
        let role = match["role"] as? String ?? "guest"
        let code = match["code"] as? String ?? ""
        let seats = (match["seats"] as? NSNumber)?.intValue ?? 2
        guard !code.isEmpty else { return }
        let matchId = match["matchId"] as? String ?? ""
        onOpenMatch(CupMatchOpen(matchId: matchId, role: role, code: code, gameId: gameId, seats: seats))
    }

    private func openCupRules() {
        let url = language.code == .id ? Krida.shared.CUP_RULES_URL_ID : Krida.shared.CUP_RULES_URL_EN
        if let link = URL(string: url) { openURL(link) }
    }

    private func load() async {
        let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
        cup = await cupsGet(
            "\(Krida.shared.RELAY_URL)/v1/cups/\(encoded)",
            token: account.sessionToken
        )
    }

    private func loadStandings() async {
        let encoded = id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? id
        standings = await cupsGet(
            "\(Krida.shared.RELAY_URL)/v1/cups/\(encoded)/standings",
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
            await MainActor.run { StarSync.shared.relayStars(stars.int32Value) }
        }
        await MainActor.run {
            cup = json
            refunded = (json["refunded"] as? NSNumber)?.intValue ?? 0
            switch action {
            case "enter":
                CupReminders.schedule(json)
                Push.shared.askForCups()
            default:
                CupReminders.cancel(id)
            }
            Task { await CupsHome.shared.refresh() }
        }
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

private func formatLeft(_ seconds: TimeInterval) -> String {
    let total = max(0, Int(seconds))
    return String(format: "%d:%02d", total / 60, total % 60)
}

/// One prize line in the app's language, from the relay's numbers; the relay's English
/// `label` is only a fallback for an older relay.
fileprivate func prizeText(_ p: [String: Any]) -> String {
    var parts: [String] = []
    if let stars = (p["stars"] as? NSNumber)?.intValue, stars > 0 { parts.append("\(stars) ★") }
    if p["item"] as? String == "title_cup" { parts.append(String(localized: "Cup champion", bundle: .app)) }
    if let points = (p["points"] as? NSNumber)?.intValue, points > 0 {
        parts.append(String(format: String(localized: "%d prize points", bundle: .app), points))
    }
    return parts.isEmpty ? (p["label"] as? String ?? "") : parts.joined(separator: " + ")
}
