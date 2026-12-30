import SwiftUI
import Shared

/// The tallest shop card's own height, so every card can match it.
private struct CardHeightKey: PreferenceKey {
    static let defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}

struct CosmeticsScreen: View {
    let onBack: () -> Void
    let onSignIn: () -> Void
    var onOpenCups: (() -> Void)? = nil
    @ObservedObject private var store = CosmeticsStore.shared
    @ObservedObject private var progress = ProgressStore.shared
    @ObservedObject private var account = Account.shared
    @ObservedObject private var ads = Ads.shared
    @ObservedObject private var plus = PlusStore.shared
    @ObservedObject private var language = Language.shared
    @State private var cardHeight: CGFloat = 0
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall
    @Environment(\.openURL) private var openURL
    @State private var tab: ShopTab = .shop
    @State private var filter: Cosmetics.Filter = .all
    @State private var confirmId: String?
    @State private var restoreNote: String?
    @State private var trialFailed = false

    private enum ShopTab { case shop, locker }
    /// Offer until the relay reports a verified subscription. A store receipt alone never flips this.
    private enum PlusCardStatus { case offer, active, grace }

    var body: some View {
        let stars = Int(progress.state.stars)
        let prizePoints = Account.shared.prizePoints
        let subtitle = prizePoints > 0
            ? String(format: String(localized: "★ %d · %d tickets", bundle: .app), stars, prizePoints)
            : "★ \(stars)"
        NearbyFrame(
            title: Text("Shop", bundle: .app),
            subtitle: Text(verbatim: subtitle),
            online: true,
            backLabel: "Back",
            onBack: onBack
        ) {
            VStack(spacing: 10 * s) {
                // The Shop / Locker bar sits on top, full width, on both tabs: switching never moves it.
                tabBar
                if tall && tab == .shop {
                    plusCard(wide: false)
                }
                HStack(alignment: .top, spacing: 10 * s) {
                    if !tall && tab == .shop {
                        plusCard(wide: true)
                    }
                    VStack(spacing: 10 * s) {
                        filterRow
                        ScrollView {
                            LazyVGrid(
                                columns: [GridItem(.adaptive(minimum: (tall ? 140 : 160) * s), spacing: 10 * s)],
                                spacing: 10 * s
                            ) {
                                ForEach(catalog, id: \.id) { item in
                                    card(item)
                                }
                            }
                            // Shadow room inside the clip. The top stays inside the column so
                            // scrolled cards never slide over the filter chips.
                            .padding(.horizontal, Clay.cardRoom * s)
                            .padding(.top, 6 * s)
                            .padding(.bottom, Clay.cardRoom * s)
                            .onPreferenceChange(CardHeightKey.self) { cardHeight = $0 }
                        }
                        .padding(.horizontal, -Clay.cardRoom * s)
                        .padding(.bottom, -Clay.cardRoom * s)
                    }
                }
            }
        }
    }

    private var catalog: [Cosmetics.Item] {
        let list = Array(Cosmetics.shared.forFilter(filter: filter))
        if tab == .locker {
            return list.filter { store.owns($0.id) }
        }
        return list
    }

    private var tabBar: some View {
        HStack(spacing: 2 * s) {
            tabChip(.shop, "Shop")
            tabChip(.locker, "Locker")
        }
        .padding(3 * s)
        .clay(RoundedRectangle(cornerRadius: 12 * s, style: .continuous), fill: Theme.chip, size: .tile)
    }

