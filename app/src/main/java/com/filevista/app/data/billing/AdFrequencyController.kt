package com.filevista.app.data.billing

enum class AdPlacement {
    HOME_DASHBOARD,
    FILES_BROWSER,
    POST_VIEW_RETURN
}

enum class AdBlockReason {
    PREMIUM_USER,
    CRITICAL_OPERATION_ACTIVE,
    FREQUENCY_CAP_REACHED
}

enum class CriticalFileOperation {
    OPENING_FILE,
    VIEWING_FILE,
    SAVING_FILE,
    EDITING_FILE
}

/**
 * Thread-safe, pure-Kotlin rolling-window ad frequency controller.
 * Strict commercial cap: at most [MAX_IMPRESSIONS_PER_WINDOW] (2) impressions per
 * [WINDOW_MILLIS] (20 minutes), never for Premium users, and never during critical file flows.
 */
class AdFrequencyController(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val impressionTimestamps = ArrayDeque<Long>()

    @Synchronized
    fun evaluateAdEligibility(
        entitlement: EntitlementState,
        placement: AdPlacement,
        activeCriticalOp: CriticalFileOperation? = null
    ): AdBlockReason? {
        val now = clock()
        if (!FeatureGate.shouldShowAds(entitlement, now)) {
            return AdBlockReason.PREMIUM_USER
        }
        if (activeCriticalOp != null) {
            return AdBlockReason.CRITICAL_OPERATION_ACTIVE
        }
        pruneExpiredLocked(now)
        if (impressionTimestamps.size >= MAX_IMPRESSIONS_PER_WINDOW) {
            return AdBlockReason.FREQUENCY_CAP_REACHED
        }
        // Placement parameter retained for future per-surface rules without changing API.
        return if (placement in AdPlacement.entries) null else AdBlockReason.CRITICAL_OPERATION_ACTIVE
    }

    @Synchronized
    fun canShowAd(
        entitlement: EntitlementState,
        placement: AdPlacement,
        activeCriticalOp: CriticalFileOperation? = null
    ): Boolean = evaluateAdEligibility(entitlement, placement, activeCriticalOp) == null

    @Synchronized
    fun recordImpression() {
        val now = clock()
        pruneExpiredLocked(now)
        impressionTimestamps.addLast(now)
    }

    @Synchronized
    fun remainingImpressionsInWindow(): Int {
        pruneExpiredLocked(clock())
        return (MAX_IMPRESSIONS_PER_WINDOW - impressionTimestamps.size).coerceAtLeast(0)
    }

    @Synchronized
    fun millisUntilNextEligibleSlot(): Long {
        val now = clock()
        pruneExpiredLocked(now)
        if (impressionTimestamps.size < MAX_IMPRESSIONS_PER_WINDOW) return 0L
        val oldest = impressionTimestamps.firstOrNull() ?: return 0L
        return ((oldest + WINDOW_MILLIS) - now).coerceAtLeast(0L)
    }

    @Synchronized
    fun reset() {
        impressionTimestamps.clear()
    }

    private fun pruneExpiredLocked(nowMillis: Long) {
        val cutoff = nowMillis - WINDOW_MILLIS
        while (impressionTimestamps.isNotEmpty() && impressionTimestamps.first() <= cutoff) {
            impressionTimestamps.removeFirst()
        }
    }

    companion object {
        const val MAX_IMPRESSIONS_PER_WINDOW = 2
        const val WINDOW_MILLIS = 20L * 60L * 1000L
    }
}
