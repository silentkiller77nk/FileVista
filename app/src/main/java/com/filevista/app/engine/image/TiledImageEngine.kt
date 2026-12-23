package com.filevista.app.engine.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.filevista.app.core.io.ByteBudgetLruCache
import com.filevista.app.core.io.recommendedBitmapCacheBytes
import java.io.Closeable
import java.io.IOException

/**
 * Pure-Kotlin geometry and sampling math for lossless tiled zoom (JVM-testable).
 */
object TileRegionMath {

    data class SourceRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val isEmpty: Boolean get() = width <= 0 || height <= 0
    }

    /**
     * Normalizes an orientation angle to one of `{0, 90, 180, 270}`.
     */
    fun normalizeDegrees(degrees: Int): Int {
        val mod = ((degrees % 360) + 360) % 360
        return when (mod) {
            90, 180, 270 -> mod
            else -> 0
        }
    }

    /**
     * Returns `(width, height)` after applying EXIF rotation.
     */
    fun orientedDimensions(rawWidth: Int, rawHeight: Int, orientationDegrees: Int): Pair<Int, Int> {
        return when (normalizeDegrees(orientationDegrees)) {
            90, 270 -> rawHeight to rawWidth
            else -> rawWidth to rawHeight
        }
    }

    /**
     * Largest power-of-2 `inSampleSize` such that `sourcePixels / sampleSize >= targetScreenPixels`.
     * Returns `1` when zoomed in at or beyond native 1:1 pixels for crisp lossless detail.
     */
    fun optimalSampleSize(sourcePixels: Int, targetScreenPixels: Int): Int {
        if (sourcePixels <= 0 || targetScreenPixels <= 0) return 1
        var sample = 1
        while (sourcePixels / (sample * 2) >= targetScreenPixels) {
            sample *= 2
        }
        return sample
    }

    /**
     * Maps normalized viewport bounds `[0f..1f]` in oriented display space back into
     * raw unrotated image pixel coordinates for [BitmapRegionDecoder].
     */
    fun mapViewportToRawRect(
        rawWidth: Int,
        rawHeight: Int,
        orientationDegrees: Int,
        isFlipped: Boolean,
        viewportLeftNorm: Float,
        viewportTopNorm: Float,
        viewportRightNorm: Float,
        viewportBottomNorm: Float
    ): SourceRect {
        if (rawWidth <= 0 || rawHeight <= 0) return SourceRect(0, 0, 0, 0)
        val vl = viewportLeftNorm.coerceIn(0f, 1f)
        val vt = viewportTopNorm.coerceIn(0f, 1f)
        val vr = viewportRightNorm.coerceIn(vl, 1f)
        val vb = viewportBottomNorm.coerceIn(vt, 1f)

        val corners = listOf(
            inversePoint(vl, vt, orientationDegrees, isFlipped),
            inversePoint(vr, vt, orientationDegrees, isFlipped),
            inversePoint(vl, vb, orientationDegrees, isFlipped),
            inversePoint(vr, vb, orientationDegrees, isFlipped)
        )
        val minU = corners.minOf { it.first }
        val maxU = corners.maxOf { it.first }
        val minV = corners.minOf { it.second }
        val maxV = corners.maxOf { it.second }

        val left = kotlin.math.floor(minU * rawWidth).toInt().coerceIn(0, rawWidth)
        val top = kotlin.math.floor(minV * rawHeight).toInt().coerceIn(0, rawHeight)
        val right = kotlin.math.ceil(maxU * rawWidth).toInt().coerceIn(left, rawWidth)
        val bottom = kotlin.math.ceil(maxV * rawHeight).toInt().coerceIn(top, rawHeight)
        return SourceRect(left, top, right, bottom)
    }

    private fun inversePoint(
        x: Float,
        y: Float,
        orientationDegrees: Int,
        isFlipped: Boolean
    ): Pair<Float, Float> {
        // Inverse of forward transform: postScale(-1, 1) then postRotate(degrees).
        val (unrotatedX, unrotatedY) = when (normalizeDegrees(orientationDegrees)) {
            90 -> y to (1f - x)
            180 -> (1f - x) to (1f - y)
            270 -> (1f - y) to x
            else -> x to y
        }
        val rawX = if (isFlipped) 1f - unrotatedX else unrotatedX
        return rawX.coerceIn(0f, 1f) to unrotatedY.coerceIn(0f, 1f)
    }
}

data class TileKey(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val sampleSize: Int
)

/**
 * Thread-safe [BitmapRegionDecoder] session with an adaptive [ByteBudgetLruCache].
 * Falls back gracefully (`isSupported = false`) for formats that Android cannot region-decode.
 */
class TiledImageSession(
    contentResolver: ContentResolver,
    uri: Uri,
    val rawWidth: Int,
    val rawHeight: Int,
    val orientationDegrees: Int,
    val isFlipped: Boolean,
    memoryClassMb: Int
) : Closeable {

    private val lock = Any()
    private var closed = false
    private var descriptor: ParcelFileDescriptor? = null
    private var decoder: BitmapRegionDecoder? = null

    private val cache = ByteBudgetLruCache<TileKey, Bitmap>(
        maxBytes = recommendedBitmapCacheBytes(memoryClassMb),
        sizeOf = { _, bitmap -> bitmap.allocationByteCount.coerceAtLeast(0) }
    )

    val isSupported: Boolean
        get() = synchronized(lock) { !closed && decoder != null }

    init {
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "r")
            if (pfd != null) {
                val created: BitmapRegionDecoder? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(pfd)
                } else {
                    @Suppress("DEPRECATION")
                    BitmapRegionDecoder.newInstance(pfd.fileDescriptor, false)
                }
                if (created != null) {
                    descriptor = pfd
                    decoder = created
                } else {
                    pfd.close()
                }
            }
        } catch (_: IOException) {
            close()
        } catch (_: SecurityException) {
            close()
        } catch (_: IllegalArgumentException) {
            close()
        } catch (_: UnsupportedOperationException) {
            close()
        }
    }

    /**
     * Decodes a raw source region at the given power-of-2 [sampleSize].
     * Returns `null` if closed, unsupported, empty, or decoding fails.
     */
    fun decodeRegion(sourceRect: TileRegionMath.SourceRect, sampleSize: Int): Bitmap? {
        if (sourceRect.isEmpty) return null
        val safeSample = sampleSize.coerceAtLeast(1)
        val key = TileKey(sourceRect.left, sourceRect.top, sourceRect.right, sourceRect.bottom, safeSample)
        cache.get(key)?.let { cached ->
            if (!cached.isRecycled) return cached
        }
        return synchronized(lock) {
            if (closed) return@synchronized null
            val regionDecoder = decoder ?: return@synchronized null
            try {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = safeSample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val rect = Rect(sourceRect.left, sourceRect.top, sourceRect.right, sourceRect.bottom)
                val decoded = regionDecoder.decodeRegion(rect, options) ?: return@synchronized null
                cache.put(key, decoded)
                decoded
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun close() {
        val toCloseDecoder: BitmapRegionDecoder?
        val toClosePfd: ParcelFileDescriptor?
        synchronized(lock) {
            if (closed) return
            closed = true
            toCloseDecoder = decoder
            toClosePfd = descriptor
            decoder = null
            descriptor = null
        }
        cache.clear()
        try {
            toCloseDecoder?.recycle()
        } catch (_: Exception) {
            // Best-effort cleanup.
        }
        try {
            toClosePfd?.close()
        } catch (_: Exception) {
            // Best-effort cleanup.
        }
    }
}
