import SwiftUI

/// The optional partner field on a first-purchase screen; buy through `Account.claimThenBuy`.
/// A first purchase can still carry a Krida Partner code (docs/decisions.md). Signed out,
/// the player only learns to sign in first: commission is tied to the game account.
struct PurchasePartnerCode: View {
    @ObservedObject private var account = Account.shared
    @ObservedObject private var ads = Ads.shared
    @Environment(\.uiScale) private var s

    /// The relay cannot see "Remove ads" bought without a partner, so owning it closes the offer.
    @MainActor static var shown: Bool {
        !Ads.shared.ownsRemoveAds && (Account.shared.user == nil || Account.shared.partnerOpen)
    }

    var body: some View {
        if !ads.ownsRemoveAds && account.user == nil {
            Text("Have a partner code? Sign in on the Account screen first so it counts.")
                .font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted)
                .fixedSize(horizontal: false, vertical: true)
        } else if !ads.ownsRemoveAds && account.partnerOpen {
            VStack(alignment: .leading, spacing: 6 * s) {
                TextField("Partner code (optional)", text: Binding(
                    get: { account.purchaseCode },
                    set: { account.typePurchaseCode($0) }
                ))
                .textInputAutocapitalization(.characters).autocorrectionDisabled()
                .font(Theme.font(16 * s, .bold)).padding(.horizontal, 14 * s)
                .frame(height: 44 * s).background(Theme.chip, in: RoundedRectangle(cornerRadius: 12 * s))
                if let error = account.purchaseCodeError {
                    Text(message(error))
                        .font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.error)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }

    private func message(_ error: Account.PartnerError) -> LocalizedStringKey {
        switch error {
        case .invalid: "That partner code isn't valid. Fix it, or clear it to buy without one."
        case .closed: "This account can't take a partner code any more. Clear it to buy."
        case .failed: "Couldn't check the code. Try again, or clear it to buy without one."
        }
    }
}
