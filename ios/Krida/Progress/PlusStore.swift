import Foundation
import Shared

/// Relay-verified Krida Plus status. A StoreKit receipt alone never flips status to active.
@MainActor
final class PlusStore: ObservableObject {
    static let shared = PlusStore()

    @Published private(set) var status: Plus.Status = .none
    @Published private(set) var periodEnd: Int64?

    /// When the seven free days end (epoch ms), 0 when they aren't running.
    @Published private(set) var trialEnd: Int64 = 0
    /// The free days were never used.
    @Published private(set) var trialAvailable = false
    @Published private(set) var startingTrial = false

    var onTrial: Bool { !status.benefits && benefits }
    var benefits: Bool { Plus.shared.on(status: status, trialEnd: trialEnd, now: Self.now) }

    private static var now: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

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

    /// Ends free days that ran out while the app was away.
    func checkTrial() {
        if trialEnd != 0, trialEnd <= Self.now { apply(status, periodEnd: periodEnd) }
    }

    /// Starts the free days. False when the relay couldn't be reached.
    func startTrial() async -> Bool {
        guard let token = Account.shared.sessionToken, !startingTrial else { return false }
        startingTrial = true
        defer { startingTrial = false }
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/plus/trial")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              let code = (response as? HTTPURLResponse)?.statusCode else { return false }
        guard Account.shared.sessionToken == token else { return true }
        if code == 200, let raw = String(data: data, encoding: .utf8) {
            applyJson(raw)
            StarSync.shared.sync()
            return true
        }
        // 409: used on another device, or Plus came in the meantime. Ask again.
        if code == 409 { syncWithAccount() }
        return code == 409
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
                    StarSync.shared.sync()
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
        apply(status, periodEnd: end, trialEnd: (obj["trialEnd"] as? NSNumber)?.int64Value ?? 0,
              trialAvailable: obj["trialAvailable"] as? Bool ?? false)
    }

    private func apply(_ next: Plus.Status, periodEnd: Int64?, trialEnd: Int64 = 0, trialAvailable: Bool = false) {
        status = next
        self.periodEnd = periodEnd
        self.trialEnd = trialEnd
        self.trialAvailable = trialAvailable
        Ads.shared.onPlusChanged(benefits: benefits)
        Account.shared.plusChanged(benefits: benefits)
    }
}
