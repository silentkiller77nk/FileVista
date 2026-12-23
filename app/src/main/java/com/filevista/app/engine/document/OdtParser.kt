package com.filevista.app.engine.document

import com.filevista.app.data.preview.OoxmlSupport
import com.filevista.app.data.preview.PreviewContent
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream

/**
 * Pure-Kotlin, XXE- and ZIP-bomb-safe streaming parser for OpenDocument Text (`.odt`).
 * Reuses [OoxmlSupport] container/XML guards and outputs [PreviewContent.Docx] blocks.
 */
object OdtParser {
    const val MAX_BLOCKS = 2_000
    const val MAX_CHARS = 500_000
    const val MAX_PARAGRAPH_CHARS = 32_768
    private const val MAX_SPACES_PER_TAG = 256

    private const val MANIFEST_PATH = "META-INF/manifest.xml"
    private const val CONTENT_PATH = "content.xml"
    private const val ENCRYPTED_MESSAGE = "This ODT file is password-protected."
    private const val INVALID_MESSAGE = "Invalid or corrupted ODT file."

    fun parse(input: InputStream): PreviewContent.Docx {
        val entries = OoxmlSupport.readZipEntries(
            input = input,
            entryFilter = { name ->
                name.equals(MANIFEST_PATH, ignoreCase = true) ||
                    name.equals(CONTENT_PATH, ignoreCase = true)
            }
        )
        return parseEntries(entries)
    }

    private fun parseEntries(entries: Map<String, ByteArray>): PreviewContent.Docx {
        val manifestBytes = entries.entries
            .firstOrNull { it.key.equals(MANIFEST_PATH, ignoreCase = true) }
            ?.value
        if (manifestBytes != null) {
            val manifestText = manifestBytes.toString(Charsets.UTF_8)
            if (manifestText.contains("encryption-data", ignoreCase = true)) {
                throw IOException(ENCRYPTED_MESSAGE)
            }
        }

        val contentBytes = entries.entries
            .firstOrNull { it.key.equals(CONTENT_PATH, ignoreCase = true) }
            ?.value
            ?: throw IOException(INVALID_MESSAGE)

        val handler = OdtContentHandler()
        OoxmlSupport.parseXml(contentBytes, handler)
        val blocks = handler.blocks
        if (blocks.isEmpty()) {
            throw IOException("This ODT file contains no readable text.")
        }
        return PreviewContent.Docx(blocks = blocks, truncated = handler.truncated)
    }

    private class OdtContentHandler : DefaultHandler() {
        val blocks = mutableListOf<PreviewContent.DocxBlock>()
        var truncated = false
            private set

        private var totalChars = 0
        private var bodyDepth = 0
        private var textDepth = 0
        private var listDepth = 0
        private var noteBodyDepth = 0

        private var inTextElement = false
        private var currentHeadingLevel: Int? = null
        private var currentText = StringBuilder()

