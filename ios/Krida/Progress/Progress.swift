import Foundation
import Shared

/// Local stars / XP / missions. Guests stay on device; signed-in players sync with the relay.
@MainActor
final class ProgressStore: ObservableObject {
    static let shared = ProgressStore()

    private let defaults = UserDefaults.standard
    private let key = "progress.snapshot"
    @Published private(set) var state: ProgressState
    @Published private(set) var lastCardStars: Int32 = 0

    private init() {
        if let raw = defaults.string(forKey: key),
           let decoded = ProgressEngine.shared.decode(raw: raw) {
            state = decoded
        } else {
            state = ProgressEngine.shared.empty()
        }
        openToday()
    }

    func dayKey() -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = .current
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date())
    }

    func openToday() {
        let day = dayKey()
        let delta = ProgressEngine.shared.apply(
            state: state,
            event: ProgressEngine.shared.eventAppOpened(dayKey: day),
            dayKey: day
        )
        commit(delta.state)
    }

    @discardableResult
    func finish(gameId: String, mySeat: Int?, won: Bool, online: Bool) -> ProgressDelta? {
        guard mySeat != nil else { return nil }
        let day = dayKey()
        let event = ProgressEngine.shared.eventFinished(gameId: gameId, won: won, online: online)
        let delta = ProgressEngine.shared.apply(state: state, event: event, dayKey: day)
        lastCardStars = delta.starsGained
        commit(delta.state)
        pushGrant(key: "finish:\(gameId):\(UUID().uuidString)", delta: delta)
        return delta
    }

    func rolledSix(_ count: Int32 = 1) {
        let day = dayKey()
        let event = ProgressEngine.shared.eventRolledSix(count: count)
        commit(ProgressEngine.shared.apply(state: state, event: event, dayKey: day).state)
    }

    func clearedLines(_ count: Int32 = 1) {
        let day = dayKey()
        let event = ProgressEngine.shared.eventClearedLines(count: count)
        commit(ProgressEngine.shared.apply(state: state, event: event, dayKey: day).state)
    }

    func captured(_ count: Int32 = 1) {
        let day = dayKey()
        let event = ProgressEngine.shared.eventCaptured(count: count)
        commit(ProgressEngine.shared.apply(state: state, event: event, dayKey: day).state)
    }

    @discardableResult
    func claimMission(_ id: String) -> ProgressDelta {
        let day = dayKey()
        let delta = ProgressEngine.shared.claimMission(state: state, missionId: id, dayKey: day)
        commit(delta.state)
        if delta.starsGained > 0 { pushGrant(key: "claim:\(id):\(day)", delta: delta) }
        return delta
    }

    /// After a voluntary rewarded ad has played. Nil when today's cap is used.
    @discardableResult
    func watchAd() -> ProgressDelta? {
        let day = dayKey()
        guard let delta = ProgressEngine.shared.watchAd(state: state, dayKey: day) else { return nil }
        commit(delta.state)
        pushGrant(key: "ad:\(day):\(delta.state.dayAdStars)", delta: delta)
        return delta
    }

    @discardableResult
    func doubleStars() -> ProgressDelta? {
        let amount = lastCardStars
        guard amount > 0 else { return nil }
        let delta = ProgressEngine.shared.doubleStars(state: state, starsFromCard: amount)
        lastCardStars = 0
        commit(delta.state)
        pushGrant(key: "double:\(UUID().uuidString)", delta: delta)
        return delta
    }

    func clearCardGrant() { lastCardStars = 0 }

    func levelInfo() -> Progression.LevelInfo {
        Progression.shared.levelInfo(totalXp: state.totalXp)
    }

    @discardableResult
    func spendStars(_ amount: Int32) -> Bool {
        guard let next = ProgressEngine.shared.spendStars(state: state, amount: amount) else { return false }
        commit(next)
        return true
    }

    func setStarsFromRelay(_ stars: Int32) {
        guard stars >= 0 else { return }
        commit(ProgressEngine.shared.withStars(state: state, stars: stars))
    }

    func syncWithAccount() {
        guard let token = Account.shared.sessionToken else { return }
        let body = ProgressEngine.shared.encode(state: state).data(using: .utf8) ?? Data()
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/progress/sync")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = body
        URLSession.shared.dataTask(with: req) { data, response, _ in
            guard let http = response as? HTTPURLResponse, http.statusCode == 200,
                  let data, let raw = String(data: data, encoding: .utf8),
                  let remote = ProgressEngine.shared.decode(raw: raw) else { return }
            Task { @MainActor in
                self.commit(ProgressEngine.shared.merge(local: self.state, remote: remote))
            }
        }.resume()
    }

    private func pushGrant(key: String, delta: ProgressDelta) {
        guard let token = Account.shared.sessionToken else { return }
        guard delta.xpGained > 0 || delta.starsGained > 0 else { return }
        let payload = "{\"key\":\"\(key)\",\"xp\":\(delta.xpGained),\"stars\":\(delta.starsGained)}"
        var req = URLRequest(url: URL(string: "\(Account.api)/v1/progress/grant")!)
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = payload.data(using: .utf8)
        URLSession.shared.dataTask(with: req) { data, response, _ in
            guard let http = response as? HTTPURLResponse, http.statusCode == 200,
                  let data, let raw = String(data: data, encoding: .utf8),
                  let remote = ProgressEngine.shared.decode(raw: raw) else { return }
            Task { @MainActor in
                self.commit(ProgressEngine.shared.merge(local: self.state, remote: remote))
            }
        }.resume()
    }

    private func commit(_ next: ProgressState) {
        state = ProgressEngine.shared.ensureDay(state: next, dayKey: dayKey())
        defaults.set(ProgressEngine.shared.encode(state: state), forKey: key)
    }
}
