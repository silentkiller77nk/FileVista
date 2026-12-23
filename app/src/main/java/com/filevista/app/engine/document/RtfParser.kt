package com.filevista.app.engine.document

import com.filevista.app.data.preview.BoundedInputReader
import com.filevista.app.data.preview.PreviewContent
import java.io.IOException
import java.io.InputStream

/**
 * Pure-Kotlin streaming state-machine parser for Rich Text Format (`.rtf`).
 * Outputs [PreviewContent.Docx] blocks for Studio 1 unified rendering.
 */
object RtfParser {
    const val MAX_RTF_BYTES = 10 * 1024 * 1024
    const val MAX_BLOCKS = 2_000
    const val MAX_CHARS = 500_000
    const val MAX_PARAGRAPH_CHARS = 32_768
    const val MAX_GROUP_DEPTH = 128

    private const val INVALID_MESSAGE = "Invalid or corrupted RTF file."

    private val SKIPPED_DESTINATIONS = setOf(
        "fonttbl",
        "colortbl",
        "stylesheet",
        "info",
        "pict",
        "object",
        "header",
        "headerl",
        "headerr",
        "headerf",
        "footer",
        "footerl",
        "footerr",
        "footerf",
        "fldinst",
        "listtable",
        "listoverridetable",
        "xmlnstbl",
        "themedata",
        "colorschememapping",
        "datastore",
        "generator",
        "mmathpr",
        "rsidtbl",
        "latentstyles",
        "defchp",
        "defpap",
        "revtbl",
        "pgdsctbl",
        "pntxta",
        "pntxtb"
    )

