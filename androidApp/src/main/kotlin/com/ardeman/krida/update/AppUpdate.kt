package com.ardeman.krida.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.protocol.Krida
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Asks Play whether a newer AAB is on this install's track. At launch ([checkOnLaunch]) a
 * newer version only sets [offer], which the menu shows as [UpdateOfferCard]: Update or Later,
 * Later being remembered for that version. The menu button ([check]) goes straight to the
 * immediate in-app update when Play allows it, otherwise to the Play listing. Sideloaded /
 * debug builds stay [Status.UpToDate].
 */
object AppUpdate {
    enum class Status { Idle, Checking, UpToDate, Available, Failed }

    var status by mutableStateOf(Status.Idle)
        private set

    /** The version code the launch check offers; null when there is nothing to ask. */
    var offer by mutableStateOf<Int?>(null)
        private set

    private const val PREFS = "app_update"
    private const val LATER = "later_version"

    /** An invite link was opened in this process: don't put a question in the way. */
    private var offerSkipped = false

    private var launcher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var launchedCheck = false

    fun bind(launcher: ActivityResultLauncher<IntentSenderRequest>) {
        this.launcher = launcher
    }

    /**
     * @param silent launch-time check: an update is offered, not started, and there is no
     * other feedback. Menu taps use `silent = false`.
     */
    fun check(activity: Activity, silent: Boolean = false) {
        if (status == Status.Checking) return
        if (!silent) status = Status.Checking
        val manager = AppUpdateManagerFactory.create(activity)
        manager.appUpdateInfo
            .addOnSuccessListener { info ->
                when {
                    info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE -> {
                        status = Status.Available
                        if (silent) offerOnce(activity, info.availableVersionCode()) else start(activity, manager, info)
                    }
                    silent -> status = Status.Idle
                    else -> status = Status.UpToDate
                }
            }
            .addOnFailureListener {
                status = if (silent) Status.Idle else Status.Failed
            }
    }

    private fun offerOnce(context: Context, version: Int) {
        if (offerSkipped || version <= prefs(context).getInt(LATER, 0)) return
        offer = version
    }

    /** Update on the card. Asks Play again, as its answer may be old by now. */
    fun acceptOffer(activity: Activity) {
        offer = null
        val manager = AppUpdateManagerFactory.create(activity)
        manager.appUpdateInfo
            .addOnSuccessListener { info -> start(activity, manager, info) }
            .addOnFailureListener { openStore(activity) }
    }

    /** Later on the card: this version is not offered again, the next one is. */
    fun postponeOffer(context: Context) {
        offer?.let { prefs(context).edit().putInt(LATER, it).apply() }
        offer = null
    }

    /** An invite link opened the app: no offer until the next launch, and nothing remembered. */
    fun skipOffer() {
        offerSkipped = true
        offer = null
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Once per process after the activity is ready (menu / Play installs). */
    fun checkOnLaunch(activity: Activity) {
        if (launchedCheck) return
        launchedCheck = true
        check(activity, silent = true)
    }

    /** Resume an in-progress immediate update after the activity was recreated. */
    fun resumeIfNeeded(activity: Activity) {
        val manager = AppUpdateManagerFactory.create(activity)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.updateAvailability() ==
                UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            ) {
                status = Status.Available
                startImmediate(activity, manager, info)
            }
        }
    }

    private fun start(activity: Activity, manager: AppUpdateManager, info: AppUpdateInfo) {
        if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
        ) {
            startImmediate(activity, manager, info)
        } else {
            openStore(activity)
        }
    }

    private fun startImmediate(
        activity: Activity,
        manager: AppUpdateManager,
        info: AppUpdateInfo,
    ) {
        val launch = launcher
        if (launch == null) {
            openStore(activity)
            return
        }
        manager.startUpdateFlowForResult(
            info,
            launch,
            AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(),
        )
    }

    fun openStore(activity: Activity) {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${activity.packageName}"))
        val web = Intent(Intent.ACTION_VIEW, Uri.parse(Krida.PLAY_STORE_URL))
        try {
            activity.startActivity(market)
        } catch (_: Exception) {
            activity.startActivity(web)
        }
    }

    fun onUpdateFlowResult(resultCode: Int) {
        if (resultCode != Activity.RESULT_OK && status == Status.Available) {
            // User backed out of the Play sheet; keep Available so they can tap again.
        }
    }

    /** Clears a transient status so the menu button returns to "Check for update". */
    fun clearStatus() {
        if (status == Status.UpToDate || status == Status.Failed) status = Status.Idle
    }
}
