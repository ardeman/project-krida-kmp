import Foundation
import Shared

/// Keeps a signed-in player's stars and cosmetics in step with the relay, whose balance is
/// final (shared `StarOutboxEngine`). One request at a time: hand over the phone's progress
/// after signing in, send waiting rewards and purchases oldest first, then sync. A failed
/// request waits for the next reward, sync or return to the app.
@MainActor
final class StarSync {
    static let shared = StarSync()

    private let defaults = UserDefaults.standard
    private let key = "progress.outbox"
    private let engine = StarOutboxEngine.shared
    private var box: StarOutbox
    private var busy = false
    /// Asked to run during a request: worth one more try even if that request fails.
    private var again = false
    private var progressDue = false
    private var cosmeticsDue = false

    private init() {
        box = UserDefaults.standard.string(forKey: "progress.outbox")
            .flatMap { StarOutboxEngine.shared.decode(raw: $0) } ?? StarOutboxEngine.shared.empty()
    }

    /// Queues a reward already added on this phone. Guests keep theirs on the device.
    func grant(key: String, delta: ProgressDelta) {
        guard let id = Account.shared.user?.id else { return }
        save(engine.grant(box: engine.open(box: box, account: id), key: key, xp: delta.xpGained, stars: delta.starsGained))
        run()
    }

    /// Queues a purchase already made on this phone.
    func buy(_ itemId: String, price: Int32) {
        guard let id = Account.shared.user?.id else { return }
        save(engine.buy(box: engine.open(box: box, account: id), itemId: itemId, price: price))
        run()
    }

    /// Sends and fetches everything; call after signing in and when the relay changed something.
    func sync() {
        progressDue = true
        cosmeticsDue = true
        run()
    }

    /// The loadout changed.
    func syncCosmetics() {
        cosmeticsDue = true
        run()
    }

    /// Tries again what could not be sent; call when the app comes back to the front.
    func resume() { run() }

    /// Signed out: the phone's balance is the player's own again until the next sign-in.
    func signedOut() {
        save(engine.empty())
        progressDue = false
        cosmeticsDue = false
    }

    /// A balance the relay sent outside the sync, such as a cup refund.
    func relayStars(_ stars: Int32) {
        guard stars >= 0 else { return }
        let store = ProgressStore.shared
        store.replace(engine.withRelayStars(state: store.state, stars: stars, box: box))
    }

    private func run() {
        if busy { again = true; return }
        guard let token = Account.shared.sessionToken, let id = Account.shared.user?.id else { return }
        if box.account != id { save(engine.open(box: box, account: id)) }
        busy = true
        again = false
        Task {
            let go = await step(token)
            busy = false
            // After a sign-out run() stops by itself.
            if go || again || Account.shared.sessionToken != token { run() }
        }
    }

    /// Does the next thing that is due. False: nothing left, or the relay wasn't reached.
    private func step(_ token: String) async -> Bool {
        let progress = ProgressStore.shared
        let cosmetics = CosmeticsStore.shared
        guard box.linked else { return await link(token) }
        if let op = engine.next(box: box) {
            let (status, raw) = await post(token, engine.path(op: op), engine.body(op: op))
            guard Account.shared.sessionToken == token else { return false }
            let answer = engine.answer(status: status)
            if answer == .retry { return false }
            save(engine.settled(box: box))
            if answer == .refused {
                if !op.item.isEmpty { cosmetics.replace(engine.refuse(state: cosmetics.state, itemId: op.item)) }
                progressDue = true
            } else if op.item.isEmpty {
                if let remote = ProgressEngine.shared.decode(raw: raw) {
                    progress.replace(engine.adopt(local: progress.state, remote: remote, box: box))
                }
            } else if let bought = engine.decodeBought(raw: raw) {
                cosmetics.replace(engine.adoptCosmetics(local: cosmetics.state, remote: bought.cosmetics, box: box))
                relayStars(bought.stars)
            }
            return true
        }
        if progressDue {
            let (status, raw) = await post(token, "/v1/progress/sync", engine.syncBody(state: progress.state))
            guard Account.shared.sessionToken == token, status == 200,
                  let remote = ProgressEngine.shared.decode(raw: raw) else { return false }
            progressDue = false
            progress.replace(engine.adopt(local: progress.state, remote: remote, box: box))
            return true
        }
        if cosmeticsDue {
            cosmeticsDue = false // An item equipped while this runs asks again.
            let (status, raw) = await post(token, "/v1/cosmetics/sync", CosmeticsEngine.shared.encode(state: cosmetics.state))
            guard Account.shared.sessionToken == token else { return false }
            guard status == 200, let remote = CosmeticsEngine.shared.decode(raw: raw) else {
                cosmeticsDue = true
                return false
            }
            cosmetics.replace(engine.adoptCosmetics(local: cosmetics.state, remote: remote, box: box))
            return true
        }
        return false
    }

    /// First contact since signing in (or since the update that brought the outbox): the
    /// phone claims its own stars and items, within the relay's limits.
    private func link(_ token: String) async -> Bool {
        let progress = ProgressStore.shared
        let cosmetics = CosmeticsStore.shared
        let included = engine.size(box: box)
        let items = CosmeticsEngine.shared.encode(state: cosmetics.state)
        let first = await post(token, "/v1/progress/sync", ProgressEngine.shared.encode(state: progress.state))
        guard Account.shared.sessionToken == token, first.0 == 200,
              let remote = ProgressEngine.shared.decode(raw: first.1) else { return false }
        let second = await post(token, "/v1/cosmetics/sync", items)
        guard Account.shared.sessionToken == token, second.0 == 200,
              let owned = CosmeticsEngine.shared.decode(raw: second.1) else { return false }
        save(engine.linked(box: box, included: included))
        // Items may have been paid from the balance since: the next sync brings the number.
        progress.replace(ProgressEngine.shared.merge(local: progress.state, remote: remote))
        cosmetics.replace(engine.adoptCosmetics(local: cosmetics.state, remote: owned, box: box))
        progressDue = true
        return true
    }

    /// The status (0 when the relay wasn't reached) and the body.
    private func post(_ token: String, _ path: String, _ body: String) async -> (Int32, String) {
        var request = URLRequest(url: URL(string: Account.api + path)!)
        request.httpMethod = "POST"
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = Data(body.utf8)
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let status = (response as? HTTPURLResponse)?.statusCode else { return (0, "") }
        return (Int32(status), String(decoding: data, as: UTF8.self))
    }

    private func save(_ next: StarOutbox) {
        box = next
        defaults.set(engine.encode(box: next), forKey: key)
    }
}
