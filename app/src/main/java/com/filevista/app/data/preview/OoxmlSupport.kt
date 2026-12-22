package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXNotRecognizedException
import org.xml.sax.SAXNotSupportedException
import org.xml.sax.XMLReader
import org.xml.sax.ext.LexicalHandler
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/**
 * Internal control-flow signal used by the streaming OOXML part parsers.
 *
 * Phase 6B-1 (S1-B): thrown from a SAX handler once a preview ceiling (worksheet rows/columns,
 * shared-string count) has been reached. [OoxmlSupport.parseXmlStream] treats it as normal
 * completion, so a multi-megabyte worksheet can be abandoned mid-stream instead of being fully
 * materialized in memory or rejected by the per-entry preview cap.
 */
internal class EarlyStopParsingException : RuntimeException("XML preview parsing stopped early.")

private const val DECLARATION_LT_BYTE = 0x3C // '<'
private const val DECLARATION_BANG_BYTE = 0x21 // '!'
private val DOCTYPE_KEYWORD = "DOCTYPE".toByteArray(Charsets.US_ASCII)
private val ENTITY_KEYWORD = "ENTITY".toByteArray(Charsets.US_ASCII)

/**
 * Longest forbidden declaration in any supported encoding: `<!DOCTYPE` is 18 bytes in UTF-16.
 * The rolling carry window keeps one byte less than this so a declaration split across two
 * read() chunks is still detected.
 */
private const val MAX_DECLARATION_TOKEN_BYTES = 24

