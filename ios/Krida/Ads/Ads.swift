import AppTrackingTransparency
@preconcurrency import GoogleMobileAds
import Shared
import SwiftUI
@preconcurrency import UserMessagingPlatform

/// AdMob: a banner on the menus, an interstitial when leaving a game or restarting after a
/// finish (when one is ready), and a rewarded ad that pays for a hint. Owning "Remove ads"
/// ([removed]) turns all of it off; hints are then free. Launch order: UMP consent (where
/// required), then App Tracking Transparency, then ad requests — Apple 5.1.2. Leave /
/// continue runs first, then an interstitial overlays if one is ready; rewarded ads still
/// open behind a short gate with "Remove ads" / "Watch ad" / "Cancel" (AdMob forbids
/// overlaying the creative). Mirrors androidApp/.../ads/Ads.kt. Ad unit ids live in AdIds.swift.
@MainActor
final class Ads: NSObject, ObservableObject {
    static let shared = Ads()

    private static let removedKey = "ads.removed"

    /// The player owns "Remove ads". Cached so ads never flash on before the App Store answers.
    @Published private(set) var removed = UserDefaults.standard.bool(forKey: removedKey)
    /// "Remove ads" itself was bought (not Plus or `-skipAds`); closes the partner offer.
    @Published private(set) var ownsRemoveAds = UserDefaults.standard.bool(forKey: removedKey)
    /// The "Remove ads" sheet with the optional partner code is up.
    @Published var partnerSheet = false
    /// The consent rules for this user require a way back into the consent form.
    @Published private(set) var privacyOptionsRequired = false
    @Published private(set) var started = false
    /// Price of "Remove ads" from the App Store; nil hides the buy button.
    @Published private(set) var removeAdsPrice: String?
    /// Localized Plus subscription price; nil while the product is unknown.
    @Published private(set) var yearlyPrice: String?
    @Published private(set) var plusPrice: String?
    /// Relay Plus active/grace — ads off like Remove ads without touching that purchase.
    private var plusBenefits = false
    /// Pre-ad gate: title/body/continue label and callbacks. Nil when nothing is pending.
    @Published private(set) var gate: AdGate?

    private var store: Store!
    private var interstitial: InterstitialAd?
    /// `systemUptime` when the last interstitial closed; nil until one has shown.
    private var lastInterstitialClosed: TimeInterval?
    /// True while an afterGame interstitial is on screen; dismiss (not fail) starts the gap.
    private var countInterstitialClose = false
    private var rewarded: RewardedAd?
    private var loadingInterstitial = false
    private var loadingRewarded = false
    /// UI tests / store screenshots: keep the paid "Remove ads" layout; ignore StoreKit.
    private var skipAds = false
    /// Runs once when the full-screen ad on screen goes away, shown or not.
    private var onClosed: (() -> Void)?
    /// A full-screen ad is over the app. SwiftUI calls `onDisappear` on the screen underneath,
    /// so games must not treat that as leaving (see `onGameRemoval`).
    private(set) var covering = false

    private override init() {
        super.init()
        store = Store { [weak self] owned in self?.updateOwned(owned) }
        store.onChange = { [weak self] in self?.updatePrice() }
    }

    /// Call once at launch: UMP consent (if required), then ATT, then AdMob.
    func start() {
        // UI tests / store shots (`-skipAds`): paid "Remove ads" layout — no UMP, no ATT, no ads.
        if ProcessInfo.processInfo.arguments.contains("-skipAds") {
            skipAds = true
            removed = true
            started = true
            removeAdsPrice = nil
            return
        }
        Task {
            let consent = ConsentInformation.shared
            if (try? await consent.requestConsentInfoUpdate(with: RequestParameters())) != nil {
                try? await ConsentForm.loadAndPresentIfRequired(from: nil)
                privacyOptionsRequired = consent.privacyOptionsRequirementStatus == .required
            }
            // After any GDPR / IDFA explainer sheet; no-op if already decided or not required.
            await requestTrackingAuthorizationIfNeeded()
            startAds()
        }
    }

    /// System ATT prompt. Must run before ad requests that can use IDFA (guideline 5.1.2).
    private func requestTrackingAuthorizationIfNeeded() async {
        guard ATTrackingManager.trackingAuthorizationStatus == .notDetermined else { return }
        _ = await ATTrackingManager.requestTrackingAuthorization()
    }

