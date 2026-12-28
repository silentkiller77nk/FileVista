package com.filevista.app.engine.image

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.util.Locale

@Immutable
data class ImageTechMetadata(
    val originalWidth: Int,
    val originalHeight: Int,
    val megapixels: Double,
    val formatLabel: String,
    val colorSpaceLabel: String? = null,
    val fileSizeBytes: Long = -1L,
    val orientationDegrees: Int = 0,
    val cameraMakeModel: String? = null,
    val dateTaken: String? = null,
    val iso: String? = null,
    val aperture: String? = null,
    val exposureTime: String? = null,
    val isAnimated: Boolean = false,
    val supportsLosslessRegionDecode: Boolean = false
)

/**
 * Pure-Kotlin helper computing megapixels from pixel dimensions.
 */
fun formatMegapixels(width: Int, height: Int): Double {
    if (width <= 0 || height <= 0) return 0.0
    return (width.toLong() * height.toLong()) / 1_000_000.0
}

fun formatMegapixelsLabel(megapixels: Double): String {
    return when {
        megapixels <= 0.0 -> ""
        megapixels < 0.1 -> "< 0.1 MP"
        else -> String.format(Locale.US, "%.1f MP", megapixels)
    }
}

fun formatExposureTime(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val seconds = trimmed.toDoubleOrNull() ?: return trimmed
    if (seconds <= 0.0) return null
    return if (seconds < 1.0) {
        val denom = Math.round(1.0 / seconds).coerceAtLeast(1L)
        "1/${denom}s"
    } else {
        String.format(Locale.US, "%.1fs", seconds)
    }
}

/**
 * Strictly local EXIF extraction using [ExifInterface].
 * Never throws on missing EXIF data, PNG/BMP/SVG files, or provider errors.
 */
fun extractExifMetadata(
    contentResolver: ContentResolver,
    uri: Uri,
    width: Int,
    height: Int,
    formatLabel: String,
    fileSizeBytes: Long,
    colorSpaceLabel: String? = null,
    isAnimated: Boolean = false,
    supportsLosslessRegionDecode: Boolean = false,
    readExif: Boolean = true
): ImageTechMetadata {
    var orientationDegrees = 0
    var cameraMakeModel: String? = null
    var dateTaken: String? = null
    var iso: String? = null
    var aperture: String? = null
    var exposureTime: String? = null

    if (readExif) {
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                orientationDegrees = exif.rotationDegrees
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                cameraMakeModel = when {
                    model.isNotEmpty() && make.isNotEmpty() &&
                        model.startsWith(make, ignoreCase = true) -> model
                    make.isNotEmpty() && model.isNotEmpty() -> "$make $model"
                    model.isNotEmpty() -> model
                    make.isNotEmpty() -> make
                    else -> null
                }
                dateTaken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?.takeIf { it.isNotBlank() }
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)?.takeIf { it.isNotBlank() }
                iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "ISO $it" }
                aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { raw ->
                        val f = raw.toDoubleOrNull()
                        if (f != null) String.format(Locale.US, "f/%.1f", f) else "f/$raw"
                    }
                exposureTime = formatExposureTime(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
            }
        } catch (_: IOException) {
            // Missing or unreadable EXIF metadata is non-fatal.
        } catch (_: RuntimeException) {
            // Malformed OEM EXIF headers or rejected secondary reads must not fail image display.
        }
    }

    return ImageTechMetadata(
        originalWidth = width.coerceAtLeast(0),
        originalHeight = height.coerceAtLeast(0),
        megapixels = formatMegapixels(width, height),
        formatLabel = formatLabel,
        colorSpaceLabel = colorSpaceLabel,
        fileSizeBytes = fileSizeBytes,
        orientationDegrees = orientationDegrees,
        cameraMakeModel = cameraMakeModel,
        dateTaken = dateTaken,
        iso = iso,
        aperture = aperture,
        exposureTime = exposureTime,
        isAnimated = isAnimated,
        supportsLosslessRegionDecode = supportsLosslessRegionDecode
    )
}
