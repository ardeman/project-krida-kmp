import SwiftUI
import Shared

/// Compact home pill that opens the shop.
struct ShopPill: View {
    let onClick: () -> Void
    @Environment(\.uiScale) private var s

    var body: some View {
        Button(action: { Sounds.shared.play(.tap); onClick() }) {
            Text("Shop")
                .font(Theme.font(14 * s, .heavy))
                .foregroundStyle(Theme.ink)
                .padding(.horizontal, 14 * s)
                .frame(height: 44 * s)
                .clay(Capsule(), fill: Theme.surface, size: .control)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Shop"))
    }
}

struct CosmeticsScreen: View {
    let onBack: () -> Void
    @ObservedObject private var store = CosmeticsStore.shared
    @ObservedObject private var progress = ProgressStore.shared
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall
    @State private var tab: ShopTab = .shop
    @State private var filter: Cosmetics.Filter = .all
    @State private var confirmId: String?

    private enum ShopTab { case shop, locker }

    var body: some View {
        let stars = Int(progress.state.stars)
        NearbyFrame(
            title: Text("Shop"),
            subtitle: Text(verbatim: "★ \(stars)"),
            online: true,
            backLabel: "Back",
            onBack: onBack
        ) {
            VStack(spacing: 10 * s) {
                tabBar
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

    private func tabChip(_ t: ShopTab, _ label: String) -> some View {
        let on = tab == t
        return Button {
            Sounds.shared.play(.tap)
            tab = t
            confirmId = nil
        } label: {
            Text(label)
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
        }
        .buttonStyle(.plain)
    }

    private var filterRow: some View {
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
                }
            }
        }
    }

    private var filterCases: [Cosmetics.Filter] {
        [
            .all, .congklak, .ludo, .ular, .gaple, .kapal, .balok, .werewolf, .frame, .emotes,
        ]
    }

    private func filterLabel(_ f: Cosmetics.Filter) -> String {
        switch f {
        case .all: return String(localized: "All", bundle: .app)
        case .frame: return String(localized: "Frame", bundle: .app)
        case .emotes: return String(localized: "Emotes", bundle: .app)
        case .congklak: return String(localized: "Congklak", bundle: .app)
        case .ludo: return String(localized: "Ludo", bundle: .app)
        case .ular: return String(localized: "Snakes & Ladders", bundle: .app)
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
            Text(itemTitle(item.id))
                .font(Theme.font(13 * s, .heavy))
                .foregroundStyle(Theme.ink)
                .multilineTextAlignment(.center)
                .lineLimit(2)
            if item.price == .plus {
                Text("Coming with Plus")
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
        let rgb: KotlinFloatArray?
        switch id {
        case "frame_gold", "frame_seed":
            rgb = Cosmetics.shared.frameRgb(frameId: id)
        case "congklak_board_ebony", "congklak_board_teak":
            rgb = Cosmetics.shared.congklakWood(boardId: id).first
        case "congklak_seeds_jade", "congklak_seeds_classic":
            rgb = (Cosmetics.shared.congklakSeeds(seedsId: id) as? [KotlinFloatArray])?.first
        default:
            return switch id {
            case "dice_gold": Color(red: 0.95, green: 0.78, blue: 0.28)
            case "ludo_pawn_clay": Color(red: 0.85, green: 0.55, blue: 0.40)
            case "ular_board_batik": Color(red: 0.55, green: 0.35, blue: 0.55)
            case "gaple_tile_ivory": Color(red: 0.94, green: 0.90, blue: 0.82)
            case "kapal_ship_pinisi": Color(red: 0.45, green: 0.28, blue: 0.16)
            case "balok_candy": Color(red: 0.95, green: 0.55, blue: 0.65)
            case "werewolf_village_dusk": Color(red: 0.35, green: 0.28, blue: 0.55)
            default: nil
            }
        }
        guard let rgb, rgb.size >= 3 else { return nil }
        return Color(red: Double(rgb.get(index: 0)), green: Double(rgb.get(index: 1)), blue: Double(rgb.get(index: 2)))
    }

    private func itemTitle(_ id: String) -> String {
        switch id {
        case "frame_default": return String(localized: "None", bundle: .app)
        case "frame_gold": return String(localized: "Gold ring", bundle: .app)
        case "frame_seed": return String(localized: "Seed wreath", bundle: .app)
        case "frame_plus": return String(localized: "Plus badge", bundle: .app)
        case "emotes_default": return String(localized: "Classic", bundle: .app)
        case "emotes_ramai": return String(localized: "Ramai", bundle: .app)
        case "emotes_plus": return String(localized: "Plus pack", bundle: .app)
        case "dice_classic", "congklak_seeds_classic", "ludo_pawn_classic",
             "ular_board_classic", "gaple_tile_classic", "kapal_ship_classic",
             "balok_classic", "werewolf_village_classic":
            return String(localized: "Classic", bundle: .app)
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
}
