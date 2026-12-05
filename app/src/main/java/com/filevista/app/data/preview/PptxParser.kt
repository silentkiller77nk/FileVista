package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream

object PptxParser {
    const val DEFAULT_MAX_SLIDES = 100

    fun parse(
        input: InputStream,
        maxSlides: Int = DEFAULT_MAX_SLIDES
    ): PreviewContent.Pptx {
        val entries = OoxmlSupport.readZipEntries(
            input = input,
            entryFilter = { name ->
                name == "ppt/presentation.xml" ||
                    name == "ppt/_rels/presentation.xml.rels" ||
                    (name.startsWith("ppt/slides/slide") && name.endsWith(".xml"))
            }
        )

        if (!entries.containsKey("ppt/presentation.xml") && entries.keys.none { it.startsWith("ppt/slides/") }) {
            throw IOException("This PPTX file is missing its presentation content.")
        }

        val rels = entries["ppt/_rels/presentation.xml.rels"]
            ?.let { OoxmlSupport.parseRelationships(it) }
            ?: emptyMap()

        val orderedSlidePaths = entries["ppt/presentation.xml"]
            ?.let { parsePresentationSlideOrder(it, rels) }
            ?.filter { entries.containsKey(it) }
            ?.ifEmpty { null }
            ?: entries.keys
                .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
                .sortedBy { extractSlideNumber(it) }

        if (orderedSlidePaths.isEmpty()) {
            throw IOException("This PPTX presentation contains no slides.")
        }

        val truncated = orderedSlidePaths.size > maxSlides
        val slides = orderedSlidePaths.take(maxSlides).mapIndexed { index, path ->
            val slideXml = entries.getValue(path)
            val groups = parseSlide(slideXml)
            PreviewContent.PptxSlide(
                slideNumber = index + 1,
                groups = groups
            )
        }

        return PreviewContent.Pptx(slides = slides, truncated = truncated)
    }

    private fun parsePresentationSlideOrder(
        bytes: ByteArray,
        rels: Map<String, String>
    ): List<String> {
        val paths = mutableListOf<String>()
        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes
            ) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                if (name == "sldId") {
                    val relId = attributes.getValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                        ?: attributes.getValue("r:id")
                    val target = relId?.let { rels[it] }
                    if (!target.isNullOrBlank()) {
                        paths.add(OoxmlSupport.resolveTarget("ppt", target))
                    }
                }
            }
        })
        return paths
    }

    private fun parseSlide(bytes: ByteArray): List<PreviewContent.PptxSlideGroup> {
        val groups = mutableListOf<PreviewContent.PptxSlideGroup>()
        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            private var inShape = false
            private var isTitleShape = false
            private var inParagraph = false
            private var inText = false
            private var inTable = false
            private var inTableRow = false
            private var inTableCell = false
            private val shapeBuffer = StringBuilder()
            private val paragraphBuffer = StringBuilder()
            private val rowCells = mutableListOf<String>()
            private val cellBuffer = StringBuilder()

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes
            ) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "sp" -> {
                        inShape = true
                        isTitleShape = false
                        shapeBuffer.setLength(0)
                    }
                    "ph" -> if (inShape) {
                        val phType = attributes.getValue("type")?.lowercase()
                        if (phType == "title" || phType == "ctrtitle") {
                            isTitleShape = true
                        }
                    }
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
                        paragraphBuffer.setLength(0)
                    }
                    "t" -> if (inParagraph) inText = true
                    "br" -> if (inParagraph) paragraphBuffer.append('\n')
                    "tab" -> if (inParagraph) paragraphBuffer.append('\t')
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inText) {
                    paragraphBuffer.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "t" -> inText = false
                    "p" -> {
                        val text = paragraphBuffer.toString().trim()
                        if (text.isNotEmpty()) {
                            if (inTableCell) {
                                if (cellBuffer.isNotEmpty()) cellBuffer.append('\n')
                                cellBuffer.append(text)
                            } else if (inShape) {
                                if (shapeBuffer.isNotEmpty()) shapeBuffer.append('\n')
                                shapeBuffer.append(text)
                            }
                        }
                        inParagraph = false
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
                            groups.add(PreviewContent.PptxSlideGroup(rowText, isTitle = false))
                        }
                        inTableRow = false
                        rowCells.clear()
                    }
                    "tbl" -> inTable = false
                    "sp" -> {
                        val text = shapeBuffer.toString().trim()
                        if (text.isNotEmpty()) {
                            groups.add(PreviewContent.PptxSlideGroup(text, isTitle = isTitleShape))
                        }
                        inShape = false
                        isTitleShape = false
                        shapeBuffer.setLength(0)
                    }
                }
            }
        })
        return groups
    }

    private fun extractSlideNumber(path: String): Int {
        val num = Regex("""slide(\d+)\.xml$""").find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return num ?: Int.MAX_VALUE
    }
}
