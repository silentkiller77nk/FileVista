package com.filevista.app.data.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RuntimeStressTests {

    @Test
    fun ooxmlDefaultLimitsRejectArchiveWithOver500Entries() {
        val entries = (1..600).associate { idx -> "word/extra_$idx.xml" to "<x/>".toByteArray() }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }

        val err = assertThrows(IOException::class.java) {
            OoxmlSupport.readZipEntries(
                input = ByteArrayInputStream(out.toByteArray()),
                entryFilter = { it == "word/document.xml" }
            )
        }
        assertTrue(err.message?.contains("too many entries", ignoreCase = true) == true)
    }

    @Test
    fun csvParserCapsHugeSingleLineCellAndAvoidsSplittingSurrogates() {
        val hugeLine = "a".repeat(600 * 1024)
        val hugeResult = CsvParser.parse(hugeLine)
        assertTrue(hugeResult.truncated)
        assertEquals(1, hugeResult.rows.size)
        assertEquals(1, hugeResult.rows[0].size)
        assertEquals(CsvParser.DEFAULT_MAX_CELL_CHARS, hugeResult.rows[0][0].length)
        assertTrue(hugeResult.rows[0][0].endsWith("…"))

        // Surrogate boundary: 999 ASCII + 2-char surrogate emoji at position 999..1000
        val boundaryCsv = "a".repeat(CsvParser.DEFAULT_MAX_CELL_CHARS - 1) + "🙂tail"
        val boundaryResult = CsvParser.parse(boundaryCsv)
        assertTrue(boundaryResult.truncated)
        val cell = boundaryResult.rows[0][0]
        assertTrue(cell.endsWith("…"))
        assertFalse(Character.isHighSurrogate(cell[cell.length - 2]))
    }

    @Test
    fun decodeUtf8BytesTrimsIncompleteMultiByteSequencesAt512KbLimit() {
        val limit = 512 * 1024
        // Build >512 KB text where a 3-byte Tamil character 'த' (E0 AE A4) straddles the 512 KB boundary
        val prefix = ByteArray(limit - 1) { 'A'.code.toByte() }
        val tamilChar = "தமிழ்".toByteArray(StandardCharsets.UTF_8)
        val tail = ByteArray(512 * 1024) { 'B'.code.toByte() }
        val combined = prefix + tamilChar + tail

        val bounded = BoundedInputReader.read(ByteArrayInputStream(combined), limit)
        assertTrue(bounded.truncated)
        assertEquals(limit, bounded.bytes.size)

        val decoded = FilePreviewRepository.decodeUtf8Bytes(bounded.bytes, truncated = bounded.truncated)
        assertEquals(limit - 1, decoded.length)
        assertFalse(decoded.contains('\uFFFD'))

        // Also test 4-byte emoji surrogate pair straddling the cut boundary (2 bytes kept, 2 cut)
        val prefixEmoji = ByteArray(limit - 2) { 'X'.code.toByte() }
        val emojiBytes = "🙂".toByteArray(StandardCharsets.UTF_8) // 4 bytes
        val boundedEmoji = BoundedInputReader.read(
            ByteArrayInputStream(prefixEmoji + emojiBytes + tail),
            limit
        )
        assertTrue(boundedEmoji.truncated)
        val decodedEmoji = FilePreviewRepository.decodeUtf8Bytes(
            boundedEmoji.bytes,
            truncated = boundedEmoji.truncated
        )
        assertEquals(limit - 2, decodedEmoji.length)
    }

    @Test
    fun calculateInSampleSizeBoundsHugePixelImagesWithinSafeDimensionsAndPixels() {
        assertEquals(1, FilePreviewRepository.calculateInSampleSize(128, 128))
        assertEquals(2, FilePreviewRepository.calculateInSampleSize(3160, 3160))
        assertEquals(8, FilePreviewRepository.calculateInSampleSize(16384, 16384))
        assertEquals(16, FilePreviewRepository.calculateInSampleSize(16385, 16385))

        listOf(3160 to 3160, 16384 to 16384, 16385 to 16385, 20000 to 500).forEach { (w, h) ->
            val sample = FilePreviewRepository.sampleSize(w, h)
            val sampledW = (w + sample - 1) / sample
            val sampledH = (h + sample - 1) / sample
            assertTrue("Expected $sampledW <= 2048 for ${w}x$h", sampledW <= 2048)
            assertTrue("Expected $sampledH <= 2048 for ${w}x$h", sampledH <= 2048)
            assertTrue("Expected pixels <= 4_194_304 for ${w}x$h", sampledW.toLong() * sampledH <= 4_194_304L)
        }
    }
}
