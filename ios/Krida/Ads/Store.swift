import Shared
import StoreKit

/// StoreKit 2 for "Remove ads" (non-consumable) and Krida Plus (monthly or yearly).
/// Remove-ads ownership comes from `Transaction.currentEntitlements`. Plus purchase /
/// restore never flips app Plus status — the relay verifies that; this only buys and
/// reports whether a Plus entitlement exists on device.
@MainActor
final class Store {
    /// Localized price for Remove ads, or nil while the product is unknown.
    private(set) var price: String?
    /// Localized price for Plus, or nil while the subscription product is unknown.
    private(set) var yearlyPrice: String?
    private(set) var plusPrice: String?
    /// True when StoreKit reports an active Plus entitlement on this Apple ID.
    private(set) var plusOwned = false
    var onChange: () -> Void = {}

    private let onOwned: (Bool) -> Void
    private var removeAdsProduct: Product?
    private var yearlyProduct: Product?
    private var plusProduct: Product?
    private var updates: Task<Void, Never>?

    init(onOwned: @escaping (Bool) -> Void) {
        self.onOwned = onOwned
        // Purchases finished elsewhere: Ask to Buy approvals, another device, a refund.
        updates = Task { [weak self] in
            for await result in Transaction.updates {
                if case .verified(let t) = result { await t.finish() }
                await self?.refresh()
            }
        }
        Task {
            await refresh()
            await loadProducts()
        }
    }

    /// Re-reads what this Apple ID owns (Remove ads and Plus).
    func refresh() async {
        var owned = false
        var plus = false
        for await result in Transaction.currentEntitlements {
            guard case .verified(let t) = result, t.revocationDate == nil else { continue }
            if t.productID == AdIds.removeAds {
                owned = true
                let receipt = String(t.originalID)
                let token = Account.shared.sessionToken
                Task {
                    _ = await Account.shared.send("POST", "/v1/remove-ads",
                                                  body: ["store": "apple", "receipt": receipt])
                    if let token {
                        _ = await Account.shared.send("POST", "/v1/partner/remove-ads", token: token,
                                                      body: ["store": "apple", "receipt": receipt])
                    }
                }
            }
            if [Plus.shared.PRODUCT_ID, Plus.shared.YEARLY_PRODUCT_ID].contains(t.productID) { plus = true }
        }
        plusOwned = plus
        onOwned(owned)
        onChange()
    }

    func buy() async {
        if removeAdsProduct == nil { await loadProducts() }
        guard let product = removeAdsProduct else { return }
        guard case .success(.verified(let t)) = try? await product.purchase() else { return }
        await t.finish()
        await refresh()
    }

    func buyPlus(yearly: Bool) async {
        guard let product = yearly ? yearlyProduct : plusProduct else { return }
        guard case .success(.verified(let t)) = try? await product.purchase() else { return }
        await t.finish()
        await refresh()
        let original = String(t.originalID)
        await PlusStore.shared.verifyApple(originalTransactionId: original)
    }

    /// Syncs with the App Store, refreshes entitlements, and returns whether Plus is owned.
    /// When owned, asks the relay to verify — does not grant Plus from the receipt alone.
    @discardableResult
    func restore() async -> Bool {
        try? await AppStore.sync()
        await refresh()
        if plusOwned {
            for await result in Transaction.currentEntitlements {
                if case .verified(let t) = result,
                   [Plus.shared.PRODUCT_ID, Plus.shared.YEARLY_PRODUCT_ID].contains(t.productID),
                   t.revocationDate == nil {
                    await PlusStore.shared.verifyApple(originalTransactionId: String(t.originalID))
                    break
                }
            }
        }
        return plusOwned
    }

    private func loadProducts() async {
        let ids: Set<String> = [AdIds.removeAds, Plus.shared.PRODUCT_ID, Plus.shared.YEARLY_PRODUCT_ID]
        guard let products = try? await Product.products(for: ids) else { return }
        for p in products {
            if p.id == AdIds.removeAds {
                removeAdsProduct = p
                price = p.displayPrice
            } else if p.id == Plus.shared.PRODUCT_ID {
                plusProduct = p
                plusPrice = p.displayPrice
            } else if p.id == Plus.shared.YEARLY_PRODUCT_ID {
                yearlyProduct = p
                yearlyPrice = p.displayPrice
            }
        }
        onChange()
    }
}
