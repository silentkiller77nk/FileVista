package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream
import java.util.ArrayDeque

object DocxParser {
    const val DEFAULT_MAX_BLOCKS = 2000
    const val DEFAULT_MAX_CHARS = 500_000
    private const val MAX_PARAGRAPH_CHARS = 32_768

    private class ParagraphState(
        var headingLevel: Int? = null,
        var isListItem: Boolean = false,
        val buffer: StringBuilder = StringBuilder()
    )

    private class TableState(
        var inRow: Boolean = false,
        var inCell: Boolean = false,
        val rowCells: MutableList<String> = mutableListOf(),
        val cellBuffer: StringBuilder = StringBuilder()
    )

    fun parse(
        input: InputStream,
        maxBlocks: Int = DEFAULT_MAX_BLOCKS,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): PreviewContent.Docx {
        val entries = OoxmlSupport.readZipEntries(
            input = input,
            entryFilter = { name ->
                name == "word/document.xml" ||
                    name == "word/footnotes.xml" ||
                    name == "word/endnotes.xml" ||
                    (name.startsWith("word/header") && name.endsWith(".xml")) ||
                    (name.startsWith("word/footer") && name.endsWith(".xml"))
            }
        )
        val documentXml = entries["word/document.xml"]
            ?: throw IOException("This DOCX file is missing its document content.")

        val blocks = mutableListOf<PreviewContent.DocxBlock>()
        var totalChars = 0
        var truncated = false

        fun parseXmlPart(xmlBytes: ByteArray) {
            if (truncated) return
            val handler = object : DefaultHandler() {
                private val paragraphStack = ArrayDeque<ParagraphState>()
                private val tableStack = ArrayDeque<TableState>()
                private var inTextDepth = 0
                private var skipSubtreeDepth = 0

                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes
                ) {
                    if (truncated) return
                    val name = localName?.takeIf { it.isNotEmpty() }
                        ?: qName?.substringAfter(':')
                        ?: return
                    if (skipSubtreeDepth > 0) {
                        if (name == "instrText" || name == "delText" || name == "del" || name == "Fallback") {
                            skipSubtreeDepth++
                        }
                        return
                    }
                    when (name) {
                        "instrText", "delText", "del", "Fallback" -> skipSubtreeDepth++
                        "tbl" -> tableStack.addLast(TableState())
                        "tr" -> tableStack.lastOrNull()?.let { table ->
                            table.inRow = true
                            table.rowCells.clear()
                        }
                        "tc" -> tableStack.lastOrNull()?.takeIf { it.inRow }?.let { table ->
                            table.inCell = true
                            table.cellBuffer.setLength(0)
                        }
                        "p" -> paragraphStack.addLast(ParagraphState())
                        "pStyle" -> {
                            val currentParagraph = paragraphStack.lastOrNull()
                            val insideTableCell = tableStack.lastOrNull()?.inCell == true
                            if (currentParagraph != null && !insideTableCell) {
                                val styleVal = attributes.getValue("w:val")
                                    ?: attributes.getValue("val")
                                currentParagraph.headingLevel = parseHeadingLevel(styleVal)
                            }
                        }
                        "numPr" -> {
                            val currentParagraph = paragraphStack.lastOrNull()
                            val insideTableCell = tableStack.lastOrNull()?.inCell == true
                            if (currentParagraph != null && !insideTableCell) {
                                currentParagraph.isListItem = true
                            }
                        }
                        "t" -> if (paragraphStack.isNotEmpty()) {
                            inTextDepth++
                        }
                        "br", "cr" -> if (paragraphStack.isNotEmpty()) {
                            appendLimited(paragraphStack.last().buffer, "\n")
                        }
                        "tab" -> if (paragraphStack.isNotEmpty()) {
                            appendLimited(paragraphStack.last().buffer, "\t")
                        }
                        "noBreakHyphen" -> if (paragraphStack.isNotEmpty()) {
                            appendLimited(paragraphStack.last().buffer, "-")
                        }
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (truncated || skipSubtreeDepth > 0 || inTextDepth <= 0) return
                    val currentParagraph = paragraphStack.lastOrNull() ?: return
                    val remaining = MAX_PARAGRAPH_CHARS - currentParagraph.buffer.length
                    if (remaining > 0) {
                        currentParagraph.buffer.append(ch, start, minOf(length, remaining))
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    if (truncated) return
                    val name = localName?.takeIf { it.isNotEmpty() }
                        ?: qName?.substringAfter(':')
                        ?: return
                    if (skipSubtreeDepth > 0) {
                        if (name == "instrText" || name == "delText" || name == "del" || name == "Fallback") {
                            skipSubtreeDepth--
                        }
                        return
                    }
                    when (name) {
                        "t" -> if (inTextDepth > 0) inTextDepth--
                        "p" -> {
                            val state = if (paragraphStack.isNotEmpty()) paragraphStack.removeLast() else return
                            val rawText = state.buffer.toString().trim()
                            val activeTable = tableStack.lastOrNull()
                            if (activeTable != null && activeTable.inCell && paragraphStack.isEmpty()) {
                                if (rawText.isNotEmpty()) {
                                    if (activeTable.cellBuffer.isNotEmpty()) activeTable.cellBuffer.append('\n')
                                    activeTable.cellBuffer.append(rawText)
                                }
                            } else if (rawText.isNotEmpty()) {
                                val formatted = if (state.isListItem && state.headingLevel == null) {
                                    "• $rawText"
                                } else {
                                    rawText
                                }
                                appendBlock(PreviewContent.DocxBlock(formatted, state.headingLevel))
                            }
                        }
                        "tc" -> tableStack.lastOrNull()?.takeIf { it.inRow && it.inCell }?.let { table ->
                            table.rowCells.add(table.cellBuffer.toString().trim())
                            table.inCell = false
                            table.cellBuffer.setLength(0)
                        }
                        "tr" -> tableStack.lastOrNull()?.takeIf { it.inRow }?.let { table ->
                            val rowText = table.rowCells.filter { it.isNotEmpty() }.joinToString(" | ")
                            if (rowText.isNotEmpty()) {
                                val parentTable = if (tableStack.size > 1) {
                                    val popped = tableStack.removeLast()
                                    val parent = tableStack.lastOrNull()
                                    tableStack.addLast(popped)
                                    parent
                                } else {
                                    null
                                }
                                if (parentTable != null && parentTable.inCell) {
                                    if (parentTable.cellBuffer.isNotEmpty()) parentTable.cellBuffer.append('\n')
                                    parentTable.cellBuffer.append(rowText)
                                } else {
                                    appendBlock(PreviewContent.DocxBlock(rowText, headingLevel = null))
                                }
                            }
                            table.inRow = false
                            table.rowCells.clear()
                        }
                        "tbl" -> if (tableStack.isNotEmpty()) {
                            tableStack.removeLast()
                        }
                    }
                }

                private fun appendLimited(sb: StringBuilder, text: String) {
                    if (sb.length + text.length <= MAX_PARAGRAPH_CHARS) {
                        sb.append(text)
                    }
                }

                private fun appendBlock(block: PreviewContent.DocxBlock) {
                    if (blocks.size >= maxBlocks || totalChars + block.text.length > maxChars) {
                        truncated = true
                        return
                    }
                    blocks.add(block)
                    totalChars += block.text.length
                }
            }
            OoxmlSupport.parseXml(xmlBytes, handler)
        }

        parseXmlPart(documentXml)

        val supplementaryParts = buildList {
            entries.keys.filter { it.startsWith("word/header") }.sorted().forEach { add(it) }
            entries["word/footnotes.xml"]?.let { add("word/footnotes.xml") }
            entries["word/endnotes.xml"]?.let { add("word/endnotes.xml") }
            entries.keys.filter { it.startsWith("word/footer") }.sorted().forEach { add(it) }
        }
        for (partName in supplementaryParts) {
            if (truncated) break
            entries[partName]?.let(::parseXmlPart)
        }

        if (blocks.isEmpty()) {
            throw IOException("This DOCX document has no readable text.")
        }
        return PreviewContent.Docx(blocks = blocks, truncated = truncated)
    }

    private fun parseHeadingLevel(style: String?): Int? {
        if (style.isNullOrBlank()) return null
        val normalized = style.trim().lowercase()
        if (normalized == "title") return 1
        if (normalized == "subtitle") return 2
        val match = Regex("""heading\s*([1-6])""").find(normalized)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 3)
    }
}
