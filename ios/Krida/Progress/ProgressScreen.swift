import SwiftUI
import Shared

/// Compact home pill: level, XP bar, star balance.
/// Level, stars and Shop in one header capsule: the left part opens progress, the right
/// part opens the shop.
struct ProgressPill: View {
    let onClick: () -> Void
    let onShop: () -> Void
    @ObservedObject private var store = ProgressStore.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        let info = store.levelInfo()
        HStack(spacing: 0) {
            Button(action: { Sounds.shared.play(.tap); onClick() }) {
                // The level bar goes first when the header row is tight; the numbers never do.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8 * s) {
                        level(info)
                        GeometryReader { geo in
                            let frac = info.need <= 0 ? 0 : CGFloat(info.into) / CGFloat(info.need)
                            ZStack(alignment: .leading) {
                                Capsule().fill(Theme.chip)
                                Capsule().fill(Theme.gold).frame(width: geo.size.width * min(max(frac, 0), 1))
                            }
                        }
                        .frame(width: 56 * s, height: 8 * s)
                        starCount
                    }
                    HStack(spacing: 8 * s) {
                        level(info)
                        starCount
                    }
                }
                .padding(.leading, 14 * s)
                .padding(.trailing, 10 * s)
                .frame(maxHeight: .infinity)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Progress"))

            Capsule()
                .fill(Theme.border)
                .frame(width: 1.5 * s, height: 22 * s)

            Button(action: { Sounds.shared.play(.tap); onShop() }) {
                Text("Shop")
                    .font(Theme.font(14 * s, .heavy))
                    .foregroundStyle(Theme.ink)
                    .fixedSize()
                    .padding(.leading, 10 * s)
                    .padding(.trailing, 14 * s)
                    .frame(maxHeight: .infinity)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Shop"))
        }
        .frame(height: 44 * s)
        .clay(Capsule(), fill: Theme.surface, size: .control)
    }

    private func level(_ info: Progression.LevelInfo) -> some View {
        Text(String(format: String(localized: "Lv %d", bundle: .app), Int(info.level)))
            .font(Theme.font(13 * s, .heavy))
            .foregroundStyle(Theme.accent)
            .fixedSize()
    }

    private var starCount: some View {
        HStack(spacing: 4 * s) {
            Image(systemName: "star.fill")
                .font(.system(size: 12 * s, weight: .bold))
                .foregroundStyle(Theme.gold)
            Text("\(store.state.stars)")
                .font(Theme.font(14 * s, .heavy))
                .foregroundStyle(Theme.ink)
                .fixedSize()
        }
    }
}

struct ProgressScreen: View {
    let onBack: () -> Void
    var onOpenShop: (() -> Void)? = nil
    var onOpenRanks: (() -> Void)? = nil
    var onOpenCups: (() -> Void)? = nil
    @ObservedObject private var store = ProgressStore.shared
    @ObservedObject private var account = Account.shared
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall

    var body: some View {
        let info = store.levelInfo()
        let state = store.state
        let subtitle = String(
            format: String(localized: "Lv %d · %d / %d XP · ★ %d", bundle: .app),
            Int(info.level), Int(info.into), Int(info.need), Int(state.stars)
        )
        NearbyFrame(
            title: Text("Progress"),
            subtitle: Text(verbatim: subtitle),
            online: true,
            backLabel: "Back",
            onBack: onBack
        ) {
            Group {
                if tall {
                    VStack(spacing: 10 * s) {
                        todayCard
                        achievementsCard
                    }
                } else {
                    HStack(spacing: 14 * s) {
                        todayCard
                        achievementsCard
                    }
                }
            }
        }
    }

