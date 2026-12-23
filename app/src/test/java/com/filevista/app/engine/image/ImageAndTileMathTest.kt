package com.filevista.app.engine.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageAndTileMathTest {

    @Test
    fun formatMegapixelsAndLabelHandleStandardSmallAndInvalidDimensions() {
        assertEquals(8.2944, formatMegapixels(3840, 2160), 0.0001)
        assertEquals("8.3 MP", formatMegapixelsLabel(formatMegapixels(3840, 2160)))

        assertEquals(0.004096, formatMegapixels(64, 64), 0.000001)
        assertEquals("< 0.1 MP", formatMegapixelsLabel(formatMegapixels(64, 64)))

        assertEquals(0.0, formatMegapixels(0, 100), 0.0)
        assertEquals(0.0, formatMegapixels(-50, 100), 0.0)
        assertEquals("", formatMegapixelsLabel(0.0))
        assertEquals("", formatMegapixelsLabel(-1.0))
    }

    @Test
    fun formatExposureTimeFormatsFractionsSecondsAndInvalidInputs() {
        assertEquals("1/125s", formatExposureTime("0.008"))
        assertEquals("1/1000s", formatExposureTime("0.001"))
        assertEquals("2.5s", formatExposureTime("2.5"))
        assertEquals("1.0s", formatExposureTime("1"))
        assertEquals("custom", formatExposureTime("custom"))
        assertNull(formatExposureTime(null))
        assertNull(formatExposureTime("   "))
        assertNull(formatExposureTime("0"))
        assertNull(formatExposureTime("-0.5"))
    }

    @Test
    fun normalizeDegreesHandlesNegativeOverflowAndStandardAngles() {
        assertEquals(0, TileRegionMath.normalizeDegrees(0))
        assertEquals(90, TileRegionMath.normalizeDegrees(90))
        assertEquals(180, TileRegionMath.normalizeDegrees(180))
        assertEquals(270, TileRegionMath.normalizeDegrees(270))
        assertEquals(0, TileRegionMath.normalizeDegrees(360))
        assertEquals(270, TileRegionMath.normalizeDegrees(-90))
        assertEquals(90, TileRegionMath.normalizeDegrees(450))
        assertEquals(0, TileRegionMath.normalizeDegrees(45))
    }

    @Test
    fun orientedDimensionsSwapsWidthAndHeightForQuarterTurns() {
        assertEquals(4000 to 3000, TileRegionMath.orientedDimensions(4000, 3000, 0))
        assertEquals(4000 to 3000, TileRegionMath.orientedDimensions(4000, 3000, 180))
        assertEquals(3000 to 4000, TileRegionMath.orientedDimensions(4000, 3000, 90))
        assertEquals(3000 to 4000, TileRegionMath.orientedDimensions(4000, 3000, 270))
        assertEquals(3000 to 4000, TileRegionMath.orientedDimensions(4000, 3000, -90))
    }

    @Test
    fun optimalSampleSizeReturnsOneAtHighZoomAndPowerOfTwoWhenZoomedOut() {
        // Zoomed in: source region <= 2x screen target -> lossless 1:1 native decode
        assertEquals(1, TileRegionMath.optimalSampleSize(800, 1080))
        assertEquals(1, TileRegionMath.optimalSampleSize(1080, 1080))
        assertEquals(1, TileRegionMath.optimalSampleSize(2000, 1080))

        // Zoomed out: largest power-of-2 keeping decoded size >= target
        assertEquals(2, TileRegionMath.optimalSampleSize(2400, 1080))
        assertEquals(4, TileRegionMath.optimalSampleSize(4800, 1080))
        assertEquals(8, TileRegionMath.optimalSampleSize(9600, 1080))

        // Zero / negative guards
        assertEquals(1, TileRegionMath.optimalSampleSize(0, 1080))
        assertEquals(1, TileRegionMath.optimalSampleSize(4000, 0))
    }

    @Test
    fun mapViewportToRawRectMapsCornersAcrossAllRotations() {
        // Full viewport covers entire raw image for any rotation
        listOf(0, 90, 180, 270).forEach { deg ->
            val full = TileRegionMath.mapViewportToRawRect(
                rawWidth = 1000,
                rawHeight = 500,
                orientationDegrees = deg,
                isFlipped = false,
                viewportLeftNorm = 0f,
                viewportTopNorm = 0f,
                viewportRightNorm = 1f,
                viewportBottomNorm = 1f
            )
            assertEquals(TileRegionMath.SourceRect(0, 0, 1000, 500), full)
            assertFalse(full.isEmpty)
        }

        // Top-left quadrant (0..0.5, 0..0.5) at 0 degrees -> raw (0..500, 0..250)
        assertEquals(
            TileRegionMath.SourceRect(0, 0, 500, 250),
            TileRegionMath.mapViewportToRawRect(1000, 500, 0, false, 0f, 0f, 0.5f, 0.5f)
        )

        // At 90 deg, display top-left maps to raw bottom-left (0..500, 250..500)
        assertEquals(
            TileRegionMath.SourceRect(0, 250, 500, 500),
            TileRegionMath.mapViewportToRawRect(1000, 500, 90, false, 0f, 0f, 0.5f, 0.5f)
        )

        // At 180 deg, display top-left maps to raw bottom-right (500..1000, 250..500)
        assertEquals(
            TileRegionMath.SourceRect(500, 250, 1000, 500),
            TileRegionMath.mapViewportToRawRect(1000, 500, 180, false, 0f, 0f, 0.5f, 0.5f)
        )

        // At 270 deg, display top-left maps to raw top-right (500..1000, 0..250)
        assertEquals(
            TileRegionMath.SourceRect(500, 0, 1000, 250),
            TileRegionMath.mapViewportToRawRect(1000, 500, 270, false, 0f, 0f, 0.5f, 0.5f)
        )
    }

    @Test
    fun mapViewportToRawRectClampsOutOfRangeAndFlippedCoordinates() {
        val clamped = TileRegionMath.mapViewportToRawRect(
            rawWidth = 800,
            rawHeight = 600,
            orientationDegrees = 0,
            isFlipped = true,
            viewportLeftNorm = -0.5f,
            viewportTopNorm = -0.2f,
            viewportRightNorm = 0.25f,
            viewportBottomNorm = 1.5f
        )
        // Flipped x in [0, 0.25] maps to raw x in [0.75, 1.0] -> [600, 800]
        assertEquals(TileRegionMath.SourceRect(600, 0, 800, 600), clamped)

        val empty = TileRegionMath.mapViewportToRawRect(0, 600, 0, false, 0f, 0f, 1f, 1f)
        assertTrue(empty.isEmpty)
    }
}
