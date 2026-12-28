package com.filevista.app.engine.presentation

import com.filevista.app.core.io.Ole2Container
import com.filevista.app.data.preview.PreviewContent
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin parser for legacy Microsoft PowerPoint binary presentations (`.ppt`, PPT 97–2003).
 * Uses [Ole2Container] and walks PPT container/atom records iteratively with strict bounds.
 */
object LegacyPptParser {
    const val DEFAULT_MAX_SLIDES = 100
    const val MAX_SHAPE_CHARS = 32_768
    private const val MAX_DEPTH = 32
    private const val MAX_RECORDS = 100_000

    private const val ENCRYPTED_MESSAGE = "This PPT file is password-protected."
    private const val INVALID_MESSAGE = "Invalid or corrupted PPT file."

    private const val REC_SLIDE_CONTAINER = 0x03EE       // 1006
    private const val REC_PP_DRAWING = 0x040C            // 1036 (Escher drawing container)
    private const val REC_NOTES_CONTAINER = 0x03F0       // 1008
    private const val REC_NOTES_ATOM = 0x03F1            // 1009
    private const val REC_SLIDE_PERSIST_ATOM = 0x03F3    // 1011
    private const val REC_SLIDE_LIST_WITH_TEXT = 0x0FF0  // 4080
    private const val REC_TEXT_CHARS_ATOM = 0x0FA0       // 4000 (UTF-16LE)
    private const val REC_TEXT_BYTES_ATOM = 0x0FA8       // 4008 (CP1252)
    private const val REC_CSTRING = 0x0FBA               // 4026 (UTF-16LE)
    private const val REC_CRYPT_SESSION_10 = 0x2F14      // Encrypted PPT marker

    private const val ENCRYPTED_CURRENT_USER_TOKEN = 0xF3D1C4DF.toInt()

