package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream

object DocxParser {
    const val DEFAULT_MAX_BLOCKS = 2000
    const val DEFAULT_MAX_CHARS = 500_000

    fun parse(
        input: InputStream,
        maxBlocks: Int = DEFAULT_MAX_BLOCKS,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): PreviewContent.Docx {
        val entries = OoxmlSupport.readZipEntries(
            input = input,
            entryFilter = { it == "word/document.xml" }
        )
        val documentXml = entries["word/document.xml"]
            ?: throw IOException("This DOCX file is missing its document content.")

        val blocks = mutableListOf<PreviewContent.DocxBlock>()
        var totalChars = 0
        var truncated = false

        val handler = object : DefaultHandler() {
            private var inParagraph = false
            private var inTable = false
            private var inTableRow = false
            private var inTableCell = false
            private var inText = false
            private var skipTextDepth = 0
            private var headingLevel: Int? = null
            private val paragraphBuffer = StringBuilder()
            private val rowCells = mutableListOf<String>()
            private val cellBuffer = StringBuilder()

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
                when (name) {
                    "instrText", "delText" -> skipTextDepth++
                    "tbl" -> inTable = true
                    "tr" -> if (inTable) {
                        inTableRow = true
                        rowCells.clear()
                    }
                    "tc" -> if (inTableRow) {
                        inTableCell = true
                        cellBuffer.setLength(0)
                    }
                    "p" -> {
                        inParagraph = true
                        headingLevel = null
                        paragraphBuffer.setLength(0)
                    }
                    "pStyle" -> if (inParagraph && !inTableCell) {
                        val styleVal = attributes.getValue("w:val")
                            ?: attributes.getValue("val")
                        headingLevel = parseHeadingLevel(styleVal)
                    }
                    "t" -> if (inParagraph && skipTextDepth == 0) {
                        inText = true
                    }
                    "br", "cr" -> if (inParagraph && skipTextDepth == 0) {
                        paragraphBuffer.append('\n')
                    }
                    "tab" -> if (inParagraph && skipTextDepth == 0) {
                        paragraphBuffer.append('\t')
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (truncated || !inText || skipTextDepth > 0) return
                paragraphBuffer.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                if (truncated) return
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "instrText", "delText" -> if (skipTextDepth > 0) skipTextDepth--
                    "t" -> inText = false
                    "p" -> {
                        val text = paragraphBuffer.toString().trim()
                        if (inTableCell) {
                            if (text.isNotEmpty()) {
                                if (cellBuffer.isNotEmpty()) cellBuffer.append('\n')
                                cellBuffer.append(text)
                            }
                        } else if (text.isNotEmpty()) {
                            appendBlock(PreviewContent.DocxBlock(text, headingLevel))
                        }
                        inParagraph = false
                        headingLevel = null
                        paragraphBuffer.setLength(0)
                    }
                    "tc" -> if (inTableRow) {
                        rowCells.add(cellBuffer.toString().trim())
                        inTableCell = false
                        cellBuffer.setLength(0)
                    }
                    "tr" -> if (inTable) {
                        val rowText = rowCells.filter { it.isNotEmpty() }.joinToString(" | ")
                        if (rowText.isNotEmpty()) {
                            appendBlock(PreviewContent.DocxBlock(rowText, headingLevel = null))
                        }
                        inTableRow = false
                        rowCells.clear()
                    }
                    "tbl" -> inTable = false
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

        OoxmlSupport.parseXml(documentXml, handler)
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
