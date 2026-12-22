package com.filevista.app.core.format

/**
 * 6-Studio format grouping for FileVista v2.0.
 * Kept separate from the legacy [com.filevista.app.data.model.FileCategory] browsing filter
 * so existing UI tabs and saved navigation arguments remain unaffected.
 */
enum class FormatCategory {
    DOCUMENT,
    SPREADSHEET,
    PRESENTATION,
    IMAGE,
    MARKUP,
    CODE,
    UNSUPPORTED
}

/**
 * Access tier metadata for FileVista v2.0.
 * Metadata only in Track 1 — no paywall locking or feature gating is applied.
 */
enum class AccessTier {
    FREE,
    PREMIUM
}
