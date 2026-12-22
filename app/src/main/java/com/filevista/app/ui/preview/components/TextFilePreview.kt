package com.filevista.app.ui.preview.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.editor.MarkdownEditorPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Virtualized preview for plain text, JSON, XML, HTML and source code.
 *
 * Phase 6B-1 (S0-A / S0-B): the document is split into bounded [TextChunk] slices and drawn
 * through a [LazyColumn], so only the visible viewport is ever measured. Previously the whole
 * 512 KB payload went into a single [Text] inside `SelectionContainer` + `verticalScroll`,
 * forcing a full-document text layout on the main thread and crashing on back-navigation on
 * 4 GB devices. [TestTags.PREVIEW_TEXT] / [TestTags.PREVIEW_MARKDOWN] stay on the root column.
 */
@Composable
fun TextFilePreview(content: PreviewContent.Text, modifier: Modifier = Modifier) {
    val isMarkdown = content.language.equals("Markdown", ignoreCase = true)
    val isPlainText = content.language == null ||
        content.isHtml ||
        content.language.equals("TEXT", ignoreCase = true)

    // Phase 7B/7C: splitting up to 512 KB into lazy chunks is pure CPU work; small
    // documents are chunked synchronously so the first frame is never blank, while larger
    // documents are chunked off the main thread with a centered progress indicator.
    val syncChunkSet = remember(content.value, isMarkdown) {
        if (!isMarkdown && content.value.length <= SYNC_CHUNK_THRESHOLD_CHARS) {
            buildTextChunks(content.value)
        } else {
            null
        }
    }
    val chunkState by produceState<Pair<String, TextChunkSet?>?>(
        initialValue = syncChunkSet?.let { content.value to it },
        key1 = content.value,
        key2 = isMarkdown
    ) {
        if (isMarkdown) {
            value = content.value to null
        } else if (syncChunkSet == null) {
            val computed = withContext(Dispatchers.Default) { buildTextChunks(content.value) }
            value = content.value to computed
        }
    }
    val chunkSet = chunkState?.takeIf { it.first == content.value }?.second

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(if (isMarkdown) TestTags.PREVIEW_MARKDOWN else TestTags.PREVIEW_TEXT)
    ) {
        content.warning?.let { warning ->
            Text(
                text = warning,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (isMarkdown) {
            MarkdownEditorPreview(
                source = content.value,
                showPreviewNotice = false,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else if (chunkSet != null) {
            val readyChunks = chunkSet
            if (isPlainText) {
                VirtualizedTextList(
                    chunkSet = readyChunks,
                    language = null,
                    darkTheme = false,
                    highlightEnabled = false,
                    fontFamily = FontFamily.Default,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            } else {
                val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val language = content.language.orEmpty()
                VirtualizedTextList(
                    chunkSet = readyChunks,
                    language = language,
                    darkTheme = darkTheme,
                    highlightEnabled = readyChunks.highlightEnabled,
                    // Code/structured formats (JSON, XML, LOG, SQL, source) stay explicitly
                    // monospace; plain text and extracted HTML use FontFamily.Default above.
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        } else if (!isMarkdown) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }

        if (content.truncated) {
            Text(
                text = stringResource(R.string.preview_text_truncated),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

/** Maximum source lines packed into one lazily composed preview item. */
private const val MAX_CHUNK_LINES = 32

/** Text at or below this length is chunked synchronously to avoid a loading flash. */
private const val SYNC_CHUNK_THRESHOLD_CHARS = 16 * 1024

/**
 * Maximum characters of a single source line kept in one preview item. Longer lines are
 * hard-wrapped for display (without inserting a newline into the text) and mark their
 * chunk as unhighlightable, so no single [Text] can grow without bound.
 */
private const val MAX_LINE_CHARS = 400

/** Maximum characters accumulated into one preview item before it is flushed. */
private const val MAX_CHUNK_CHARS = 12 * 1024

/**
 * Total text length above which syntax highlighting is disabled entirely. Highlighting
 * runs four regex passes over the source; past this size the preview falls back to crisp
 * plain monospace text instead of paying that cost on every visible chunk.
 */
private const val MAX_HIGHLIGHTABLE_CHARS = 128 * 1024

/** One lazily composed slice of the document: a bounded run of display lines. */
private data class TextChunk(val text: String, val highlightable: Boolean)

/** All preview items plus whether highlighting is safe for the whole document. */
private data class TextChunkSet(val chunks: List<TextChunk>, val highlightEnabled: Boolean)

/**
 * Splits [value] into bounded display chunks.
 *
 * Text fidelity is preserved: newline separators are only inserted between genuine source
 * lines, and hard-wrapped over-long line pieces are concatenated back together without a
 * separator. Only a single trailing newline at end-of-document is not reproduced, which is
 * cosmetically irrelevant for a preview.
 */
private fun buildTextChunks(value: String): TextChunkSet {
    if (value.isEmpty()) return TextChunkSet(emptyList(), highlightEnabled = false)

    val chunks = mutableListOf<TextChunk>()
    val buffer = StringBuilder()
    var linesInChunk = 0
    var chunkHighlightable = true
    var separatorPending = false
    var hasContent = false

    fun flush() {
        if (!hasContent) return
        chunks.add(TextChunk(buffer.toString(), chunkHighlightable))
        buffer.setLength(0)
        linesInChunk = 0
        chunkHighlightable = true
        separatorPending = true
        hasContent = false
    }

    fun emit(displayLine: String, isLineStart: Boolean, wrapped: Boolean) {
        if (buffer.isNotEmpty() &&
            (buffer.length + displayLine.length + 1 > MAX_CHUNK_CHARS ||
                (isLineStart && linesInChunk >= MAX_CHUNK_LINES))
        ) {
            flush()
        }
        if (wrapped) chunkHighlightable = false
        if (buffer.isNotEmpty() && separatorPending) buffer.append('\n')
        separatorPending = isLineStart
        buffer.append(displayLine)
        if (isLineStart) linesInChunk++
        hasContent = true
    }

    var start = 0
    while (start < value.length) {
        val newline = value.indexOf('\n', start)
        val lineEnd = if (newline < 0) value.length else newline
        val line = value.substring(start, lineEnd)
        if (line.length <= MAX_LINE_CHARS) {
            emit(line, isLineStart = true, wrapped = false)
        } else {
            var offset = 0
            while (offset < line.length) {
                var pieceEnd = minOf(offset + MAX_LINE_CHARS, line.length)
                // Never split a surrogate pair across two displayed pieces.
                if (pieceEnd < line.length && Character.isLowSurrogate(line[pieceEnd])) {
                    pieceEnd -= 1
                }
                if (pieceEnd == offset) pieceEnd = minOf(offset + MAX_LINE_CHARS, line.length)
                emit(line.substring(offset, pieceEnd), isLineStart = offset == 0, wrapped = true)
                offset = pieceEnd
            }
        }
        start = if (newline < 0) value.length else newline + 1
    }
    if (value.endsWith("\n")) {
        emit("", isLineStart = true, wrapped = false)
    }
    flush()

    val highlightEnabled =
        value.length <= MAX_HIGHLIGHTABLE_CHARS && chunks.all { it.highlightable }
    return TextChunkSet(chunks, highlightEnabled)
}

@Composable
private fun VirtualizedTextList(
    chunkSet: TextChunkSet,
    language: String?,
    darkTheme: Boolean,
    highlightEnabled: Boolean,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier
) {
    val chunks = chunkSet.chunks
    SelectionContainer(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        ) {
            itemsIndexed(chunks) { _, chunk ->
                ChunkedText(
                    text = chunk.text,
                    language = language,
                    darkTheme = darkTheme,
                    highlightEnabled = highlightEnabled && chunk.highlightable,
                    fontFamily = fontFamily
                )
            }
        }
    }
}

/**
 * Renders one chunk. Highlighting is produced off the main thread and only for chunks that
 * are actually composed, so an unbounded document never blocks the UI thread.
 */
@Composable
private fun ChunkedText(
    text: String,
    language: String?,
    darkTheme: Boolean,
    highlightEnabled: Boolean,
    fontFamily: FontFamily
) {
    var rendered by remember(text) { mutableStateOf(AnnotatedString(text)) }
    LaunchedEffect(text, language, darkTheme, highlightEnabled) {
        rendered = if (!highlightEnabled || language == null) {
            AnnotatedString(text)
        } else {
            withContext(Dispatchers.Default) {
                highlightSource(text, language, darkTheme)
            }
        }
    }
    Text(
        text = rendered,
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = fontFamily),
        color = MaterialTheme.colorScheme.onSurface
    )
}

private fun highlightSource(
    source: String,
    language: String,
    darkTheme: Boolean
): AnnotatedString = buildAnnotatedString {
    append(source)
    val commentColor = if (darkTheme) Color(0xFF9CA3AF) else Color(0xFF4B5563)
    val stringColor = if (darkTheme) Color(0xFF34D399) else Color(0xFF047857)
    val keywordColor = if (darkTheme) Color(0xFFC4B5FD) else Color(0xFF6D28D9)
    val numberColor = if (darkTheme) Color(0xFF60A5FA) else Color(0xFF1D4ED8)

    val occupied = mutableListOf<IntRange>()
    STRING_OR_COMMENT_REGEX.findAll(source).forEach { match ->
        val value = match.value
        val color = if (
            value.startsWith("//") || value.startsWith("/*") ||
            value.startsWith("<!--") || value.startsWith("# ")
        ) {
            commentColor
        } else {
            stringColor
        }
        addStyle(SpanStyle(color = color), match.range.first, match.range.last + 1)
        occupied.add(match.range)
    }

    val keywords = when (language.lowercase()) {
        "json" -> JSON_KEYWORD_REGEX
        "xml", "html" -> MARKUP_KEYWORD_REGEX
        "sql" -> SQL_KEYWORD_REGEX
        else -> GENERAL_KEYWORD_REGEX
    }
    val addedKeywords = mutableListOf<IntRange>()
    keywords.findAll(source).forEach { match ->
        if (!containsSorted(occupied, match.range.first)) {
            addStyle(SpanStyle(color = keywordColor), match.range.first, match.range.last + 1)
            addedKeywords.add(match.range)
        }
    }

    val mergedOccupied = if (addedKeywords.isEmpty()) {
        occupied
    } else {
        (occupied + addedKeywords).sortedBy { it.first }
    }
    NUMBER_REGEX.findAll(source).forEach { match ->
        if (!containsSorted(mergedOccupied, match.range.first)) {
            addStyle(SpanStyle(color = numberColor), match.range.first, match.range.last + 1)
        }
    }
}

private fun containsSorted(ranges: List<IntRange>, target: Int): Boolean {
    var low = 0
    var high = ranges.lastIndex
    while (low <= high) {
        val mid = (low + high) ushr 1
        val range = ranges[mid]
        when {
            target < range.first -> high = mid - 1
            target > range.last -> low = mid + 1
            else -> return true
        }
    }
    return false
}

/**
 * Line-bounded, non-backtracking string/comment scanner.
 *
 * Phase 6B-1 (S0-A / S0-B): the previous `(?s)` form let `.` span the entire document, so an
 * unclosed block-comment or HTML-comment opener made the lazy dot-star scan run all the way to
 * end-of-buffer at every opening delimiter - quadratic over a 512 KB payload, and the root cause
 * of the preview hang.
 *
 * Two changes make the scan linear:
 *  - `(?s)` is removed, so no alternative can run past a line boundary;
 *  - the string alternatives are disjoint (`\\[^\n]` always begins with a backslash while
 *    `[^"\\\n]` never matches one), removing the ambiguity that drove the backtracking.
 *
 * Multi-line block comments therefore no longer receive comment colouring; that is a
 * deliberate, bounded trade against an unbounded scan.
 */
private val STRING_OR_COMMENT_REGEX = Regex(
    """//[^\n]*|/\*.*?\*/|<!--.*?-->|# [^\n]*|"(?:\\[^\n]|[^"\\\n])*"|'(?:\\[^\n]|[^'\\\n])*'|`(?:\\[^\n]|[^`\\\n])*`"""
)
private val JSON_KEYWORD_REGEX = Regex("""\b(true|false|null)\b""")
private val MARKUP_KEYWORD_REGEX = Regex("""</?[\w:-]+|[\w:-]+(?==)""")
private val SQL_KEYWORD_REGEX = Regex(
    """\b(select|from|where|join|insert|into|values|update|set|delete|create|table|order|by|group|limit|as|and|or|null|not)\b""",
    RegexOption.IGNORE_CASE
)
private val GENERAL_KEYWORD_REGEX = Regex(
    """\b(class|object|fun|val|var|const|let|function|return|if|else|for|while|import|from|def|async|await|public|private|static|void|new|true|false|null|None|self|this|package|extends|implements|try|catch|throw|SELECT|FROM|WHERE)\b"""
)
private val NUMBER_REGEX = Regex("""\b\d+(?:\.\d+)?\b""")
