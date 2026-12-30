import Shared
import SwiftUI
import UserNotifications

// Revised Cups join flow (docs/mockups/tournaments.md, "Revised join flow"): local times,
// the three steps, reminders scheduled on the phone, and the Cups strip on home.
// Android's counterpart is `progress/CupsHome.kt`.

// MARK: - Local time

/// Time zone name players know: WIB / WITA / WIT in Indonesia, else the system short name.
func cupZoneName(_ zone: TimeZone = .current) -> String {
    switch zone.identifier {
    case "Asia/Jakarta", "Asia/Pontianak": return "WIB"
    case "Asia/Makassar": return "WITA"
    case "Asia/Jayapura": return "WIT"
    default: return zone.abbreviation() ?? "UTC"
    }
}

private func cupLocale() -> Locale {
    Locale(identifier: Language.shared.code == .id ? "id_ID" : "en_US")
}

/// "21.00 WIB" (Indonesian) or "21:00 WIB" (English).
func cupClock(_ ms: Double) -> String {
    guard ms > 0 else { return "—" }
    let f = DateFormatter()
    f.locale = cupLocale()
    f.dateFormat = Language.shared.code == .id ? "HH.mm" : "HH:mm"
    return "\(f.string(from: Date(timeIntervalSince1970: ms / 1000))) \(cupZoneName())"
}

/// "6 Jan 21.00 WIB" (Indonesian) or "6 Jan 21:00 WIB" (English).
func cupDay(_ ms: Double) -> String {
    let f = DateFormatter()
    f.locale = cupLocale()
    f.dateFormat = "d MMM"
    return "\(f.string(from: Date(timeIntervalSince1970: ms / 1000))) \(cupClock(ms))"
}

/// "Sab 21.00 WIB", "Sat 21:00 WIB", or "today 20:00 WIB" / "tomorrow …".
func cupWhen(_ ms: Double, now: Date = Date()) -> String {
    guard ms > 0 else { return "—" }
    let date = Date(timeIntervalSince1970: ms / 1000)
    let cal = Calendar.current
    let day: String
    if cal.isDate(date, inSameDayAs: now) {
        day = String(localized: "today", bundle: .app)
    } else if let tomorrow = cal.date(byAdding: .day, value: 1, to: now), cal.isDate(date, inSameDayAs: tomorrow) {
        day = String(localized: "tomorrow", bundle: .app)
    } else {
        let f = DateFormatter()
        f.locale = cupLocale()
        f.dateFormat = "EEE"
        day = f.string(from: date)
    }
    return "\(day) \(cupClock(ms))"
}

/// "in 2 days" / "in 3h" / "in 25 min"; empty once the time has passed.
func cupIn(_ ms: Double, now: Date = Date()) -> String {
    let seconds = ms / 1000 - now.timeIntervalSince1970
    guard seconds > 0 else { return "" }
    let minutes = Int((seconds / 60).rounded(.up))
    if minutes < 60 {
        return String(format: String(localized: "in %lld min", bundle: .app), Int64(minutes))
    }
    let hours = minutes / 60
    if hours < 24 {
        return String(format: String(localized: "in %lldh", bundle: .app), Int64(hours))
    }
    return String(format: String(localized: "in %lld days", bundle: .app), Int64((hours + 12) / 24))
}

/// "Sat 21:00 WIB · in 2 days".
func cupWhenIn(_ ms: Double, now: Date = Date()) -> String {
    let rel = cupIn(ms, now: now)
    return rel.isEmpty ? cupWhen(ms, now: now) : "\(cupWhen(ms, now: now)) · \(rel)"
}

/// "Weekly cup · Ludo" / "Plus cup · Ludo".
func cupName(_ cup: [String: Any]) -> String {
    let game = cupGameName(cup["game"] as? String ?? "")
    let format = (cup["kind"] as? String) == "plus"
        ? String(localized: "Plus cup · %@", bundle: .app)
        : String(localized: "Weekly cup · %@", bundle: .app)
    return String(format: format, game)
}

