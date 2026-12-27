import SwiftUI
import Shared

/// Compact home pill: level, XP bar, star balance.
/// Level, stars and Shop in one header capsule: the left part opens progress, the right
/// part opens the shop.
struct ProgressPill: View {
    let onClick: () -> Void
    let onShop: () -> Void
    /// Fill the width it is given (the progress bar takes the extra room).
    var stretch = false
    @ObservedObject private var store = ProgressStore.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        let info = store.levelInfo()
        HStack(spacing: 0) {
            Button(action: { Sounds.shared.play(.tap); onClick() }) {
                // Stretched: the bar takes the room between level and stars. Compact: the bar
                // goes first when the header row is tight; the numbers never do.
                Group {
                    if stretch {
                        HStack(spacing: 8 * s) {
                            level(info)
                            bar(info).frame(maxWidth: .infinity)
                            starCount
                        }
                    } else {
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: 8 * s) {
                                level(info)
                                bar(info).frame(width: 56 * s)
                                starCount
                            }
                            HStack(spacing: 8 * s) {
                                level(info)
                                starCount
                            }
                        }
                    }
                }
                .padding(.leading, 14 * s)
                .padding(.trailing, 10 * s)
                .frame(maxWidth: stretch ? .infinity : nil, maxHeight: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Progress"))

            Capsule()
                .fill(Theme.border)
                .frame(width: 1.5 * s, height: 22 * s)

            Button(action: { Sounds.shared.play(.tap); onShop() }) {
                Image(systemName: "bag.fill")
                    .font(.system(size: 17 * s, weight: .bold))
                    .foregroundStyle(Theme.ink)
                    .padding(.leading, 10 * s)
                    .padding(.trailing, 14 * s)
                    .frame(maxHeight: .infinity)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Shop", bundle: .app))
        }
        .frame(height: 44 * s)
        .clay(Capsule(), fill: Theme.surface, size: .control)
    }

