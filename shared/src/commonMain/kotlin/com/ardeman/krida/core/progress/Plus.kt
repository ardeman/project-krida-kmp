package com.ardeman.krida.core.progress

/**
 * Krida Plus, monthly or yearly. Stars granted each month are [MONTHLY_STARS].
 * The app must not treat a store receipt as active: the relay verifies status before the
 * paywall may say the player is on Plus.
 */
object Plus {
    const val PRODUCT_ID: String = "krida_plus_monthly"
    const val YEARLY_PRODUCT_ID: String = "krida_plus_yearly"
    const val MONTHLY_STARS: Int = 100

    /**
     * Whether Plus is on: a subscription, or the seven free days until [trialEnd] (epoch ms from the
     * relay, 0 without). The free days leave [status] as the store has it, so the Shop keeps selling.
     */
    fun on(status: Status, trialEnd: Long, now: Long): Boolean = status.benefits || trialEnd > now

    /** Relay `/v1/plus` status values. */
    enum class Status {
        NONE, ACTIVE, GRACE, EXPIRED, REFUNDED;

        /** Ads off, free hints, Plus cosmetics — active and billing grace. */
        val benefits: Boolean get() = this == ACTIVE || this == GRACE

        companion object {
            fun parse(raw: String?): Status = when (raw) {
                "active" -> ACTIVE
                "grace" -> GRACE
                "expired" -> EXPIRED
                "refunded" -> REFUNDED
                else -> NONE
            }
        }
    }
}
