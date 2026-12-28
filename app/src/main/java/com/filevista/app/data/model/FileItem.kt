package com.filevista.app.data.model

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Representation of a file item within FileVista.
 * Fully compatible with Storage Access Framework Uri strings.
 */
@Immutable
data class FileItem(
    val id: String,
    val name: String,
    val uriString: String,
    val fileType: FileType,
    val sizeBytes: Long,
    val lastModified: Long,
    val isFavorite: Boolean = false,
    val previewSnippet: String? = null,
    val lastOpened: Long = 0L,
    val mimeType: String? = null
) {
    val formattedSize: String
        get() = formatFileSize(sizeBytes)

    val formattedDate: String
        get() = formatDate(lastModified)

    val formattedLastOpened: String
        get() = if (lastOpened > 0L) formatDate(lastOpened) else formattedDate

    companion object {
        private val cachedDateFormatter = ThreadLocal<Pair<Locale, SimpleDateFormat>>()

        fun formatFileSize(bytes: Long): String {
            if (bytes < 0) return "Unknown size"
            if (bytes == 0L) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB", "TB")
            val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
            val clamped = digitGroups.coerceIn(0, units.size - 1)
            val value = bytes / Math.pow(1024.0, clamped.toDouble())
            return String.format(Locale.US, "%.1f %s", value, units[clamped])
        }

        fun formatDate(timestampMillis: Long): String {
            if (timestampMillis <= 0) return "Unknown date"
            val locale = Locale.getDefault()
            val existing = cachedDateFormatter.get()
            val sdf = if (existing != null && existing.first == locale) {
                existing.second
            } else {
                SimpleDateFormat("MMM d, yyyy", locale).also { created ->
                    cachedDateFormatter.set(locale to created)
                }
            }
            return sdf.format(Date(timestampMillis))
        }
    }
}