        private val tableRowStack = ArrayDeque<MutableList<String>>()
        private var cellParagraphs = mutableListOf<String>()
        private var inTableCell = false

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes?
        ) {
            val name = elementLocalName(localName, qName)
            when (name) {
                "body" -> bodyDepth++
                "text" -> if (bodyDepth > 0) textDepth++
                "list" -> if (textDepth > 0) {
                    flushPendingTextIfInsideList()
                    listDepth++
                }
                "note-body" -> if (textDepth > 0) noteBodyDepth++
                "table" -> if (textDepth > 0) {
                    // Nothing to push yet; table-row manages row cells.
                }
                "table-row" -> if (textDepth > 0) {
                    tableRowStack.addLast(mutableListOf())
                }
                "table-cell" -> if (tableRowStack.isNotEmpty()) {
                    inTableCell = true
                    cellParagraphs.clear()
                }
                "h" -> if (textDepth > 0 && !truncated) {
                    inTextElement = true
                    currentHeadingLevel = parseOutlineLevel(attributes)
                    currentText.setLength(0)
                }
                "p" -> if (textDepth > 0 && !truncated) {
                    inTextElement = true
                    currentHeadingLevel = null
                    currentText.setLength(0)
                }
                "s" -> if (inTextElement && !truncated) {
                    val count = parseIntAttr(attributes, "c")?.coerceIn(1, MAX_SPACES_PER_TAG) ?: 1
                    appendText(" ".repeat(count))
                }
                "tab" -> if (inTextElement && !truncated) {
                    appendText("\t")
                }
                "line-break" -> if (inTextElement && !truncated) {
                    appendText("\n")
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!inTextElement || truncated || length <= 0) return
            appendText(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val name = elementLocalName(localName, qName)
            when (name) {
                "h", "p" -> if (inTextElement) {
                    val value = normalizeBlockText(currentText.toString())
                    val level = currentHeadingLevel
                    inTextElement = false
                    currentHeadingLevel = null
                    currentText.setLength(0)
                    if (value.isNotEmpty()) {
                        when {
                            inTableCell && tableRowStack.isNotEmpty() -> cellParagraphs.add(value)
                            listDepth > 0 -> {
                                val indent = "  ".repeat((listDepth - 1).coerceAtLeast(0))
                                addBlock("$indent• $value", null)
                            }
                            noteBodyDepth > 0 -> addBlock(value, null)
                            else -> addBlock(value, level)
                        }
                    }
                }
                "table-cell" -> if (inTableCell) {
                    val row = tableRowStack.lastOrNull()
                    if (row != null) {
                        val cellText = cellParagraphs.joinToString(" ").trim()
                        if (cellText.isNotEmpty() || row.isNotEmpty()) {
                            row.add(cellText)
                        }
                    }
                    cellParagraphs.clear()
                    inTableCell = false
                }
                "table-row" -> {
                    val row = tableRowStack.removeLastOrNull()
                    if (row != null) {
                        while (row.isNotEmpty() && row.last().isEmpty()) {
                            row.removeAt(row.lastIndex)
                        }
                        if (row.any { it.isNotEmpty() }) {
                            addBlock(row.joinToString(" | "), null)
                        }
                    }
                }
                "note-body" -> if (noteBodyDepth > 0) noteBodyDepth--
                "list" -> if (listDepth > 0) listDepth--
                "text" -> if (textDepth > 0) textDepth--
                "body" -> if (bodyDepth > 0) bodyDepth--
            }
        }

        private fun flushPendingTextIfInsideList() {
            if (inTextElement && listDepth > 0) {
                val value = normalizeBlockText(currentText.toString())
                currentText.setLength(0)
                if (value.isNotEmpty()) {
                    val indent = "  ".repeat((listDepth - 1).coerceAtLeast(0))
                    addBlock("$indent• $value", null)
                }
            }
        }

        private fun appendText(text: String) {
            val remaining = MAX_PARAGRAPH_CHARS - currentText.length
            if (remaining <= 0) {
                truncated = true
                return
            }
            if (text.length > remaining) {
                currentText.append(text, 0, remaining)
                truncated = true
            } else {
                currentText.append(text)
            }
        }

        private fun appendText(ch: CharArray, start: Int, length: Int) {
            val remaining = MAX_PARAGRAPH_CHARS - currentText.length
            if (remaining <= 0) {
                truncated = true
                return
            }
            val take = length.coerceAtMost(remaining)
            currentText.append(ch, start, take)
            if (take < length) {
                truncated = true
            }
        }

        private fun addBlock(text: String, headingLevel: Int?) {
            if (blocks.size >= MAX_BLOCKS || totalChars >= MAX_CHARS) {
                truncated = true
                return
            }
            val remaining = MAX_CHARS - totalChars
            val bounded = if (text.length > remaining) {
                truncated = true
                text.substring(0, remaining)
            } else {
                text
            }
            if (bounded.isBlank()) return
            blocks.add(PreviewContent.DocxBlock(text = bounded, headingLevel = headingLevel))
            totalChars += bounded.length
            if (blocks.size >= MAX_BLOCKS || totalChars >= MAX_CHARS) {
                truncated = true
            }
        }

        private fun parseOutlineLevel(attributes: Attributes?): Int =
            parseIntAttr(attributes, "outline-level")?.coerceIn(1, 6) ?: 1

        private fun parseIntAttr(attributes: Attributes?, targetLocalName: String): Int? {
            if (attributes == null) return null
            for (i in 0 until attributes.length) {
                val attrName = elementLocalName(attributes.getLocalName(i), attributes.getQName(i))
                if (attrName == targetLocalName) {
                    return attributes.getValue(i)?.trim()?.toIntOrNull()
                }
            }
            return null
        }

        private fun elementLocalName(localName: String?, qName: String?): String {
            if (!localName.isNullOrEmpty()) return localName
            val raw = qName.orEmpty()
            val colon = raw.indexOf(':')
            return if (colon >= 0 && colon + 1 < raw.length) raw.substring(colon + 1) else raw
        }

        private fun normalizeBlockText(raw: String): String {
            val lines = raw.split('\n').map { line ->
                line.trimEnd().replace(Regex("[ ]{2,}"), " ")
            }
            return lines.joinToString("\n").trim()
        }
    }
}
