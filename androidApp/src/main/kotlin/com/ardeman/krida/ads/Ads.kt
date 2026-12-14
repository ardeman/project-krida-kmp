package com.ardeman.krida.ads

import android.app.Activity
import com.ardeman.krida.core.protocol.Krida
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.account.PurchasePartnerCode
import com.ardeman.krida.account.purchasePartnerCodeShown
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Theme
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * AdMob: a banner on the menus, an interstitial when leaving a game or restarting after a
 * finish (when one is ready), and a rewarded ad that pays for a hint. Owning "Hapus iklan"
 * ([removed]) turns all of it off; hints are then free. Nothing is requested before the UMP
 * consent flow allows it. Leave / continue runs first, then an interstitial overlays if one
 * is ready; rewarded ads still open behind a short gate with "Hapus iklan" / "Tonton iklan" /
 * "Batal" (AdMob forbids overlaying the creative). Ad unit ids live in res/values/ads.xml
 * (real ids in release; Google's test ids in debug).
 */
object Ads {

    private const val PREFS = "ads"
    private const val KEY_REMOVED = "removed"
    private const val KEY_DEBUG_REMOVED = "debugRemoved"
    private const val EXTRA_DEBUG_REMOVED = "adsRemoved"
    /** Cap retries so a long NO_FILL stretch does not spin forever. */
    private const val MAX_LOAD_ATTEMPTS = 5

    /** The player owns "Hapus iklan". Cached so ads never flash on before Play answers. */
    var removed by mutableStateOf(false)
        private set

    /** "Hapus iklan" itself was bought (not Plus or the debug switch); closes the partner offer. */
    var ownsRemoveAds by mutableStateOf(false)
        private set

    /** The consent rules for this user require a way back into the consent form. */
    var privacyOptionsRequired by mutableStateOf(false)
        private set

    private var started by mutableStateOf(false)
    private var debugRemoved = false
    /** Relay Plus active/grace — ads off like Remove ads, without touching that purchase. */
    private var plusBenefits = false
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var interstitial: InterstitialAd? = null
    /** `elapsedRealtime` when the last interstitial closed; null until one has shown. */
    private var lastInterstitialClosed: Long? = null
    private var rewarded: RewardedAd? = null
    private var loadingInterstitial = false
    private var loadingRewarded = false
    private var gateView: ComposeView? = null
    private var gateOnSkip: (() -> Unit)? = null

    /** Price of "Hapus iklan" from Play; null hides the button. */
    val removeAdsPrice: String? get() = if (removed) null else Billing.price

    /** Localized Plus subscription price from Play; null while the product is unknown. */
    val plusPrice: String? get() = Billing.plusPrice

    fun init(activity: Activity) {
        app = activity.applicationContext
        // Debug builds only, to test the ad-free layout without a Play purchase:
        // `adb shell am start -S -n com.ardeman.krida/.MainActivity --ez adsRemoved true`
        // (false turns it off again). Kept across launches.
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            activity.intent?.takeIf { it.hasExtra(EXTRA_DEBUG_REMOVED) }?.let {
                prefs().edit().putBoolean(KEY_DEBUG_REMOVED, it.getBooleanExtra(EXTRA_DEBUG_REMOVED, false)).apply()
            }
            debugRemoved = prefs().getBoolean(KEY_DEBUG_REMOVED, false)
        }
        ownsRemoveAds = prefs().getBoolean(KEY_REMOVED, false)
        removed = debugRemoved || ownsRemoveAds || plusBenefits
        Billing.connect(app, ::updateOwned) { token ->
            com.ardeman.krida.progress.PlusStore.verifyPlay(token)
        }

        // UI / emulator e2e (`--ez adsRemoved true`): no UMP sheet covering the play card.
        if (removed) {
            started = true
            return
        }

        val consent = UserMessagingPlatform.getConsentInformation(activity)
        consent.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    privacyOptionsRequired = consent.privacyOptionsRequirementStatus ==
                        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
                    start(consent)
                }
            },
            { start(consent) },
        )
        // Consent given in an earlier session lets ads start without waiting for the update.
        start(consent)
    }

    /** Re-reads purchases, e.g. when the app comes back to the foreground. */
    fun refresh() = Billing.refresh()

    /** A first purchase asks for an optional partner code before Play's sheet opens. */
    fun buyRemoveAds(activity: Activity) {
        if (purchasePartnerCodeShown) presentPartnerSheet(activity) else Billing.buy(activity)
    }

    val yearlyPrice: String? get() = Billing.yearlyPrice
    fun buyPlus(activity: Activity, yearly: Boolean) = Billing.buyPlus(activity, yearly)

    /**
     * Re-reads Plus from Play and reports whether this account has a subscription.
     * Does not grant Plus benefits; the relay verifies status before the card says Active.
     */
    fun checkPlus(onResult: (Boolean) -> Unit) = Billing.checkPlus(onResult)

    /**
     * Relay Plus benefits (active / grace). Combined with Remove ads for [removed].
     * Does not write the hapus_iklan preference.
     */
    fun onPlusChanged(benefits: Boolean) {
        if (benefits == plusBenefits) return
        plusBenefits = benefits
        applyRemoved(prefs().getBoolean(KEY_REMOVED, false) || debugRemoved || plusBenefits)
    }

    fun showPrivacyOptions(activity: Activity) = UserMessagingPlatform.showPrivacyOptionsForm(activity) { }

    /**
     * Call when the player leaves a game (back / Menu) or restarts after a finish.
     * [then] always runs on this call (leave / continue first) so a missing creative, the
     * gap, remove-ads, or a hung [InterstitialAd.show] can never trap the player on a dead
     * board. When an interstitial is ready and outside [Krida.INTERSTITIAL_GAP_MS], it plays
     * immediately over whatever [then] opened — no confirm gate. The gap is counted from when
     * the last creative actually closed.
     */
    fun afterGame(activity: Activity, then: () -> Unit) {
        val ad = interstitial
        if (removed || ad == null) {
            loadInterstitial()
            then()
            return
        }
        val since = lastInterstitialClosed?.let { SystemClock.elapsedRealtime() - it }
        if (since != null && since < Krida.INTERSTITIAL_GAP_MS) {
            then()
            return
        }
        interstitial = null
        // Navigate / continue first; only then try to show. A failed or silent show must not
        // leave [then] waiting on a FullScreenContentCallback that never arrives.
        then()
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                main.post {
                    lastInterstitialClosed = SystemClock.elapsedRealtime()
                    loadInterstitial()
                }
            }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                main.post { loadInterstitial() }
            }
        }
        ad.show(activity)
    }

    /**
     * Runs [onReward] once the player has watched a rewarded ad. Free when ads are removed,
     * and when no ad could be loaded (offline, no fill): the player asked, so don't punish them.
     * When an ad is ready and "Hapus iklan" is available, a gate offers remove-ads first.
     */
    fun rewarded(activity: Activity, onReward: () -> Unit) {
        val ad = rewarded
        if (removed || ad == null) {
            loadRewarded()
            return onReward()
        }
        presentGate(
            activity,
            title = R.string.ads_gate_rewarded_title,
            body = R.string.ads_gate_rewarded_body,
            continueLabel = R.string.ads_gate_watch,
            onContinue = {
                rewarded = null
                var earned = false
                ad.fullScreenContentCallback = closed { loadRewarded(); if (earned) onReward() }
                ad.show(activity) { earned = true }
            },
            onSkip = onReward,
        )
    }

    /**
     * Stars for a voluntary watch. Plays the ad even when "Hapus iklan" is owned, and
     * grants nothing unless the creative reports a reward. No fill and Cancel do not pay.
     */
    fun rewardedForStars(activity: Activity, onReward: () -> Unit, onUnavailable: () -> Unit) {
        ensureRewarded()
        val ad = rewarded
        if (ad == null) {
            onUnavailable()
            return
        }
        val show = {
            rewarded = null
            var earned = false
            ad.fullScreenContentCallback = closed {
                loadRewarded(voluntary = true)
                if (earned) onReward()
            }
            ad.show(activity) { earned = true }
        }
        if (removed) {
            show()
            return
        }
        presentGate(
            activity,
            title = R.string.ads_gate_stars_title,
            body = R.string.ads_gate_stars_body,
            continueLabel = R.string.ads_gate_watch,
            onContinue = show,
            onSkip = {},
        )
    }

    /**
     * Banner with [trailing] beside it (the menu's "Hapus iklan"). Portrait: width-filling
     * adaptive at banner height. Landscape: fixed BANNER — large adaptive sizes eat the short
     * menu. Nothing when ads are off or not allowed yet.
     */
    @Composable
    fun Banner(modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
        if (removed || !started) return
        val unit = stringResource(R.string.admob_banner)
        val context = LocalContext.current
        val tall = LocalTallWindow.current
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val width = maxWidth.value.toInt().coerceAtLeast(1)
                val size = if (tall) {
                    AdSize.getPortraitAnchoredAdaptiveBannerAdSize(context, width)
                } else {
                    AdSize.BANNER
                }
                key(width, tall, size.width, size.height) {
                    AndroidView(
                        modifier = Modifier
                            .then(if (tall) Modifier.fillMaxWidth() else Modifier.width(size.width.dp))
                            .height(size.height.dp)
                            .clipToBounds(),
                        factory = { ctx ->
                            AdView(ctx).apply {
                                setAdSize(size)
                                adUnitId = unit
                                val retry = Runnable {
                                    if (!removed && started) loadAd(AdRequest.Builder().build())
                                }
                                tag = retry
                                adListener = object : AdListener() {
                                    override fun onAdFailedToLoad(error: LoadAdError) {
                                        // NO_FILL and brief network blips: try again shortly.
                                        main.removeCallbacks(retry)
                                        main.postDelayed(retry, 30_000L)
                                    }
                                }
                                loadAd(AdRequest.Builder().build())
                            }
                        },
                        onRelease = { view ->
                            (view.tag as? Runnable)?.let(main::removeCallbacks)
                            view.destroy()
                        },
                    )
                }
            }
            trailing()
        }
    }

    private fun start(consent: ConsentInformation) {
        if (started || removed || !consent.canRequestAds()) return
        started = true
        MobileAds.initialize(app) { }
        loadInterstitial()
        loadRewarded()
    }

    private fun updateOwned(owned: Boolean) {
        prefs().edit().putBoolean(KEY_REMOVED, owned).apply()
        ownsRemoveAds = owned
        applyRemoved(owned || debugRemoved || plusBenefits)
    }

    private fun applyRemoved(value: Boolean) {
        if (value == removed) return
        removed = value
        if (value) {
            interstitial = null
            rewarded = null
            main.removeCallbacksAndMessages(null)
            // Purchase completed while the pre-ad gate is up: skip the creative.
            finishGateAsSkipped()
            // Banners and interstitials stay off. A rewarded creative can still load
            // for the voluntary star watch.
            ensureRewarded()
        }
    }

    /**
     * Branded sheet before a full-screen ad with "Hapus iklan". Always offered when a
     * creative is ready (including closed testers) so purchase isn't gated on a price string.
     */
    private fun presentGate(
        activity: Activity,
        title: Int,
        body: Int,
        continueLabel: Int,
        onContinue: () -> Unit,
        onSkip: () -> Unit,
    ) {
        dismissGateView()
        gateOnSkip = onSkip
        val parent = activity.findViewById<ViewGroup>(android.R.id.content)
        val view = ComposeView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                LaunchedEffect(removed) {
                    if (removed) finishGateAsSkipped()
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(role = Role.Button, onClick = { dismissGateView() }),
                    contentAlignment = Alignment.Center,
                ) {
                    val shape = RoundedCornerShape(20.dp)
                    Column(
                        Modifier
                            .widthIn(max = 420.dp)
                            .padding(24.dp)
                            .clip(shape)
                            .background(Theme.surface)
                            .border(1.5.dp, Theme.line, shape)
                            .clickable(enabled = false, onClick = {})
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(title), style = Theme.font(20, FontWeight.Black, Theme.ink))
                        Text(stringResource(body), style = Theme.font(14, FontWeight.Bold, Theme.muted))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton(
                                stringResource(R.string.shop_remove_ads),
                                onClick = { buyRemoveAds(activity) },
                                Modifier.weight(1f),
                            )
                            PrimaryButton(
                                stringResource(continueLabel),
                                onClick = {
                                    dismissGateView()
                                    onContinue()
                                },
                                Modifier.weight(1f),
                            )
                        }
                        SecondaryButton(
                            stringResource(R.string.button_cancel),
                            onClick = { dismissGateView() },
                            Modifier.fillMaxWidth(),
                            tint = Theme.muted,
                        )
                    }
                }
            }
        }
        gateView = view
        parent.addView(view)
    }

    private var partnerView: ComposeView? = null

    private fun dismissPartnerSheet() {
        partnerView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        partnerView = null
    }

    /** "Hapus iklan" with the optional partner code, styled like [presentGate]. */
    private fun presentPartnerSheet(activity: Activity) {
        dismissPartnerSheet()
        Account.purchaseCodeError = null
        val parent = activity.findViewById<ViewGroup>(android.R.id.content)
        val view = ComposeView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(role = Role.Button, onClick = { dismissPartnerSheet() }),
                    contentAlignment = Alignment.Center,
                ) {
                    val shape = RoundedCornerShape(20.dp)
                    Column(
                        Modifier
                            .widthIn(max = 420.dp)
                            .padding(24.dp)
                            .clip(shape)
                            .background(Theme.surface)
                            .border(1.5.dp, Theme.line, shape)
                            .clickable(enabled = false, onClick = {})
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.shop_remove_ads), style = Theme.font(20, FontWeight.Black, Theme.ink))
                        PurchasePartnerCode()
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SecondaryButton(
                                stringResource(R.string.button_cancel),
                                onClick = { dismissPartnerSheet() },
                                Modifier.weight(1f),
                                tint = Theme.muted,
                            )
                            PrimaryButton(
                                stringResource(R.string.partner_purchase_continue),
                                onClick = {
                                    Account.claimThenBuy {
                                        dismissPartnerSheet()
                                        Billing.buy(activity)
                                    }
                                },
                                Modifier.weight(1f),
                                enabled = !Account.claiming,
                            )
                        }
                    }
                }
            }
        }
        partnerView = view
        parent.addView(view)
    }

    private fun finishGateAsSkipped() {
        val skip = gateOnSkip
        dismissGateView()
        skip?.invoke()
    }

    private fun dismissGateView() {
        gateView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        gateView = null
        gateOnSkip = null
    }

    private fun loadInterstitial(attempt: Int = 0) {
        if (!started || removed || interstitial != null || loadingInterstitial) return
        loadingInterstitial = true
        InterstitialAd.load(
            app,
            app.getString(R.string.admob_interstitial),
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitial = ad
                    loadingInterstitial = false
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    loadingInterstitial = false
                    retryLater(attempt) { loadInterstitial(attempt + 1) }
                }
            },
        )
    }

    /** Loads a rewarded ad for the star watch, including when banners are already off. */
    fun preloadRewarded() = ensureRewarded()

    /** Starts the SDK if needed and loads a rewarded ad, including for remove-ads owners. */
    private fun ensureRewarded() {
        if (!UserMessagingPlatform.getConsentInformation(app).canRequestAds()) return
        if (!started) {
            started = true
            MobileAds.initialize(app) { }
        }
        loadRewarded(voluntary = true)
    }

    private fun loadRewarded(attempt: Int = 0, voluntary: Boolean = false) {
        if (!started || rewarded != null || loadingRewarded) return
        if (removed && !voluntary) return
        loadingRewarded = true
        RewardedAd.load(
            app,
            app.getString(R.string.admob_rewarded),
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    rewarded = ad
                    loadingRewarded = false
                }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    loadingRewarded = false
                    retryLater(attempt, allowRemoved = voluntary) { loadRewarded(attempt + 1, voluntary) }
                }
            },
        )
    }

    /** Back off after a failed load (common while AdMob has no fill yet). */
    private fun retryLater(attempt: Int, allowRemoved: Boolean = false, load: () -> Unit) {
        if (attempt >= MAX_LOAD_ATTEMPTS - 1) return
        val delayMs = (8_000L * (1L shl attempt)).coerceAtMost(60_000L)
        main.postDelayed({ if (started && (allowRemoved || !removed)) load() }, delayMs)
    }

    /** Calls [done] on the main thread once when a full-screen ad goes away, shown or not. */
    private fun closed(done: () -> Unit) = object : FullScreenContentCallback() {
        override fun onAdDismissedFullScreenContent() {
            main.post(done)
        }
        override fun onAdFailedToShowFullScreenContent(error: AdError) {
            main.post(done)
        }
    }

    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
