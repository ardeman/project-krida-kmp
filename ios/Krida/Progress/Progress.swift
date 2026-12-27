import Foundation
import Shared

/// Local stars / XP / missions. Guests stay on device; for signed-in players every reward also
/// goes through `StarSync`, and the relay's balance is final.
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
        // Later: this also runs in init, where `shared` must not be reached yet.
        Task { StarSync.shared.grant(key: "streak:\(day)", delta: delta) }
    }

    @discardableResult
    func finish(gameId: String, mySeat: Int?, won: Bool, online: Bool) -> ProgressDelta? {
        guard mySeat != nil else { return nil }
        let day = dayKey()
        let event = ProgressEngine.shared.eventFinished(gameId: gameId, won: won, online: online)
        let delta = ProgressEngine.shared.apply(state: state, event: event, dayKey: day)
        lastCardStars = delta.starsGained
        commit(delta.state)
        StarSync.shared.grant(key: "finish:\(gameId):\(UUID().uuidString)", delta: delta)
        InstallReport.shared.sync()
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
        if delta.starsGained > 0 { StarSync.shared.grant(key: "claim:\(id):\(day)", delta: delta) }
        return delta
    }

    /// After a voluntary rewarded ad has played. Nil when today's cap is used.
    @discardableResult
    func watchAd() -> ProgressDelta? {
        let day = dayKey()
        guard let delta = ProgressEngine.shared.watchAd(state: state, dayKey: day) else { return nil }
        commit(delta.state)
        StarSync.shared.grant(key: "ad:\(day):\(delta.state.dayAdStars)", delta: delta)
        return delta
    }

    @discardableResult
    func doubleStars() -> ProgressDelta? {
        let amount = lastCardStars
        guard amount > 0 else { return nil }
        let delta = ProgressEngine.shared.doubleStars(state: state, starsFromCard: amount)
        lastCardStars = 0
        commit(delta.state)
        StarSync.shared.grant(key: "double:\(UUID().uuidString)", delta: delta)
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

    /// `StarSync` took in the relay's numbers.
    func replace(_ next: ProgressState) { commit(next) }

    private func commit(_ next: ProgressState) {
        state = ProgressEngine.shared.ensureDay(state: next, dayKey: dayKey())
        defaults.set(ProgressEngine.shared.encode(state: state), forKey: key)
    }
}