    /// Re-reads purchases, e.g. when the app comes back to the foreground.
    func refresh() { Task { await store.refresh() } }

    /// A first purchase asks for an optional partner code before the App Store sheet opens.
    func buyRemoveAds() {
        if PurchasePartnerCode.shown {
            Account.shared.purchaseCodeError = nil
            partnerSheet = true
        } else {
            buyRemoveAdsNow()
        }
    }

    func buyRemoveAdsNow() { Task { await store.buy() } }

    func buyPlus(yearly: Bool) { Task { await store.buyPlus(yearly: yearly) } }

    /// Syncs purchases and reports whether Plus is owned. Relay verify runs when found.
    func restorePlus() async -> Bool {
        let found = await store.restore()
        return found || PlusStore.shared.status.benefits
    }

    func restorePurchases() { Task { await store.restore() } }

    func onPlusChanged(benefits: Bool) {
        guard benefits != plusBenefits else { return }
        plusBenefits = benefits
        applyRemoved(UserDefaults.standard.bool(forKey: Self.removedKey) || plusBenefits)
    }

    func showPrivacyOptions() { ConsentForm.presentPrivacyOptionsForm(from: nil) { _ in } }

    /// Call when the player leaves a game (back / Menu) or restarts after a finish.
    /// `then` always runs on this call (leave / continue first) so a missing creative, the
    /// gap, remove-ads, or a hung `present` can never trap the player on a dead board. When
    /// an interstitial is ready and outside `Krida.INTERSTITIAL_GAP_MS`, it plays immediately
    /// over whatever `then` opened — no confirm gate. The gap is counted from when the last
    /// creative actually closed.
    func afterGame(then: @escaping () -> Void) {
        guard !removed, let ad = interstitial else {
            loadInterstitial()
            then()
            return
        }
        let gap = Double(Krida.shared.INTERSTITIAL_GAP_MS) / 1000
        if let last = lastInterstitialClosed, ProcessInfo.processInfo.systemUptime - last < gap {
            then()
            return
        }
        interstitial = nil
        // Navigate / continue first; only then try to show. A failed or silent present must
        // not leave `then` waiting on a FullScreenContentDelegate that never fires.
        then()
        countInterstitialClose = true
        onClosed = { [weak self] in self?.loadInterstitial() }
        covering = true
        ad.present(from: nil)
    }

    /// Runs [onReward] once the player has watched a rewarded ad. Free when ads are removed,
    /// and when no ad could be loaded (offline, no fill): the player asked, so don't punish them.
    func rewarded(onReward: @escaping () -> Void) {
        guard !removed, let ad = rewarded else {
            loadRewarded()
            return onReward()
        }
        presentGate(
            title: String(localized: "Hint", bundle: .app),
            body: String(localized: "Watch an ad for a hint, or remove ads for free hints.", bundle: .app),
            continueLabel: String(localized: "Watch ad", bundle: .app),
            onContinue: { [weak self] in
                guard let self else { return }
                self.rewarded = nil
                var earned = false
                self.onClosed = { [weak self] in
                    self?.loadRewarded()
                    if earned { onReward() }
                }
                self.covering = true
                ad.present(from: nil) { earned = true }
            },
            onSkip: onReward
        )
    }

    /// Stars for a voluntary watch. Plays even when Remove ads is owned, and grants
    /// nothing unless the creative reports a reward. No fill and Cancel do not pay.
    func rewardedForStars(onReward: @escaping () -> Void, onUnavailable: @escaping () -> Void) {
        ensureRewarded()
        guard let ad = rewarded else {
            onUnavailable()
            return
        }
        let show = { [weak self] in
            guard let self else { return }
            self.rewarded = nil
            var earned = false
            self.onClosed = { [weak self] in
                self?.loadRewarded(voluntary: true)
                if earned { onReward() }
            }
            self.covering = true
            ad.present(from: nil) { earned = true }
        }
        if removed {
            show()
            return
        }
        presentGate(
            title: String(localized: "Stars", bundle: .app),
            body: String(localized: "Watch an ad for stars.", bundle: .app),
            continueLabel: String(localized: "Watch ad", bundle: .app),
            onContinue: show,
            onSkip: {}
        )
    }

