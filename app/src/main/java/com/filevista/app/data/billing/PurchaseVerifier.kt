package com.filevista.app.data.billing

import com.filevista.app.BuildConfig

sealed interface VerificationResult {
    data class Verified(val entitlement: EntitlementState) : VerificationResult
    data object Pending : VerificationResult
    data class Rejected(val reason: String) : VerificationResult
    data class BackendUnavailable(val reason: String) : VerificationResult
}

interface PurchaseVerifier {
    suspend fun verifySubscription(
        purchaseToken: String,
        productId: String,
        packageName: String
    ): VerificationResult
}

/**
 * Default Sprint 3 verifier contract. Never self-approves unverified client purchases.
 * Sprint 4 plugs in the Cloudflare Workers HTTPS verification call when
 * [BuildConfig.ENTITLEMENT_API_BASE_URL] is configured.
 */
class DefaultPurchaseVerifier(
    private val apiBaseUrl: String = BuildConfig.ENTITLEMENT_API_BASE_URL
) : PurchaseVerifier {
    override suspend fun verifySubscription(
        purchaseToken: String,
        productId: String,
        packageName: String
    ): VerificationResult {
        if (purchaseToken.isBlank() || productId.isBlank() || packageName.isBlank()) {
            return VerificationResult.Rejected("Missing purchase details.")
        }
        if (apiBaseUrl.isBlank()) {
            return VerificationResult.BackendUnavailable(
                "Server verification endpoint is configured in production release."
            )
        }
        return VerificationResult.BackendUnavailable(
            "Online verification is not enabled in this build yet."
        )
    }
}
