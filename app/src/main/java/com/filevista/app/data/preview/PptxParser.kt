package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream
import java.util.ArrayDeque

object PptxParser {
    const val DEFAULT_MAX_SLIDES = 100
    private const val MAX_SHAPE_CHARS = 32_768

    private class ShapeState(
        var isTitle: Boolean = false,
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
        maxSlides: Int = DEFAULT_MAX_SLIDES
    ): PreviewContent.Pptx {
        var allowedSlides: Set<String>? = null
        var presentationXml: ByteArray? = null
        var relsXml: ByteArray? = null
        val seenSlidePaths = linkedSetOf<String>()
        val slideEntries = linkedMapOf<String, ByteArray>()
        val slideRelsEntries = linkedMapOf<String, ByteArray>()
        val notesEntries = linkedMapOf<String, ByteArray>()

        OoxmlSupport.streamZipEntries(
            input = input,
            entryFilter = { name ->
                val isSlide = name.startsWith("ppt/slides/slide") && name.endsWith(".xml")
                val isSlideRels = name.startsWith("ppt/slides/_rels/slide") && name.endsWith(".xml.rels")
                val isNotes = name.startsWith("ppt/notesSlides/notesSlide") && name.endsWith(".xml")
                if (isSlide) {
                    seenSlidePaths.add(name)
                }
                name == "ppt/presentation.xml" ||
                    name == "ppt/_rels/presentation.xml.rels" ||
                    (isSlide && (allowedSlides == null || name in allowedSlides!!)) ||
                    isSlideRels ||
                    isNotes
            }
        ) { name, bytes ->
            when {
                name == "ppt/presentation.xml" -> {
                    presentationXml = bytes
                    relsXml?.let { rels ->
                        val parsedRels = OoxmlSupport.parseRelationships(rels)
                        allowedSlides = parsePresentationSlideOrder(bytes, parsedRels).take(maxSlides).toSet()
                            .ifEmpty { null }
                    }
                }
                name == "ppt/_rels/presentation.xml.rels" -> {
                    relsXml = bytes
                    presentationXml?.let { pres ->
                        val parsedRels = OoxmlSupport.parseRelationships(bytes)
                        allowedSlides = parsePresentationSlideOrder(pres, parsedRels).take(maxSlides).toSet()
                            .ifEmpty { null }
                    }
                }
                name.startsWith("ppt/slides/slide") && name.endsWith(".xml") -> {
                    slideEntries[name] = bytes
                }
                name.startsWith("ppt/slides/_rels/slide") && name.endsWith(".xml.rels") -> {
                    slideRelsEntries[name] = bytes
                }
                name.startsWith("ppt/notesSlides/notesSlide") && name.endsWith(".xml") -> {
                    notesEntries[name] = bytes
                }
            }
        }

        if (presentationXml == null && seenSlidePaths.isEmpty()) {
            throw IOException("This PPTX file is missing its presentation content.")
        }

        val rels = relsXml?.let { OoxmlSupport.parseRelationships(it) } ?: emptyMap()

        val allOrderedSlidePaths = presentationXml
            ?.let { parsePresentationSlideOrder(it, rels) }
            ?.filter { it in seenSlidePaths }
            ?.ifEmpty { null }
            ?: seenSlidePaths
                .sortedBy { extractSlideNumber(it) }

        val availableOrdered = allOrderedSlidePaths.filter { slideEntries.containsKey(it) }
        if (availableOrdered.isEmpty()) {
            throw IOException("This PPTX presentation contains no slides.")
        }

        val truncated = allOrderedSlidePaths.size > maxSlides
        val slides = availableOrdered.take(maxSlides).mapIndexed { index, path ->
            val slideXml = slideEntries.getValue(path)
            val groups = parseSlide(slideXml)
            val notes = resolveSlideNotes(path, slideRelsEntries, notesEntries)
            PreviewContent.PptxSlide(
                slideNumber = index + 1,
                groups = groups,
                notes = notes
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
                        resolveSafePptTarget("ppt", target)?.let { paths.add(it) }
                    }
                }
            }
        })
        return paths
    }

    private fun parseSlide(bytes: ByteArray): List<PreviewContent.PptxSlideGroup> {
        val groups = mutableListOf<PreviewContent.PptxSlideGroup>()
        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            private val shapeStack = ArrayDeque<ShapeState>()
            private val tableStack = ArrayDeque<TableState>()
            private val paragraphStack = ArrayDeque<StringBuilder>()
            private var inTextDepth = 0
            private var skipSubtreeDepth = 0

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes
            ) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                if (skipSubtreeDepth > 0) {
                    if (name == "Fallback") skipSubtreeDepth++
                    return
                }
                when (name) {
                    "Fallback" -> skipSubtreeDepth++
                    "sp" -> shapeStack.addLast(ShapeState())
                    "ph" -> shapeStack.lastOrNull()?.let { shape ->
                        val phType = attributes.getValue("type")?.lowercase()
                        if (phType == "title" || phType == "ctrtitle") {
                            shape.isTitle = true
                        }
                    }
                    "tbl" -> tableStack.addLast(TableState())
                    "tr" -> tableStack.lastOrNull()?.let { table ->
                        table.inRow = true
                        table.rowCells.clear()
                    }
                    "tc" -> tableStack.lastOrNull()?.takeIf { it.inRow }?.let { table ->
                        table.inCell = true
                        table.cellBuffer.setLength(0)
                    }
                    "p" -> paragraphStack.addLast(StringBuilder())
                    "t" -> if (paragraphStack.isNotEmpty()) inTextDepth++
                    "br" -> paragraphStack.lastOrNull()?.let { pb ->
                        if (pb.length < MAX_SHAPE_CHARS) pb.append('\n')
                    }
                    "tab" -> paragraphStack.lastOrNull()?.let { pb ->
                        if (pb.length < MAX_SHAPE_CHARS) pb.append('\t')
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (skipSubtreeDepth > 0 || inTextDepth <= 0) return
                val pb = paragraphStack.lastOrNull() ?: return
                val remaining = MAX_SHAPE_CHARS - pb.length
                if (remaining > 0) {
                    pb.append(ch, start, minOf(length, remaining))
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                if (skipSubtreeDepth > 0) {
                    if (name == "Fallback") skipSubtreeDepth--
                    return
                }
                when (name) {
                    "t" -> if (inTextDepth > 0) inTextDepth--
                    "p" -> {
                        val pb = if (paragraphStack.isNotEmpty()) paragraphStack.removeLast() else return
                        val text = pb.toString().trim()
                        if (text.isNotEmpty()) {
                            val activeTable = tableStack.lastOrNull()
                            val activeShape = shapeStack.lastOrNull()
                            if (activeTable != null && activeTable.inCell) {
                                if (activeTable.cellBuffer.isNotEmpty()) activeTable.cellBuffer.append('\n')
                                activeTable.cellBuffer.append(text)
                            } else if (activeShape != null) {
                                if (activeShape.buffer.length < MAX_SHAPE_CHARS) {
                                    if (activeShape.buffer.isNotEmpty()) activeShape.buffer.append('\n')
                                    activeShape.buffer.append(text)
                                }
                            }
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
                            groups.add(PreviewContent.PptxSlideGroup(rowText, isTitle = false))
                        }
                        table.inRow = false
                        table.rowCells.clear()
                    }
                    "tbl" -> if (tableStack.isNotEmpty()) {
                        tableStack.removeLast()
                    }
                    "sp" -> {
                        val shape = if (shapeStack.isNotEmpty()) shapeStack.removeLast() else return
                        val text = shape.buffer.toString().trim()
                        if (text.isNotEmpty()) {
                            groups.add(PreviewContent.PptxSlideGroup(text, isTitle = shape.isTitle))
                        }
                    }
                }
            }
        })
        return groups
    }

    private fun resolveSlideNotes(
        slidePath: String,
        slideRelsEntries: Map<String, ByteArray>,
        notesEntries: Map<String, ByteArray>
    ): String? {
        if (slideRelsEntries.isEmpty() || notesEntries.isEmpty()) return null
        val slideFileName = slidePath.substringAfterLast('/')
        val relsPath = "ppt/slides/_rels/$slideFileName.rels"
        val relsBytes = slideRelsEntries[relsPath] ?: return null
        val relsMap = runCatching { OoxmlSupport.parseRelationships(relsBytes) }.getOrNull() ?: return null
        val notesPath = relsMap.values
            .mapNotNull { resolveSafePptTarget("ppt/slides", it) }
            .firstOrNull { it.startsWith("ppt/notesSlides/") && it in notesEntries }
            ?: return null
        val notesBytes = notesEntries[notesPath] ?: return null
        return runCatching { parseNotesSlide(notesBytes) }.getOrNull()
    }

    /**
     * Resolves an OOXML relationship target strictly within `ppt/`, rejecting any `..` traversal
     * that escapes above `ppt/` or leaves a remaining `..` segment.
     */
    internal fun resolveSafePptTarget(baseDir: String, rawTarget: String): String? {
        val normalizedInput = rawTarget.replace('\\', '/').trim()
        if (normalizedInput.isEmpty()) return null
        val combined = if (normalizedInput.startsWith("/")) {
            normalizedInput.trimStart('/')
        } else {
            "${baseDir.trimEnd('/')}/$normalizedInput"
        }
        val parts = ArrayList<String>()
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> {
                    // Reject any traversal climbing past the archive root or out of ppt/.
                    if (parts.isEmpty() || (parts.size == 1 && parts[0] == "ppt")) {
                        return null
                    }
                    parts.removeAt(parts.lastIndex)
                }
                else -> parts.add(segment)
            }
        }
        if (parts.isEmpty() || parts.any { it == ".." }) return null
        val resolved = parts.joinToString("/")
        return if (resolved.startsWith("ppt/")) resolved else null
    }

    private fun parseNotesSlide(bytes: ByteArray): String? {
        val lines = mutableListOf<String>()
        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            private var inShape = false
            private var isSlideNumPlaceholder = false
            private var inParagraph = false
            private var inText = false
            private var inField = false
            private val buffer = StringBuilder()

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
                        isSlideNumPlaceholder = false
                    }
                    "ph" -> if (inShape) {
                        val phType = attributes.getValue("type")?.lowercase()
                        if (phType == "sldnum" || phType == "sldimg" || phType == "hdr" || phType == "ftr" || phType == "dt") {
                            isSlideNumPlaceholder = true
                        }
                    }
                    "fld" -> inField = true
                    "p" -> if (inShape && !isSlideNumPlaceholder) {
                        inParagraph = true
                        buffer.setLength(0)
                    }
                    "t" -> if (inParagraph && !inField) inText = true
                    "br" -> if (inParagraph && !inField && buffer.length < MAX_SHAPE_CHARS) buffer.append('\n')
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (!inText || !inParagraph || isSlideNumPlaceholder) return
                val remaining = MAX_SHAPE_CHARS - buffer.length
                if (remaining > 0) buffer.append(ch, start, minOf(length, remaining))
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "t" -> inText = false
                    "fld" -> inField = false
                    "p" -> if (inParagraph) {
                        val line = buffer.toString().trim()
                        if (line.isNotEmpty()) lines.add(line)
                        inParagraph = false
                        buffer.setLength(0)
                    }
                    "sp" -> {
                        inShape = false
                        isSlideNumPlaceholder = false
                    }
                }
            }
        })
        return lines.joinToString("\n").trim().ifEmpty { null }
    }

    private fun extractSlideNumber(path: String): Int {
        val num = Regex("""slide(\d+)\.xml$""").find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return num ?: Int.MAX_VALUE
    }
}