/// The cup's game in the app's language.
func cupGameName(_ id: String) -> String {
    switch id {
    case UlarTanggaGame.shared.id: String(localized: "Snakes & ladders", bundle: .app)
    case LudoGame.shared.id: String(localized: "Ludo", bundle: .app)
    case PerangKapalGame.shared.id: String(localized: "Perang kapal", bundle: .app)
    case GapleGame.shared.id: String(localized: "Gaple", bundle: .app)
    case WerewolfGame.shared.id: String(localized: "Werewolf", bundle: .app)
    case PenyusupSettings.gameId: String(localized: "Impostor", bundle: .app)
    case KataSettings.gameId: kataText("title")
    case UrutSettings.gameId: urutText("title")
    case BalokGame.shared.id: String(localized: "Balok", bundle: .app)
    default: String(localized: "Congklak", bundle: .app)
    }
}

/// Where the player is: 0 Enter, 1 Check in, 2 Play.
func cupStep(_ cup: [String: Any]) -> Int {
    let me = cup["me"] as? [String: Any]
    if me?["checkedIn"] as? Bool == true { return 2 }
    if me?["entered"] as? Bool == true { return 1 }
    return 0
}

func cupMs(_ cup: [String: Any], _ key: String) -> Double {
    (cup[key] as? NSNumber)?.doubleValue ?? 0
}

// MARK: - Reminders

/// Local notifications for a cup the player entered: when check-in opens, and 5 minutes
/// before it closes. Scheduled on this phone, so no relay push is needed (decisions:
/// "Cups join flow"). A tap opens the cup and checks in (`Push.openedCup`).
@MainActor
enum CupReminders {
    static let lateLead: Double = 5 * 60_000

    static func ids(_ cupId: String) -> [String] { ["cup.\(cupId).open", "cup.\(cupId).late"] }

    /// Idempotent: the same identifiers replace earlier requests.
    static func schedule(_ cup: [String: Any]) {
        guard let cupId = cup["id"] as? String else { return }
        let start = cupMs(cup, "checkInAt")
        let end = cupMs(cup, "checkInEnd")
        let game = cupGameName(cup["game"] as? String ?? "")
        let center = UNUserNotificationCenter.current()
        let nowMs = Date().timeIntervalSince1970 * 1000
        let items: [(String, Double, String, String)] = [
            (
                ids(cupId)[0], start,
                String(format: String(localized: "%@ cup check-in is open", bundle: .app), game),
                String(format: String(localized: "Tap to check in · closes %@", bundle: .app), cupClock(end))
            ),
            (
                ids(cupId)[1], end - lateLead,
                String(localized: "5 minutes left to check in", bundle: .app),
                String(format: String(localized: "%@ cup check-in is open", bundle: .app), game)
            ),
        ]
        for (id, at, title, body) in items {
            guard at > nowMs + 1000 else { continue }
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = body
            content.sound = .default
            content.userInfo = ["cupId": cupId]
            let trigger = UNTimeIntervalNotificationTrigger(timeInterval: (at - nowMs) / 1000, repeats: false)
            center.add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
        }
    }

    static func cancel(_ cupId: String) {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ids(cupId))
    }

    /// Keeps this phone's reminders in step with the relay (entries made on another phone,
    /// a cancel, a check-in).
    static func sync(_ cups: [[String: Any]]) {
        for cup in cups {
            guard let cupId = cup["id"] as? String else { continue }
            let me = cup["me"] as? [String: Any]
            let status = cup["status"] as? String ?? ""
            let waiting = me?["entered"] as? Bool == true && me?["checkedIn"] as? Bool != true
            if waiting && (status == "upcoming" || status == "check_in") {
                schedule(cup)
            } else {
                cancel(cupId)
            }
        }
    }
}

// MARK: - Home strip

/// The catalogue for the home strip, refreshed while the menu shows.
@MainActor
final class CupsHome: ObservableObject {
    static let shared = CupsHome()
    @Published private(set) var cups: [[String: Any]] = []