    private val CP1252_HIGH = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178'
    )

    private data class GroupState(
        var skip: Boolean = false,
        var unicodeSkipCount: Int = 1,
        var bold: Boolean = false,
        var fontSizeHalfPts: Int = 24,
        var outlineLevel: Int? = null,
        var inTableRow: Boolean = false,
        var isListParagraph: Boolean = false
    )

    fun parse(input: InputStream): PreviewContent.Docx {
        val bounded = BoundedInputReader.read(input, MAX_RTF_BYTES)
        if (bounded.truncated) {
            throw IOException("This RTF file exceeds the safe size limit.")
        }
        return parse(bounded.bytes)
    }

    fun parse(bytes: ByteArray): PreviewContent.Docx {
        if (bytes.isEmpty() || bytes.size > MAX_RTF_BYTES) {
            throw IOException(INVALID_MESSAGE)
        }
        val start = findHeaderStart(bytes)
        if (start < 0) {
            throw IOException(INVALID_MESSAGE)
        }

        val text = String(bytes, start, bytes.size - start, Charsets.ISO_8859_1)
        val blocks = mutableListOf<PreviewContent.DocxBlock>()
        var totalChars = 0
        var truncated = false

        val stack = ArrayDeque<GroupState>()
        stack.addLast(GroupState())

        val currentPara = StringBuilder()
        val currentRowCells = mutableListOf<String>()
        var paraOutlineLevel: Int? = null
        var paraIsList = false
        var paraHadAnyChar = false
        var paraAllBold = true
        var paraMaxFontSize = 0

        var unicodeFallbackSkipRemaining = 0
        var i = 0
        val n = text.length

        fun addBlock(value: String, headingLevel: Int?) {
            if (blocks.size >= MAX_BLOCKS || totalChars >= MAX_CHARS) {
                truncated = true
                return
            }
            val remaining = MAX_CHARS - totalChars
            val bounded = if (value.length > remaining) {
                truncated = true
                value.substring(0, remaining)
            } else {
                value
            }
            if (bounded.isBlank()) return
            blocks.add(PreviewContent.DocxBlock(text = bounded, headingLevel = headingLevel))
            totalChars += bounded.length
            if (blocks.size >= MAX_BLOCKS || totalChars >= MAX_CHARS) {
                truncated = true
            }
        }

        fun resetParaTracking() {
            currentPara.setLength(0)
            paraOutlineLevel = null
            paraIsList = false
            paraHadAnyChar = false
            paraAllBold = true
            paraMaxFontSize = 0
        }

        fun inferHeadingLevel(trimmed: String): Int? {
            if (paraOutlineLevel != null) return paraOutlineLevel
            if (paraIsList || trimmed.length > 120 || !paraHadAnyChar || !paraAllBold) return null
            if (trimmed.startsWith("•") || trimmed.contains('\n')) return null
            val hasTerminalSentencePeriod = trimmed.endsWith('.') && trimmed.count { it == ' ' } >= 3
            if (hasTerminalSentencePeriod) return null
            return when {
                paraMaxFontSize >= 40 -> 1
                paraMaxFontSize >= 36 -> 2
                paraMaxFontSize >= 32 -> 3
                else -> null
            }
        }

        fun flushParagraph() {
            val trimmed = currentPara.toString().trim()
            if (trimmed.isNotEmpty()) {
                val heading = inferHeadingLevel(trimmed)
                val formatted = if (paraIsList && !trimmed.startsWith("•") && !trimmed.startsWith("-")) {
                    "• $trimmed"
                } else {
                    trimmed
                }
                addBlock(formatted, heading)
            }
            resetParaTracking()
        }

        fun appendChar(ch: Char) {
            val state = stack.last()
            if (state.skip || truncated) return
            if (currentPara.length >= MAX_PARAGRAPH_CHARS) {
                truncated = true
                return
            }
            currentPara.append(ch)
            if (!ch.isWhitespace()) {
                paraHadAnyChar = true
                if (!state.bold) paraAllBold = false
                if (state.fontSizeHalfPts > paraMaxFontSize) {
                    paraMaxFontSize = state.fontSizeHalfPts
                }
            }
        }

        fun appendString(s: String) {
            for (c in s) {
                appendChar(c)
                if (truncated) return
            }
        }

        while (i < n && !truncated) {
            val ch = text[i]
            when (ch) {
                '{' -> {
                    if (stack.size >= MAX_GROUP_DEPTH) {
                        throw IOException(INVALID_MESSAGE)
                    }
                    stack.addLast(stack.last().copy())
                    i++
                }
                '}' -> {
                    if (stack.size > 1) {
                        stack.removeLast()
                    }
                    i++
                }
                '\r', '\n' -> {
                    // Unescaped CR/LF are ignored in RTF syntax.
                    i++
                }
                '\\' -> {
                    i++
                    if (i >= n) break
                    val next = text[i]
                    if (!next.isLetter()) {
                        i++
                        when (next) {
                            '\\', '{', '}' -> {
                                if (unicodeFallbackSkipRemaining > 0) {
                                    unicodeFallbackSkipRemaining--
                                } else {
                                    appendChar(next)
                                }
                            }
                            '~' -> appendChar('\u00A0')
                            '_' -> appendChar('-')
                            '-' -> Unit // optional hyphen
                            '*' -> stack.last().skip = true
                            '\'' -> {
                                if (i + 1 < n) {
                                    val hi = hexValue(text[i])
                                    val lo = hexValue(text[i + 1])
                                    i += 2
                                    if (hi >= 0 && lo >= 0) {
                                        if (unicodeFallbackSkipRemaining > 0) {
                                            unicodeFallbackSkipRemaining--
                                        } else {
                                            val byteVal = (hi shl 4) or lo
                                            appendChar(decodeCp1252Byte(byteVal))
                                        }
                                    }
                                }
                            }
                            '\r', '\n' -> {
                                if (!stack.last().skip) flushParagraph()
                            }
                        }
                    } else {
                        val wordStart = i
                        while (i < n && text[i].isLetter()) i++
                        val word = text.substring(wordStart, i).lowercase()

                        var hasParam = false
                        var negative = false
                        var param = 0
                        if (i < n && (text[i] == '-' || text[i].isDigit())) {
                            hasParam = true
                            if (text[i] == '-') {
                                negative = true
                                i++
                            }
                            var digits = 0
                            while (i < n && text[i].isDigit()) {
                                if (digits < 9) {
                                    param = param * 10 + (text[i] - '0')
                                    digits++
                                }
                                i++
                            }
                            if (negative) param = -param
                        }
                        // Consume single optional space delimiter after control word.
                        if (i < n && text[i] == ' ') i++

                        val state = stack.last()
                        if (word in SKIPPED_DESTINATIONS) {
                            state.skip = true
                            continue
                        }
                        if (state.skip) continue

                        when (word) {
                            "uc" -> if (hasParam) state.unicodeSkipCount = param.coerceIn(0, 16)
                            "u" -> if (hasParam) {
                                val codeUnit = param and 0xFFFF
                                appendChar(codeUnit.toChar())
                                unicodeFallbackSkipRemaining = state.unicodeSkipCount
                            }
                            "par" -> flushParagraph()
                            "line" -> appendChar('\n')
                            "tab" -> appendChar('\t')
                            "bullet" -> appendChar('•')
                            "endash" -> appendChar('–')
                            "emdash" -> appendChar('—')
                            "lquote" -> appendChar('‘')
                            "rquote" -> appendChar('’')
                            "ldblquote" -> appendChar('“')
                            "rdblquote" -> appendChar('”')
                            "enspace", "emspace" -> appendChar(' ')
                            "b" -> state.bold = !hasParam || param != 0
                            "fs" -> if (hasParam && param > 0) state.fontSizeHalfPts = param
                            "outlinelevel" -> if (hasParam) {
                                val lvl = if (param in 0..5) param + 1 else null
                                state.outlineLevel = lvl
                                paraOutlineLevel = lvl
                            }
                            "pard" -> {
                                state.outlineLevel = null
                                state.inTableRow = false
                                state.isListParagraph = false
                                paraOutlineLevel = null
                            }
                            "plain" -> {
                                state.bold = false
                                state.fontSizeHalfPts = 24
                            }
                            "pntext", "ls" -> {
                                state.isListParagraph = true
                                paraIsList = true
                            }
                            "intbl" -> state.inTableRow = true
                            "cell" -> {
                                currentRowCells.add(currentPara.toString().trim())
                                resetParaTracking()
                            }
                            "row" -> {
                                if (currentPara.isNotBlank()) {
                                    currentRowCells.add(currentPara.toString().trim())
                                }
                                resetParaTracking()
                                while (currentRowCells.isNotEmpty() && currentRowCells.last().isEmpty()) {
                                    currentRowCells.removeAt(currentRowCells.lastIndex)
                                }
                                if (currentRowCells.any { it.isNotEmpty() }) {
                                    addBlock(currentRowCells.joinToString(" | "), null)
                                }
                                currentRowCells.clear()
                            }
                        }
                    }
                }
                else -> {
                    if (unicodeFallbackSkipRemaining > 0) {
                        unicodeFallbackSkipRemaining--
                    } else if (!stack.last().skip) {
                        if (ch >= ' ' || ch == '\t') {
                            appendChar(ch)
                        }
                    }
                    i++
                }
            }
        }

        if (currentRowCells.isNotEmpty()) {
            if (currentPara.isNotBlank()) currentRowCells.add(currentPara.toString().trim())
            if (currentRowCells.any { it.isNotEmpty() }) {
                addBlock(currentRowCells.joinToString(" | "), null)
            }
        } else {
            flushParagraph()
        }

        if (blocks.isEmpty()) {
            throw IOException("This RTF file contains no readable text.")
        }
        return PreviewContent.Docx(blocks = blocks, truncated = truncated)
    }

    private fun findHeaderStart(bytes: ByteArray): Int {
        var idx = 0
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            idx = 3
        }
        while (idx < bytes.size) {
            val b = bytes[idx].toInt() and 0xFF
            if (b == ' '.code || b == '\t'.code || b == '\r'.code || b == '\n'.code) {
                idx++
            } else {
                break
            }
        }
        val header = "{\\rtf"
        if (idx + header.length > bytes.size) return -1
        for (k in header.indices) {
            val actual = (bytes[idx + k].toInt() and 0xFF).toChar().lowercaseChar()
            if (actual != header[k]) return -1
        }
        return idx
    }

    private fun hexValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun decodeCp1252Byte(byteVal: Int): Char = when (byteVal) {
        in 0x80..0x9F -> CP1252_HIGH[byteVal - 0x80]
        else -> byteVal.toChar()
    }
}
