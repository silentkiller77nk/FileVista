package com.filevista.app.core.diagnostics

import com.filevista.app.data.model.FileItem
import java.util.Locale

/**
 * Pure-Kotlin builder for privacy-safe, copyable preview error diagnostics.
 * Includes only non-sensitive metadata; never includes file content, full paths, or URIs.
 */
object DiagnosticReportBuilder {
    fun build(
        fileName: String,
        extension: String,
        fileSizeBytes: Long,
        mimeType: String?,
        errorCategory: String,
        appVersion: String,
        androidApiLevel: Int = 0
    ): String {
        val safeExtension = extension
            .ifBlank { fileName.substringAfterLast('.', "") }
            .trim()
            .uppercase(Locale.ROOT)
            .ifBlank { "NONE" }
        val safeSize = if (fileSizeBytes >= 0L) {
            "${FileItem.formatFileSize(fileSizeBytes)} ($fileSizeBytes bytes)"
        } else {
            "Unknown"
        }
        val safeMime = mimeType?.substringBefore(';')?.trim()?.ifBlank { null } ?: "Unknown"
        val safeCategory = errorCategory.trim().ifBlank { "GENERIC" }
        val safeVersion = appVersion.trim().ifBlank { "Unknown" }
        val safeApi = if (androidApiLevel > 0) androidApiLevel.toString() else "Unknown"

        return buildString {
            appendLine("FileVista Diagnostic Report")
            appendLine("Extension: $safeExtension")
            appendLine("Size: $safeSize")
            appendLine("MIME Type: $safeMime")
            appendLine("Error Category: $safeCategory")
            appendLine("Android API: $safeApi")
            append("App Version: $safeVersion")
        }
    }
}
