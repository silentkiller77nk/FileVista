package com.filevista.app.core.format

import com.filevista.app.data.preview.PreviewKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class MagicBytesSnifferTest {

    @Test
    fun detectsValidAndEncryptedPdfAndRejectsMismatch() {
        val validPdf = "%PDF-1.7\n1 0 obj\n<< /Type /Catalog >>\nendobj\n"
            .toByteArray(StandardCharsets.US_ASCII)
        val validResult = MagicBytesSniffer.sniff(validPdf)
        assertEquals(SniffedFormat.PDF, validResult.format)
        assertFalse(validResult.isPasswordProtected)
        assertFalse(validResult.isLikelyCorrupted)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.PDF, validResult))

        val encryptedPdf = "%PDF-1.7\ntrailer << /Size 5 /Encrypt 4 0 R >>\n"
            .toByteArray(StandardCharsets.US_ASCII)
        val encryptedResult = MagicBytesSniffer.sniff(encryptedPdf)
        assertEquals(SniffedFormat.PDF, encryptedResult.format)
        assertTrue(encryptedResult.isPasswordProtected)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.PDF, encryptedResult))

        val nonMatchingPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
        )
        val pngResult = MagicBytesSniffer.sniff(nonMatchingPng)
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.PDF, pngResult))
    }

    @Test
    fun pdfEncryptCheckIgnoresNonDelimitedIdentifierPrefix() {
        val pdf = "%PDF-1.7\n% /EncryptedNote\n1 0 obj\n<<>>\nendobj\n"
            .toByteArray(StandardCharsets.US_ASCII)
        val result = MagicBytesSniffer.sniff(pdf)
        assertEquals(SniffedFormat.PDF, result.format)
        assertFalse(result.isPasswordProtected)
    }

    @Test
    fun detectsValidEncryptedAndTruncatedZipContainers() {
        val validZip = ByteArray(32)
        validZip[0] = 0x50
        validZip[1] = 0x4B
        validZip[2] = 0x03
        validZip[3] = 0x04
        val validResult = MagicBytesSniffer.sniff(validZip)
        assertEquals(SniffedFormat.ZIP_CONTAINER, validResult.format)
        assertFalse(validResult.isPasswordProtected)
        assertFalse(validResult.isLikelyCorrupted)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.DOCX, validResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.ODT, validResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.XLSX, validResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.ODS, validResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.PPTX, validResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.ODP, validResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.DOC, validResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.XLS, validResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.PPT, validResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.RTF, validResult))

        val encryptedZip = validZip.copyOf()
        encryptedZip[6] = 0x01 // general-purpose bit 0
        val encryptedResult = MagicBytesSniffer.sniff(encryptedZip)
        assertEquals(SniffedFormat.ZIP_CONTAINER, encryptedResult.format)
        assertTrue(encryptedResult.isPasswordProtected)
        assertFalse(encryptedResult.isLikelyCorrupted)

        val truncatedZip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        val truncatedResult = MagicBytesSniffer.sniff(truncatedZip)
        assertEquals(SniffedFormat.ZIP_CONTAINER, truncatedResult.format)
        assertTrue(truncatedResult.isLikelyCorrupted)
    }

    @Test
    fun detectsOle2LegacyOfficeAndAgileEncryptedOoxml() {
        val ole2Header = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
        )
        val legacyOle2 = ole2Header + ByteArray(64)
        val legacyResult = MagicBytesSniffer.sniff(legacyOle2)
        assertEquals(SniffedFormat.OLE2_LEGACY_OFFICE, legacyResult.format)
        assertFalse(legacyResult.isPasswordProtected)
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.DOCX, legacyResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.DOC, legacyResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.XLS, legacyResult))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.PPT, legacyResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.ODT, legacyResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.ODS, legacyResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.ODP, legacyResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.RTF, legacyResult))

        val utf16Encrypted = ole2Header +
            ByteArray(16) +
            "EncryptedPackage".toByteArray(StandardCharsets.UTF_16LE)
        val utf16Result = MagicBytesSniffer.sniff(utf16Encrypted)
        assertEquals(SniffedFormat.OLE2_LEGACY_OFFICE, utf16Result.format)
        assertTrue(utf16Result.isPasswordProtected)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.DOCX, utf16Result))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.XLSX, utf16Result))
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.PPTX, utf16Result))

        val asciiEncrypted = ole2Header +
            "EncryptedPackage".toByteArray(StandardCharsets.US_ASCII)
        val asciiResult = MagicBytesSniffer.sniff(asciiEncrypted)
        assertEquals(SniffedFormat.OLE2_LEGACY_OFFICE, asciiResult.format)
        assertTrue(asciiResult.isPasswordProtected)
    }

    @Test
    fun detectsAllRasterFormats() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(SniffedFormat.PNG, MagicBytesSniffer.sniff(png).format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.IMAGE, MagicBytesSniffer.sniff(png)))

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals(SniffedFormat.JPEG, MagicBytesSniffer.sniff(jpeg).format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.IMAGE, MagicBytesSniffer.sniff(jpeg)))

        val webp = "RIFF\u0024\u0000\u0000\u0000WEBP".toByteArray(StandardCharsets.ISO_8859_1)
        assertEquals(SniffedFormat.WEBP, MagicBytesSniffer.sniff(webp).format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.IMAGE, MagicBytesSniffer.sniff(webp)))

        val gif87 = "GIF87a\u0001\u0000".toByteArray(StandardCharsets.ISO_8859_1)
        val gif89 = "GIF89a\u0001\u0000".toByteArray(StandardCharsets.ISO_8859_1)
        assertEquals(SniffedFormat.GIF, MagicBytesSniffer.sniff(gif87).format)
        assertEquals(SniffedFormat.GIF, MagicBytesSniffer.sniff(gif89).format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.IMAGE, MagicBytesSniffer.sniff(gif89)))

        val bmp = byteArrayOf(0x42, 0x4D, 0x36, 0x00, 0x00, 0x00)
        assertEquals(SniffedFormat.BMP, MagicBytesSniffer.sniff(bmp).format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.IMAGE, MagicBytesSniffer.sniff(bmp)))
    }

    @Test
    fun detectsRtfMarkupTextAndEmpty() {
        val rtf = "{\\rtf1\\ansi Hello}".toByteArray(StandardCharsets.US_ASCII)
        val rtfResult = MagicBytesSniffer.sniff(rtf)
        assertEquals(SniffedFormat.RTF, rtfResult.format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.RTF, rtfResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.ODT, rtfResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.ODS, rtfResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.ODP, rtfResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.DOC, rtfResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.XLS, rtfResult))
        assertFalse(MagicBytesSniffer.matchesExpected(PreviewKind.PPT, rtfResult))

        val doctypeHtml = "  <!DOCTYPE html><html><body>hi</body></html>"
            .toByteArray(StandardCharsets.UTF_8)
        assertEquals(SniffedFormat.HTML, MagicBytesSniffer.sniff(doctypeHtml).format)

        val rootHtml = "\uFEFF<html><head></head></html>".toByteArray(StandardCharsets.UTF_8)
        assertEquals(SniffedFormat.HTML, MagicBytesSniffer.sniff(rootHtml).format)

        val directSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>"
            .toByteArray(StandardCharsets.UTF_8)
        assertEquals(SniffedFormat.SVG, MagicBytesSniffer.sniff(directSvg).format)
        assertTrue(MagicBytesSniffer.matchesExpected(PreviewKind.SVG, MagicBytesSniffer.sniff(directSvg)))

        val xmlSvg = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg width=\"10\" height=\"10\"/>"
            .toByteArray(StandardCharsets.UTF_8)
        assertEquals(SniffedFormat.SVG, MagicBytesSniffer.sniff(xmlSvg).format)

        val xml = "<?xml version=\"1.0\"?><root><item/></root>"
            .toByteArray(StandardCharsets.UTF_8)
        assertEquals(SniffedFormat.XML, MagicBytesSniffer.sniff(xml).format)

        val plainText = "Just a regular note.".toByteArray(StandardCharsets.UTF_8)
        assertEquals(SniffedFormat.TEXT_OR_UNKNOWN, MagicBytesSniffer.sniff(plainText).format)

        assertEquals(SniffedFormat.EMPTY, MagicBytesSniffer.sniff(ByteArray(0)).format)
    }

    @Test
    fun matchesExpectedReturnsTrueForPlainTextAndCodeKindsToAvoidFalsePositives() {
        val binaryAndMarkupSniffs = listOf(
            MagicBytesSniffer.sniff("%PDF-1.7\n".toByteArray(StandardCharsets.US_ASCII)),
            MagicBytesSniffer.sniff("<html><body>x</body></html>".toByteArray(StandardCharsets.UTF_8)),
            MagicBytesSniffer.sniff(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)),
            MagicBytesSniffer.sniff("plain text".toByteArray(StandardCharsets.UTF_8))
        )
        val textKinds = listOf(
            PreviewKind.TEXT,
            PreviewKind.CODE,
            PreviewKind.JSON,
            PreviewKind.CSV,
            PreviewKind.MARKDOWN
        )

        textKinds.forEach { kind ->
            binaryAndMarkupSniffs.forEach { sniff ->
                assertTrue(
                    "Expected $kind to match ${sniff.format} without false positive",
                    MagicBytesSniffer.matchesExpected(kind, sniff)
                )
            }
        }
    }

    @Test
    fun sniffStreamHandlesEmptyAndStreamsLargerThanMaxSniffBytes() {
        val emptyResult = MagicBytesSniffer.sniff(ByteArrayInputStream(ByteArray(0)))
        assertEquals(SniffedFormat.EMPTY, emptyResult.format)

        val oversizedPdf = ByteArray(MagicBytesSniffer.MAX_SNIFF_BYTES + 2048) { 'A'.code.toByte() }
        val header = "%PDF-1.7\n".toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(header, 0, oversizedPdf, 0, header.size)
        // Place /Encrypt past the 4096-byte sniff window to confirm bounded reading.
        val lateMarker = "/Encrypt".toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(lateMarker, 0, oversizedPdf, MagicBytesSniffer.MAX_SNIFF_BYTES + 128, lateMarker.size)

        val stream = ByteArrayInputStream(oversizedPdf)
        val result = MagicBytesSniffer.sniff(stream)
        assertEquals(SniffedFormat.PDF, result.format)
        assertFalse(result.isPasswordProtected)
        // Stream was not closed or fully drained by MagicBytesSniffer.
        assertTrue(stream.available() > 0)
    }
}
