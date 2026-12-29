import Foundation
import Shared
import SwiftUI
import UIKit

/// Compares this build to the App Store listing (iTunes lookup). At launch a newer version only
/// sets `offer`, which the menu shows as `UpdateOfferCard`: Update or Later, Later being
/// remembered for that version. The menu button goes straight to the store. Same as Android.
@MainActor
final class AppUpdate: ObservableObject {
    static let shared = AppUpdate()

    enum Status {
        case idle, checking, upToDate, available, notListed, failed
    }

    @Published private(set) var status: Status = .idle

    /// The version the launch check offers; nil when there is nothing to ask.
    @Published private(set) var offer: String?

    private static let laterKey = "app_update.later_version"
    /// An invite link was opened in this process: don't put a question in the way.
    private var offerSkipped = false

    private var task: Task<Void, Never>?
    private var launchedCheck = false

    /// Once per process when the menu appears. Skipped for UI-test / screenshot launch args.
    func checkOnLaunch() {
        guard !launchedCheck else { return }
        launchedCheck = true
        let args = ProcessInfo.processInfo.arguments
        if args.contains(where: { $0.hasPrefix("-open") || $0 == "-skipAds" }) { return }
        check(silent: true)
    }

    /**
     - Parameter silent: launch-time check — an update is offered, not opened, and there is no
       other feedback. Menu taps use `silent: false`.
     */
    func check(silent: Bool = false) {
        guard status != .checking else { return }
        if !silent { status = .checking }
        task?.cancel()
        task = Task { [weak self] in
            guard let self else { return }
            do {
                let store = try await Self.fetchStoreVersion()
                guard !Task.isCancelled else { return }
                guard let store else {
                    if silent {
                        self.status = .idle
                    } else {
                        self.status = .notListed
                        self.clearLater()
                    }
                    return
                }
                let local = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0"
                if Self.isNewer(store, than: local) {
                    self.status = .available
                    if silent { self.offerOnce(store) } else { self.openStore() }
                } else if silent {
                    self.status = .idle
                } else {
                    self.status = .upToDate
                    self.clearLater()
                }
            } catch {
                guard !Task.isCancelled else { return }
                if silent {
                    self.status = .idle
                } else {
                    self.status = .failed
                    self.clearLater()
                }
            }
        }
    }

    private func offerOnce(_ version: String) {
        let later = UserDefaults.standard.string(forKey: Self.laterKey) ?? "0"
        guard !offerSkipped, Self.isNewer(version, than: later) else { return }
        offer = version
    }

    /// Update on the card.
    func acceptOffer() {
        offer = nil
        openStore()
    }

    /// Later on the card: this version is not offered again, the next one is.
    func postponeOffer() {
        if let offer { UserDefaults.standard.set(offer, forKey: Self.laterKey) }
        offer = nil
    }

    /// An invite link opened the app: no offer until the next launch, and nothing remembered.
    func skipOffer() {
        offerSkipped = true
        offer = nil
    }

    private func clearLater() {
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            guard let self else { return }
            if self.status == .upToDate || self.status == .failed || self.status == .notListed {
                self.status = .idle
            }
        }
    }

    func openStore() {
        guard let url = URL(string: Krida.shared.APP_STORE_URL) else { return }
        UIApplication.shared.open(url)
    }

    private static func fetchStoreVersion() async throws -> String? {
        let bundleId = Bundle.main.bundleIdentifier ?? "com.ardeman.krida"
        // Apple's CDN keeps an answer for up to a day, so a release would show late. A new address
        // each time gets a fresh one.
        let fresh = Int(Date().timeIntervalSince1970)
        guard let url = URL(string: "https://itunes.apple.com/lookup?bundleId=\(bundleId)&t=\(fresh)") else {
            return nil
        }
        let request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        let (data, _) = try await URLSession.shared.data(for: request)
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let results = json["results"] as? [[String: Any]],
              let first = results.first,
              let version = first["version"] as? String else {
            return nil
        }
        return version
    }

    /// Dot-separated marketing versions: 1.0.3 > 1.0.2 > 1.0.
    static func isNewer(_ candidate: String, than current: String) -> Bool {
        let a = candidate.split(separator: ".").compactMap { Int($0) }
        let b = current.split(separator: ".").compactMap { Int($0) }
        let n = max(a.count, b.count)
        for i in 0..<n {
            let x = i < a.count ? a[i] : 0
            let y = i < b.count ? b[i] : 0
            if x != y { return x > y }
        }
        return false
    }
}

/// Home-menu question when the launch check finds a newer version.
struct UpdateOfferCard: View {
    let onLater: () -> Void
    let onUpdate: () -> Void
    @Environment(\.uiScale) private var s

    var body: some View {
        ZStack {
            Color.black.opacity(0.45).ignoresSafeArea().contentShape(Rectangle()).onTapGesture(perform: onLater)
            VStack(spacing: 12 * s) {
                Text("New version available")
                    .font(Theme.font(22 * s, .black))
                    .multilineTextAlignment(.center)
                Text("Update Krida to get the latest games and fixes.")
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(Theme.muted)
                    .multilineTextAlignment(.center)
                HStack(spacing: 10 * s) {
                    Button(action: onLater) { Text("Later").frame(maxWidth: .infinity) }
                        .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    Button(action: onUpdate) { Text("Update").frame(maxWidth: .infinity) }
                        .buttonStyle(PrimaryButtonStyle())
                }
                .padding(.top, 6 * s)
            }
            .padding(.horizontal, 24 * s)
            .padding(.vertical, 22 * s)
            .frame(maxWidth: 420 * s)
            .nearbyCard(s)
            .foregroundStyle(Theme.ink)
            .padding(24 * s)
        }
    }
}
