package com.ardeman.krida.ads

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.ardeman.krida.R
import com.ardeman.krida.core.progress.Plus

/**
 * Play Billing for "Hapus iklan" (non-consumable) and Krida Plus (monthly and yearly plans).
 * Remove-ads ownership is re-read from Play on every [refresh]. Plus purchase / restore
 * never flips app Plus status — the relay verifies that; this only buys and reports
 * whether a Plus entitlement exists on the device.
 */
internal object Billing : PurchasesUpdatedListener {

    /** Localized price for Remove ads, or null while the product is unknown. */
    var price by mutableStateOf<String?>(null)
        private set

    /** Localized price for Plus, or null while the subscription product is unknown. */
    var yearlyPrice by mutableStateOf<String?>(null)
        private set
    var plusPrice by mutableStateOf<String?>(null)
        private set

    /** True when Play reports an owned, purchased Plus subscription on this account. */
    var plusOwned by mutableStateOf(false)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var client: BillingClient? = null
    private var removeAdsProduct: ProductDetails? = null
    private var plusProduct: ProductDetails? = null
    private var plusOfferToken: String? = null
    /** Activity waiting for Remove ads so a closed-tester tap still opens Play's sheet. */
    private var pendingBuy: Activity? = null
    private var yearlyOfferToken: String? = null
    private lateinit var removeAdsId: String
    private lateinit var onOwned: (Boolean) -> Unit
    /** Called with the Play purchase token when a Plus subscription is purchased or restored. */
    private var onPlusToken: ((String) -> Unit)? = null
    private var pendingPlusCheck: ((Boolean) -> Unit)? = null

    fun connect(context: Context, onOwned: (Boolean) -> Unit, onPlusToken: ((String) -> Unit)? = null) {
        if (client != null) {
            this.onPlusToken = onPlusToken ?: this.onPlusToken
            return
        }
        this.onOwned = onOwned
        this.onPlusToken = onPlusToken
        removeAdsId = context.getString(R.string.iap_remove_ads)
        client = BillingClient.newBuilder(context.applicationContext)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .enablePrepaidPlans()
                    .build(),
            )
            .enableAutoServiceReconnection()
            .build()
            .also {
                it.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            refresh()
                            loadRemoveAds()
                            loadPlus()
                        }
                    }

                    override fun onBillingServiceDisconnected() = Unit
                })
            }
    }

    /** Re-reads Remove ads and Plus entitlements. */
    fun refresh() {
        val c = client?.takeIf { it.isReady } ?: return
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                main.post { handleInApp(purchases) }
            }
        }
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                main.post { handleSubs(purchases) }
            }
        }
    }

    fun buy(activity: Activity) {
        val c = client ?: return
        val p = removeAdsProduct
        if (p == null) {
            pendingBuy = activity
            loadRemoveAds()
            refresh()
            return
        }
        pendingBuy = null
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(p)
                        .build(),
                ),
            )
            .build()
        c.launchBillingFlow(activity, params)
    }

    fun buyPlus(activity: Activity, yearly: Boolean) {
        val c = client ?: return
        val p = plusProduct
        val token = if (yearly) yearlyOfferToken else plusOfferToken
        if (p == null || token == null) return
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(p)
                        .setOfferToken(token)
                        .build(),
                ),
            )
            .build()
        c.launchBillingFlow(activity, params)
    }

    /**
     * Re-reads Plus from Play and reports whether this account has an active subscription.
     * Does not grant Plus benefits in the app.
     */
    fun checkPlus(onResult: (Boolean) -> Unit) {
        val c = client?.takeIf { it.isReady }
        if (c == null) {
            onResult(plusOwned)
            return
        }
        pendingPlusCheck = onResult
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
        ) { result, purchases ->
            main.post {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    handleSubs(purchases)
                }
                val cb = pendingPlusCheck
                pendingPlusCheck = null
                cb?.invoke(plusOwned)
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> main.post {
                val list = purchases.orEmpty()
                handleInApp(list)
                handleSubs(list)
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> refresh()
            else -> Unit
        }
    }

    private fun loadRemoveAds() {
        val c = client?.takeIf { it.isReady } ?: return
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(removeAdsId)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build(),
                ),
            )
            .build()
        c.queryProductDetailsAsync(params) { result, details ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryProductDetailsAsync
            val p = details.productDetailsList.firstOrNull()
            main.post {
                removeAdsProduct = p
                price = p?.oneTimePurchaseOfferDetails?.formattedPrice
                pendingBuy?.let { buy(it) }
            }
        }
    }

    private fun loadPlus() {
        val c = client?.takeIf { it.isReady } ?: return
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(Plus.PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build(),
                ),
            )
            .build()
        c.queryProductDetailsAsync(params) { result, details ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryProductDetailsAsync
            val p = details.productDetailsList.firstOrNull()
            fun basePlan(id: String) = p?.subscriptionOfferDetails?.firstOrNull {
                it.basePlanId == id && it.offerId == null
            }
            val monthly = basePlan("monthly")
            val yearly = basePlan("yearly")
            main.post {
                plusProduct = p
                plusOfferToken = monthly?.offerToken
                yearlyOfferToken = yearly?.offerToken
                plusPrice = monthly?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
                yearlyPrice = yearly?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
            }
        }
    }

    private fun handleInApp(purchases: List<Purchase>) {
        val mine = purchases.filter {
            removeAdsId in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED
        }
        mine.filterNot { it.isAcknowledged }.forEach { p ->
            client?.acknowledgePurchase(
                AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build(),
            ) { }
        }
        mine.firstOrNull()?.let { com.ardeman.krida.account.Account.reportRemoveAds(it.purchaseToken) }
        if (::onOwned.isInitialized) onOwned(mine.isNotEmpty())
    }

    private fun handleSubs(purchases: List<Purchase>) {
        val mine = purchases.filter {
            Plus.PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED
        }
        mine.filterNot { it.isAcknowledged }.forEach { p ->
            client?.acknowledgePurchase(
                AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build(),
            ) { }
        }
        plusOwned = mine.isNotEmpty()
        if (mine.isNotEmpty()) {
            onPlusToken?.invoke(mine.first().purchaseToken)
        }
    }
}