    private val CP1252_HIGH = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178'
    )

    private enum class FrameKind {
        OTHER,
        SLIDE,
        NOTES,
        SLIDE_LIST
    }

    private data class WalkFrame(
        var cursor: Int,
        val end: Int,
        val kind: FrameKind,
        val ownerIndex: Int
    )

    private class ParsedNote(
        var slideIdRef: Long = 0L,
        val lines: MutableList<String> = mutableListOf()
    )

    fun parse(
        input: InputStream,
        maxSlides: Int = DEFAULT_MAX_SLIDES
    ): PreviewContent.Pptx {
        val container = Ole2Container.open(input)
        return parse(container, maxSlides)
    }

    fun parse(
        bytes: ByteArray,
        maxSlides: Int = DEFAULT_MAX_SLIDES
    ): PreviewContent.Pptx {
        val container = Ole2Container.open(bytes)
        return parse(container, maxSlides)
    }

    private fun parse(container: Ole2Container, maxSlides: Int): PreviewContent.Pptx {
        if (container.isEncryptedOoxmlPackage() || container.hasStream("EncryptedSummary")) {
            throw IOException(ENCRYPTED_MESSAGE)
        }
        val currentUser = container.readStream("Current User")
        if (currentUser != null && isCurrentUserEncrypted(currentUser)) {
            throw IOException(ENCRYPTED_MESSAGE)
        }

        val stream = container.readStream("PowerPoint Document")
            ?: container.listStreamNames()
                .firstOrNull { name ->
                    name.replace("\u0000", "").trim().equals("PowerPoint Document", ignoreCase = true)
                }
                ?.let { container.readStream(it) }
            ?: throw IOException(INVALID_MESSAGE)
        if (stream.size < 8) {
            throw IOException(INVALID_MESSAGE)
        }

        val slideContainers = mutableListOf<MutableList<String>>()
        val slideIdsByOrder = mutableListOf<Long>()
        val slideListBuckets = mutableListOf<MutableList<String>>()
        val notesList = mutableListOf<ParsedNote>()
        val topLevelFallback = mutableListOf<String>()

        var recordsSeen = 0
        val stack = ArrayDeque<WalkFrame>()
        stack.addLast(WalkFrame(cursor = 0, end = stream.size, kind = FrameKind.OTHER, ownerIndex = -1))

        while (stack.isNotEmpty() && recordsSeen < MAX_RECORDS) {
            val frame = stack.last()
            if (frame.cursor < 0 || frame.cursor.toLong() + 8L > frame.end.toLong()) {
                stack.removeLast()
                continue
            }
            val recStart = frame.cursor
            val verAndInst = readUInt16LE(stream, recStart)
            val recVer = verAndInst and 0x0F
            val recInst = verAndInst ushr 4
            val recType = readUInt16LE(stream, recStart + 2)
            val recLenLong = readUInt32LE(stream, recStart + 4)
            val dataStartLong = recStart.toLong() + 8L
            val dataEndLong = dataStartLong + recLenLong
            val dataStart = dataStartLong.toInt()
            val isContainer = recVer == 0x0F || recType == REC_PP_DRAWING
            val dataEnd = if (dataEndLong < dataStartLong || dataEndLong > frame.end.toLong()) {
                if (isContainer) {
                    // Real-world PPT files saved with incremental edits can slightly overshoot
                    // container length; clamp container bounds to parent end safely.
                    frame.end
                } else {
                    // Corrupt/truncated trailing atom; stop descending this container safely.
                    stack.removeLast()
                    continue
                }
            } else {
                dataEndLong.toInt()
            }
            frame.cursor = dataEnd
            recordsSeen++

            if (recType == REC_CRYPT_SESSION_10) {
                throw IOException(ENCRYPTED_MESSAGE)
            }

            if (isContainer) {
                if (stack.size >= MAX_DEPTH) continue
                when (recType) {
                    REC_SLIDE_CONTAINER -> {
                        val idx = slideContainers.size
                        slideContainers.add(mutableListOf())
                        stack.addLast(WalkFrame(dataStart, dataEnd, FrameKind.SLIDE, idx))
                    }
                    REC_NOTES_CONTAINER -> {
                        val idx = notesList.size
                        notesList.add(ParsedNote())
                        stack.addLast(WalkFrame(dataStart, dataEnd, FrameKind.NOTES, idx))
                    }
                    REC_SLIDE_LIST_WITH_TEXT -> {
                        // Instance 0 holds slides; other instances (masters=1, notes=2) must not
                        // pollute slide buckets or slideIdsByOrder.
                        if (recInst == 0) {
                            stack.addLast(WalkFrame(dataStart, dataEnd, FrameKind.SLIDE_LIST, -1))
                        }
                    }
                    else -> {
                        stack.addLast(WalkFrame(dataStart, dataEnd, frame.kind, frame.ownerIndex))
                    }
                }
            } else {
                when (recType) {
                    REC_NOTES_ATOM -> {
                        if (frame.kind == FrameKind.NOTES && frame.ownerIndex in notesList.indices && dataEnd - dataStart >= 4) {
                            notesList[frame.ownerIndex].slideIdRef = readUInt32LE(stream, dataStart)
                        }
                    }
                    REC_SLIDE_PERSIST_ATOM -> {
                        if (frame.kind == FrameKind.SLIDE_LIST) {
                            if (dataEnd - dataStart >= 16) {
                                val slideId = readUInt32LE(stream, dataStart + 12)
                                if (slideId != 0L) slideIdsByOrder.add(slideId)
                            }
                            slideListBuckets.add(mutableListOf())
                        }
                    }
                    REC_TEXT_CHARS_ATOM, REC_CSTRING -> {
                        val decoded = decodeUtf16Atom(stream, dataStart, dataEnd)
                        routeText(decoded, frame, slideContainers, slideListBuckets, notesList, topLevelFallback)
                    }
                    REC_TEXT_BYTES_ATOM -> {
                        val decoded = decodeCp1252Atom(stream, dataStart, dataEnd)
                        routeText(decoded, frame, slideContainers, slideListBuckets, notesList, topLevelFallback)
                    }
                }
            }
        }

        val nonEmptySlideContainers = slideContainers.filter { it.isNotEmpty() }
        val nonEmptySlideList = slideListBuckets.filter { it.isNotEmpty() }
        val rawSlides: List<List<String>> = when {
            nonEmptySlideContainers.isNotEmpty() && nonEmptySlideList.isNotEmpty() -> {
                if (slideListBuckets.size == slideContainers.size) {
                    slideListBuckets.indices.mapNotNull { idx ->
                        val merged = LinkedHashSet<String>()
                        merged.addAll(slideListBuckets[idx])
                        merged.addAll(slideContainers[idx])
                        merged.toList().ifEmpty { null }
                    }
                } else if (nonEmptySlideList.size >= nonEmptySlideContainers.size) {
                    nonEmptySlideList.mapIndexed { idx, listTexts ->
                        val merged = LinkedHashSet<String>()
                        merged.addAll(listTexts)
                        nonEmptySlideContainers.getOrNull(idx)?.let { merged.addAll(it) }
                        merged.toList()
                    }
                } else {
                    nonEmptySlideContainers.mapIndexed { idx, containerTexts ->
                        val merged = LinkedHashSet<String>()
                        merged.addAll(containerTexts)
                        nonEmptySlideList.getOrNull(idx)?.let { merged.addAll(it) }
                        merged.toList()
                    }
                }
            }
            nonEmptySlideContainers.isNotEmpty() -> nonEmptySlideContainers
            nonEmptySlideList.isNotEmpty() -> nonEmptySlideList
            topLevelFallback.isNotEmpty() -> listOf(topLevelFallback)
            slideContainers.isNotEmpty() -> slideContainers.map { emptyList() }
            else -> emptyList()
        }

        if (rawSlides.isEmpty()) {
            throw IOException("This PPT presentation contains no readable slides.")
        }

        val notesBySlideId = notesList
            .filter { it.slideIdRef != 0L && it.lines.isNotEmpty() }
            .associate { it.slideIdRef to it.lines.joinToString("\n").trim() }

        val effectiveMax = maxSlides.coerceAtLeast(1)
        val truncated = rawSlides.size > effectiveMax
        val slides = rawSlides.take(effectiveMax).mapIndexed { index, texts ->
            val groups = texts.mapIndexed { textIdx, value ->
                PreviewContent.PptxSlideGroup(text = value, isTitle = textIdx == 0)
            }
            val matchedById = slideIdsByOrder.getOrNull(index)?.let { notesBySlideId[it] }
            val fallbackByOrder = if (notesBySlideId.isEmpty() || slideIdsByOrder.isEmpty()) {
                notesList.getOrNull(index)?.lines?.joinToString("\n")?.trim()?.ifEmpty { null }
            } else {
                null
            }
            PreviewContent.PptxSlide(
                slideNumber = index + 1,
                groups = groups,
                notes = matchedById ?: fallbackByOrder
            )
        }
        return PreviewContent.Pptx(slides = slides, truncated = truncated)
    }

    private fun routeText(
        raw: String,
        frame: WalkFrame,
        slideContainers: List<MutableList<String>>,
        slideListBuckets: List<MutableList<String>>,
        notesList: List<ParsedNote>,
        topLevelFallback: MutableList<String>
    ) {
        val cleaned = normalizeText(raw)
        if (cleaned.isEmpty()) return
        when (frame.kind) {
            FrameKind.SLIDE -> {
                if (frame.ownerIndex in slideContainers.indices) {
                    slideContainers[frame.ownerIndex].add(cleaned)
                }
            }
            FrameKind.NOTES -> {
                if (frame.ownerIndex in notesList.indices) {
                    notesList[frame.ownerIndex].lines.add(cleaned)
                }
            }
            FrameKind.SLIDE_LIST -> {
                if (slideListBuckets.isNotEmpty()) {
                    slideListBuckets.last().add(cleaned)
                } else {
                    topLevelFallback.add(cleaned)
                }
            }
            FrameKind.OTHER -> {
                topLevelFallback.add(cleaned)
            }
        }
    }

    private fun isCurrentUserEncrypted(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val headerToken = readInt32LE(bytes, 12)
        return headerToken == ENCRYPTED_CURRENT_USER_TOKEN
    }

    private fun decodeUtf16Atom(bytes: ByteArray, start: Int, end: Int): String {
        if (start < 0 || end < start || end > bytes.size) return ""
        val len = (end.toLong() - start.toLong()).coerceIn(0L, MAX_SHAPE_CHARS.toLong() * 2L).toInt()
        val aligned = len - (len % 2)
        if (aligned <= 0) return ""
        return String(bytes, start, aligned, StandardCharsets.UTF_16LE)
    }

    private fun decodeCp1252Atom(bytes: ByteArray, start: Int, end: Int): String {
        if (start < 0 || end < start || end > bytes.size) return ""
        val len = (end.toLong() - start.toLong()).coerceIn(0L, MAX_SHAPE_CHARS.toLong()).toInt()
        if (len <= 0) return ""
        val chars = CharArray(len)
        for (i in 0 until len) {
            val b = bytes[start + i].toInt() and 0xFF
            chars[i] = if (b in 0x80..0x9F) CP1252_HIGH[b - 0x80] else b.toChar()
        }
        return String(chars)
    }

    private fun normalizeText(raw: String): String {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace('\u000B', '\n')
            .trim()
        return if (normalized.length > MAX_SHAPE_CHARS) {
            normalized.substring(0, MAX_SHAPE_CHARS)
        } else {
            normalized
        }
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset.toLong() + 2L > bytes.size.toLong()) throw IOException(INVALID_MESSAGE)
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readInt32LE(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset.toLong() + 4L > bytes.size.toLong()) throw IOException(INVALID_MESSAGE)
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long =
        readInt32LE(bytes, offset).toLong() and 0xFFFFFFFFL
}
