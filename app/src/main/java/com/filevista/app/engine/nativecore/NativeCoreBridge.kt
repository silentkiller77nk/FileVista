package com.filevista.app.engine.nativecore

import androidx.compose.runtime.Immutable
import com.filevista.app.data.preview.PreviewContent

@Immutable
data class NativeTextWindow(
    val text: String,
    val totalLines: Int,
    val returnedLines: Int,
    val startLine: Int,
    val truncated: Boolean
)

@Immutable
data class NativeTextSearchMatch(
    val lineNumber: Int,
    val snippet: String,
    val byteOffset: Long
)

@Immutable
data class NativeTextSearchResult(
    val totalLines: Int,
    val totalMatches: Int,
    val matches: List<NativeTextSearchMatch>,
    val truncated: Boolean
)

/**
 * Safe JNI bridge into the offline Rust native core engine (`libfilevista_core.so`).
 * All entry points degrade gracefully to `null` / `isAvailable == false` on JVM unit tests
 * or if the native library cannot be loaded, allowing transparent pure-Kotlin fallback.
 */
object NativeCoreBridge {
    const val DEFAULT_SHEET_ROWS = 2_000
    const val DEFAULT_SHEET_COLS = 64
    const val DEFAULT_DOCX_BLOCKS = 2_000
    const val DEFAULT_PPTX_SLIDES = 200
    const val DEFAULT_TEXT_LINES = 8_000
    const val DEFAULT_TEXT_MAX_BYTES = 2 * 1024 * 1024

    val isAvailable: Boolean = runCatching {
        System.loadLibrary("filevista_core")
        true
    }.getOrDefault(false)

    @JvmStatic
    private external fun nativeVersion(): String

    @JvmStatic
    private external fun nativeParseSpreadsheet(path: String, maxRows: Int, maxCols: Int): String

    @JvmStatic
    private external fun nativeParseDocx(path: String, maxBlocks: Int): String

    @JvmStatic
    private external fun nativeParsePptx(path: String, maxSlides: Int): String

    @JvmStatic
    private external fun nativeReadTextWindow(
        path: String,
        startLine: Int,
        lineCount: Int,
        maxBytes: Int
    ): String

    @JvmStatic
    private external fun nativeSearchTextFile(
        path: String,
        query: String,
        caseSensitive: Boolean,
        maxMatches: Int
    ): String

    fun engineVersion(): String {
        if (!isAvailable) return "unavailable"
        return runCatching { nativeVersion() }.getOrDefault("unavailable")
    }

    fun parseSpreadsheet(
        path: String,
        maxRows: Int = DEFAULT_SHEET_ROWS,
        maxCols: Int = DEFAULT_SHEET_COLS
    ): PreviewContent.Xlsx? {
        if (!isAvailable) return null
        val json = runCatching { nativeParseSpreadsheet(path, maxRows, maxCols) }.getOrNull()
            ?: return null
        return decodeSpreadsheet(json)
    }

    fun parseDocx(
        path: String,
        maxBlocks: Int = DEFAULT_DOCX_BLOCKS
    ): PreviewContent.Docx? {
        if (!isAvailable) return null
        val json = runCatching { nativeParseDocx(path, maxBlocks) }.getOrNull()
            ?: return null
        return decodeDocx(json)
    }

    fun parsePptx(
        path: String,
        maxSlides: Int = DEFAULT_PPTX_SLIDES
    ): PreviewContent.Pptx? {
        if (!isAvailable) return null
        val json = runCatching { nativeParsePptx(path, maxSlides) }.getOrNull()
            ?: return null
        return decodePptx(json)
    }

    fun readTextWindow(
        path: String,
        startLine: Int = 0,
        lineCount: Int = DEFAULT_TEXT_LINES,
        maxBytes: Int = DEFAULT_TEXT_MAX_BYTES
    ): NativeTextWindow? {
        if (!isAvailable) return null
        val json = runCatching {
            nativeReadTextWindow(path, startLine, lineCount, maxBytes)
        }.getOrNull() ?: return null
        return decodeTextWindow(json)
    }

