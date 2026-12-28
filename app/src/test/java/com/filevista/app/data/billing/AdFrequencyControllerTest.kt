package com.filevista.app.data.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AdFrequencyControllerTest {

    private val baseTime = 1_750_000_000_000L
    private val free = EntitlementState()

    private fun verifiedActive(tier: SubscriptionTier, now: Long) = EntitlementState(
        tier = tier,
        billingPeriod = BillingPeriod.MONTHLY,
        lifecycleState = SubscriptionLifecycleState.ACTIVE,
        verifiedByServer = true,
        expiryEpochMillis = now + 86_400_000L,
        lastVerifiedEpochMillis = now
    )

    @Test
    fun freeUserOnSafePlacementsWithNoCriticalOpIsEligible() {
        val controller = AdFrequencyController(clock = { baseTime })

        for (placement in AdPlacement.entries) {
            assertNull(controller.evaluateAdEligibility(free, placement, activeCriticalOp = null))
            assertTrue(controller.canShowAd(free, placement, activeCriticalOp = null))
        }
        assertEquals(AdFrequencyController.MAX_IMPRESSIONS_PER_WINDOW, controller.remainingImpressionsInWindow())
        assertEquals(0L, controller.millisUntilNextEligibleSlot())
    }

    @Test
    fun enforcesMaxTwoImpressionsPerTwentyMinuteWindow() {
        var now = baseTime
        val controller = AdFrequencyController(clock = { now })

        assertTrue(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD))
        controller.recordImpression()
        assertEquals(1, controller.remainingImpressionsInWindow())

        now += 60_000L
        assertTrue(controller.canShowAd(free, AdPlacement.FILES_BROWSER))
        controller.recordImpression()
        assertEquals(0, controller.remainingImpressionsInWindow())

        now += 60_000L
        assertFalse(controller.canShowAd(free, AdPlacement.POST_VIEW_RETURN))
        assertEquals(
            AdBlockReason.FREQUENCY_CAP_REACHED,
            controller.evaluateAdEligibility(free, AdPlacement.POST_VIEW_RETURN)
        )
    }

    @Test
    fun rollingWindowExpiryRestoresEligibilityAndReportsAccurateWaitDuration() {
        var now = baseTime
        val controller = AdFrequencyController(clock = { now })

        controller.recordImpression() // at t = 0
        now = baseTime + 5L * 60L * 1000L
        controller.recordImpression() // at t = 5 min

        // At t = 10 min, oldest impression expires at t = 20 min -> 10 min wait remaining.
        now = baseTime + 10L * 60L * 1000L
        assertEquals(10L * 60L * 1000L, controller.millisUntilNextEligibleSlot())
        assertFalse(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD))

        // At t = 20 min, 1st impression is pruned -> 1 slot opens immediately.
        now = baseTime + AdFrequencyController.WINDOW_MILLIS
        assertEquals(0L, controller.millisUntilNextEligibleSlot())
        assertEquals(1, controller.remainingImpressionsInWindow())
        assertTrue(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD))

        // At t = 25 min, 2nd impression is also pruned -> full 2 slots restored.
        now = baseTime + AdFrequencyController.WINDOW_MILLIS + 5L * 60L * 1000L
        assertEquals(2, controller.remainingImpressionsInWindow())
    }

    @Test
    fun criticalFileOperationsAlwaysBlockAdsEvenWithZeroImpressions() {
        val controller = AdFrequencyController(clock = { baseTime })

        for (op in CriticalFileOperation.entries) {
            assertEquals(
                "Expected CRITICAL_OPERATION_ACTIVE for $op",
                AdBlockReason.CRITICAL_OPERATION_ACTIVE,
                controller.evaluateAdEligibility(free, AdPlacement.HOME_DASHBOARD, activeCriticalOp = op)
            )
            assertFalse(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD, activeCriticalOp = op))
        }
    }

    @Test
    fun verifiedPremiumUsersAlwaysBlockAdsWithPremiumUserReason() {
        val controller = AdFrequencyController(clock = { baseTime })
        val personal = verifiedActive(SubscriptionTier.PERSONAL_PREMIUM, baseTime)
        val business = verifiedActive(SubscriptionTier.BUSINESS_PREMIUM, baseTime)

        assertEquals(
            AdBlockReason.PREMIUM_USER,
            controller.evaluateAdEligibility(personal, AdPlacement.HOME_DASHBOARD)
        )
        assertFalse(controller.canShowAd(personal, AdPlacement.HOME_DASHBOARD))

        assertEquals(
            AdBlockReason.PREMIUM_USER,
            controller.evaluateAdEligibility(business, AdPlacement.FILES_BROWSER)
        )
        assertFalse(controller.canShowAd(business, AdPlacement.FILES_BROWSER))
    }

    @Test
    fun resetClearsRecordedImpressionsImmediately() {
        val controller = AdFrequencyController(clock = { baseTime })
        controller.recordImpression()
        controller.recordImpression()
        assertFalse(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD))

        controller.reset()
        assertEquals(2, controller.remainingImpressionsInWindow())
        assertTrue(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD))
    }

    @Test
    fun concurrentRecordAndEligibilityChecksAreThreadSafe() {
        var now = baseTime
        val controller = AdFrequencyController(clock = { now })
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..40).map { idx ->
                Callable {
                    if (idx % 2 == 0) {
                        controller.recordImpression()
                    } else {
                        controller.canShowAd(free, AdPlacement.HOME_DASHBOARD)
                    }
                    controller.remainingImpressionsInWindow()
                }
            }
            tasks.map { pool.submit(it) }.forEach { future ->
                val remaining = future.get(10, TimeUnit.SECONDS)
                assertTrue(remaining in 0..AdFrequencyController.MAX_IMPRESSIONS_PER_WINDOW)
            }
        } finally {
            pool.shutdownNow()
        }
        assertFalse(controller.canShowAd(free, AdPlacement.HOME_DASHBOARD))
    }
}
