import Foundation
import Shared

/// Owned / equipped cosmetics. Guests stay on device; signed-in players sync with the relay.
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
        if let token = Account.shared.sessionToken {
            let payload = "{\"itemId\":\"\(itemId)\"}"
            var req = URLRequest(url: URL(string: "\(Account.api)/v1/cosmetics/buy")!)
            req.httpMethod = "POST"
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = payload.data(using: .utf8)
            URLSession.shared.dataTask(with: req) { data, response, _ in
                guard let http = response as? HTTPURLResponse, http.statusCode == 200,
                      let data, let raw = String(data: data, encoding: .utf8) else { return }
                Task { @MainActor in self.applyBuyResponse(raw) }
            }.resume()
        }
        return true
    }

    func equip(_ itemId: String) {
        commit(CosmeticsEngine.shared.equipWithPlus(state: state, itemId: itemId, benefits: PlusStore.shared.benefits))
        pushSync()
    }

    func syncWithAccount() {
        guard let token = Account.shared.sessionToken else { return }
        let body = CosmeticsEngine.shared.encode(state: state).data(using: .utf8) ?? Data()
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/cosmetics/sync")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = body
        URLSession.shared.dataTask(with: req) { data, response, _ in
            guard let http = response as? HTTPURLResponse, http.statusCode == 200,
                  let data, let raw = String(data: data, encoding: .utf8),
                  let remote = CosmeticsEngine.shared.decode(raw: raw) else { return }
            Task { @MainActor in
                self.commit(CosmeticsEngine.shared.merge(local: self.state, remote: remote))
            }
        }.resume()
    }

    private func pushSync() {
        guard let token = Account.shared.sessionToken else { return }
        let body = CosmeticsEngine.shared.encode(state: state).data(using: .utf8) ?? Data()
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/cosmetics/sync")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = body
        URLSession.shared.dataTask(with: req).resume()
    }

    private func applyBuyResponse(_ raw: String) {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        if let cosObj = obj["cosmetics"],
           let cosData = try? JSONSerialization.data(withJSONObject: cosObj),
           let cosRaw = String(data: cosData, encoding: .utf8),
           let cos = CosmeticsEngine.shared.decode(raw: cosRaw) {
            commit(CosmeticsEngine.shared.merge(local: state, remote: cos))
        }
        if let stars = obj["stars"] as? Int, stars >= 0 {
            ProgressStore.shared.setStarsFromRelay(Int32(stars))
        } else if let stars = obj["stars"] as? NSNumber {
            ProgressStore.shared.setStarsFromRelay(stars.int32Value)
        }
    }

    private func commit(_ next: CosmeticsState) {
        state = next
        defaults.set(CosmeticsEngine.shared.encode(state: state), forKey: key)
    }
}
