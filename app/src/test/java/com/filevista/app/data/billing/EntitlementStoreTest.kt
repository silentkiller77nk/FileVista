package com.filevista.app.data.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EntitlementStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun freshDirectoryReturnsDefaultFreeEntitlementState() {
        val dir = tempFolder.newFolder("fresh_entitlement")
        val state = EntitlementStore(dir).load(allowDebugOverride = false)

        assertEquals(SubscriptionTier.FREE, state.tier)
        assertNull(state.billingPeriod)
        assertEquals(SubscriptionLifecycleState.NONE, state.lifecycleState)
        assertFalse(state.verifiedByServer)
        assertEquals(0L, state.expiryEpochMillis)
        assertEquals(0L, state.lastVerifiedEpochMillis)
        assertFalse(state.autoRenewing)
        assertFalse(state.isDebugOverride)
    }

    @Test
    fun roundTripsPersonalPremiumAcrossFreshStoreInstances() {
        val dir = tempFolder.newFolder("personal_entitlement")
        val expected = EntitlementState(
            tier = SubscriptionTier.PERSONAL_PREMIUM,
            billingPeriod = BillingPeriod.MONTHLY,
            lifecycleState = SubscriptionLifecycleState.ACTIVE,
            verifiedByServer = true,
            expiryEpochMillis = 1_800_000_000_000L,
            lastVerifiedEpochMillis = 1_790_000_000_000L,
            autoRenewing = true,
            isDebugOverride = false
        )
        EntitlementStore(dir).save(expected)

        val reloaded = EntitlementStore(dir).load(allowDebugOverride = false)
        assertEquals(expected, reloaded)
    }

    @Test
    fun roundTripsBusinessPremiumAcrossFreshStoreInstances() {
        val dir = tempFolder.newFolder("business_entitlement")
        val expected = EntitlementState(
            tier = SubscriptionTier.BUSINESS_PREMIUM,
            billingPeriod = BillingPeriod.ANNUAL,
            lifecycleState = SubscriptionLifecycleState.GRACE_PERIOD,
            verifiedByServer = true,
            expiryEpochMillis = 1_850_000_000_000L,
            lastVerifiedEpochMillis = 1_840_000_000_000L,
            autoRenewing = false,
            isDebugOverride = false
        )
        EntitlementStore(dir).save(expected)

        val reloaded = EntitlementStore(dir).load(allowDebugOverride = false)
        assertEquals(expected, reloaded)
    }

    @Test
    fun ignoresPersistedDebugOverrideWhenAllowDebugOverrideIsFalse() {
        val dir = tempFolder.newFolder("debug_override_entitlement")
        val overrideState = EntitlementState(
            tier = SubscriptionTier.BUSINESS_PREMIUM,
            billingPeriod = BillingPeriod.ANNUAL,
            lifecycleState = SubscriptionLifecycleState.ACTIVE,
            verifiedByServer = false,
            expiryEpochMillis = 0L,
            lastVerifiedEpochMillis = 1_750_000_000_000L,
            autoRenewing = true,
            isDebugOverride = true
        )
        EntitlementStore(dir).save(overrideState)

        val releaseLoad = EntitlementStore(dir).load(allowDebugOverride = false)
        assertEquals(SubscriptionTier.FREE, releaseLoad.tier)
        assertFalse(releaseLoad.isDebugOverride)
        assertEquals(SubscriptionLifecycleState.NONE, releaseLoad.lifecycleState)

        val debugLoad = EntitlementStore(dir).load(allowDebugOverride = true)
        assertEquals(SubscriptionTier.BUSINESS_PREMIUM, debugLoad.tier)
        assertTrue(debugLoad.isDebugOverride)
    }

    @Test
    fun recoversGracefullyFromCorruptOrTruncatedJson() {
        val dir = tempFolder.newFolder("corrupt_entitlement")
        val target = File(dir, EntitlementStore.STORE_FILE_NAME)
        target.writeText("""{"tier":"BUSINESS_PREMIUM","billingPeriod":""", Charsets.UTF_8)

        val loaded = EntitlementStore(dir).load(allowDebugOverride = false)
        assertEquals(EntitlementState(), loaded)
    }

    @Test
    fun clearRestoresDefaultFreeStateAcrossReloads() {
        val dir = tempFolder.newFolder("clear_entitlement")
        val store = EntitlementStore(dir)
        store.save(
            EntitlementState(
                tier = SubscriptionTier.BUSINESS_PREMIUM,
                billingPeriod = BillingPeriod.MONTHLY,
                lifecycleState = SubscriptionLifecycleState.ACTIVE,
                verifiedByServer = true,
                expiryEpochMillis = 1_800_000_000_000L,
                lastVerifiedEpochMillis = 1_799_000_000_000L,
                autoRenewing = true
            )
        )
        assertEquals(SubscriptionTier.BUSINESS_PREMIUM, EntitlementStore(dir).load().tier)

        store.clear()
        assertEquals(EntitlementState(), EntitlementStore(dir).load())
    }
}
