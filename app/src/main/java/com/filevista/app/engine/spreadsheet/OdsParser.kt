package com.filevista.app.engine.spreadsheet

import com.filevista.app.data.preview.OoxmlSupport
import com.filevista.app.data.preview.PreviewContent
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream

/**
 * Pure-Kotlin, XXE- and ZIP/repeat-bomb-safe streaming parser for OpenDocument Spreadsheet (`.ods`).
 * Outputs existing [PreviewContent.Xlsx] model for Studio 2 unified rendering.
 */
object OdsParser {
    const val DEFAULT_MAX_SHEETS = 20
    const val DEFAULT_MAX_ROWS = 500
    const val DEFAULT_MAX_COLUMNS = 48
    const val DEFAULT_MAX_CELL_CHARS = 4_000

    private const val MANIFEST_PATH = "META-INF/manifest.xml"
    private const val CONTENT_PATH = "content.xml"
    private const val ENCRYPTED_MESSAGE = "This ODS file is password-protected."
    private const val INVALID_MESSAGE = "Invalid or corrupted ODS file."

    fun parse(
        input: InputStream,
        maxSheets: Int = DEFAULT_MAX_SHEETS,
        maxRows: Int = DEFAULT_MAX_ROWS,
        maxColumns: Int = DEFAULT_MAX_COLUMNS,
        maxCellChars: Int = DEFAULT_MAX_CELL_CHARS
    ): PreviewContent.Xlsx {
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

        val handler = OdsContentHandler(
            maxSheets = maxSheets.coerceAtLeast(1),
            maxRows = maxRows.coerceAtLeast(1),
            maxColumns = maxColumns.coerceAtLeast(1),
            maxCellChars = maxCellChars.coerceAtLeast(1)
        )
        OoxmlSupport.parseXml(contentBytes, handler)

        if (handler.sheets.isEmpty()) {
            throw IOException("This ODS spreadsheet contains no sheets.")
        }
        return PreviewContent.Xlsx(
            sheets = handler.sheets,
            sheetsTruncated = handler.sheetsTruncated
        )
    }

