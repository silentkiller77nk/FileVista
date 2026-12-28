package com.filevista.app.data.billing

import android.app.Activity
import android.content.Context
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
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface BillingEvent {
    data class VerifiedEntitlement(val entitlement: EntitlementState) : BillingEvent
    data class Message(val text: String) : BillingEvent
}

/**
 * Lazy wrapper around Google Play Billing Library v7.1.1.
 * - Falls back gracefully to INR display prices when offline or Play Store is unavailable.
 * - Never grants Premium permanently without a [VerificationResult.Verified] response.
 */
class PlayBillingManager(
    context: Context,
    private val scope: CoroutineScope,
    private val verifier: PurchaseVerifier = DefaultPurchaseVerifier()
) : PurchasesUpdatedListener {
    private val appContext = context.applicationContext
    private val _offers = MutableStateFlow(SubscriptionPlanIds.defaultOffers())
    val offers: StateFlow<List<PlanOffer>> = _offers.asStateFlow()

    private val _events = MutableSharedFlow<BillingEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BillingEvent> = _events.asSharedFlow()

    private val productDetailsById = mutableMapOf<String, ProductDetails>()

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    suspend fun queryOffers(): List<PlanOffer> {
        if (!ensureConnected()) {
            return _offers.value
        }
        val products = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SubscriptionPlanIds.PRODUCT_PERSONAL)
                .setProductType(BillingClient.ProductType.SUBS)
                .build(),
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SubscriptionPlanIds.PRODUCT_BUSINESS)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(products)
            .build()
        val result = runCatching { billingClient.queryProductDetails(params) }.getOrNull()
            ?: return _offers.value
        if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            return _offers.value
        }
        val detailsList = result.productDetailsList.orEmpty()
        if (detailsList.isEmpty()) {
            return _offers.value
        }

        val updated = SubscriptionPlanIds.defaultOffers().toMutableList()
        productDetailsById.clear()
        for (details in detailsList) {
            productDetailsById[details.productId] = details
            val tier = when (details.productId) {
                SubscriptionPlanIds.PRODUCT_PERSONAL -> SubscriptionTier.PERSONAL_PREMIUM
                SubscriptionPlanIds.PRODUCT_BUSINESS -> SubscriptionTier.BUSINESS_PREMIUM
                else -> continue
            }
            for (offerDetails in details.subscriptionOfferDetails.orEmpty()) {
                val period = when (offerDetails.basePlanId) {
                    SubscriptionPlanIds.BASE_PLAN_MONTHLY -> BillingPeriod.MONTHLY
                    SubscriptionPlanIds.BASE_PLAN_ANNUAL -> BillingPeriod.ANNUAL
                    else -> continue
                }
                val pricingPhase = offerDetails.pricingPhases.pricingPhaseList.lastOrNull() ?: continue
                val suffix = if (period == BillingPeriod.ANNUAL) " / year" else " / month"
                val index = updated.indexOfFirst { it.tier == tier && it.billingPeriod == period }
                if (index >= 0) {
                    val existing = updated[index]
                    updated[index] = existing.copy(
                        formattedPrice = "${pricingPhase.formattedPrice}$suffix",
                        offerToken = offerDetails.offerToken
                    )
                }
            }
        }
        _offers.value = updated
        return updated
    }

    suspend fun launchPurchase(activity: Activity, offer: PlanOffer) {
        if (!ensureConnected()) {
            _events.tryEmit(BillingEvent.Message("Google Play Billing is currently unavailable on this device."))
            return
        }
        if (productDetailsById.isEmpty() || offer.offerToken.isNullOrBlank()) {
            queryOffers()
        }
        val details = productDetailsById[offer.productId]
        val resolvedToken = _offers.value
            .firstOrNull { it.productId == offer.productId && it.basePlanId == offer.basePlanId }
            ?.offerToken
            ?: offer.offerToken

        if (details == null || resolvedToken.isNullOrBlank()) {
            _events.tryEmit(
                BillingEvent.Message("Subscription products are not yet published on Google Play.")
            )
            return
        }

        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .setOfferToken(resolvedToken)
                        .build()
                )
            )
            .build()
        val result = billingClient.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            _events.tryEmit(BillingEvent.Message(mapBillingError(result)))
        }
    }

    suspend fun restorePurchases() {
        if (!ensureConnected()) {
            _events.tryEmit(BillingEvent.Message("Unable to reach Google Play. Try again when online."))
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val result = runCatching { billingClient.queryPurchasesAsync(params) }.getOrNull()
        if (result == null || result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
            _events.tryEmit(BillingEvent.Message("Could not restore purchases from Google Play."))
            return
        }
        if (result.purchasesList.isEmpty()) {
            _events.tryEmit(BillingEvent.Message("No active Google Play subscriptions found."))
            return
        }
        for (purchase in result.purchasesList) {
            processPurchase(purchase)
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                if (list.isEmpty()) {
                    _events.tryEmit(BillingEvent.Message("No purchase returned by Google Play."))
                    return
                }
                scope.launch(Dispatchers.IO) {
                    for (purchase in list) {
                        processPurchase(purchase)
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _events.tryEmit(BillingEvent.Message("Purchase cancelled."))
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                scope.launch(Dispatchers.IO) { restorePurchases() }
            }
            BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
            BillingClient.BillingResponseCode.NETWORK_ERROR -> {
                _events.tryEmit(BillingEvent.Message("Google Play is unavailable. Please try again."))
            }
            else -> {
                _events.tryEmit(BillingEvent.Message(mapBillingError(billingResult)))
            }
        }
    }

    private suspend fun processPurchase(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> {
                _events.tryEmit(BillingEvent.Message("Payment is pending confirmation from Google Play."))
                return
            }
            Purchase.PurchaseState.PURCHASED -> {
                val productId = purchase.products.firstOrNull().orEmpty()
                when (
                    val verification = verifier.verifySubscription(
                        purchaseToken = purchase.purchaseToken,
                        productId = productId,
                        packageName = appContext.packageName
                    )
                ) {
                    is VerificationResult.Verified -> {
                        if (!purchase.isAcknowledged) {
                            val ackParams = AcknowledgePurchaseParams.newBuilder()
                                .setPurchaseToken(purchase.purchaseToken)
                                .build()
                            runCatching { billingClient.acknowledgePurchase(ackParams) }
                        }
                        _events.tryEmit(BillingEvent.VerifiedEntitlement(verification.entitlement))
                        _events.tryEmit(
                            BillingEvent.Message("${verification.entitlement.tier.displayName} is now active.")
                        )
                    }
                    VerificationResult.Pending -> {
                        _events.tryEmit(BillingEvent.Message("Subscription verification is pending."))
                    }
                    is VerificationResult.Rejected -> {
                        _events.tryEmit(BillingEvent.Message(verification.reason))
                    }
                    is VerificationResult.BackendUnavailable -> {
                        _events.tryEmit(BillingEvent.Message(verification.reason))
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun ensureConnected(): Boolean {
        if (billingClient.isReady) return true
        return suspendCancellableCoroutine { continuation ->
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (continuation.isActive) {
                        continuation.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                    }
                }

                override fun onBillingServiceDisconnected() {
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }
            })
        }
    }

    fun endConnection() {
        runCatching { billingClient.endConnection() }
    }

    private fun mapBillingError(result: BillingResult): String {
        return result.debugMessage.takeIf { it.isNotBlank() }
            ?: "Google Play Billing error (${result.responseCode})."
    }
}