    fun searchTextFile(
        path: String,
        query: String,
        caseSensitive: Boolean = false,
        maxMatches: Int = 200
    ): NativeTextSearchResult? {
        if (!isAvailable) return null
        val json = runCatching {
            nativeSearchTextFile(path, query, caseSensitive, maxMatches)
        }.getOrNull() ?: return null
        return decodeTextSearch(json)
    }

    internal fun decodeSpreadsheet(json: String): PreviewContent.Xlsx? {
        val root = MiniJsonParser.parseObject(json) ?: return null
        if (root["ok"] != true) return null
        val sheetsRaw = root["sheets"] as? List<*> ?: return null
        val sheets = ArrayList<PreviewContent.XlsxSheet>(sheetsRaw.size)
        for (item in sheetsRaw) {
            val obj = item as? Map<*, *> ?: return null
            val name = obj["name"] as? String ?: return null
            val rowsRaw = obj["rows"] as? List<*> ?: emptyList<Any?>()
            val rows = ArrayList<List<String>>(rowsRaw.size)
            for (r in rowsRaw) {
                val cellsRaw = r as? List<*> ?: emptyList<Any?>()
                val cells = cellsRaw.map { cell -> cell?.toString().orEmpty() }
                rows.add(cells)
            }
            val truncated = obj["truncated"] as? Boolean ?: false
            sheets.add(PreviewContent.XlsxSheet(name = name, rows = rows, truncated = truncated))
        }
        val sheetsTruncated = root["sheetsTruncated"] as? Boolean ?: false
        return if (sheets.isEmpty()) null else PreviewContent.Xlsx(sheets, sheetsTruncated)
    }

    internal fun decodeDocx(json: String): PreviewContent.Docx? {
        val root = MiniJsonParser.parseObject(json) ?: return null
        if (root["ok"] != true) return null
        val blocksRaw = root["blocks"] as? List<*> ?: return null
        val blocks = ArrayList<PreviewContent.DocxBlock>(blocksRaw.size)
        for (item in blocksRaw) {
            val obj = item as? Map<*, *> ?: return null
            val text = obj["text"] as? String ?: return null
            val headingLevel = (obj["headingLevel"] as? Number)?.toInt()
            blocks.add(PreviewContent.DocxBlock(text = text, headingLevel = headingLevel))
        }
        val truncated = root["truncated"] as? Boolean ?: false
        return PreviewContent.Docx(blocks = blocks, truncated = truncated)
    }

    internal fun decodePptx(json: String): PreviewContent.Pptx? {
        val root = MiniJsonParser.parseObject(json) ?: return null
        if (root["ok"] != true) return null
        val slidesRaw = root["slides"] as? List<*> ?: return null
        val slides = ArrayList<PreviewContent.PptxSlide>(slidesRaw.size)
        for (item in slidesRaw) {
            val obj = item as? Map<*, *> ?: return null
            val slideNumber = (obj["slideNumber"] as? Number)?.toInt() ?: return null
            val groupsRaw = obj["groups"] as? List<*> ?: emptyList<Any?>()
            val groups = ArrayList<PreviewContent.PptxSlideGroup>(groupsRaw.size)
            for (g in groupsRaw) {
                val gObj = g as? Map<*, *> ?: return null
                val text = gObj["text"] as? String ?: continue
                val isTitle = gObj["isTitle"] as? Boolean ?: false
                groups.add(PreviewContent.PptxSlideGroup(text = text, isTitle = isTitle))
            }
            val notes = obj["notes"] as? String
            slides.add(PreviewContent.PptxSlide(slideNumber, groups, notes))
        }
        val truncated = root["truncated"] as? Boolean ?: false
        return if (slides.isEmpty()) null else PreviewContent.Pptx(slides, truncated)
    }

    internal fun decodeTextWindow(json: String): NativeTextWindow? {
        val root = MiniJsonParser.parseObject(json) ?: return null
        if (root["ok"] != true) return null
        val text = root["text"] as? String ?: return null
        val totalLines = (root["totalLines"] as? Number)?.toInt() ?: return null
        val returnedLines = (root["returnedLines"] as? Number)?.toInt() ?: return null
        val startLine = (root["startLine"] as? Number)?.toInt() ?: 0
        val truncated = root["truncated"] as? Boolean ?: false
        return NativeTextWindow(
            text = text,
            totalLines = totalLines,
            returnedLines = returnedLines,
            startLine = startLine,
            truncated = truncated
        )
    }