    /// Continue from the gate into the full-screen ad.
    func continueGate() {
        let action = gate?.onContinue
        gate = nil
        action?()
    }

    /// Dismiss the gate and return to the game without watching or buying.
    func cancelGate() {
        gate = nil
    }

    private func startAds() {
        guard !started, !removed, ConsentInformation.shared.canRequestAds else { return }
        started = true
        MobileAds.shared.start()
        loadInterstitial()
        loadRewarded()
    }

    private func updateOwned(_ value: Bool) {
        if skipAds { return }
        UserDefaults.standard.set(value, forKey: Self.removedKey)
        ownsRemoveAds = value
        applyRemoved(value || plusBenefits)
    }

    private func applyRemoved(_ value: Bool) {
        if skipAds { return }
        guard value != removed else { return }
        removed = value
        if value {
            interstitial = nil
            rewarded = nil
            finishGateAsSkipped()
            // Banners and interstitials stay off. A rewarded creative can still load
            // for the voluntary star watch.
            ensureRewarded()
        } else {
            startAds()
        }
        updatePrice()
    }

    private func updatePrice() {
        removeAdsPrice = removed ? nil : store.price
        plusPrice = store.plusPrice
        yearlyPrice = store.yearlyPrice
    }

    private func presentGate(
        title: String,
        body: String,
        continueLabel: String,
        onContinue: @escaping () -> Void,
        onSkip: @escaping () -> Void
    ) {
        // Always offer Remove ads when a creative is ready (closed testers included);
        // don't gate the sheet on a loaded price string.
        gate = AdGate(title: title, body: body, continueLabel: continueLabel, onContinue: onContinue, onSkip: onSkip)
    }

    private func finishGateAsSkipped() {
        let skip = gate?.onSkip
        gate = nil
        skip?()
    }

    private func loadInterstitial() {
        guard started, !removed, interstitial == nil, !loadingInterstitial else { return }
        loadingInterstitial = true
        Task {
            let ad = try? await InterstitialAd.load(with: AdIds.interstitial, request: Request())
            ad?.fullScreenContentDelegate = self
            interstitial = removed ? nil : ad
            loadingInterstitial = false
        }
    }

    /// Loads a rewarded ad for the star watch, including when banners are already off.
    func preloadRewarded() {
        ensureRewarded()
    }

    /// Starts the SDK if needed and loads a rewarded ad, including for Remove ads owners.
    private func ensureRewarded() {
        guard ConsentInformation.shared.canRequestAds else { return }
        if !started {
            started = true
            MobileAds.shared.start()
        }
        loadRewarded(voluntary: true)
    }

    private func loadRewarded(voluntary: Bool = false) {
        guard started, rewarded == nil, !loadingRewarded else { return }
        if removed && !voluntary { return }
        loadingRewarded = true
        Task {
            let ad = try? await RewardedAd.load(with: AdIds.rewarded, request: Request())
            ad?.fullScreenContentDelegate = self
            // Keep the creative when ads are removed so the voluntary star watch can play it.
            // Hint and Double stars never present it; they grant without a show.
            rewarded = ad
            loadingRewarded = false
        }
    }

    private func closed() {
        covering = false
        Sounds.shared.renewEffects()
        let done = onClosed
        onClosed = nil
        done?()
    }
}

/// Content for the pre-ad sheet (Remove ads + continue/watch + Cancel).
struct AdGate {
    let title: String
    let body: String
    let continueLabel: String
    let onContinue: () -> Void
    /// Purchase completed while the gate is up: grant the reward without the creative.
    let onSkip: () -> Void
}

extension Ads: FullScreenContentDelegate {
    nonisolated func adDidDismissFullScreenContent(_ ad: FullScreenPresentingAd) {
        Task { @MainActor in
            if countInterstitialClose {
                lastInterstitialClosed = ProcessInfo.processInfo.systemUptime
            }
            countInterstitialClose = false
            closed()
        }
    }

    nonisolated func ad(_ ad: FullScreenPresentingAd, didFailToPresentFullScreenContentWithError error: Error) {
        Task { @MainActor in
            countInterstitialClose = false
            closed()
        }
    }
}

