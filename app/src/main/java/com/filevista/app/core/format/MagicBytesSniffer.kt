package com.filevista.app.core.format

import com.filevista.app.data.preview.PreviewKind
import java.io.InputStream
import java.nio.charset.StandardCharsets

enum class SniffedFormat {
    PDF,
    ZIP_CONTAINER,
    OLE2_LEGACY_OFFICE,
    PNG,
    JPEG,
    WEBP,
    GIF,
    BMP,
    RTF,
    SVG,
    XML,
    HTML,
    TEXT_OR_UNKNOWN,
    EMPTY
}

data class SniffResult(
    val format: SniffedFormat,
    val isPasswordProtected: Boolean = false,
    val isLikelyCorrupted: Boolean = false,
    val detail: String? = null
)

/**
 * Pure Kotlin header inspector reading at most [MAX_SNIFF_BYTES] bytes.
 * Never allocates large buffers or closes caller-owned streams.
 */
object MagicBytesSniffer {
    const val MAX_SNIFF_BYTES = 4096

    private val PDF_MAGIC = "%PDF-".toByteArray(StandardCharsets.US_ASCII)
    private val PDF_ENCRYPT_MARKER = "/Encrypt".toByteArray(StandardCharsets.US_ASCII)
    private val ZIP_LOCAL_HEADER_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val ZIP_EMPTY_ARCHIVE_MAGIC = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
    private val OLE2_MAGIC = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
    )
    private val ENCRYPTED_PACKAGE_ASCII = "EncryptedPackage".toByteArray(StandardCharsets.US_ASCII)
    private val ENCRYPTED_PACKAGE_UTF16LE = "EncryptedPackage".toByteArray(StandardCharsets.UTF_16LE)
    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val RIFF_MAGIC = "RIFF".toByteArray(StandardCharsets.US_ASCII)
    private val WEBP_MAGIC = "WEBP".toByteArray(StandardCharsets.US_ASCII)
    private val GIF87A_MAGIC = "GIF87a".toByteArray(StandardCharsets.US_ASCII)
    private val GIF89A_MAGIC = "GIF89a".toByteArray(StandardCharsets.US_ASCII)
    private val BMP_MAGIC = byteArrayOf(0x42, 0x4D)
    private val RTF_MAGIC = "{\\rtf".toByteArray(StandardCharsets.US_ASCII)
    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    private val ENCRYPTED_PDF_HINT_BYTES = MAX_SNIFF_BYTES
    private val ZIP_MIN_LOCAL_HEADER_BYTES = 30
    private val ZIP_GENERAL_PURPOSE_FLAG_OFFSET = 6
    private val ZIP_FLAG_ENCRYPTED_BIT = 0x0001

    /**
     * Reads up to [MAX_SNIFF_BYTES] bytes from [input] and classifies the header.
     * The caller remains responsible for closing [input].
     */
    fun sniff(input: InputStream): SniffResult {
        val buffer = ByteArray(MAX_SNIFF_BYTES)
        var totalRead = 0
        while (totalRead < MAX_SNIFF_BYTES) {
            val read = input.read(buffer, totalRead, MAX_SNIFF_BYTES - totalRead)
            if (read <= 0) break
            totalRead += read
        }
        return sniff(if (totalRead == buffer.size) buffer else buffer.copyOf(totalRead))
    }

    /**
     * Classifies a file header using at most the first [MAX_SNIFF_BYTES] bytes of [bytes].
     */
    fun sniff(bytes: ByteArray): SniffResult {
        if (bytes.isEmpty()) {
            return SniffResult(format = SniffedFormat.EMPTY, detail = "Empty input.")
        }
        val length = bytes.size.coerceAtMost(MAX_SNIFF_BYTES)

        if (startsWith(bytes, length, PDF_MAGIC)) {
            val hasEncrypt = containsPdfEncryptMarker(bytes, length.coerceAtMost(ENCRYPTED_PDF_HINT_BYTES))
            return SniffResult(
                format = SniffedFormat.PDF,
                isPasswordProtected = hasEncrypt,
                detail = if (hasEncrypt) "PDF header contains /Encrypt marker." else null
            )
        }

        if (startsWith(bytes, length, ZIP_LOCAL_HEADER_MAGIC)) {
            if (length < ZIP_MIN_LOCAL_HEADER_BYTES) {
                return SniffResult(
                    format = SniffedFormat.ZIP_CONTAINER,
                    isLikelyCorrupted = true,
                    detail = "Truncated ZIP local file header."
                )
            }
            val flags = (bytes[ZIP_GENERAL_PURPOSE_FLAG_OFFSET].toInt() and 0xFF) or
                ((bytes[ZIP_GENERAL_PURPOSE_FLAG_OFFSET + 1].toInt() and 0xFF) shl 8)
            val encrypted = (flags and ZIP_FLAG_ENCRYPTED_BIT) != 0
            return SniffResult(
                format = SniffedFormat.ZIP_CONTAINER,
                isPasswordProtected = encrypted,
                detail = if (encrypted) "ZIP general-purpose bit 0 (encrypted) is set." else null
            )
        }

        if (startsWith(bytes, length, ZIP_EMPTY_ARCHIVE_MAGIC)) {
            return SniffResult(
                format = SniffedFormat.ZIP_CONTAINER,
                detail = "Empty ZIP container."
            )
        }

        if (startsWith(bytes, length, OLE2_MAGIC)) {
            val encrypted = indexOf(bytes, length, ENCRYPTED_PACKAGE_UTF16LE) >= 0 ||
                indexOf(bytes, length, ENCRYPTED_PACKAGE_ASCII) >= 0
            return SniffResult(
                format = SniffedFormat.OLE2_LEGACY_OFFICE,
                isPasswordProtected = encrypted,
                detail = if (encrypted) {
                    "OLE2 container reports EncryptedPackage (password-protected Office document)."
                } else {
                    "Legacy binary Office OLE2 container."
                }
            )
        }

        if (startsWith(bytes, length, PNG_MAGIC)) {
            return SniffResult(format = SniffedFormat.PNG)
        }
        if (startsWith(bytes, length, JPEG_MAGIC)) {
            return SniffResult(format = SniffedFormat.JPEG)
        }
        if (length >= 12 &&
            startsWith(bytes, length, RIFF_MAGIC, offset = 0) &&
            startsWith(bytes, length, WEBP_MAGIC, offset = 8)
        ) {
            return SniffResult(format = SniffedFormat.WEBP)
        }
        if (startsWith(bytes, length, GIF87A_MAGIC) || startsWith(bytes, length, GIF89A_MAGIC)) {
            return SniffResult(format = SniffedFormat.GIF)
        }
        if (startsWith(bytes, length, BMP_MAGIC)) {
            return SniffResult(format = SniffedFormat.BMP)
        }

        val textStart = skipBomAndWhitespace(bytes, length)
        if (textStart >= length) {
            return SniffResult(format = SniffedFormat.TEXT_OR_UNKNOWN)
        }

        if (startsWithIgnoreCaseAscii(bytes, length, RTF_MAGIC, textStart)) {
            return SniffResult(format = SniffedFormat.RTF)
        }

        val prefixAscii = String(bytes, textStart, length - textStart, StandardCharsets.ISO_8859_1)
        val loweredPrefix = prefixAscii.lowercase()
        if (loweredPrefix.startsWith("<!doctype html") || loweredPrefix.startsWith("<html")) {
            return SniffResult(format = SniffedFormat.HTML)
        }
        if (loweredPrefix.startsWith("<svg")) {
            return SniffResult(format = SniffedFormat.SVG)
        }
        if (loweredPrefix.startsWith("<?xml")) {
            return if (containsSvgElementTag(loweredPrefix)) {
                SniffResult(format = SniffedFormat.SVG)
            } else {
                SniffResult(format = SniffedFormat.XML)
            }
        }
        if (loweredPrefix.startsWith("<!--")) {
            if (containsHtmlRootTag(loweredPrefix)) {
                return SniffResult(format = SniffedFormat.HTML)
            }
            if (containsSvgElementTag(loweredPrefix)) {
                return SniffResult(format = SniffedFormat.SVG)
            }
        }

        return SniffResult(format = SniffedFormat.TEXT_OR_UNKNOWN)
    }

    /**
     * Checks whether a sniffed header is compatible with an expected [PreviewKind].
     * Plain text and code kinds intentionally return `true` to avoid false positives on
     * source files or notes containing markup/header literals.
     */
    fun matchesExpected(expected: PreviewKind, sniff: SniffResult): Boolean = when (expected) {
        PreviewKind.PDF -> sniff.format == SniffedFormat.PDF
        PreviewKind.DOCX,
        PreviewKind.ODT,
        PreviewKind.XLSX,
        PreviewKind.ODS,
        PreviewKind.PPTX,
        PreviewKind.ODP -> sniff.format == SniffedFormat.ZIP_CONTAINER ||
            (sniff.format == SniffedFormat.OLE2_LEGACY_OFFICE && sniff.isPasswordProtected)
        PreviewKind.RTF -> sniff.format == SniffedFormat.RTF
        PreviewKind.DOC,
        PreviewKind.XLS,
        PreviewKind.PPT -> sniff.format == SniffedFormat.OLE2_LEGACY_OFFICE
        PreviewKind.IMAGE -> sniff.format == SniffedFormat.PNG ||
            sniff.format == SniffedFormat.JPEG ||
            sniff.format == SniffedFormat.WEBP ||
            sniff.format == SniffedFormat.GIF ||
            sniff.format == SniffedFormat.BMP
        PreviewKind.SVG -> sniff.format == SniffedFormat.SVG || sniff.format == SniffedFormat.XML
        PreviewKind.XML -> sniff.format == SniffedFormat.XML ||
            sniff.format == SniffedFormat.SVG ||
            sniff.format == SniffedFormat.TEXT_OR_UNKNOWN
        PreviewKind.HTML -> sniff.format == SniffedFormat.HTML ||
            sniff.format == SniffedFormat.XML ||
            sniff.format == SniffedFormat.TEXT_OR_UNKNOWN
        PreviewKind.TEXT,
        PreviewKind.MARKDOWN,
        PreviewKind.JSON,
        PreviewKind.CSV,
        PreviewKind.CODE -> true
        PreviewKind.UNSUPPORTED -> false
    }

    private fun startsWith(
        bytes: ByteArray,
        length: Int,
        prefix: ByteArray,
        offset: Int = 0
    ): Boolean {
        if (offset < 0 || offset + prefix.size > length) return false
        for (i in prefix.indices) {
            if (bytes[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun startsWithIgnoreCaseAscii(
        bytes: ByteArray,
        length: Int,
        prefix: ByteArray,
        offset: Int
    ): Boolean {
        if (offset < 0 || offset + prefix.size > length) return false
        for (i in prefix.indices) {
            val actual = toLowerAscii(bytes[offset + i].toInt() and 0xFF)
            val expected = toLowerAscii(prefix[i].toInt() and 0xFF)
            if (actual != expected) return false
        }
        return true
    }

    private fun containsPdfEncryptMarker(bytes: ByteArray, length: Int): Boolean {
        var searchFrom = 0
        while (searchFrom <= length - PDF_ENCRYPT_MARKER.size) {
            val idx = indexOf(bytes, length, PDF_ENCRYPT_MARKER, searchFrom)
            if (idx < 0) return false
            val after = idx + PDF_ENCRYPT_MARKER.size
            if (after >= length || isPdfDelimiterOrWhitespace(bytes[after].toInt() and 0xFF)) {
                return true
            }
            searchFrom = after
        }
        return false
    }

    private fun isPdfDelimiterOrWhitespace(value: Int): Boolean =
        value <= 0x20 || value == '/'.code || value == '<'.code || value == '>'.code ||
            value == '['.code || value == ']'.code || value == '('.code || value == ')'.code

    private fun indexOf(
        bytes: ByteArray,
        length: Int,
        needle: ByteArray,
        startOffset: Int = 0
    ): Int {
        if (needle.isEmpty() || startOffset < 0) return -1
        val limit = length - needle.size
        var i = startOffset
        while (i <= limit) {
            var matched = true
            for (j in needle.indices) {
                if (bytes[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
            i++
        }
        return -1
    }

    private fun skipBomAndWhitespace(bytes: ByteArray, length: Int): Int {
        var idx = if (startsWith(bytes, length, UTF8_BOM)) UTF8_BOM.size else 0
        while (idx < length) {
            val b = bytes[idx].toInt() and 0xFF
            if (b == ' '.code || b == '\t'.code || b == '\r'.code || b == '\n'.code) {
                idx++
            } else {
                break
            }
        }
        return idx
    }

    private fun containsSvgElementTag(loweredPrefix: String): Boolean {
        var searchFrom = 0
        while (searchFrom < loweredPrefix.length) {
            val idx = loweredPrefix.indexOf("<svg", searchFrom)
            if (idx < 0) return false
            val after = idx + 4
            if (after >= loweredPrefix.length) return true
            val boundary = loweredPrefix[after]
            if (boundary == ' ' || boundary == '\t' || boundary == '\r' || boundary == '\n' ||
                boundary == '>' || boundary == '/' || boundary == ':'
            ) {
                return true
            }
            searchFrom = after
        }
        return false
    }

    private fun containsHtmlRootTag(loweredPrefix: String): Boolean =
        loweredPrefix.contains("<!doctype html") || loweredPrefix.contains("<html")

    private fun toLowerAscii(value: Int): Int =
        if (value in 'A'.code..'Z'.code) value + 32 else value
}
