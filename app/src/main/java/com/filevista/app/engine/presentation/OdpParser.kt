package com.filevista.app.engine.presentation

import com.filevista.app.data.preview.OoxmlSupport
import com.filevista.app.data.preview.PreviewContent
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream

/**
 * Pure-Kotlin, XXE- and ZIP-bomb-safe streaming parser for OpenDocument Presentation (`.odp`).
 * Outputs existing [PreviewContent.Pptx] model (including speaker `notes`) for Studio 3.
 */
object OdpParser {
    const val DEFAULT_MAX_SLIDES = 100
    const val MAX_SHAPE_CHARS = 32_768

    private const val MANIFEST_PATH = "META-INF/manifest.xml"
    private const val CONTENT_PATH = "content.xml"
    private const val ENCRYPTED_MESSAGE = "This ODP file is password-protected."
    private const val INVALID_MESSAGE = "Invalid or corrupted ODP file."

    fun parse(
        input: InputStream,
        maxSlides: Int = DEFAULT_MAX_SLIDES
    ): PreviewContent.Pptx {
        val entries = OoxmlSupport.readZipEntries(
            input = input,
            entryFilter = { name ->
                name.equals(MANIFEST_PATH, ignoreCase = true) ||
                    name.equals(CONTENT_PATH, ignoreCase = true)
            }
        )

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

        val handler = OdpContentHandler(maxSlides.coerceAtLeast(1))
        OoxmlSupport.parseXml(contentBytes, handler)

        if (handler.slides.isEmpty()) {
            throw IOException("This ODP presentation contains no slides.")
        }
        return PreviewContent.Pptx(
            slides = handler.slides,
            truncated = handler.truncated
        )
    }

