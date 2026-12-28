package com.filevista.app.data.billing

import com.filevista.app.data.model.FileType

/**
 * Pure-Kotlin entitlement gate enforcing Free vs Personal Premium vs Business Premium rules.
 * - Opening, viewing, and saving/downloading ALL 38 formats remain 100% Free.
 * - Editing is strictly whitelisted to text and code formats and requires Personal or Business.
 * - Business Studio write/export actions require Business Premium (which includes all Personal perks).
 */
object FeatureGate {
    /** Offline tolerance window while a subscription is in billing grace period (7 days). */
    const val GRACE_PERIOD_WINDOW_MILLIS = 7L * 24L * 60L * 60L * 1000L

    val EDITABLE_FILE_TYPES: Set<FileType> = setOf(
        FileType.TXT,
        FileType.MD,
        FileType.LOG,
        FileType.CSV,
        FileType.PYTHON,
        FileType.JAVA,
        FileType.JAVASCRIPT,
        FileType.TYPESCRIPT,
        FileType.JSON,
        FileType.KOTLIN,
        FileType.CSS,
        FileType.SQL,
        FileType.XML,
        FileType.YAML,
        FileType.HTML,
        FileType.CPP,
        FileType.CSHARP
    )

    val EDITABLE_EXTENSIONS: Set<String> = setOf(
        "txt", "md", "log", "csv", "py", "java", "js", "ts", "json", "kt",
        "css", "sql", "xml", "yaml", "yml", "html", "htm", "sh", "ini", "toml"
    )

    fun canOpenAndView(fileType: FileType): Boolean = true

    fun canSaveOrDownload(): Boolean = true

    fun isEditableFormat(fileType: FileType): Boolean = fileType in EDITABLE_FILE_TYPES

    fun effectiveTier(
        entitlement: EntitlementState,
        nowMillis: Long = System.currentTimeMillis()
    ): SubscriptionTier {
        if (entitlement.isDebugOverride) {
            return entitlement.tier
        }
        if (entitlement.tier == SubscriptionTier.FREE) {
            return SubscriptionTier.FREE
        }
        if (!entitlement.verifiedByServer) {
            return SubscriptionTier.FREE
        }
        return when (entitlement.lifecycleState) {
            SubscriptionLifecycleState.ACTIVE -> {
                if (entitlement.expiryEpochMillis <= 0L || nowMillis <= entitlement.expiryEpochMillis) {
                    entitlement.tier
                } else {
                    SubscriptionTier.FREE
                }
            }
            SubscriptionLifecycleState.GRACE_PERIOD -> {
                if (entitlement.expiryEpochMillis <= 0L ||
                    nowMillis <= entitlement.expiryEpochMillis + GRACE_PERIOD_WINDOW_MILLIS
                ) {
                    entitlement.tier
                } else {
                    SubscriptionTier.FREE
                }
            }
            SubscriptionLifecycleState.NONE,
            SubscriptionLifecycleState.PENDING,
            SubscriptionLifecycleState.ON_HOLD,
            SubscriptionLifecycleState.EXPIRED -> SubscriptionTier.FREE
        }
    }

    fun canEditFile(
        fileType: FileType,
        entitlement: EntitlementState,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isEditableFormat(fileType)) return false
        val tier = effectiveTier(entitlement, nowMillis)
        return tier == SubscriptionTier.PERSONAL_PREMIUM || tier == SubscriptionTier.BUSINESS_PREMIUM
    }

    fun canUseBusinessActions(
        entitlement: EntitlementState,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = effectiveTier(entitlement, nowMillis) == SubscriptionTier.BUSINESS_PREMIUM

    fun shouldShowAds(
        entitlement: EntitlementState,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = effectiveTier(entitlement, nowMillis) == SubscriptionTier.FREE
}