    private class OdsContentHandler(
        private val maxSheets: Int,
        private val maxRows: Int,
        private val maxColumns: Int,
        private val maxCellChars: Int
    ) : DefaultHandler() {
        val sheets = mutableListOf<PreviewContent.XlsxSheet>()
        var sheetsTruncated = false
            private set

        private var inSpreadsheet = false
        private var tableDepth = 0
        private var currentSheetName = ""
        private var currentRows = mutableListOf<List<String>>()
        private var currentSheetTruncated = false

        private var inRow = false
        private var currentRowRepeat = 1
        private var currentRowCells = mutableListOf<String>()
        private var pendingEmptyCols = 0

        private var inCell = false
        private var currentCellRepeat = 1
        private var currentCellAttrValue: String? = null
        private var inParagraph = false
        private val cellParagraphs = mutableListOf<String>()
        private val paraBuffer = StringBuilder()

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes?
        ) {
            val name = elementLocalName(localName, qName)
            when (name) {
                "spreadsheet" -> inSpreadsheet = true
                "table" -> if (inSpreadsheet) {
                    tableDepth++
                    if (tableDepth == 1) {
                        if (sheets.size >= maxSheets) {
                            sheetsTruncated = true
                        } else {
                            currentSheetName = getAttr(attributes, "name")?.ifBlank { null }
                                ?: "Sheet ${sheets.size + 1}"
                            currentRows = mutableListOf()
                            currentSheetTruncated = false
                        }
                    }
                }
                "table-row" -> if (tableDepth == 1 && sheets.size < maxSheets) {
                    if (currentRows.size >= maxRows) {
                        inRow = false
                        currentSheetTruncated = true
                    } else {
                        inRow = true
                        currentRowRepeat = parseIntAttr(attributes, "number-rows-repeated")
                            ?.coerceAtLeast(1) ?: 1
                        currentRowCells = mutableListOf()
                        pendingEmptyCols = 0
                    }
                }
                "table-cell", "covered-table-cell" -> if (inRow && tableDepth == 1) {
                    inCell = true
                    currentCellRepeat = parseIntAttr(attributes, "number-columns-repeated")
                        ?.coerceAtLeast(1) ?: 1
                    currentCellAttrValue = getAttr(attributes, "value")
                        ?: getAttr(attributes, "date-value")
                        ?: getAttr(attributes, "time-value")
                    cellParagraphs.clear()
                    paraBuffer.setLength(0)
                }
                "p" -> if (inCell && tableDepth == 1) {
                    inParagraph = true
                    paraBuffer.setLength(0)
                }
                "s" -> if (inParagraph && inCell) {
                    val count = parseIntAttr(attributes, "c")?.coerceIn(1, 64) ?: 1
                    appendToPara(" ".repeat(count))
                }
                "tab" -> if (inParagraph && inCell) appendToPara("\t")
                "line-break" -> if (inParagraph && inCell) appendToPara("\n")
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!inParagraph || !inCell || length <= 0) return
            val remaining = maxCellChars - paraBuffer.length
            if (remaining <= 0) return
            paraBuffer.append(ch, start, minOf(length, remaining))
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val name = elementLocalName(localName, qName)
            when (name) {
                "p" -> if (inParagraph) {
                    val text = paraBuffer.toString().trim()
                    if (text.isNotEmpty()) {
                        cellParagraphs.add(text)
                    }
                    paraBuffer.setLength(0)
                    inParagraph = false
                }
                "table-cell", "covered-table-cell" -> if (inCell) {
                    val joined = cellParagraphs.joinToString("\n").trim()
                    val resolved = (joined.ifEmpty { currentCellAttrValue.orEmpty().trim() })
                        .let { if (it.length > maxCellChars) it.substring(0, maxCellChars) else it }

                    if (resolved.isEmpty()) {
                        // Never expand trailing empty repeated cells (e.g., 1024 / 16384).
                        val room = (maxColumns - currentRowCells.size).coerceAtLeast(0)
                        pendingEmptyCols = (pendingEmptyCols + currentCellRepeat.coerceAtMost(room))
                            .coerceAtMost(room)
                    } else {
                        // Flush deferred empty columns only when a real cell follows.
                        val roomForEmpties = (maxColumns - currentRowCells.size).coerceAtLeast(0)
                        val emptiesToAdd = pendingEmptyCols.coerceAtMost(roomForEmpties)
                        repeat(emptiesToAdd) { currentRowCells.add("") }
                        pendingEmptyCols = 0

                        val remainingCols = maxColumns - currentRowCells.size
                        if (remainingCols <= 0) {
                            currentSheetTruncated = true
                        } else {
                            val copies = currentCellRepeat.coerceAtMost(remainingCols)
                            repeat(copies) { currentRowCells.add(resolved) }
                            if (currentCellRepeat > remainingCols) {
                                currentSheetTruncated = true
                            }
                        }
                    }
                    cellParagraphs.clear()
                    currentCellAttrValue = null
                    inCell = false
                }
                "table-row" -> if (inRow) {
                    // Trim trailing empties; skip completely empty rows (avoids repeat bombs).
                    while (currentRowCells.isNotEmpty() && currentRowCells.last().isEmpty()) {
                        currentRowCells.removeAt(currentRowCells.lastIndex)
                    }
                    if (currentRowCells.any { it.isNotEmpty() }) {
                        val rowSnapshot = currentRowCells.toList()
                        val remainingRows = maxRows - currentRows.size
                        if (remainingRows <= 0) {
                            currentSheetTruncated = true
                        } else {
                            val repeatCount = currentRowRepeat.coerceAtMost(remainingRows)
                            repeat(repeatCount) { currentRows.add(rowSnapshot) }
                            if (currentRowRepeat > remainingRows) {
                                currentSheetTruncated = true
                            }
                        }
                    }
                    currentRowCells.clear()
                    pendingEmptyCols = 0
                    inRow = false
                }
                "table" -> if (inSpreadsheet && tableDepth > 0) {
                    if (tableDepth == 1 && sheets.size < maxSheets) {
                        sheets.add(
                            PreviewContent.XlsxSheet(
                                name = currentSheetName,
                                rows = currentRows.toList(),
                                truncated = currentSheetTruncated
                            )
                        )
                    }
                    tableDepth--
                }
                "spreadsheet" -> inSpreadsheet = false
            }
        }

        private fun appendToPara(text: String) {
            val remaining = maxCellChars - paraBuffer.length
            if (remaining <= 0) return
            paraBuffer.append(if (text.length > remaining) text.substring(0, remaining) else text)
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

        private fun parseIntAttr(attributes: Attributes?, targetLocalName: String): Int? =
            getAttr(attributes, targetLocalName)?.trim()?.toIntOrNull()

        private fun elementLocalName(localName: String?, qName: String?): String {
            if (!localName.isNullOrEmpty()) return localName
            val raw = qName.orEmpty()
            val colon = raw.indexOf(':')
            return if (colon >= 0 && colon + 1 < raw.length) raw.substring(colon + 1) else raw
        }
    }
}