    private class OdpContentHandler(
        private val maxSlides: Int
    ) : DefaultHandler() {
        val slides = mutableListOf<PreviewContent.PptxSlide>()
        var truncated = false
            private set

        private var inPresentation = false
        private var inPage = false
        private var inNotes = false
        private var inFrame = false
        private var currentFrameIsTitle = false
        private var currentFrameBuffer = StringBuilder()

        private var currentGroups = mutableListOf<PreviewContent.PptxSlideGroup>()
        private var currentNotes = mutableListOf<String>()

        private var listDepth = 0
        private var inParagraph = false
        private var paraBuffer = StringBuilder()
        private var skipPageNumberDepth = 0

        private var tableRowStack = ArrayDeque<MutableList<String>>()
        private var inTableCell = false
        private var cellBuffer = StringBuilder()

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes?
        ) {
            val name = elementLocalName(localName, qName)
            when (name) {
                "presentation" -> inPresentation = true
                "page" -> if (inPresentation) {
                    if (slides.size >= maxSlides) {
                        truncated = true
                    } else {
                        inPage = true
                        currentGroups = mutableListOf()
                        currentNotes = mutableListOf()
                        inNotes = false
                    }
                }
                "notes" -> if (inPage) {
                    inNotes = true
                }
                "frame" -> if (inPage) {
                    inFrame = true
                    val presClass = getAttr(attributes, "class")?.lowercase()
                    currentFrameIsTitle = !inNotes && (presClass == "title" || presClass == "ctrtitle")
                    currentFrameBuffer.setLength(0)
                }
                "list" -> if (inPage) listDepth++
                "page-number" -> if (inPage) skipPageNumberDepth++
                "table-row" -> if (inPage) {
                    tableRowStack.addLast(mutableListOf())
                }
                "table-cell" -> if (tableRowStack.isNotEmpty()) {
                    inTableCell = true
                    cellBuffer.setLength(0)
                }
                "p", "h" -> if (inPage) {
                    inParagraph = true
                    paraBuffer.setLength(0)
                }
                "s" -> if (inParagraph && skipPageNumberDepth == 0) {
                    val count = getAttr(attributes, "c")?.trim()?.toIntOrNull()?.coerceIn(1, 64) ?: 1
                    appendToPara(" ".repeat(count))
                }
                "tab" -> if (inParagraph && skipPageNumberDepth == 0) appendToPara("\t")
                "line-break" -> if (inParagraph && skipPageNumberDepth == 0) appendToPara("\n")
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!inParagraph || skipPageNumberDepth > 0 || length <= 0) return
            val remaining = MAX_SHAPE_CHARS - paraBuffer.length
            if (remaining <= 0) return
            paraBuffer.append(ch, start, minOf(length, remaining))
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val name = elementLocalName(localName, qName)
            when (name) {
                "page-number" -> if (skipPageNumberDepth > 0) skipPageNumberDepth--
                "p", "h" -> if (inParagraph) {
                    val raw = paraBuffer.toString().trim()
                    paraBuffer.setLength(0)
                    inParagraph = false
                    if (raw.isNotEmpty()) {
                        val formatted = if (!inTableCell && listDepth > 0 && !raw.startsWith("•")) {
                            val indent = "  ".repeat((listDepth - 1).coerceAtLeast(0))
                            "$indent• $raw"
                        } else {
                            raw
                        }
                        when {
                            inTableCell -> {
                                if (cellBuffer.isNotEmpty()) cellBuffer.append('\n')
                                appendBounded(cellBuffer, formatted)
                            }
                            inNotes -> currentNotes.add(formatted)
                            inFrame -> {
                                if (currentFrameBuffer.isNotEmpty()) currentFrameBuffer.append('\n')
                                appendBounded(currentFrameBuffer, formatted)
                            }
                            else -> {
                                currentGroups.add(
                                    PreviewContent.PptxSlideGroup(text = formatted, isTitle = false)
                                )
                            }
                        }
                    }
                }
                "table-cell" -> if (inTableCell) {
                    tableRowStack.lastOrNull()?.add(cellBuffer.toString().trim())
                    cellBuffer.setLength(0)
                    inTableCell = false
                }
                "table-row" -> {
                    val row = tableRowStack.removeLastOrNull()
                    if (row != null) {
                        val rowText = row.filter { it.isNotEmpty() }.joinToString(" | ")
                        if (rowText.isNotEmpty()) {
                            if (inNotes) {
                                currentNotes.add(rowText)
                            } else {
                                currentGroups.add(
                                    PreviewContent.PptxSlideGroup(text = rowText, isTitle = false)
                                )
                            }
                        }
                    }
                }
                "list" -> if (listDepth > 0) listDepth--
                "frame" -> if (inFrame) {
                    if (!inNotes) {
                        val frameText = currentFrameBuffer.toString().trim()
                        if (frameText.isNotEmpty()) {
                            currentGroups.add(
                                PreviewContent.PptxSlideGroup(
                                    text = frameText,
                                    isTitle = currentFrameIsTitle
                                )
                            )
                        }
                    }
                    currentFrameBuffer.setLength(0)
                    currentFrameIsTitle = false
                    inFrame = false
                }
                "notes" -> if (inNotes) inNotes = false
                "page" -> if (inPage) {
                    val notesText = currentNotes.joinToString("\n").trim().ifEmpty { null }
                    // Ensure at least a title heuristic if no explicit presentation:class="title" existed.
                    val normalizedGroups = if (
                        currentGroups.size > 1 && currentGroups.none { it.isTitle }
                    ) {
                        listOf(currentGroups.first().copy(isTitle = true)) + currentGroups.drop(1)
                    } else {
                        currentGroups.toList()
                    }
                    slides.add(
                        PreviewContent.PptxSlide(
                            slideNumber = slides.size + 1,
                            groups = normalizedGroups,
                            notes = notesText
                        )
                    )
                    inPage = false
                }
                "presentation" -> inPresentation = false
            }
        }

        private fun appendToPara(text: String) {
            appendBounded(paraBuffer, text)
        }

        private fun appendBounded(target: StringBuilder, text: String) {
            val remaining = MAX_SHAPE_CHARS - target.length
            if (remaining <= 0) return
            target.append(if (text.length > remaining) text.substring(0, remaining) else text)
        }

        private fun getAttr(attributes: Attributes?, targetLocalName: String): String? {
            if (attributes == null) return null
            for (i in 0 until attributes.length) {
                val attrName = elementLocalName(attributes.getLocalName(i), attributes.getQName(i))
                if (attrName == targetLocalName) {
                    return attributes.getValue(i)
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
    }
}