    internal fun decodeTextSearch(json: String): NativeTextSearchResult? {
        val root = MiniJsonParser.parseObject(json) ?: return null
        if (root["ok"] != true) return null
        val totalLines = (root["totalLines"] as? Number)?.toInt() ?: return null
        val totalMatches = (root["totalMatches"] as? Number)?.toInt() ?: return null
        val truncated = root["truncated"] as? Boolean ?: false
        val matchesRaw = root["matches"] as? List<*> ?: emptyList<Any?>()
        val matches = ArrayList<NativeTextSearchMatch>(matchesRaw.size)
        for (item in matchesRaw) {
            val obj = item as? Map<*, *> ?: return null
            val lineNumber = (obj["lineNumber"] as? Number)?.toInt() ?: return null
            val snippet = obj["snippet"] as? String ?: return null
            val byteOffset = (obj["byteOffset"] as? Number)?.toLong() ?: 0L
            matches.add(NativeTextSearchMatch(lineNumber, snippet, byteOffset))
        }
        return NativeTextSearchResult(totalLines, totalMatches, matches, truncated)
    }
}

/**
 * Zero-dependency strict JSON parser so native DTO decoding runs identically on Android
 * and pure-JVM unit tests without hitting unmocked `org.json` Android stubs.
 */
internal class MiniJsonParser private constructor(private val input: String) {
    private var pos = 0

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) {
            pos++
        }
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) throw FormatException()
        return when (input[pos]) {
            '{' -> parseObjectInternal()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> throw FormatException()
        }
    }

    private fun parseLiteral(expected: String, value: Any?): Any? {
        if (input.regionMatches(pos, expected, 0, expected.length)) {
            pos += expected.length
            return value
        }
        throw FormatException()
    }

    private fun parseObjectInternal(): Map<String, Any?> {
        if (input[pos] != '{') throw FormatException()
        pos++
        skipWhitespace()
        val map = LinkedHashMap<String, Any?>()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            if (pos >= input.length || input[pos] != '"') throw FormatException()
            val key = parseString()
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') throw FormatException()
            pos++
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            if (pos >= input.length) throw FormatException()
            when (input[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw FormatException()
            }
        }
    }

    private fun parseArray(): List<Any?> {
        if (input[pos] != '[') throw FormatException()
        pos++
        skipWhitespace()
        val list = ArrayList<Any?>()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWhitespace()
            if (pos >= input.length) throw FormatException()
            when (input[pos]) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw FormatException()
            }
        }
    }

    private fun parseString(): String {
        if (input[pos] != '"') throw FormatException()
        pos++
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw FormatException()
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw FormatException()
                            val hex = input.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16) ?: throw FormatException()
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw FormatException()
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw FormatException()
    }

    private fun parseNumber(): Number {
        val start = pos
        if (input[pos] == '-') pos++
        var hasDigits = false
        while (pos < input.length && input[pos].isDigit()) {
            pos++
            hasDigits = true
        }
        if (!hasDigits) throw FormatException()
        var isFloat = false
        if (pos < input.length && input[pos] == '.') {
            isFloat = true
            pos++
            var fracDigits = false
            while (pos < input.length && input[pos].isDigit()) {
                pos++
                fracDigits = true
            }
            if (!fracDigits) throw FormatException()
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            var expDigits = false
            while (pos < input.length && input[pos].isDigit()) {
                pos++
                expDigits = true
            }
            if (!expDigits) throw FormatException()
        }
        val raw = input.substring(start, pos)
        return if (isFloat) {
            raw.toDoubleOrNull() ?: throw FormatException()
        } else {
            raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: throw FormatException()
        }
    }

    private class FormatException : RuntimeException()

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parseObject(json: String): Map<String, Any?>? {
            return try {
                val parser = MiniJsonParser(json)
                val value = parser.parseValue()
                parser.skipWhitespace()
                if (parser.pos != json.length) return null
                value as? Map<String, Any?>
            } catch (_: FormatException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }
}