    private func tabChip(_ t: ShopTab, _ label: LocalizedStringKey) -> some View {
        let on = tab == t
        return Button {
            Sounds.shared.play(.tap)
            // The switch moves the bar (the Plus card comes or goes): no animation, or the
            // labels would slide in after their highlight, carried by the button's press animation.
            var instant = Transaction()
            instant.disablesAnimations = true
            withTransaction(instant) {
                tab = t
                confirmId = nil
            }
        } label: {
            Text(label, bundle: .app)
                .font(Theme.font(14 * s, .bold))
                .foregroundStyle(on ? Theme.ink : Theme.muted)
                .frame(maxWidth: .infinity)
                .frame(height: 36 * s)
                .background {
                    if on {
                        RoundedRectangle(cornerRadius: 10 * s, style: .continuous)
                            .fill(Theme.raised)
                    }
                }
                // The whole segment switches tabs, not just its label.
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var filterRow: some View {
        // Scrolls inside the column's width; shadow room only above and below.
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6 * s) {
                    ForEach(filterCases, id: \.name) { f in
                        let on = filter == f
                        Button {
                            Sounds.shared.play(.tap)
                            filter = f
                            confirmId = nil
                        } label: {
                            Text(filterLabel(f))
                                .font(Theme.font(12 * s, .heavy))
                                .foregroundStyle(on ? Theme.ink : Theme.muted)
                                .padding(.horizontal, 10 * s)
                                .padding(.vertical, 6 * s)
                                .clayChip(Capsule(), on: on)
                        }
                        .buttonStyle(.plain)
                        .id(f.name)
                    }
                }
                .padding(.vertical, Clay.chipRoom * s)
            }
            .clipped()
            .padding(.vertical, -Clay.chipRoom * s)
            .onAppear { proxy.scrollTo(filter.name) }
            .onChange(of: filter.name) { _, name in
                withAnimation { proxy.scrollTo(name) }
            }
        }
    }

    private var filterCases: [Cosmetics.Filter] {
        [
            .all, .congklak, .ludo, .ular, .gaple, .kapal, .balok, .werewolf, .frame, .title, .emotes,
        ]
    }

    private func slotLabel(_ slot: Cosmetics.Slot) -> String {
        switch slot {
        case .frame: return String(localized: "Frame", bundle: .app)
        case .title: return String(localized: "Title", bundle: .app)
        case .emotes: return String(localized: "Emotes", bundle: .app)
        case .dice: return String(localized: "Dice", bundle: .app)
        case .congklakBoard: return String(localized: "Congklak board", bundle: .app)
        case .congklakSeeds: return String(localized: "Congklak seeds", bundle: .app)
        case .ludoPawns: return String(localized: "Ludo pawns", bundle: .app)
        case .ularBoard: return String(localized: "Snakes & Ladders board", bundle: .app)
        case .gapleTiles: return String(localized: "Gaple tiles", bundle: .app)
        case .kapalShips: return String(localized: "Battleship fleet", bundle: .app)
        case .balokPieces: return String(localized: "Balok pieces", bundle: .app)
        case .werewolfRing: return String(localized: "Werewolf village", bundle: .app)
        default: return slot.name
        }
    }

    private func filterLabel(_ f: Cosmetics.Filter) -> String {
        switch f {
        case .all: return String(localized: "All", bundle: .app)
        case .frame: return String(localized: "Frame", bundle: .app)
        case .title: return String(localized: "Title", bundle: .app)
        case .emotes: return String(localized: "Emotes", bundle: .app)
        case .congklak: return String(localized: "Congklak", bundle: .app)
        case .ludo: return String(localized: "Ludo", bundle: .app)
        case .ular: return String(localized: "Snakes & ladders", bundle: .app)
        case .gaple: return String(localized: "Gaple", bundle: .app)
        case .kapal: return String(localized: "Battleship", bundle: .app)
        case .balok: return String(localized: "Balok", bundle: .app)
        case .werewolf: return String(localized: "Werewolf", bundle: .app)
        default: return f.name
        }
    }

    @ViewBuilder
    private func card(_ item: Cosmetics.Item) -> some View {
        let owned = store.owns(item.id)
        let equipped = store.equipped(item.slot) == item.id
        let stars = Int(progress.state.stars)
        let short = Int(CosmeticsEngine.shared.starsShort(state: store.state, stars: Int32(stars), itemId: item.id))
        VStack(spacing: 8 * s) {
            preview(item)
            // What the item dresses: several slots share a name ("Classic"), so say which.
            VStack(spacing: 2 * s) {
                Text(slotLabel(item.slot))
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .lineLimit(1)
                Text(itemTitle(item.id))
                    .font(Theme.font(13 * s, .heavy))
                    .foregroundStyle(Theme.ink)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
            }
            if item.price == .plus && !owned {
                Text("Krida Plus")
                    .font(Theme.font(12 * s, .heavy))
                    .foregroundStyle(Theme.accent)
                    .multilineTextAlignment(.center)
                Text("Members only")
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
            } else if item.price == .plus && owned {
                if equipped {
                    Text("Equipped")
                        .font(Theme.font(12 * s, .heavy))
                        .foregroundStyle(Theme.accent)
                } else {
                    Button("Equip") { store.equip(item.id) }
                        .buttonStyle(SecondaryButtonStyle(height: 34 * s))
                }
            } else if item.price == .tester && !owned {
                Text("Tester reward")
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
            } else if item.price == .season && !owned {
                Text("Season reward")
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
            } else if tab == .locker || owned {
                if equipped {
                    Text("Equipped")
                        .font(Theme.font(12 * s, .heavy))
                        .foregroundStyle(Theme.accent)
                } else {
                    Button("Equip") { store.equip(item.id) }
                        .buttonStyle(SecondaryButtonStyle(height: 34 * s))
                }
            } else if confirmId == item.id {
                Text(String(format: String(localized: "Buy for %d ★?", bundle: .app), Int(item.stars)))
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                HStack(spacing: 6 * s) {
                    Button("Cancel") { confirmId = nil }
                        .buttonStyle(SecondaryButtonStyle(height: 34 * s))
                    Button("Buy") {
                        if store.buy(item.id) { confirmId = nil }
                    }
                    .buttonStyle(PrimaryButtonStyle(height: 34 * s))
                }
            } else if short > 0 {
                Text(String(format: String(localized: "Need %d more ★", bundle: .app), short))
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                Text("\(Int(item.stars)) ★")
                    .font(Theme.font(12 * s, .heavy))
                    .foregroundStyle(Theme.muted)
            } else {
                Button("\(Int(item.stars)) ★") { confirmId = item.id }
                    .buttonStyle(PrimaryButtonStyle(height: 34 * s))
            }
        }
        .padding(12 * s)
        .frame(maxWidth: .infinity)
        // Every card takes the height of the tallest one shown, so the grid stays even.
        .background(GeometryReader { geo in
            Color.clear.preference(key: CardHeightKey.self, value: geo.size.height)
        })
        .frame(minHeight: cardHeight)
        .clay(RoundedRectangle(cornerRadius: 14 * s, style: .continuous), fill: Theme.surface, size: .tile)
    }

    private func preview(_ item: Cosmetics.Item) -> some View {
        ZStack {
            RoundedRectangle(cornerRadius: 14 * s, style: .continuous)
                .fill(Theme.chip)
            if item.slot == .frame {
                Circle()
                    .strokeBorder(previewColor(item.id) ?? Theme.border, lineWidth: 3 * s)
                    .padding(8 * s)
                    .overlay(Circle().fill(Theme.accent).padding(14 * s))
            } else if item.slot == .title {
                Text(item.id == "title_top100" ? "100" : item.id == "title_cup" ? "★" : "—")
                    .font(Theme.font(18 * s, .black))
                    .foregroundStyle(Theme.ink)
            } else if item.slot == .emotes {
                Text("👍").font(.system(size: 22 * s))
            } else {
                RoundedRectangle(cornerRadius: 8 * s, style: .continuous)
                    .fill(previewColor(item.id) ?? Theme.tan)
                    .padding(10 * s)
            }
        }
        .frame(width: 56 * s, height: 56 * s)
    }

    private func previewColor(_ id: String) -> Color? {
        guard let rgb = Cosmetics.shared.previewRgb(id: id), rgb.size >= 3 else { return nil }
        return Color(red: Double(rgb.get(index: 0)), green: Double(rgb.get(index: 1)), blue: Double(rgb.get(index: 2)))
    }

    private func itemTitle(_ id: String) -> String {
        switch id {
        case "frame_default": return String(localized: "None", bundle: .app)
        case "frame_gold": return String(localized: "Gold ring", bundle: .app)
        case "frame_seed": return String(localized: "Seed wreath", bundle: .app)
        case "frame_plus": return String(localized: "Plus badge", bundle: .app)
        case "frame_season": return String(localized: "Season gold", bundle: .app)
        case "frame_tester": return String(localized: "Tester ring", bundle: .app)
        case "title_none": return String(localized: "No title", bundle: .app)
        case "title_top100": return String(localized: "Top 100", bundle: .app)
        case "title_cup": return String(localized: "Cup champion", bundle: .app)
        case "emotes_default": return String(localized: "Classic", bundle: .app)
        case "emotes_ramai": return String(localized: "Ramai", bundle: .app)
        case "emotes_plus": return String(localized: "Plus pack", bundle: .app)
        case "dice_classic", "congklak_seeds_classic", "ludo_pawn_classic",
             "ular_board_classic", "gaple_tile_classic", "kapal_ship_classic",
             "balok_classic", "werewolf_village_classic":
            return String(localized: "Classic", bundle: .app)
        case "dice_ocean": return String(localized: "Ocean dice", bundle: .app)
        case "dice_orchid": return String(localized: "Orchid dice", bundle: .app)
        case "dice_gold": return String(localized: "Gold pips", bundle: .app)
        case "congklak_board_teak": return String(localized: "Teak", bundle: .app)
        case "congklak_board_ebony": return String(localized: "Ebony", bundle: .app)
        case "congklak_seeds_jade": return String(localized: "Jade", bundle: .app)
        case "ludo_pawn_clay": return String(localized: "Clay chibi", bundle: .app)
        case "ular_board_batik": return String(localized: "Batik path", bundle: .app)
        case "gaple_tile_ivory": return String(localized: "Ivory", bundle: .app)
        case "kapal_ship_pinisi": return String(localized: "Pinisi", bundle: .app)
        case "balok_candy": return String(localized: "Soft candy", bundle: .app)
        case "werewolf_village_dusk": return String(localized: "Dusk lights", bundle: .app)
        default: return id
        }
    }

    private var plusStatus: PlusCardStatus {
        if plus.status == .active { return .active }
        if plus.status == .grace { return .grace }
        return .offer
    }

    private func plusCard(wide: Bool) -> some View {
        let stars = Int(Plus.shared.MONTHLY_STARS)
        let subscribed = plusStatus != .offer
        let trial = plus.onTrial
        let adsRemoved = ads.removed && !trial
        let cardWidth: CGFloat? = wide ? 280 * s : nil
        let monthly = String(format: String(localized: "%d ★ every month", bundle: .app), stars)
        let card = VStack(alignment: .leading, spacing: 6 * s) {
            HStack(spacing: 10 * s) {
                Image(systemName: "crown.fill")
                    .font(.system(size: 16 * s, weight: .bold))
                    .foregroundStyle(Theme.inkOnLight)
                    .frame(width: 36 * s, height: 36 * s)
                    .clay(Circle(), fill: Theme.gold, size: .tile)
                Group {
                    if subscribed {
                        Text("You're on Plus")
                    } else if trial {
                        Text("Krida Plus, free")
                    } else {
                        Text("Krida Plus")
                    }
                }
                .font(Theme.font(18 * s, .heavy))
                .foregroundStyle(Theme.ink)
            }
            .padding(.bottom, 4 * s)
            if subscribed {
                plusBenefit("star.fill", monthly)
                if plusStatus == .grace {
                    Text("Renew to keep Plus")
                        .font(Theme.font(13 * s, .bold))
                        .foregroundStyle(Theme.muted)
                }
                if let onOpenCups {
                    plusBenefit("trophy.fill", String(localized: "Cups", bundle: .app), action: onOpenCups)
                }
                plusAction("Manage subscription", enabled: true) {
                    openPage("https://apps.apple.com/account/subscriptions")
                }
            } else {
                if trial {
                    Text(String(format: String(localized: "Until %@, then it stops by itself. Monthly stars come with a subscription.", bundle: .app), cupDay(Double(plus.trialEnd))))
                        .font(Theme.font(13 * s, .bold))
                        .foregroundStyle(Theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                plusBenefit("nosign", plusLine("No ads", already: adsRemoved))
                plusBenefit("lightbulb.fill", plusLine("Free hints", already: adsRemoved))
                plusBenefit("star.fill", monthly)
                plusBenefit("dice.fill", String(localized: "Exclusive dice, badge, emotes and game stats", bundle: .app))
                if let onOpenCups {
                    plusBenefit("trophy.fill", String(localized: "Cups", bundle: .app), action: onOpenCups)
                } else {
                    plusBenefit("trophy.fill", String(localized: "Plus tournaments", bundle: .app))
                }
                if account.user != nil, plus.trialAvailable {
                    plusAction("Start 7 free days", enabled: !plus.startingTrial) {
                        trialFailed = false
                        Task { trialFailed = !(await plus.startTrial()) }
                    }
                    plusFine(trialFailed
                        ? String(localized: "Check your internet connection, then try again.", bundle: .app)
                        : String(localized: "Once per account, no payment needed. Stops by itself, without the monthly stars.", bundle: .app))
                }
                if account.user == nil {
                    plusAction("Sign in to subscribe", enabled: true, action: onSignIn)
                } else if ads.plusPrice != nil || ads.yearlyPrice != nil {
                    // A first purchase may carry a partner code; it is attached before the App Store opens.
                    PurchasePartnerCode().padding(.bottom, 4 * s)
                    if let price = ads.plusPrice {
                        plusAction(String(format: String(localized: "Monthly · %@", bundle: .app), price), enabled: !account.claiming) {
                            account.claimThenBuy { ads.buyPlus(yearly: false) }
                        }
                    }
                    if let price = ads.yearlyPrice {
                        plusAction(String(format: String(localized: "Yearly · %@", bundle: .app), price), enabled: !account.claiming) {
                            account.claimThenBuy { ads.buyPlus(yearly: true) }
                        }
                    }
                } else {
                    plusAction("Subscriptions aren't available", enabled: false) {}
                }
                plusFine(String(localized: "Your plan renews automatically until cancelled.", bundle: .app))
            }
            HStack(spacing: 0) {
                plusLink("Restore purchases") {
                    Task {
                        let found = await ads.restorePlus()
                        restoreNote = String(
                            localized: String.LocalizationValue(
                                found ? "Restored" : "No subscription found"
                            ),
                            bundle: .app
                        )
                    }
                }
                Text(verbatim: " · ")
                plusLink("Privacy") { openPage(language.code == .id ? Krida.shared.PRIVACY_URL_ID : Krida.shared.PRIVACY_URL_EN) }
                Text(verbatim: " · ")
                plusLink("Terms") { openPage(language.code == .id ? Krida.shared.TERMS_URL_ID : Krida.shared.TERMS_URL_EN) }
            }
            .font(Theme.font(11 * s, .bold))
            .foregroundStyle(Theme.accent)
            .frame(maxWidth: .infinity)
            if let restoreNote {
                Text(restoreNote)
                    .font(Theme.font(11 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .frame(maxWidth: .infinity)
            }
        }
        .padding(.horizontal, 20 * s)
        .padding(.vertical, 16 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .clay(RoundedRectangle(cornerRadius: 20 * s, style: .continuous), fill: Theme.surface, size: .card)
        // Landscape: the card scrolls in its own column (shadow room inside the clip).
        return Group {
            if wide {
                ScrollView(showsIndicators: false) {
                    card.padding(Clay.cardRoom * s)
                }
                .padding(-Clay.cardRoom * s)
                .frame(width: cardWidth)
            } else {
                card
            }
        }
    }

    private func plusFine(_ text: String) -> some View {
        Text(text)
            .font(Theme.font(11 * s, .bold))
            .foregroundStyle(Theme.muted)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func plusLine(_ key: String, already: Bool) -> String {
        let label = String(localized: String.LocalizationValue(key), bundle: .app)
        return already
            ? "\(label) · \(String(localized: "already yours", bundle: .app))"
            : label
    }

    /// One Plus benefit: an accent icon in a soft chip circle, then its text; a link row ends in ›.
    @ViewBuilder
    private func plusBenefit(_ icon: String, _ text: String, action: (() -> Void)? = nil) -> some View {
        let row = HStack(spacing: 10 * s) {
            Image(systemName: icon)
                .font(.system(size: 12 * s, weight: .bold))
                .foregroundStyle(Theme.accent)
                .frame(width: 28 * s, height: 28 * s)
                .background(Theme.chip, in: Circle())
            Text(text)
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(action == nil ? Theme.ink : Theme.accent)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
            if action != nil {
                Image(systemName: "chevron.right")
                    .font(.system(size: 12 * s, weight: .bold))
                    .foregroundStyle(Theme.accent)
            }
        }
        .padding(.vertical, 2 * s)
        if let action {
            Button {
                Sounds.shared.play(.tap)
                action()
            } label: {
                row.contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else {
            row
        }
    }

    private func plusLink(_ title: String, action: @escaping () -> Void) -> some View {
        Button {
            Sounds.shared.play(.tap)
            action()
        } label: {
            Text(String(localized: String.LocalizationValue(title), bundle: .app))
        }
        .buttonStyle(.plain)
    }

    private func plusAction(_ title: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button {
            Sounds.shared.play(.tap)
            action()
        } label: {
            Text(String(localized: String.LocalizationValue(title), bundle: .app))
                .font(Theme.font(15 * s, .heavy))
                .foregroundStyle(.white)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity)
                .frame(height: 44 * s)
        }
        .buttonStyle(.plain)
        .clay(RoundedRectangle(cornerRadius: 14 * s, style: .continuous), fill: Theme.accent, size: .control)
        .opacity(enabled ? 1 : 0.5)
        .disabled(!enabled)
        .padding(.top, 4 * s)
    }

    private func openPage(_ url: String) {
        if let link = URL(string: url) { openURL(link) }
    }
}