    private func bar(_ info: Progression.LevelInfo) -> some View {
        GeometryReader { geo in
            let frac = info.need <= 0 ? 0 : CGFloat(info.into) / CGFloat(info.need)
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.chip)
                Capsule().fill(Theme.gold).frame(width: geo.size.width * min(max(frac, 0), 1))
            }
        }
        .frame(height: 8 * s)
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
    @ObservedObject private var plus = PlusStore.shared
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
        let content = VStack(alignment: .leading, spacing: 10 * s) {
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
                Text(String(format: String(localized: "%d tickets", bundle: .app), account.prizePoints))
                    .font(Theme.font(12 * s, .bold))
                    .foregroundStyle(Theme.muted)
            }
        }
        .padding(16 * s)
        .frame(maxWidth: .infinity, alignment: .topLeading)
        // Landscape: the card scrolls in its own column, so its height never pushes the
        // header up or the achievements card past the screen (same as the achievements card).
        return Group {
            if tall {
                content.frame(maxHeight: .infinity, alignment: .top)
            } else {
                ScrollView { content }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Scrolled or bouncing rows stay inside the card.
        .clipShape(RoundedRectangle(cornerRadius: 20 * s))
        .clay(RoundedRectangle(cornerRadius: 20 * s), fill: Theme.surface, size: .card)
    }

    private var achievementsCard: some View {
        let state = store.state
        let ids = ProgressEngine.shared.achievementIds() as? [String] ?? []
        return ScrollView {
            VStack(alignment: .leading, spacing: 8 * s) {
                if plus.benefits {
                    Text("Plus statistics").font(Theme.font(18 * s, .heavy))
                    Text("Match totals and rates start with this update.")
                        .font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted)
                    ForEach(Achievements.shared.gameIds, id: \.self) { game in
                        let stats = ProgressEngine.shared.matchStats(state: state, game: game)
                        Text(gameName(game)).font(Theme.font(15 * s, .heavy))
                        Text(String(format: String(localized: "All-time wins: %d", bundle: .app),
                                    ProgressEngine.shared.lifetimeWin(state: state, gameId: game)))
                            .font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted)
                        if stats.played > 0 {
                            Text(String(format: String(localized: "%d wins in %d games (%d%%)", bundle: .app),
                                        stats.wins, stats.played, stats.winRate))
                                .font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.accent)
                            Text(String(format: String(localized: "Wins/games · Online %d/%d · Local %d/%d", bundle: .app),
                                        stats.onlineWins, stats.online, stats.localWins, stats.local))
                                .font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.muted)
                        }
                    }
                }
                Text("Achievements").font(Theme.font(18 * s, .heavy))
                ForEach(ids, id: \.self) { id in
                    achievementRow(id: id, state: state)
                }
            }
            .padding(16 * s)
            .frame(maxWidth: .infinity, alignment: .topLeading)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Scrolled or bouncing rows stay inside the card.
        .clipShape(RoundedRectangle(cornerRadius: 20 * s))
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
            AchievementBadge(id: id, gameId: def?.gameId, unlocked: unlocked)
                .frame(width: 34 * s, height: 34 * s)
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
        case "win_penyusup_1": return "Win 1 impostor"
        case "win_kata_1": return "kata.mission"
        case "win_urut_1": return "urut.mission"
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
        case "penyusup": return String(localized: "Impostor", bundle: .app)
        case "kata_berantai": return kataText("title")
        case "urut_angka": return urutText("title")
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
        // A ZStack, not a Group: a Group hands `onAppear` to its children, and there are none
        // until the rewards are granted, so they never were.
        ZStack {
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

// Achievement badges, drawn in code (no image assets). Android draws the same badge in
// ProgressUi.kt (AchievementBadge); keep the two in step. Geometry is in a unit box.

/// Game glyph in a ring: the ring gives the tier (bronze first win, gold 10 wins, accent
/// for the special ones), the disc the game. Locked shows a grey silhouette.
private struct AchievementBadge: View {
    let id: String
    let gameId: String?
    let unlocked: Bool

    /// Bronze ring for a first win. Not a theme token: it only appears on these badges.
    private static let bronze = Color(hex: 0xB87333)

    /// The face colour of each game's home card (ContentView `face`).
    private var gameColor: Color {
        switch gameId {
        case "ular_tangga": return Color(hex: 0x4F8A3B)
        case "ludo": return Color(hex: 0x3D6EB5)
        case "perang_kapal": return Color(hex: 0x1B4F72)
        case "gaple": return Color(hex: 0x7B2D3B)
        case "werewolf": return Color(hex: 0x1A2332)
        case "penyusup": return Color(hex: 0x3B2752)
        case "kata_berantai": return Color(hex: 0x1F6B63)
        case "urut_angka": return Color(hex: 0x3A332D)
        case "congklak", "balok": return Theme.wood
        default: return Theme.accent
        }
    }

    private var tier: Color {
        if id.hasPrefix("first_") { return Self.bronze }
        if id.hasPrefix("wins10_") { return Theme.gold }
        return Theme.accent
    }

    private var glyphId: String { gameId ?? id }

    var body: some View {
        let ring = unlocked ? tier : tier.opacity(0.45)
        let disc = unlocked ? gameColor : Theme.track
        let ink = unlocked ? Theme.seed : Theme.muted.opacity(0.45)
        let gap = Theme.surface
        let unlocked = self.unlocked
        let glyphId = self.glyphId
        Canvas { ctx, size in
            let d = min(size.width, size.height)
            func circle(_ cx: CGFloat, _ cy: CGFloat, _ r: CGFloat) -> Path {
                Path(ellipseIn: CGRect(x: cx - r, y: cy - r, width: 2 * r, height: 2 * r))
            }
            ctx.fill(circle(d / 2, d / 2, d * 0.5), with: .color(ring))
            ctx.fill(circle(d / 2, d / 2, d * 0.42), with: .color(gap))
            ctx.fill(circle(d / 2, d / 2, d * 0.37), with: .color(disc))
            let b = d * 0.44
            Self.glyph(glyphId, in: &ctx, origin: CGPoint(x: (d - b) / 2, y: (d - b) / 2), side: b, ink: ink, cut: disc)
            if unlocked {
                let cx = d * 0.84, cy = d * 0.84
                ctx.fill(circle(cx, cy, d * 0.2), with: .color(gap))
                ctx.fill(circle(cx, cy, d * 0.16), with: .color(Theme.accent))
                var check = Path()
                check.move(to: CGPoint(x: cx - d * 0.075, y: cy))
                check.addLine(to: CGPoint(x: cx - d * 0.02, y: cy + d * 0.055))
                check.addLine(to: CGPoint(x: cx + d * 0.08, y: cy - d * 0.055))
                ctx.stroke(check, with: .color(Theme.seed),
                           style: StrokeStyle(lineWidth: d * 0.045, lineCap: .round, lineJoin: .round))
            }
        }
        .accessibilityHidden(true)
    }

    /// One glyph in the box at `origin` of side `side`; `cut` is the disc colour, for holes and pips.
    private static func glyph(_ id: String, in ctx: inout GraphicsContext, origin o: CGPoint, side b: CGFloat, ink: Color, cut: Color) {
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: o.x + x * b, y: o.y + y * b) }
        func rect(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ r: CGFloat, _ color: Color? = nil) {
            let path = Path(roundedRect: CGRect(x: o.x + x * b, y: o.y + y * b, width: w * b, height: h * b), cornerRadius: r * b)
            ctx.fill(path, with: .color(color ?? ink))
        }
        func dot(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ color: Color? = nil) {
            let c = p(x, y)
            ctx.fill(Path(ellipseIn: CGRect(x: c.x - r * b, y: c.y - r * b, width: 2 * r * b, height: 2 * r * b)), with: .color(color ?? ink))
        }
        switch id {
        case "congklak": // three seeds
            dot(0.5, 0.3, 0.19); dot(0.27, 0.68, 0.19); dot(0.73, 0.68, 0.19)
        case "ludo": // die showing three
            rect(0.08, 0.08, 0.84, 0.84, 0.2)
            dot(0.3, 0.3, 0.09, cut); dot(0.5, 0.5, 0.09, cut); dot(0.7, 0.7, 0.09, cut)
        case "ular_tangga": // ladder
            rect(0.18, 0.02, 0.14, 0.96, 0.07); rect(0.68, 0.02, 0.14, 0.96, 0.07)
            rect(0.25, 0.22, 0.5, 0.11, 0.03); rect(0.25, 0.45, 0.5, 0.11, 0.03); rect(0.25, 0.68, 0.5, 0.11, 0.03)
        case "gaple": // upright domino, one and two
            rect(0.24, 0.0, 0.52, 1.0, 0.12)
            rect(0.32, 0.475, 0.36, 0.05, 0.02, cut)
            dot(0.5, 0.24, 0.08, cut); dot(0.38, 0.66, 0.07, cut); dot(0.62, 0.84, 0.07, cut)
        case "perang_kapal": // ship: hull, cabin, funnel
            var hull = Path()
            hull.move(to: p(0.0, 0.56)); hull.addLine(to: p(1.0, 0.56))
            hull.addLine(to: p(0.82, 0.86)); hull.addLine(to: p(0.18, 0.86)); hull.closeSubpath()
            ctx.fill(hull, with: .color(ink))
            rect(0.3, 0.32, 0.4, 0.28, 0.05)
            rect(0.44, 0.1, 0.13, 0.26, 0.03)
        case "balok": // L of three blocks
            rect(0.06, 0.06, 0.42, 0.42, 0.09); rect(0.06, 0.52, 0.42, 0.42, 0.09); rect(0.52, 0.52, 0.42, 0.42, 0.09)
        case "werewolf": // crescent moon
            dot(0.5, 0.5, 0.46); dot(0.7, 0.34, 0.38, cut)
        case "penyusup": // hat over an eye mask
            rect(0.24, 0.04, 0.52, 0.4, 0.1); rect(0.0, 0.36, 1.0, 0.13, 0.06)
            rect(0.1, 0.58, 0.8, 0.34, 0.16)
            dot(0.32, 0.75, 0.09, cut); dot(0.68, 0.75, 0.09, cut)
        case "kata_berantai": // two speech tiles, linked
            rect(0.0, 0.1, 0.62, 0.4, 0.12); rect(0.38, 0.5, 0.62, 0.4, 0.12)
            dot(0.16, 0.3, 0.06, cut); dot(0.31, 0.3, 0.06, cut); dot(0.46, 0.3, 0.06, cut)
            dot(0.54, 0.7, 0.06, cut); dot(0.69, 0.7, 0.06, cut); dot(0.84, 0.7, 0.06, cut)
        case "urut_angka": // two by two cards, the first one open on 1
            rect(0.06, 0.06, 0.42, 0.42, 0.09); rect(0.52, 0.06, 0.42, 0.42, 0.09)
            rect(0.06, 0.52, 0.42, 0.42, 0.09); rect(0.52, 0.52, 0.42, 0.42, 0.09)
            rect(0.23, 0.14, 0.09, 0.26, 0.02, cut)
        case "play_all": // trophy
            var cup = Path()
            cup.move(to: p(0.2, 0.06)); cup.addLine(to: p(0.8, 0.06))
            cup.addQuadCurve(to: p(0.5, 0.62), control: p(0.8, 0.62))
            cup.addQuadCurve(to: p(0.2, 0.06), control: p(0.2, 0.62))
            cup.closeSubpath()
            ctx.fill(cup, with: .color(ink))
            rect(0.44, 0.58, 0.12, 0.2, 0.02)
            rect(0.24, 0.78, 0.52, 0.16, 0.05)
            dot(0.12, 0.24, 0.11); dot(0.88, 0.24, 0.11)
            dot(0.12, 0.24, 0.05, cut); dot(0.88, 0.24, 0.05, cut)
        case "streak_7": // flame
            var flame = Path()
            flame.move(to: p(0.5, 0.0))
            flame.addCurve(to: p(0.88, 0.62), control1: p(0.66, 0.22), control2: p(0.88, 0.38))
            flame.addCurve(to: p(0.5, 1.0), control1: p(0.88, 0.84), control2: p(0.7, 1.0))
            flame.addCurve(to: p(0.12, 0.62), control1: p(0.3, 1.0), control2: p(0.12, 0.84))
            flame.addCurve(to: p(0.32, 0.26), control1: p(0.12, 0.46), control2: p(0.24, 0.36))
            flame.addCurve(to: p(0.48, 0.5), control1: p(0.34, 0.4), control2: p(0.4, 0.48))
            flame.addCurve(to: p(0.5, 0.0), control1: p(0.46, 0.34), control2: p(0.42, 0.16))
            flame.closeSubpath()
            ctx.fill(flame, with: .color(ink))
            dot(0.5, 0.76, 0.13, cut)
        default:
            break
        }
    }
}
