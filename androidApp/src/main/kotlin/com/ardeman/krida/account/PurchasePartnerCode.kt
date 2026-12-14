package com.ardeman.krida.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.ui.Theme

/**
 * A first purchase can still carry a Krida Partner code (docs/decisions.md). Signed out,
 * the player only learns to sign in first: commission is tied to the game account.
 * The relay cannot see Remove Ads bought without a partner, so owning it closes the offer.
 */
val purchasePartnerCodeShown: Boolean
    get() = !Ads.ownsRemoveAds && (Account.user == null || Account.partnerOpen)

/** The optional partner field on a first-purchase screen; buy through [Account.claimThenBuy]. */
@Composable
fun PurchasePartnerCode(modifier: Modifier = Modifier) {
    if (!purchasePartnerCodeShown) return
    if (Account.user == null) {
        Text(stringResource(R.string.partner_purchase_sign_in), modifier, style = Theme.font(13, FontWeight.Bold, Theme.muted))
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CodeField(Modifier.fillMaxWidth(), stringResource(R.string.partner_code), Account.purchaseCode,
            Account::typePurchaseCode, {})
        val error = when (Account.purchaseCodeError) {
            Account.PartnerError.Invalid -> R.string.partner_purchase_invalid
            Account.PartnerError.Closed -> R.string.partner_purchase_closed
            Account.PartnerError.Failed -> R.string.partner_purchase_failed
            null -> null
        }
        if (error != null) Text(stringResource(error), style = Theme.font(13, FontWeight.Bold, Theme.error))
    }
}
