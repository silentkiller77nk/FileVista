package com.filevista.app.engine.document

import com.filevista.app.data.preview.PreviewContent

data class DocumentOutlineItem(
    val index: Int,
    val title: String,
    val level: Int,
    val blockIndex: Int
)

data class DocumentSearchMatch(
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val snippet: String
)

/**
 * Pure-Kotlin outline extraction and in-document search helper for Studio 1.
 */
object DocumentNavigationHelper {
    private const val SNIPPET_RADIUS = 28
    private val ATX_HEADING_REGEX = Regex("""^(#{1,6})\s+(.+?)\s*#*\s*$""")

    fun extractOutline(doc: PreviewContent.Docx): List<DocumentOutlineItem> {
        val items = mutableListOf<DocumentOutlineItem>()
        doc.blocks.forEachIndexed { blockIndex, block ->
            val level = block.headingLevel ?: return@forEachIndexed
            val title = block.text.trim()
            if (title.isNotEmpty()) {
                items.add(
                    DocumentOutlineItem(
                        index = items.size,
                        title = title,
                        level = level.coerceIn(1, 6),
                        blockIndex = blockIndex
                    )
                )
            }
        }
        return items
    }

    fun extractMarkdownOutline(markdown: String): List<DocumentOutlineItem> {
        val items = mutableListOf<DocumentOutlineItem>()
        var inFence = false
        val lines = markdown.split('\n')
        for ((lineIndex, rawLine) in lines.withIndex()) {
            val line = rawLine.trimEnd('\r')
            val trimmedStart = line.trimStart()
            if (trimmedStart.startsWith("```") || trimmedStart.startsWith("~~~")) {
                inFence = !inFence
                continue
            }
            if (inFence) continue
            val match = ATX_HEADING_REGEX.matchEntire(trimmedStart) ?: continue
            val level = match.groupValues[1].length.coerceIn(1, 6)
            val title = match.groupValues[2].trim()
            if (title.isNotEmpty()) {
                items.add(
                    DocumentOutlineItem(
                        index = items.size,
                        title = title,
                        level = level,
                        blockIndex = lineIndex
                    )
                )
            }
        }
        return items
    }

    fun searchDocument(
        blocks: List<PreviewContent.DocxBlock>,
        query: String,
        maxMatches: Int = 500
    ): List<DocumentSearchMatch> {
        return searchStrings(blocks.map { it.text }, query, maxMatches)
    }

    fun searchPlainText(
        lines: List<String>,
        query: String,
        maxMatches: Int = 500
    ): List<DocumentSearchMatch> {
        return searchStrings(lines, query, maxMatches)
    }

    private fun searchStrings(
        items: List<String>,
        rawQuery: String,
        maxMatches: Int
    ): List<DocumentSearchMatch> {
        val query = rawQuery.trim()
        if (query.isEmpty() || maxMatches <= 0) return emptyList()

        val matches = mutableListOf<DocumentSearchMatch>()
        for ((index, text) in items.withIndex()) {
            var searchFrom = 0
            while (searchFrom <= text.length - query.length && matches.size < maxMatches) {
                val found = text.indexOf(query, searchFrom, ignoreCase = true)
                if (found < 0) break
                val end = found + query.length
                matches.add(
                    DocumentSearchMatch(
                        blockIndex = index,
                        startOffset = found,
                        endOffset = end,
                        snippet = buildSnippet(text, found, end)
                    )
                )
                searchFrom = end
            }
            if (matches.size >= maxMatches) break
        }
        return matches
    }

    private fun buildSnippet(text: String, start: Int, end: Int): String {
        val snippetStart = (start - SNIPPET_RADIUS).coerceAtLeast(0)
        val snippetEnd = (end + SNIPPET_RADIUS).coerceAtMost(text.length)
        val prefix = if (snippetStart > 0) "…" else ""
        val suffix = if (snippetEnd < text.length) "…" else ""
        val body = text.substring(snippetStart, snippetEnd)
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
        return "$prefix$body$suffix"
    }
}
