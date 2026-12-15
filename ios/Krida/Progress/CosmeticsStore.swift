import Foundation
import Shared

/// Owned / equipped cosmetics. Guests stay on device; signed-in players sync
/// through `StarSync`.
@MainActor
final class CosmeticsStore: ObservableObject {
    static let shared = CosmeticsStore()

    private let defaults = UserDefaults.standard
    private let key = "cosmetics.snapshot"
    @Published private(set) var state: CosmeticsState

    private init() {
        if let raw = defaults.string(forKey: key),
           let decoded = CosmeticsEngine.shared.decode(raw: raw) {
            state = decoded
        } else {
            state = CosmeticsEngine.shared.empty()
        }
    }

    func resolved() -> CosmeticsLoadout {
        CosmeticsLoadout(
            frame: equipped(.frame),
            title: equipped(.title),
            emotes: equipped(.emotes),
            dice: equipped(.dice),
            congklakBoard: equipped(.congklakBoard),
            congklakSeeds: equipped(.congklakSeeds),
            ludoPawns: equipped(.ludoPawns),
            ularBoard: equipped(.ularBoard),
            gapleTiles: equipped(.gapleTiles),
            kapalShips: equipped(.kapalShips),
            balokPieces: equipped(.balokPieces),
            werewolfRing: equipped(.werewolfRing)
        )
    }

    func wire() -> CosmeticsWire? {
        resolved().forWire()
    }

    func owns(_ id: String) -> Bool {
        if let item = Cosmetics.shared.def(id: id), item.price == .plus {
            return PlusStore.shared.benefits
        }
        return CosmeticsEngine.shared.owns(state: state, id: id)
    }

    func equipped(_ slot: Cosmetics.Slot) -> String {
        let raw = state.equipped.idFor(slot: slot)
        if owns(raw), Cosmetics.shared.def(id: raw)?.slot == slot { return raw }
        return Cosmetics.shared.defaultFor(slot: slot)
    }

    @discardableResult
    func buy(_ itemId: String) -> Bool {
        guard let purchase = CosmeticsEngine.shared.buy(
            state: state,
            stars: ProgressStore.shared.state.stars,
            itemId: itemId
        ) else { return false }
        guard ProgressStore.shared.spendStars(purchase.spent) else { return false }
        commit(purchase.cosmetics)
        StarSync.shared.buy(itemId, price: purchase.spent)
        return true
    }

    func equip(_ itemId: String) {
        commit(CosmeticsEngine.shared.equipWithPlus(state: state, itemId: itemId, benefits: PlusStore.shared.benefits))
        StarSync.shared.syncCosmetics()
    }

    /// `StarSync` took in the relay's items.
    func replace(_ next: CosmeticsState) { commit(next) }

    private func commit(_ next: CosmeticsState) {
        state = next
        defaults.set(CosmeticsEngine.shared.encode(state: state), forKey: key)
    }
}
