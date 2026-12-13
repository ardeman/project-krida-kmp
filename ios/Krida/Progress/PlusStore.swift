import Foundation
import Shared

/// Relay-verified Krida Plus status. A StoreKit receipt alone never flips status to active.
@MainActor
final class PlusStore: ObservableObject {
    static let shared = PlusStore()

    @Published private(set) var status: Plus.Status = .none
    @Published private(set) var periodEnd: Int64?

    var benefits: Bool { status.benefits }

    private init() {}

    func syncWithAccount() {
        guard let token = Account.shared.sessionToken else {
            apply(Plus.Status.none, periodEnd: nil)
            return
        }
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/plus")!)
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        URLSession.shared.dataTask(with: req) { data, response, _ in
            guard let http = response as? HTTPURLResponse, http.statusCode == 200,
                  let data, let raw = String(data: data, encoding: .utf8) else { return }
            Task { @MainActor in self.applyJson(raw) }
        }.resume()
    }

    func verifyPlay(purchaseToken: String, done: ((Bool) -> Void)? = nil) {
        verify(body: ["store": "play", "purchaseToken": purchaseToken], done: done)
    }

    func verifyApple(originalTransactionId: String, done: ((Bool) -> Void)? = nil) {
        verify(
            body: ["store": "apple", "originalTransactionId": originalTransactionId],
            done: done
        )
    }

    private func verify(body: [String: String], done: ((Bool) -> Void)?) {
        guard let token = Account.shared.sessionToken,
              let payload = try? JSONSerialization.data(withJSONObject: body) else {
            done?(false)
            return
        }
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/plus/verify")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = payload
        URLSession.shared.dataTask(with: req) { data, response, _ in
            let ok = (response as? HTTPURLResponse)?.statusCode == 200
            let raw = data.flatMap { String(data: $0, encoding: .utf8) }
            Task { @MainActor in
                if ok, let raw {
                    self.applyJson(raw)
                    CosmeticsStore.shared.syncWithAccount()
                    ProgressStore.shared.syncWithAccount()
                }
                done?(ok)
            }
        }.resume()
    }

    private func applyJson(_ raw: String) {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        let status = Plus.Status.companion.parse(raw: obj["status"] as? String)
        let end = obj["periodEnd"] as? Int64 ?? (obj["periodEnd"] as? Int).map { Int64($0) }
        apply(status, periodEnd: end)
    }

    private func apply(_ next: Plus.Status, periodEnd: Int64?) {
        status = next
        self.periodEnd = periodEnd
        Ads.shared.onPlusChanged(benefits: benefits)
    }
}
