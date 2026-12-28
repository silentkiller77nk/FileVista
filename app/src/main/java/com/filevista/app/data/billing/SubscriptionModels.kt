package com.filevista.app.data.billing

import androidx.compose.runtime.Immutable

enum class SubscriptionTier(val displayName: String) {
    FREE("Free"),
    PERSONAL_PREMIUM("Personal Premium"),
    BUSINESS_PREMIUM("Business Premium")
}

enum class BillingPeriod(val label: String) {
    MONTHLY("Monthly"),
    ANNUAL("Annual")
}

enum class SubscriptionLifecycleState {
    NONE,
    ACTIVE,
    GRACE_PERIOD,
    ON_HOLD,
    PENDING,
    EXPIRED
}

object SubscriptionPlanIds {
    const val PRODUCT_PERSONAL = "filevista_personal_premium"
    const val PRODUCT_BUSINESS = "filevista_business_premium"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_ANNUAL = "annual"

    const val FALLBACK_PERSONAL_MONTHLY = "₹99 / month"
    const val FALLBACK_PERSONAL_ANNUAL = "₹990 / year"
    const val FALLBACK_BUSINESS_MONTHLY = "₹149 / month"
    const val FALLBACK_BUSINESS_ANNUAL = "₹1,490 / year"

    const val ANNUAL_BADGE = "2 Months Free"

    fun defaultOffers(): List<PlanOffer> = listOf(
        PlanOffer(
            productId = PRODUCT_PERSONAL,
            basePlanId = BASE_PLAN_MONTHLY,
            tier = SubscriptionTier.PERSONAL_PREMIUM,
            billingPeriod = BillingPeriod.MONTHLY,
            formattedPrice = FALLBACK_PERSONAL_MONTHLY,
            fallbackInrPrice = FALLBACK_PERSONAL_MONTHLY,
            badgeLabel = null
        ),
        PlanOffer(
            productId = PRODUCT_PERSONAL,
            basePlanId = BASE_PLAN_ANNUAL,
            tier = SubscriptionTier.PERSONAL_PREMIUM,
            billingPeriod = BillingPeriod.ANNUAL,
            formattedPrice = FALLBACK_PERSONAL_ANNUAL,
            fallbackInrPrice = FALLBACK_PERSONAL_ANNUAL,
            badgeLabel = ANNUAL_BADGE
        ),
        PlanOffer(
            productId = PRODUCT_BUSINESS,
            basePlanId = BASE_PLAN_MONTHLY,
            tier = SubscriptionTier.BUSINESS_PREMIUM,
            billingPeriod = BillingPeriod.MONTHLY,
            formattedPrice = FALLBACK_BUSINESS_MONTHLY,
            fallbackInrPrice = FALLBACK_BUSINESS_MONTHLY,
            badgeLabel = null
        ),
        PlanOffer(
            productId = PRODUCT_BUSINESS,
            basePlanId = BASE_PLAN_ANNUAL,
            tier = SubscriptionTier.BUSINESS_PREMIUM,
            billingPeriod = BillingPeriod.ANNUAL,
            formattedPrice = FALLBACK_BUSINESS_ANNUAL,
            fallbackInrPrice = FALLBACK_BUSINESS_ANNUAL,
            badgeLabel = ANNUAL_BADGE
        )
    )
}

@Immutable
data class EntitlementState(
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val billingPeriod: BillingPeriod? = null,
    val lifecycleState: SubscriptionLifecycleState = SubscriptionLifecycleState.NONE,
    val verifiedByServer: Boolean = false,
    val expiryEpochMillis: Long = 0L,
    val lastVerifiedEpochMillis: Long = 0L,
    val autoRenewing: Boolean = false,
    val isDebugOverride: Boolean = false
)

@Immutable
data class PlanOffer(
    val productId: String,
    val basePlanId: String,
    val tier: SubscriptionTier,
    val billingPeriod: BillingPeriod,
    val formattedPrice: String,
    val fallbackInrPrice: String,
    val badgeLabel: String? = null,
    val offerToken: String? = null
)