/// Pre-ad gate hosted at the app root so it covers game screens too.
struct AdGateOverlay: View {
    @ObservedObject private var ads = Ads.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        ZStack {
            gateView
            if ads.partnerSheet { PartnerSheet() }
        }
    }

    @ViewBuilder private var gateView: some View {
        if let gate = ads.gate {
            ZStack {
                Color.black.opacity(0.45)
                    .ignoresSafeArea()
                    .onTapGesture(perform: ads.cancelGate)
                VStack(alignment: .leading, spacing: 12 * s) {
                    Text(gate.title).font(Theme.font(20 * s, .black)).foregroundStyle(Theme.ink)
                    Text(gate.body).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
                    HStack(spacing: 10 * s) {
                        Button("Remove ads", action: ads.buyRemoveAds)
                            .buttonStyle(SecondaryButtonStyle())
                            .frame(maxWidth: .infinity)
                        Button(gate.continueLabel, action: ads.continueGate)
                            .buttonStyle(PrimaryButtonStyle())
                            .frame(maxWidth: .infinity)
                    }
                    Button("Cancel", action: ads.cancelGate)
                        .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                        .frame(maxWidth: .infinity)
                }
                .padding(.horizontal, 24 * s)
                .padding(.vertical, 22 * s)
                .frame(maxWidth: 420 * s)
                .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
                .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(Theme.line, lineWidth: 1.5))
                .padding(24 * s)
            }
            .allowsHitTesting(true)
        }
    }
}

/// "Remove ads" with the optional partner code, styled like the pre-ad gate.
private struct PartnerSheet: View {
    @ObservedObject private var ads = Ads.shared
    @ObservedObject private var account = Account.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        ZStack {
            Color.black.opacity(0.45)
                .ignoresSafeArea()
                .onTapGesture { ads.partnerSheet = false }
            VStack(alignment: .leading, spacing: 12 * s) {
                Text("Remove ads").font(Theme.font(20 * s, .black)).foregroundStyle(Theme.ink)
                PurchasePartnerCode()
                HStack(spacing: 10 * s) {
                    Button("Cancel") { ads.partnerSheet = false }
                        .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                        .frame(maxWidth: .infinity)
                    Button("Continue") {
                        account.claimThenBuy {
                            ads.partnerSheet = false
                            ads.buyRemoveAdsNow()
                        }
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(account.claiming)
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.horizontal, 24 * s)
            .padding(.vertical, 22 * s)
            .frame(maxWidth: 420 * s)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 20 * s))
            .overlay(RoundedRectangle(cornerRadius: 20 * s).stroke(Theme.line, lineWidth: 1.5))
            .padding(24 * s)
        }
    }
}

/// Banner beside "Remove ads". Portrait: width-filling adaptive at banner height. Landscape:
/// fixed 320×50 — large adaptive sizes eat the short menu (same reason as before).
/// Nothing when ads are off or not allowed yet.
struct AdBanner: View {
    @ObservedObject private var ads = Ads.shared
    @Environment(\.tallWindow) private var tall
    @State private var height: CGFloat = 50

    var body: some View {
        if !ads.removed && ads.started {
            if tall {
                GeometryReader { geo in
                    let width = geo.size.width
                    if width > 0 {
                        // Banner-ratio adaptive (not "large") so the stacked menu stays short.
                        let adSize = portraitAnchoredAdaptiveBanner(width: width)
                        BannerHost(adSize: adSize)
                            .frame(width: width, height: adSize.size.height)
                            .clipped()
                            .onAppear { height = adSize.size.height }
                            .onChange(of: width) { _, w in
                                height = portraitAnchoredAdaptiveBanner(width: w).size.height
                            }
                    }
                }
                .frame(maxWidth: .infinity)
                .frame(height: height)
                .clipped()
            } else {
                BannerHost(adSize: AdSizeBanner)
                    .frame(width: AdSizeBanner.size.width, height: AdSizeBanner.size.height)
                    .frame(maxWidth: .infinity)
                    .clipped()
            }
        }
    }
}

private struct BannerHost: UIViewRepresentable {
    let adSize: AdSize

    func makeUIView(context: Context) -> BannerView {
        let view = BannerView(adSize: adSize)
        view.adUnitID = AdIds.banner
        view.load(Request())
        return view
    }

    func updateUIView(_ view: BannerView, context: Context) {
        guard !isAdSizeEqualToSize(size1: view.adSize, size2: adSize) else { return }
        view.adSize = adSize
        view.load(Request())
    }
}