internal object OoxmlSupport {
    private val OLE2_MAGIC = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
    )

    const val DEFAULT_MAX_ENTRY_BYTES = 8 * 1024 * 1024
    const val DEFAULT_MAX_TOTAL_BYTES = 32 * 1024 * 1024
    const val DEFAULT_MAX_ENTRIES = 500
    const val DEFAULT_MAX_COMPRESSION_RATIO = 100L

    /**
     * Phase 6B-1 (S1-B): hard ceiling for one XML part streamed straight from the ZIP into the
     * secure SAX reader. This is the real-time ZIP-bomb bound for entries that are never
     * materialized as a ByteArray.
     */
    const val DEFAULT_MAX_STREAMED_XML_BYTES = 32L * 1024 * 1024

    private const val MIN_RATIO_CHECK_BYTES = 128L * 1024L
    private val FORBIDDEN_DECLARATION_TOKENS = listOf(
        "<!DOCTYPE".toByteArray(Charsets.US_ASCII),
        "<!ENTITY".toByteArray(Charsets.US_ASCII),
        "<!DOCTYPE".toByteArray(Charsets.UTF_16LE),
        "<!ENTITY".toByteArray(Charsets.UTF_16LE),
        "<!DOCTYPE".toByteArray(Charsets.UTF_16BE),
        "<!ENTITY".toByteArray(Charsets.UTF_16BE)
    )

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) bytesRead++
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0) bytesRead += skipped
            return skipped
        }
    }

    fun readZipEntries(
        input: InputStream,
        entryFilter: (String) -> Boolean,
        maxEntryBytes: Int = DEFAULT_MAX_ENTRY_BYTES,
        maxTotalBytes: Int = DEFAULT_MAX_TOTAL_BYTES,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxCompressionRatio: Long = DEFAULT_MAX_COMPRESSION_RATIO
    ): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        streamZipEntries(
            input = input,
            maxEntryBytes = maxEntryBytes,
            maxTotalBytes = maxTotalBytes,
            maxEntries = maxEntries,
            maxCompressionRatio = maxCompressionRatio,
            entryFilter = entryFilter
        ) { name, bytes ->
            entries[name] = bytes
        }
        return entries
    }

    fun streamZipEntries(
        input: InputStream,
        entryFilter: (String) -> Boolean,
        maxEntryBytes: Int = DEFAULT_MAX_ENTRY_BYTES,
        maxTotalBytes: Int = DEFAULT_MAX_TOTAL_BYTES,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxCompressionRatio: Long = DEFAULT_MAX_COMPRESSION_RATIO,
        onEntry: (name: String, bytes: ByteArray) -> Unit
    ) {
        runZipWalk(
            input = input,
            entryFilter = entryFilter,
            maxEntryBytes = maxEntryBytes,
            maxTotalBytes = maxTotalBytes,
            maxEntries = maxEntries,
            maxCompressionRatio = maxCompressionRatio,
            sink = object : EntrySink() {
                override fun acceptBytes(name: String, bytes: ByteArray) = onEntry(name, bytes)
            }
        )
    }

    /**
     * Phase 6B-1 (S1-B): like [streamZipEntries], but entries whose names satisfy [shouldStream]
     * are offered to [onEntryStream] as a live [InputStream] instead of being read into a
     * ByteArray. A caller can then stream-parse a worksheet straight into the secure SAX reader
     * and stop at its preview ceiling, so an uncompressed worksheet larger than
     * [DEFAULT_MAX_ENTRY_BYTES] neither has to fit in memory nor gets rejected outright.
     *
     * Every other guarantee is unchanged: entry count, per-entry and aggregate byte budgets, both
     * compression-ratio guards, OLE2/ZIP header validation and DOCTYPE/ENTITY rejection.
     */
    fun streamZipEntriesWithStreamingXml(
        input: InputStream,
        entryFilter: (String) -> Boolean,
        shouldStream: (String) -> Boolean,
        maxEntryBytes: Int = DEFAULT_MAX_ENTRY_BYTES,
        maxTotalBytes: Int = DEFAULT_MAX_TOTAL_BYTES,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxCompressionRatio: Long = DEFAULT_MAX_COMPRESSION_RATIO,
        onEntryBytes: (name: String, bytes: ByteArray) -> Unit,
        onEntryStream: (name: String, input: InputStream) -> Unit
    ) {
        runZipWalk(
            input = input,
            entryFilter = entryFilter,
            maxEntryBytes = maxEntryBytes,
            maxTotalBytes = maxTotalBytes,
            maxEntries = maxEntries,
            maxCompressionRatio = maxCompressionRatio,
            sink = object : EntrySink() {
                override fun acceptBytes(name: String, bytes: ByteArray) = onEntryBytes(name, bytes)

                override fun acceptStream(name: String, input: InputStream): Boolean {
                    if (!shouldStream(name)) return false
                    onEntryStream(name, input)
                    return true
                }
            }
        )
    }

    /** Destination for a single ZIP entry, either as bytes or as a live stream. */
    private abstract class EntrySink {
        /**
         * Offers the raw entry stream. Returning `true` means the sink consumed the entry (and may
         * have stopped early); returning `false` falls back to the bounded byte read.
         */
        open fun acceptStream(name: String, input: InputStream): Boolean = false

        abstract fun acceptBytes(name: String, bytes: ByteArray)
    }

    private fun runZipWalk(
        input: InputStream,
        entryFilter: (String) -> Boolean,
        maxEntryBytes: Int,
        maxTotalBytes: Int,
        maxEntries: Int,
        maxCompressionRatio: Long,
        sink: EntrySink
    ) {
        val pushback = PushbackInputStream(input, 8)
        val header = ByteArray(8)
        val readCount = readFullyUpTo(pushback, header)
        if (readCount == 0) {
            throw IOException("This file is empty.")
        }
        if (readCount >= OLE2_MAGIC.size && header.copyOf(OLE2_MAGIC.size).contentEquals(OLE2_MAGIC)) {
            throw IOException("This document is encrypted or password-protected and cannot be previewed.")
        }
        if (readCount < 2 || header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
            throw IOException("This file is corrupted or not a valid Office Open XML document.")
        }
        pushback.unread(header, 0, readCount)

        val countingInput = CountingInputStream(pushback)
        var totalBytes = 0L
        var seenEntries = 0
        val scratch = ByteArray(DEFAULT_BUFFER_SIZE)

        try {
            ZipInputStream(countingInput).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    seenEntries++
                    if (seenEntries > maxEntries) {
                        throw IOException("This document contains too many entries to preview safely.")
                    }
                    val normalizedName = entry.name.trimStart('/')
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    if (entryFilter(normalizedName)) {
                        val entryCounter = CountingInputStream(zip)
                        if (sink.acceptStream(normalizedName, entryCounter)) {
                            // The sink consumed the entry itself and may have stopped early; the
                            // remainder is drained allocation-free so the ZIP cursor stays valid.
                            val drained = drainEntry(
                                zip = zip,
                                scratch = scratch,
                                remainingTotalBytes = maxTotalBytes.toLong() - totalBytes
                            )
                            val streamedBytes = entryCounter.bytesRead + drained
                            totalBytes += streamedBytes
                            if (totalBytes > maxTotalBytes.toLong()) {
                                throw IOException("This document exceeds the safe preview memory limit.")
                            }
                            checkCompressionRatio(
                                uncompressedBytes = streamedBytes,
                                compressedBytes = entry.compressedSize,
                                maxCompressionRatio = maxCompressionRatio
                            )
                            checkArchiveCompressionRatio(
                                totalUncompressedBytes = totalBytes,
                                compressedStreamBytes = countingInput.bytesRead,
                                maxCompressionRatio = maxCompressionRatio
                            )
                            zip.closeEntry()
                            continue
                        }
                        if (entry.size > maxEntryBytes.toLong()) {
                            throw IOException("A section of this document exceeds the safe preview size limit.")
                        }
                        val bounded = BoundedInputReader.read(zip, maxEntryBytes)
                        if (bounded.truncated) {
                            throw IOException("A section of this document exceeds the safe preview size limit.")
                        }
                        val entryBytes = bounded.bytes.size.toLong()
                        totalBytes += entryBytes
                        if (totalBytes > maxTotalBytes.toLong()) {
                            throw IOException("This document exceeds the safe preview memory limit.")
                        }
                        checkCompressionRatio(
                            uncompressedBytes = entryBytes,
                            compressedBytes = entry.compressedSize,
                            maxCompressionRatio = maxCompressionRatio
                        )
                        checkArchiveCompressionRatio(
                            totalUncompressedBytes = totalBytes,
                            compressedStreamBytes = countingInput.bytesRead,
                            maxCompressionRatio = maxCompressionRatio
                        )
                        sink.acceptBytes(normalizedName, bounded.bytes)
                    } else {
                        // Phase 6B-1 (S1-B): entries the preview does not need (xl/media/*,
                        // theme*.xml, drawings/*, styles.xml, ...) are drained allocation-free and
                        // bounded by the aggregate memory budget only. They are never materialized,
                        // so the per-entry *preview* cap no longer fires for them -- which was the
                        // source of the misleading "A section of this document exceeds the safe
                        // preview size limit." on small workbooks carrying large embedded media.
                        // The ZIP-bomb defenses are unchanged: aggregate bytes, entry count and both
                        // compression-ratio guards still apply.
                        val entryBytes = drainEntry(
                            zip = zip,
                            scratch = scratch,
                            remainingTotalBytes = maxTotalBytes.toLong() - totalBytes
                        )
                        totalBytes += entryBytes
                        checkCompressionRatio(
                            uncompressedBytes = entryBytes,
                            compressedBytes = entry.compressedSize,
                            maxCompressionRatio = maxCompressionRatio
                        )
                        checkArchiveCompressionRatio(
                            totalUncompressedBytes = totalBytes,
                            compressedStreamBytes = countingInput.bytesRead,
                            maxCompressionRatio = maxCompressionRatio
                        )
                    }
                    zip.closeEntry()
                }
            }
        } catch (error: ZipException) {
            throw IOException("This document is corrupted or has an invalid archive structure.", error)
        } catch (error: IllegalArgumentException) {
            throw IOException("This document is corrupted or has an invalid archive structure.", error)
        }
    }

    fun parseXml(bytes: ByteArray, handler: DefaultHandler) {
        rejectDtdAndEntityDeclarations(bytes)
        val reader = createSecureXmlReader()
        try {
            reader.contentHandler = handler
            reader.parse(InputSource(ByteArrayInputStream(bytes)))
        } catch (error: SAXException) {
            throw IOException("This document contains malformed XML and cannot be previewed.", error)
        }
    }

    /**
     * Phase 6B-1 (S1-B): streams an XML part straight from the ZIP into the secure SAX reader.
     *
     * Guarantees mirror [parseXml] for data that can never be held in memory at once:
     *  - DOCTYPE/ENTITY declarations are rejected fail-closed *while streaming*, in UTF-8,
     *    UTF-16LE and UTF-16BE, including declarations split across two read() chunks;
     *  - a hard streamed-byte ceiling ([DEFAULT_MAX_STREAMED_XML_BYTES]) bounds ZIP-bomb growth
     *    in real time rather than after the fact;
     *  - external entities stay disabled through [createSecureXmlReader], exactly as for [parseXml];
     *  - an [EarlyStopParsingException] raised by the handler is treated as normal completion.
     *
     * The underlying stream is deliberately NOT closed here: the caller owns the ZIP cursor.
     */
    fun parseXmlStream(
        input: InputStream,
        handler: DefaultHandler,
        maxStreamedBytes: Long = DEFAULT_MAX_STREAMED_XML_BYTES
    ) {
        val guard = StreamingXmlGuard(input, maxStreamedBytes)
        val reader = createSecureXmlReader()
        try {
            reader.contentHandler = handler
            reader.parse(InputSource(guard))
        } catch (error: EarlyStopParsingException) {
            // Normal completion: the handler reached its preview ceiling.
        } catch (error: SAXException) {
            val causes = error.causeChain()
            if (causes.any { it is EarlyStopParsingException }) {
                // The parser wrapped our control-flow signal; still normal completion.
                return
            }
            // Re-surface guard rejections (memory ceiling, forbidden declarations) verbatim
            // instead of masking them as a malformed-XML error.
            throw causes.filterIsInstance<IOException>().firstOrNull()
                ?: IOException("This document contains malformed XML and cannot be previewed.", error)
        }
    }

    private fun Throwable.causeChain(): List<Throwable> {
        val chain = mutableListOf<Throwable>()
        var current: Throwable? = this
        while (current != null && chain.none { it === current }) {
            chain.add(current)
            current = current.cause
        }
        return chain
    }

    /**
     * Fail-closed streaming guard for OOXML parts that are never materialized as a ByteArray.
     *
     * Enforces, on every chunk, a hard streamed-byte ceiling and rejects DOCTYPE/ENTITY
     * declarations, preserving the guarantee that [rejectDtdAndEntityDeclarations] provides for
     * in-memory data.
     */
    private class StreamingXmlGuard(
        input: InputStream,
        private val maxStreamedBytes: Long
    ) : FilterInputStream(input) {
        private var streamedBytes = 0L
        private val scanner = ForbiddenDeclarationScanner()
        private val singleByte = ByteArray(1)

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) {
                singleByte[0] = value.toByte()
                account(singleByte, 0, 1)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) account(b, off, count)
            return count
        }

        private fun account(bytes: ByteArray, off: Int, count: Int) {
            streamedBytes += count
            if (streamedBytes > maxStreamedBytes) {
                throw IOException("This document exceeds the safe preview memory limit.")
            }
            scanner.feed(bytes, off, count)
        }

        /**
         * The caller owns the ZIP cursor, so a close must never propagate to the entry stream.
         *
         * SAX parsers routinely close the [InputSource] byte stream once the parse ends (or fails).
         * Because this guard is a [FilterInputStream], that close would otherwise reach the
         * [ZipInputStream] and make every following entry fail with "Stream closed". There is
         * nothing for the guard itself to release, so the close is deliberately swallowed.
         */
        override fun close() = Unit
    }

    /**
     * Rolling-window detector for `<!DOCTYPE` / `<!ENTITY` across chunk boundaries.
     *
     * Retains at most [MAX_DECLARATION_TOKEN_BYTES] - 1 trailing bytes between chunks so a
     * declaration split across two reads is still caught.
     */
    private class ForbiddenDeclarationScanner {
        private var carry = ByteArray(0)

        fun feed(bytes: ByteArray, off: Int, count: Int) {
            val window = ByteArray(carry.size + count)
            System.arraycopy(carry, 0, window, 0, carry.size)
            System.arraycopy(bytes, off, window, carry.size, count)
            if (containsForbiddenDeclaration(window, 0, window.size)) {
                throw IOException("This document contains forbidden DOCTYPE or ENTITY declarations.")
            }
            val keep = (MAX_DECLARATION_TOKEN_BYTES - 1).coerceAtMost(window.size)
            carry = if (keep == window.size) {
                window
            } else {
                window.copyOfRange(window.size - keep, window.size)
            }
        }
    }

    internal fun createSecureXmlReader(
        factory: SAXParserFactory = SAXParserFactory.newInstance()
    ): XMLReader {
        factory.isNamespaceAware = true

        // Mandatory on both Android Expat and desktop Xerces. Fail closed if
        // either parser refuses to disable external entity resolution.
        try {
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (error: Exception) {
            throw IOException("XML parser rejected required external entity protection.", error)
        }

        // Xerces-only hardening is best-effort: Android's Expat parser does not
        // recognize these feature names. Runtime DTD/entity rejection below is
        // mandatory and independent of these optional features.
        trySetOptionalFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        trySetOptionalFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        trySetOptionalFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false)

        val reader = try {
            factory.newSAXParser().xmlReader
        } catch (error: Exception) {
            throw IOException("Unable to initialize a secure XML parser.", error)
        }

        try {
            reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
            reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (error: Exception) {
            throw IOException("XML reader rejected required external entity protection.", error)
        }

        reader.entityResolver = EntityResolver { _, _ ->
            throw SAXException("External entities are not permitted.")
        }

        tryAttachDoctypeBlockingLexicalHandler(reader)
        return reader
    }

    private fun rejectDtdAndEntityDeclarations(bytes: ByteArray) {
        if (FORBIDDEN_DECLARATION_TOKENS.any { containsToken(bytes, it) }) {
            throw IOException("This document contains forbidden DOCTYPE or ENTITY declarations.")
        }
    }

    private fun containsToken(bytes: ByteArray, token: ByteArray): Boolean {
        if (bytes.size < token.size) return false
        outer@ for (start in 0..bytes.size - token.size) {
            for (offset in token.indices) {
                val actual = bytes[start + offset].toInt() and 0xFF
                val expected = token[offset].toInt() and 0xFF
                val matchesIgnoreCase = actual == expected ||
                    (actual in 'A'.code..'Z'.code && expected == actual + 32) ||
                    (actual in 'a'.code..'z'.code && expected == actual - 32)
                if (!matchesIgnoreCase) continue@outer
            }
            return true
        }
        return false
    }

    fun parseRelationships(bytes: ByteArray): Map<String, String> {
        val rels = linkedMapOf<String, String>()
        parseXml(bytes, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                if (name == "Relationship") {
                    val id = attributes.getValue("Id")
                    val target = attributes.getValue("Target")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        rels[id] = target
                    }
                }
            }
        })
        return rels
    }

    fun resolveTarget(baseDir: String, target: String): String {
        val trimmed = target.trimStart('/')
        if (target.startsWith("/")) return trimmed
        val combined = if (baseDir.isEmpty()) trimmed else "${baseDir.trimEnd('/')}/$trimmed"
        val parts = mutableListOf<String>()
        combined.split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    /**
     * Drains the current ZIP entry into a reusable scratch buffer without allocating, counting the
     * bytes consumed.
     *
     * Phase 6B-1 (S1-B): used for entries the preview does not need and for resynchronizing the ZIP
     * cursor after a streaming parse stopped early. Bounded only by the aggregate memory budget,
     * never by the per-entry *preview* cap -- materializing nothing means the per-entry cap has no
     * memory-safety purpose here, and enforcing it produced false "size limit" errors on small
     * workbooks that merely carry large embedded media.
     */
    private fun drainEntry(
        zip: ZipInputStream,
        scratch: ByteArray,
        remainingTotalBytes: Long
    ): Long {
        var entryBytes = 0L
        while (true) {
            val count = zip.read(scratch, 0, scratch.size)
            if (count <= 0) break
            entryBytes += count
            if (entryBytes > remainingTotalBytes) {
                throw IOException("This document exceeds the safe preview memory limit.")
            }
        }
        return entryBytes
    }

    private fun checkCompressionRatio(
        uncompressedBytes: Long,
        compressedBytes: Long,
        maxCompressionRatio: Long
    ) {
        if (uncompressedBytes <= MIN_RATIO_CHECK_BYTES) return
        if (compressedBytes == 0L || (compressedBytes > 0L && uncompressedBytes / compressedBytes > maxCompressionRatio)) {
            throw IOException("This document exceeds the safe compression ratio limit.")
        }
    }

    private fun checkArchiveCompressionRatio(
        totalUncompressedBytes: Long,
        compressedStreamBytes: Long,
        maxCompressionRatio: Long
    ) {
        if (totalUncompressedBytes <= MIN_RATIO_CHECK_BYTES) return
        if (compressedStreamBytes > 0L && totalUncompressedBytes / compressedStreamBytes > maxCompressionRatio) {
            throw IOException("This document exceeds the safe compression ratio limit.")
        }
    }

    private fun readFullyUpTo(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun trySetOptionalFeature(
        factory: SAXParserFactory,
        name: String,
        value: Boolean
    ): Boolean {
        return try {
            factory.setFeature(name, value)
            true
        } catch (_: SAXNotRecognizedException) {
            false
        } catch (_: SAXNotSupportedException) {
            false
        }
    }

    private fun tryAttachDoctypeBlockingLexicalHandler(reader: XMLReader): Boolean {
        val guard = object : LexicalHandler {
            override fun startDTD(name: String?, publicId: String?, systemId: String?) {
                throw SAXException("DOCTYPE declarations are not permitted.")
            }

            override fun endDTD() = Unit
            override fun startEntity(name: String?) = Unit
            override fun endEntity(name: String?) = Unit
            override fun startCDATA() = Unit
            override fun endCDATA() = Unit
            override fun comment(ch: CharArray?, start: Int, length: Int) = Unit
        }
        return try {
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", guard)
            true
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Fail-closed detector for `<!DOCTYPE` / `<!ENTITY` in UTF-8, UTF-16LE and UTF-16BE.
 *
 * Mirrors the byte-level guarantees of the in-memory rejection used by [OoxmlSupport.parseXml] for
 * data that is streamed in chunks rather than held in memory. Matching is case-insensitive, exactly
 * like that in-memory variant, and the scan is anchored on `<` so it stays linear.
 */
private fun containsForbiddenDeclaration(bytes: ByteArray, start: Int, end: Int): Boolean {
    var index = start
    while (index < end) {
        val current = bytes[index].toInt() and 0xFF
        // UTF-8 / single-byte: '<' '!' KEYWORD
        if (current == DECLARATION_LT_BYTE &&
            index + 1 < end &&
            (bytes[index + 1].toInt() and 0xFF) == DECLARATION_BANG_BYTE
        ) {
            if (matchesAsciiKeyword(bytes, index + 2, end, DOCTYPE_KEYWORD) ||
                matchesAsciiKeyword(bytes, index + 2, end, ENTITY_KEYWORD)
            ) {
                return true
            }
        }
        // UTF-16LE: 3C 00 21 00 KEYWORD (low byte first, high byte zero)
        if (current == 0x3C &&
            index + 3 < end &&
            bytes[index + 1].toInt() == 0 &&
            (bytes[index + 2].toInt() and 0xFF) == DECLARATION_BANG_BYTE &&
            bytes[index + 3].toInt() == 0
        ) {
            if (matchesUtf16Keyword(bytes, index + 4, end, DOCTYPE_KEYWORD, littleEndian = true) ||
                matchesUtf16Keyword(bytes, index + 4, end, ENTITY_KEYWORD, littleEndian = true)
            ) {
                return true
            }
        }
        // UTF-16BE: 00 3C 00 21 KEYWORD (high byte first)
        if (current == 0x00 &&
            index + 3 < end &&
            (bytes[index + 1].toInt() and 0xFF) == 0x3C &&
            bytes[index + 2].toInt() == 0 &&
            (bytes[index + 3].toInt() and 0xFF) == DECLARATION_BANG_BYTE
        ) {
            if (matchesUtf16Keyword(bytes, index + 4, end, DOCTYPE_KEYWORD, littleEndian = false) ||
                matchesUtf16Keyword(bytes, index + 4, end, ENTITY_KEYWORD, littleEndian = false)
            ) {
                return true
            }
        }
        index++
    }
    return false
}

private fun matchesAsciiKeyword(
    bytes: ByteArray,
    offset: Int,
    end: Int,
    keyword: ByteArray
): Boolean {
    if (offset + keyword.size > end) return false
    for (position in keyword.indices) {
        if (!matchesAsciiByte(bytes[offset + position].toInt() and 0xFF, keyword[position].toInt() and 0xFF)) {
            return false
        }
    }
    return true
}

private fun matchesUtf16Keyword(
    bytes: ByteArray,
    offset: Int,
    end: Int,
    keyword: ByteArray,
    littleEndian: Boolean
): Boolean {
    if (offset + keyword.size * 2 > end) return false
    val significant = if (littleEndian) 0 else 1
    val padding = if (littleEndian) 1 else 0
    for (position in keyword.indices) {
        val base = offset + position * 2
        if (bytes[base + padding].toInt() != 0) return false
        if (!matchesAsciiByte(bytes[base + significant].toInt() and 0xFF, keyword[position].toInt() and 0xFF)) {
            return false
        }
    }
    return true
}

private fun matchesAsciiByte(actual: Int, expected: Int): Boolean =
    actual == expected ||
        (actual in 'A'.code..'Z'.code && expected == actual + 32) ||
        (actual in 'a'.code..'z'.code && expected == actual - 32)
