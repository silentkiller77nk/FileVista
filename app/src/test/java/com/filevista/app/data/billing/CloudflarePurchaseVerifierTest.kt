package com.filevista.app.data.billing

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudflarePurchaseVerifierTest {

    @Test
    fun validateEndpointUrlAcceptsHttpsAndRejectsCleartextOrBlank() {
        assertEquals(
            "https://filevista-entitlement.workers.dev",
            CloudflarePurchaseVerifier.validateEndpointUrl("  https://filevista-entitlement.workers.dev/  ")
        )
        assertNull(CloudflarePurchaseVerifier.validateEndpointUrl("http://filevista-entitlement.workers.dev"))
        assertNull(CloudflarePurchaseVerifier.validateEndpointUrl(""))
        assertNull(CloudflarePurchaseVerifier.validateEndpointUrl("   "))
        assertNull(CloudflarePurchaseVerifier.validateEndpointUrl("ftp://example.com"))
        assertNull(CloudflarePurchaseVerifier.validateEndpointUrl("https://user:pass@example.com"))
        assertNull(CloudflarePurchaseVerifier.validateEndpointUrl("not a url"))
    }

    @Test
    fun verifySubscriptionRejectsCleartextEndpointBeforeNetworkCall() = runBlocking {
        val verifier = CloudflarePurchaseVerifier("http://insecure.example.com")
        val result = verifier.verifySubscription(
            purchaseToken = "tok_123",
            productId = SubscriptionPlanIds.PRODUCT_PERSONAL,
            packageName = "com.filevista.app"
        )
        assertTrue("Expected Rejected for HTTP endpoint, got $result", result is VerificationResult.Rejected)
    }

    @Test
    fun buildVerifyRequestJsonEscapesSpecialCharactersAndEmitsExactFields() {
        val json = CloudflarePurchaseVerifier.buildVerifyRequestJson(
            purchaseToken = "tok_\"quote\"\\slash\nline",
            productId = "filevista_business_premium",
            packageName = "com.filevista.app"
        )
        assertEquals(
            """{"purchaseToken":"tok_\"quote\"\\slash\nline","productId":"filevista_business_premium","packageName":"com.filevista.app"}""",
            json
        )
    }

    @Test
    fun parseVerificationResponseMapsActivePersonalAndBusinessToVerified() {
        val personalBody = """
            {"status":"ACTIVE","tier":"PERSONAL_PREMIUM","billingPeriod":"MONTHLY","lifecycleState":"ACTIVE","expiryEpochMillis":1800000000000,"lastVerifiedEpochMillis":1750000000000,"autoRenewing":true}
        """.trimIndent()
        val personalResult = CloudflarePurchaseVerifier.parseVerificationResponse(200, personalBody)
        assertTrue(personalResult is VerificationResult.Verified)
        val personal = (personalResult as VerificationResult.Verified).entitlement
        assertEquals(SubscriptionTier.PERSONAL_PREMIUM, personal.tier)
        assertEquals(BillingPeriod.MONTHLY, personal.billingPeriod)
        assertEquals(SubscriptionLifecycleState.ACTIVE, personal.lifecycleState)
        assertTrue(personal.verifiedByServer)
        assertTrue(personal.autoRenewing)
        assertEquals(1_800_000_000_000L, personal.expiryEpochMillis)

        val businessBody = """
            {"status":"ACTIVE","tier":"BUSINESS_PREMIUM","billingPeriod":"ANNUAL","lifecycleState":"ACTIVE","expiryEpochMillis":1900000000000,"lastVerifiedEpochMillis":1750000000000,"autoRenewing":false}
        """.trimIndent()
        val business = (CloudflarePurchaseVerifier.parseVerificationResponse(200, businessBody) as VerificationResult.Verified).entitlement
        assertEquals(SubscriptionTier.BUSINESS_PREMIUM, business.tier)
        assertEquals(BillingPeriod.ANNUAL, business.billingPeriod)
        assertEquals(false, business.autoRenewing)
    }

    @Test
    fun parseVerificationResponseMapsGracePeriodToVerified() {
        val body = """{"status":"GRACE_PERIOD","tier":"BUSINESS_PREMIUM","billingPeriod":"ANNUAL","lifecycleState":"GRACE_PERIOD","expiryEpochMillis":1750000000000,"lastVerifiedEpochMillis":1750000001000,"autoRenewing":true}"""
        val result = CloudflarePurchaseVerifier.parseVerificationResponse(200, body)
        assertTrue(result is VerificationResult.Verified)
        val ent = (result as VerificationResult.Verified).entitlement
        assertEquals(SubscriptionTier.BUSINESS_PREMIUM, ent.tier)
        assertEquals(SubscriptionLifecycleState.GRACE_PERIOD, ent.lifecycleState)
        assertTrue(ent.verifiedByServer)
    }

    @Test
    fun parseVerificationResponseMapsPendingCorrectly() {
        val body = """{"status":"PENDING","tier":"FREE","billingPeriod":null,"lifecycleState":"PENDING"}"""
        val result = CloudflarePurchaseVerifier.parseVerificationResponse(200, body)
        assertTrue(result is VerificationResult.Pending)
    }

    @Test
    fun parseVerificationResponseMapsExpiredAndRevokedToRejected() {
        val expired = CloudflarePurchaseVerifier.parseVerificationResponse(
            200,
            """{"status":"EXPIRED","tier":"FREE","lifecycleState":"EXPIRED","reason":"Subscription expired."}"""
        )
        assertTrue(expired is VerificationResult.Rejected)
        assertEquals("Subscription expired.", (expired as VerificationResult.Rejected).reason)

        val revoked = CloudflarePurchaseVerifier.parseVerificationResponse(
            200,
            """{"status":"REVOKED","tier":"FREE","reason":"Purchase revoked."}"""
        )
        assertTrue(revoked is VerificationResult.Rejected)
    }

    @Test
    fun parseVerificationResponseMapsAuthFailuresToRejectedAndRateLimitOrServerErrorsToUnavailable() {
        val unauthorized = CloudflarePurchaseVerifier.parseVerificationResponse(
            401,
            """{"error":"Unauthorized token"}"""
        )
        assertTrue(unauthorized is VerificationResult.Rejected)
        assertEquals("Unauthorized token", (unauthorized as VerificationResult.Rejected).reason)

        val forbidden = CloudflarePurchaseVerifier.parseVerificationResponse(
            403,
            """{"reason":"Package mismatch"}"""
        )
        assertTrue(forbidden is VerificationResult.Rejected)

        assertTrue(
            CloudflarePurchaseVerifier.parseVerificationResponse(429, """{"error":"Rate limited"}""")
                is VerificationResult.BackendUnavailable
        )
        assertTrue(
            CloudflarePurchaseVerifier.parseVerificationResponse(503, """{"error":"Down"}""")
                is VerificationResult.BackendUnavailable
        )
    }

    @Test
    fun parseVerificationResponseHandlesMalformedJsonSafelyWithoutThrowing() {
        val corrupt = CloudflarePurchaseVerifier.parseVerificationResponse(200, "{broken-json")
        assertTrue(corrupt is VerificationResult.BackendUnavailable)

        val empty = CloudflarePurchaseVerifier.parseVerificationResponse(200, "")
        assertTrue(empty is VerificationResult.BackendUnavailable)

        val activeFree = CloudflarePurchaseVerifier.parseVerificationResponse(
            200,
            """{"status":"ACTIVE","tier":"FREE","lifecycleState":"ACTIVE"}"""
        )
        assertTrue(activeFree is VerificationResult.Rejected)
    }
}