    func refresh() async {
        guard let url = URL(string: "\(Krida.shared.RELAY_URL)/v1/cups") else { return }
        var req = URLRequest(url: url)
        if let token = Account.shared.sessionToken {
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        guard let (data, _) = try? await URLSession.shared.data(for: req),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        var list: [[String: Any]] = []
        if let weekly = json["weekly"] as? [String: Any] { list.append(weekly) }
        list += json["plus"] as? [[String: Any]] ?? []
        cups = list
        syncRefunds(list)
        if Account.shared.sessionToken != nil { CupReminders.sync(list) }
    }

    private var refundsSynced: Set<String> = []

    /// A called-off cup gave stars back on the relay: pull them in once.
    private func syncRefunds(_ list: [[String: Any]]) {
        var fresh = false
        for cup in list where cup["calledOff"] as? Bool == true {
            let back = ((cup["me"] as? [String: Any])?["refunded"] as? NSNumber)?.intValue ?? 0
            if back > 0, let id = cup["id"] as? String, refundsSynced.insert(id).inserted { fresh = true }
        }
        if fresh { StarSync.shared.sync() }
    }

    /// Refreshes while the menu shows (sign-in changes restart it).
    func poll() async {
        while !Task.isCancelled {
            await refresh()
            try? await Task.sleep(nanoseconds: 30_000_000_000)
        }
    }

    /// The one cup the strip shows: yours in play or check-in first, then yours upcoming,
    /// then the weekly cup while it can still be entered.
    var featured: [String: Any]? {
        func mine(_ c: [String: Any]) -> Bool { (c["me"] as? [String: Any])?["entered"] as? Bool == true }
        func status(_ c: [String: Any]) -> String { c["status"] as? String ?? "" }
        if let c = cups.first(where: { mine($0) && ["check_in", "live"].contains(status($0)) }) { return c }
        if let c = cups.first(where: { mine($0) && status($0) == "upcoming" }) { return c }
        if let weekly = cups.first, ["upcoming", "check_in"].contains(status(weekly)) { return weekly }
        return nil
    }
}

/// One line under the home header: the cup, its local time and the next step.
struct CupsStrip: View {
    let onOpen: (_ cupId: String, _ checkIn: Bool) -> Void
    let onSignIn: () -> Void
    @ObservedObject private var home = CupsHome.shared
    @ObservedObject private var account = Account.shared
    @ObservedObject private var push = Push.shared
    @ObservedObject private var language = Language.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        // The menu runs `CupsHome.poll()`; an empty view here would never start a task.
        if let cup = home.featured {
            content(cup)
        }
    }

    private func content(_ cup: [String: Any]) -> some View {
        let id = cup["id"] as? String ?? ""
        let status = cup["status"] as? String ?? ""
        let me = cup["me"] as? [String: Any]
        let entered = me?["entered"] as? Bool == true
        let checkedIn = me?["checkedIn"] as? Bool == true
        let match = me?["match"] as? [String: Any]
        let start = cupMs(cup, "checkInAt")
        let end = cupMs(cup, "checkInEnd")
        let name = cupName(cup)
        let now = Date()
        let _ = language.code

        var title = name
        var detail = ""
        var button: String?
        var hot = false
        var checkIn = false
        if account.user == nil {
            detail = String(format: String(localized: "Check-in %@", bundle: .app), cupWhenIn(start, now: now))
            button = String(localized: "Sign in", bundle: .app)
        } else if !entered {
            if status == "check_in" {
                detail = String(format: String(localized: "Check-in is open · closes %@", bundle: .app), cupClock(end))
            } else {
                detail = String(format: String(localized: "Check-in %@", bundle: .app), cupWhenIn(start, now: now))
            }
            button = String(localized: "Enter", bundle: .app)
        } else if cup["calledOff"] as? Bool == true {
            title = String(localized: "Not enough players", bundle: .app)
            let back = (me?["refunded"] as? NSNumber)?.intValue ?? 0
            detail = back > 0
                ? String(format: String(localized: "Cup called off · %lld ★ back", bundle: .app), Int64(back))
                : String(localized: "Cup called off", bundle: .app)
        } else if status == "upcoming" {
            title = String(format: String(localized: "You're in · %@", bundle: .app), name)
            detail = push.remindersOff
                ? String(localized: "Reminders off · turn on in Settings", bundle: .app)
                : String(format: String(localized: "Check-in %@ · we'll remind you", bundle: .app), cupWhen(start, now: now))
        } else if status == "check_in" && !checkedIn {
            title = String(format: String(localized: "Check-in is open · %@", bundle: .app), name)
            detail = String(format: String(localized: "Closes %@", bundle: .app), cupClock(end))
            button = String(localized: "Check in", bundle: .app)
            hot = true
            checkIn = true
        } else if status == "check_in" {
            title = String(format: String(localized: "Checked in · tables drawn %@", bundle: .app), cupClock(end))
            detail = String(localized: "Keep Krida open", bundle: .app)
        } else if let match, (match["role"] as? String) != "bye", !((match["code"] as? String) ?? "").isEmpty {
            let round = (match["round"] as? NSNumber)?.intValue ?? 1
            title = String(format: String(localized: "Round %lld · your table is ready", bundle: .app), Int64(round))
            detail = String(localized: "Tap to join · Standings", bundle: .app)
            hot = true
        } else {
            title = String(format: String(localized: "%@ · Live", bundle: .app), name)
            detail = String(localized: "Standings", bundle: .app)
        }

        return Button {
            Sounds.shared.play(.tap)
            if account.user == nil { onSignIn() } else { onOpen(id, checkIn) }
        } label: {
            HStack(spacing: 10 * s) {
                Image(systemName: "trophy.fill")
                    .font(.system(size: 14 * s, weight: .bold))
                    .foregroundStyle(Theme.inkOnLight)
                    .frame(width: 30 * s, height: 30 * s)
                    .background(Theme.gold, in: Circle())
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 1 * s) {
                    Text(title).font(Theme.font(14 * s, .heavy)).lineLimit(1)
                    Text(detail).font(Theme.font(12 * s, .bold)).lineLimit(1)
                        .foregroundStyle(hot ? Color.white.opacity(0.85) : Theme.muted)
                }
                .minimumScaleFactor(0.8)
                Spacer(minLength: 6 * s)
                if let button {
                    Text(button)
                        .font(Theme.font(13 * s, .heavy))
                        .foregroundStyle(hot ? Theme.accent : Color.white)
                        .padding(.horizontal, 14 * s)
                        .frame(height: 30 * s)
                        .background(hot ? Theme.surface : Theme.accent, in: Capsule())
                } else {
                    Image(systemName: "chevron.right")
                        .font(.system(size: 13 * s, weight: .heavy))
                        .foregroundStyle(hot ? Color.white : Theme.muted)
                }
            }
            .foregroundStyle(hot ? Color.white : Theme.ink)
            .padding(.horizontal, 10 * s)
            .frame(height: 50 * s)
            .background(
                RoundedRectangle(cornerRadius: 16 * s, style: .continuous)
                    .fill(hot ? Theme.accent : Theme.surface)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 16 * s, style: .continuous)
                    .stroke(hot ? Color.clear : Theme.line, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }
}

/// ① Enter ② Check in ③ Play, the current step filled and done ones ticked.
struct CupSteps: View {
    let cup: [String: Any]
    @Environment(\.uiScale) private var s

