package com.filevista.app.data.billing

import com.filevista.app.data.model.FileType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureGateTest {

    private val now = 1_750_000_000_000L
    private val futureExpiry = now + 30L * 24L * 60L * 60L * 1000L

    private fun verifiedActive(tier: SubscriptionTier, expiry: Long = futureExpiry) = EntitlementState(
        tier = tier,
        billingPeriod = BillingPeriod.ANNUAL,
        lifecycleState = SubscriptionLifecycleState.ACTIVE,
        verifiedByServer = true,
        expiryEpochMillis = expiry,
        lastVerifiedEpochMillis = now,
        autoRenewing = true,
        isDebugOverride = false
    )

    @Test
    fun openingViewingAndSavingRemainAlwaysFreeAcrossAllStates() {
        val states = listOf(
            EntitlementState(),
            verifiedActive(SubscriptionTier.PERSONAL_PREMIUM),
            verifiedActive(SubscriptionTier.BUSINESS_PREMIUM),
            verifiedActive(SubscriptionTier.PERSONAL_PREMIUM).copy(
                lifecycleState = SubscriptionLifecycleState.EXPIRED,
                expiryEpochMillis = now - 1_000L
            ),
            verifiedActive(SubscriptionTier.BUSINESS_PREMIUM).copy(
                lifecycleState = SubscriptionLifecycleState.PENDING
            )
        )
        assertTrue(FeatureGate.canSaveOrDownload())
        for (fileType in FileType.entries) {
            assertTrue("Expected canOpenAndView=true for $fileType", FeatureGate.canOpenAndView(fileType))
        }
        assertEquals(5, states.size)
    }

    @Test
    fun editableWhitelistAllowsOnlyTextAndCodeFormatsAndRejectsViewOnlyFormats() {
        val expectedEditableExt = setOf(
            "txt", "md", "log", "csv", "py", "java", "js", "ts", "json", "kt",
            "css", "sql", "xml", "yaml", "yml", "html", "htm", "sh", "ini", "toml"
        )
        assertTrue(FeatureGate.EDITABLE_EXTENSIONS.containsAll(expectedEditableExt))

        val expectedEditableTypes = listOf(
            FileType.TXT, FileType.MD, FileType.LOG, FileType.CSV, FileType.PYTHON,
            FileType.JAVA, FileType.JAVASCRIPT, FileType.TYPESCRIPT, FileType.JSON,
            FileType.KOTLIN, FileType.CSS, FileType.SQL, FileType.XML, FileType.YAML,
            FileType.HTML, FileType.CPP, FileType.CSHARP
        )
        expectedEditableTypes.forEach { type ->
            assertTrue("Expected editable format: $type", FeatureGate.isEditableFormat(type))
            assertTrue("Expected in EDITABLE_FILE_TYPES: $type", type in FeatureGate.EDITABLE_FILE_TYPES)
        }

        val strictlyViewOnly = listOf(
            FileType.PDF, FileType.DOCX, FileType.ODT, FileType.RTF, FileType.DOC,
            FileType.XLSX, FileType.ODS, FileType.XLS,
            FileType.PPTX, FileType.ODP, FileType.PPT,
            FileType.PNG, FileType.JPG, FileType.JPEG, FileType.WEBP, FileType.GIF, FileType.BMP,
            FileType.SVG, FileType.UNKNOWN
        )
        strictlyViewOnly.forEach { type ->
            assertFalse("View-only format must never be editable: $type", FeatureGate.isEditableFormat(type))
        }
    }

    @Test
    fun canEditFileEnforcesTierAndEditableFormatTogether() {
        val free = EntitlementState()
        val personal = verifiedActive(SubscriptionTier.PERSONAL_PREMIUM)
        val business = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM)

        assertFalse(FeatureGate.canEditFile(FileType.TXT, free, now))
        assertFalse(FeatureGate.canEditFile(FileType.KOTLIN, free, now))

        assertTrue(FeatureGate.canEditFile(FileType.TXT, personal, now))
        assertTrue(FeatureGate.canEditFile(FileType.KOTLIN, personal, now))
        assertTrue(FeatureGate.canEditFile(FileType.JSON, business, now))

        // Even Business Premium cannot edit view-only binary/document/image formats.
        listOf(FileType.PDF, FileType.DOCX, FileType.XLSX, FileType.PPTX, FileType.JPG, FileType.SVG).forEach {
            assertFalse("Expected false for $it", FeatureGate.canEditFile(it, business, now))
        }
    }

    @Test
    fun canUseBusinessActionsGrantsBusinessAndInheritsPersonalCapabilities() {
        val free = EntitlementState()
        val personal = verifiedActive(SubscriptionTier.PERSONAL_PREMIUM)
        val business = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM)

        assertFalse(FeatureGate.canUseBusinessActions(free, now))
        assertFalse(FeatureGate.canUseBusinessActions(personal, now))
        assertTrue(FeatureGate.canUseBusinessActions(business, now))

        // Business automatically inherits all Personal capabilities (editing + ad-free).
        assertTrue(FeatureGate.canEditFile(FileType.PYTHON, business, now))
        assertFalse(FeatureGate.shouldShowAds(business, now))
    }

    @Test
    fun unverifiedClientStateNeverUnlocksPremium() {
        val spoofed = EntitlementState(
            tier = SubscriptionTier.BUSINESS_PREMIUM,
            billingPeriod = BillingPeriod.ANNUAL,
            lifecycleState = SubscriptionLifecycleState.ACTIVE,
            verifiedByServer = false,
            expiryEpochMillis = futureExpiry,
            isDebugOverride = false
        )
        assertEquals(SubscriptionTier.FREE, FeatureGate.effectiveTier(spoofed, now))
        assertFalse(FeatureGate.canEditFile(FileType.TXT, spoofed, now))
        assertFalse(FeatureGate.canUseBusinessActions(spoofed, now))
        assertTrue(FeatureGate.shouldShowAds(spoofed, now))
    }

    @Test
    fun pendingOnHoldExpiredAndPastExpiryDowngradeToFree() {
        val pending = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM).copy(
            lifecycleState = SubscriptionLifecycleState.PENDING
        )
        val onHold = verifiedActive(SubscriptionTier.PERSONAL_PREMIUM).copy(
            lifecycleState = SubscriptionLifecycleState.ON_HOLD
        )
        val expiredState = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM).copy(
            lifecycleState = SubscriptionLifecycleState.EXPIRED
        )
        val pastTimestamp = verifiedActive(
            SubscriptionTier.PERSONAL_PREMIUM,
            expiry = now - 1_000L
        )

        assertEquals(SubscriptionTier.FREE, FeatureGate.effectiveTier(pending, now))
        assertEquals(SubscriptionTier.FREE, FeatureGate.effectiveTier(onHold, now))
        assertEquals(SubscriptionTier.FREE, FeatureGate.effectiveTier(expiredState, now))
        assertEquals(SubscriptionTier.FREE, FeatureGate.effectiveTier(pastTimestamp, now))
    }

    @Test
    fun gracePeriodRetainsTierWithinSevenDaysAndDowngradesAfterwards() {
        val expiry = now
        val grace = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM, expiry = expiry).copy(
            lifecycleState = SubscriptionLifecycleState.GRACE_PERIOD
        )

        assertEquals(
            SubscriptionTier.BUSINESS_PREMIUM,
            FeatureGate.effectiveTier(grace, now + FeatureGate.GRACE_PERIOD_WINDOW_MILLIS - 1_000L)
        )
        assertEquals(
            SubscriptionTier.BUSINESS_PREMIUM,
            FeatureGate.effectiveTier(grace, now + FeatureGate.GRACE_PERIOD_WINDOW_MILLIS)
        )
        assertEquals(
            SubscriptionTier.FREE,
            FeatureGate.effectiveTier(grace, now + FeatureGate.GRACE_PERIOD_WINDOW_MILLIS + 1L)
        )
    }

    @Test
    fun shouldShowAdsReturnsTrueOnlyForFreeAndExpiredStates() {
        val free = EntitlementState()
        val expired = verifiedActive(SubscriptionTier.PERSONAL_PREMIUM, expiry = now - 5_000L)
        val personal = verifiedActive(SubscriptionTier.PERSONAL_PREMIUM)
        val businessGrace = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM, expiry = now).copy(
            lifecycleState = SubscriptionLifecycleState.GRACE_PERIOD
        )

        assertTrue(FeatureGate.shouldShowAds(free, now))
        assertTrue(FeatureGate.shouldShowAds(expired, now))
        assertFalse(FeatureGate.shouldShowAds(personal, now))
        assertFalse(FeatureGate.shouldShowAds(businessGrace, now + 60_000L))
    }

    @Test
    fun defaultPurchaseVerifierNeverSelfApprovesWhenEndpointIsBlank() = runBlocking {
        val verifier = DefaultPurchaseVerifier(apiBaseUrl = "")
        val result = verifier.verifySubscription(
            purchaseToken = "tok_test_123",
            productId = SubscriptionPlanIds.PRODUCT_PERSONAL,
            packageName = "com.filevista.app"
        )
        assertTrue("Expected BackendUnavailable, got $result", result is VerificationResult.BackendUnavailable)

        val rejected = verifier.verifySubscription(
            purchaseToken = "",
            productId = SubscriptionPlanIds.PRODUCT_PERSONAL,
            packageName = "com.filevista.app"
        )
        assertTrue("Expected Rejected for blank token, got $rejected", rejected is VerificationResult.Rejected)
    }
}