    private func todayLink(_ title: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title, bundle: .app)
                .lineLimit(1)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(SecondaryButtonStyle(height: 36 * s))
    }

    private var todayCard: some View {
        let state = store.state
        let ids = ProgressEngine.shared.missionIds(state: state) as? [String] ?? []
        return VStack(alignment: .leading, spacing: 10 * s) {
            HStack {
                Text("Today").font(Theme.font(18 * s, .heavy))
                Spacer(minLength: 8 * s)
                Text(String(format: String(localized: "🔥 Day %d of 7", bundle: .app), Int(state.streak)))
                    .font(Theme.font(13 * s, .heavy))
                    .foregroundStyle(Theme.accent)
                    .fixedSize()
                    .padding(.horizontal, 10 * s)
                    .padding(.vertical, 6 * s)
                    .clay(Capsule(), fill: Theme.chip, size: .tile)
            }
            // Links on their own row, sharing the width, so their labels are never cut.
            if onOpenRanks != nil || onOpenCups != nil || onOpenShop != nil {
                HStack(spacing: 8 * s) {
                    if let onOpenRanks { todayLink("Ranks", action: onOpenRanks) }
                    if let onOpenCups { todayLink("Cups", action: onOpenCups) }
                    if let onOpenShop { todayLink("Shop", action: onOpenShop) }
                }
            }
            ForEach(ids, id: \.self) { id in
                missionRow(id: id, state: state)
            }
            watchAdRow
                .onAppear {
                    if max(0, Int(Progression.shared.AD_PER_DAY) - Int(store.state.dayAdStars)) > 0 {
                        Ads.shared.preloadRewarded()
                    }
                }
            Text("Resets at midnight")
                .font(Theme.font(12 * s, .bold))
                .foregroundStyle(Theme.muted)
            if account.user == nil {
                Text("Sign in to keep stars on every phone")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            } else if account.prizePoints > 0 {
                Text(String(format: String(localized: "%d prize points", bundle: .app), account.prizePoints))
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 0)
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .clay(RoundedRectangle(cornerRadius: 20 * s), fill: Theme.surface, size: .card)
    }

    private var achievementsCard: some View {
        let state = store.state
        let ids = ProgressEngine.shared.achievementIds() as? [String] ?? []
        return ScrollView {
            VStack(alignment: .leading, spacing: 8 * s) {
                Text("Achievements").font(Theme.font(18 * s, .heavy))
                ForEach(ids, id: \.self) { id in
                    achievementRow(id: id, state: state)
                }
            }
            .padding(16 * s)
            .frame(maxWidth: .infinity, alignment: .topLeading)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .clay(RoundedRectangle(cornerRadius: 20 * s), fill: Theme.surface, size: .card)
    }

    @State private var adMissing = false

    private var watchAdRow: some View {
        let left = max(0, Int(Progression.shared.AD_PER_DAY) - Int(store.state.dayAdStars))
        return VStack(alignment: .leading, spacing: 4 * s) {
            if left > 0 {
                Button(String(format: String(localized: "Watch an ad · +%lld ★", bundle: .app), Int64(Progression.shared.AD_STARS))) {
                    Ads.shared.rewardedForStars {
                        _ = store.watchAd()
                        adMissing = false
                    } onUnavailable: {
                        adMissing = true
                    }
                }
                .buttonStyle(SecondaryButtonStyle(height: 40 * s))
                Text(String(format: String(localized: "%lld left today", bundle: .app), Int64(left)))
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            } else {
                Text("Come back tomorrow")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            if adMissing {
                Text("Ad isn't ready")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
        }
    }

    private func missionRow(id: String, state: ProgressState) -> some View {
        let def = Missions.shared.def(id: id)
        let count = Int(ProgressEngine.shared.missionCount(state: state, id: id))
        let target = Int(def?.target ?? 1)
        let claimed = ProgressEngine.shared.missionClaimed(state: state, id: id)
        let ready = count >= target && !claimed
        return HStack {
            VStack(alignment: .leading, spacing: 2 * s) {
                Text(missionTitle(id)).font(Theme.font(15 * s, .bold))
                Text(claimed
                     ? String(localized: "Done", bundle: .app)
                     : "\(count)/\(target) · +\(Progression.shared.MISSION_STARS) ★")
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            Spacer()
            if ready {
                Button("Claim") { _ = store.claimMission(id) }
                    .buttonStyle(PrimaryButtonStyle(height: 36))
            }
        }
        .padding(12 * s)
        .clay(RoundedRectangle(cornerRadius: 12 * s), fill: Theme.chip, size: .tile)
    }

    private func achievementRow(id: String, state: ProgressState) -> some View {
        let unlocked = ProgressEngine.shared.hasAchievement(state: state, id: id)
        let def = Achievements.shared.def(id: id)
        return HStack(spacing: 10 * s) {
            Circle()
                .fill(unlocked ? Theme.accent : Theme.border)
                .frame(width: 24 * s, height: 24 * s)
            VStack(alignment: .leading, spacing: 2 * s) {
                Text(achievementTitle(id, def?.gameId))
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(unlocked ? Theme.ink : Theme.muted)
                Text(unlocked
                     ? String(format: String(localized: "Done · +%d ★", bundle: .app), Int(Progression.shared.ACHIEVEMENT_STARS))
                     : achievementProgress(id, state))
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 0)
        }
        .padding(12 * s)
        .clay(RoundedRectangle(cornerRadius: 12 * s), fill: unlocked ? Theme.chip : Theme.surfaceSoft, size: .tile)
    }

    private func missionTitle(_ id: String) -> LocalizedStringKey {
        switch id {
        case "play_any_1": return "Play 1 game"
        case "win_any_1": return "Win 1 game"
        case "win_congklak_1": return "Win 1 congklak"
        case "win_ludo_1": return "Win 1 ludo"
        case "win_ular_1": return "Win 1 snakes & ladders"
        case "win_gaple_1": return "Win 1 gaple"
        case "win_kapal_1": return "Win 1 battleship"
        case "win_balok_1": return "Win 1 balok"
        case "win_werewolf_1": return "Win 1 werewolf"
        case "roll_six_3": return "Roll 3 sixes"
        case "clear_line_2": return "Clear 2 lines"
        case "capture_3": return "Capture 3 times"
        case "play_online_1": return "Finish 1 online game"
        default: return LocalizedStringKey(id)
        }
    }

    private func achievementTitle(_ id: String, _ gameId: String?) -> String {
        let game = gameId.map(gameName) ?? ""
        if id.hasPrefix("first_") {
            return String(format: String(localized: "First %@ win", bundle: .app), game)
        }
        if id.hasPrefix("wins10_") {
            return String(format: String(localized: "10 %@ wins", bundle: .app), game)
        }
        if id == "play_all" { return String(localized: "Play every game once", bundle: .app) }
        if id == "streak_7" { return String(localized: "7-day streak", bundle: .app) }
        return id
    }

    private func gameName(_ id: String) -> String {
        switch id {
        case "congklak": return String(localized: "Congklak", bundle: .app)
        case "ludo": return String(localized: "Ludo", bundle: .app)
        case "ular_tangga": return String(localized: "Snakes & ladders", bundle: .app)
        case "gaple": return String(localized: "Gaple", bundle: .app)
        case "perang_kapal": return String(localized: "Battleship", bundle: .app)
        case "balok": return "Balok"
        case "werewolf": return String(localized: "Werewolf", bundle: .app)
        default: return id
        }
    }

    private func achievementProgress(_ id: String, _ state: ProgressState) -> String {
        if id.hasPrefix("first_") { return "0/1" }
        if id.hasPrefix("wins10_"), let game = Achievements.shared.def(id: id)?.gameId {
            return "\(ProgressEngine.shared.lifetimeWin(state: state, gameId: game))/10"
        }
        if id == "play_all" {
            return "\(ProgressEngine.shared.lifetimePlayedCount(state: state))/\(Achievements.shared.gameIds.count)"
        }
        if id == "streak_7" {
            return state.hadStreak7 ? "7/7" : "\(state.streak)/7"
        }
        return ""
    }
}

/// Rewards row for the result card.
struct ResultRewards: View {
    let gameId: String
    let mySeat: Int?
    let won: Bool
    var online: Bool = false
    let grantKey: String
    var places: [Int]? = nil
    var seatCount: Int = 0
    var draw: Bool = false
    @ObservedObject private var store = ProgressStore.shared
    @ObservedObject private var rankedRoom = RankedRoom.shared
    @ObservedObject private var cupMatch = CupMatchRoom.shared
    @State private var delta: ProgressDelta?
    @State private var doubled = false
    @State private var showLevel = false
    @Environment(\.uiScale) private var s

    var body: some View {
        Group {
            if mySeat != nil, let delta {
                VStack(spacing: 10 * s) {
                    let line = rewardLine(delta)
                    if !line.isEmpty {
                        Text(line)
                            .font(Theme.font(14 * s, .heavy))
                            .foregroundStyle(Theme.accent)
                            .padding(.horizontal, 12 * s)
                            .padding(.vertical, 8 * s)
                            .clay(RoundedRectangle(cornerRadius: 12 * s), fill: Theme.chip, size: .tile)
                    }
                    if let outcome = rankedRoom.outcome, reportPlaces != nil {
                        Text(rankedLine(outcome))
                            .font(Theme.font(14 * s, .heavy))
                            .foregroundStyle(outcome.delta < 0 ? Theme.error : Theme.ink)
                            .padding(.horizontal, 12 * s)
                            .padding(.vertical, 8 * s)
                            .clay(RoundedRectangle(cornerRadius: 12 * s), fill: Theme.surface, size: .tile)
                    }
                    if let cup = cupMatch.outcome {
                        Text(cupLine(cup))
                            .font(Theme.font(14 * s, .heavy))
                            .foregroundStyle(Theme.accent)
                            .padding(.horizontal, 12 * s)
                            .padding(.vertical, 8 * s)
                            .clay(RoundedRectangle(cornerRadius: 12 * s), fill: Theme.surface, size: .tile)
                    }
                    HStack(spacing: 10 * s) {
                        if !doubled && store.lastCardStars > 0 {
                            Button("Double stars") {
                                if Ads.shared.removed {
                                    _ = store.doubleStars()
                                    doubled = true
                                } else {
                                    Ads.shared.rewarded {
                                        _ = store.doubleStars()
                                        doubled = true
                                    }
                                }
                            }
                            .buttonStyle(SecondaryButtonStyle(height: 40))
                        }
                        if showLevel, let level = delta.leveledUpTo?.intValue {
                            Text(String(format: String(localized: "Level %d!", bundle: .app), level))
                                .font(Theme.font(14 * s, .bold))
                                .foregroundStyle(Theme.muted)
                                .padding(.horizontal, 12 * s)
                                .padding(.vertical, 8 * s)
                                .clay(RoundedRectangle(cornerRadius: 12 * s), fill: Theme.chip, size: .tile)
                                .onTapGesture { showLevel = false }
                        }
                    }
                }
                .onDisappear { store.clearCardGrant() }
            }
        }
        .onAppear {
            if delta == nil {
                delta = store.finish(gameId: gameId, mySeat: mySeat, won: won, online: online)
                showLevel = delta?.leveledUpTo != nil
            }
            if let mySeat, let places = reportPlaces {
                RankedRoom.shared.report(game: gameId, mySeat: mySeat, places: places)
                CupMatchRoom.shared.report(mySeat: mySeat, places: places)
            }
        }
        .id(grantKey)
    }

    private func rewardLine(_ delta: ProgressDelta) -> String {
        var parts: [String] = []
        if delta.xpGained > 0 { parts.append("+\(delta.xpGained) XP") }
        if delta.starsGained > 0 { parts.append("+\(delta.starsGained) ★") }
        if delta.missionsReady.count > 0 {
            parts.append(String(format: String(localized: "Mission · +%d ★", bundle: .app), Int(Progression.shared.MISSION_STARS)))
        }
        return parts.joined(separator: " · ")
    }

    private var reportPlaces: [Int]? {
        if let places { return places }
        guard seatCount == 2, let mySeat else { return nil }
        return Ranked.shared.twoPlayer(mySeat: Int32(mySeat), won: won, draw: draw).map(\.intValue)
    }

    private func cupLine(_ outcome: CupMatchRoom.Outcome) -> String {
        let won = outcome.winnerId != nil && outcome.winnerId == Account.shared.user?.id
        switch outcome.status {
        case "done":
            return String(localized: won ? "Match win · standings updated" : "Match loss · standings updated", bundle: .app)
        case "pending":
            return String(localized: "Cup result pending…", bundle: .app)
        case "void":
            return String(localized: "Match void · see Rules", bundle: .app)
        default:
            return String(localized: "Match loss · standings updated", bundle: .app)
        }
    }

    private func rankedLine(_ outcome: RankedRoom.Outcome) -> String {
        switch outcome.status {
        case "applied":
            return "\(tierName(outcome.tier)) · \(outcome.rating)  \(outcome.delta >= 0 ? "+" : "")\(outcome.delta)"
        case "pending":
            return String(localized: "Rating pending…", bundle: .app)
        default:
            return String(localized: "Not counted", bundle: .app)
        }
    }

    private func tierName(_ tier: String) -> String {
        switch tier {
        case "silver": return String(localized: "Silver", bundle: .app)
        case "gold": return String(localized: "Gold", bundle: .app)
        case "master": return String(localized: "Master", bundle: .app)
        default: return String(localized: "Bronze", bundle: .app)
        }
    }
}