    var body: some View {
        let step = cupStep(cup)
        let start = cupMs(cup, "checkInAt")
        let end = cupMs(cup, "checkInEnd")
        let entry = (cup["entryStars"] as? NSNumber)?.intValue ?? 0
        let enterLine = entry > 0 ? "\(entry) ★" : String(localized: "Krida Plus", bundle: .app)
        // Times without the zone here: the When card below spells it out.
        let zone = " \(cupZoneName())"
        let checkLine = "\(cupWhen(start).replacingOccurrences(of: zone, with: ""))–\(cupClock(end).replacingOccurrences(of: zone, with: ""))"
        let playLine = String(format: String(localized: "from %@", bundle: .app), cupClock(end).replacingOccurrences(of: zone, with: ""))
        HStack(spacing: 8 * s) {
            stepView(0, String(localized: "Enter", bundle: .app), enterLine, step)
            connector
            stepView(1, String(localized: "Check in", bundle: .app), checkLine, step)
            connector
            stepView(2, String(localized: "Play", bundle: .app), playLine, step)
        }
        .padding(.horizontal, 14 * s)
        .padding(.vertical, 10 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .nearbyCard(s)
    }

    private var connector: some View {
        Capsule().fill(Theme.line).frame(width: 14 * s, height: 3 * s)
    }

    private func stepView(_ index: Int, _ title: String, _ line: String, _ step: Int) -> some View {
        let done = index < step
        let current = index == step
        return HStack(spacing: 8 * s) {
            ZStack {
                Circle().fill(done || current ? Theme.accent : Theme.chip)
                if done {
                    Image(systemName: "checkmark").font(.system(size: 12 * s, weight: .black)).foregroundStyle(.white)
                } else {
                    Text("\(index + 1)").font(Theme.font(13 * s, .heavy))
                        .foregroundStyle(current ? Color.white : Theme.muted)
                }
            }
            .frame(width: 26 * s, height: 26 * s)
            VStack(alignment: .leading, spacing: 0) {
                Text(title).font(Theme.font(13 * s, .heavy))
                    .foregroundStyle(current ? Theme.ink : Theme.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                Text(line).font(Theme.font(11 * s, .bold)).foregroundStyle(Theme.muted)
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .layoutPriority(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}
