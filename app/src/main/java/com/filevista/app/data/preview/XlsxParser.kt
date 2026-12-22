package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream

object XlsxParser {
    const val DEFAULT_MAX_SHEETS = 20
    const val DEFAULT_MAX_ROWS = 200
    const val DEFAULT_MAX_COLUMNS = 24
    private const val MAX_SHARED_STRINGS = 100_000
    private const val MAX_CELL_CHARS = 32_768

    private data class SheetRef(val name: String, val relId: String)

    /**
     * A worksheet cell whose shared-string index is resolved only after the whole archive has been
     * walked. Deferring resolution keeps parsing correct when the shared-string table happens to be
     * stored after the worksheet parts inside the package.
     */
    private data class PendingCell(val raw: String, val type: String?)

    /** A worksheet parsed from the stream, still awaiting shared-string resolution. */
    private data class PendingSheet(val rows: List<List<PendingCell>>, val truncated: Boolean)

    fun parse(
        input: InputStream,
        maxSheets: Int = DEFAULT_MAX_SHEETS,
        maxRows: Int = DEFAULT_MAX_ROWS,
        maxColumns: Int = DEFAULT_MAX_COLUMNS
    ): PreviewContent.Xlsx {
        var sheetRefs: List<SheetRef>? = null
        var rels: Map<String, String>? = null
        var allowedSheetPaths: Set<String>? = null
        var workbookXml: ByteArray? = null
        var sharedStringsXml: ByteArray? = null
        val pendingSheets = linkedMapOf<String, PendingSheet>()

        fun updateAllowedSheets() {
            val refs = sheetRefs ?: return
            val map = rels ?: return
            allowedSheetPaths = refs.take(maxSheets).mapIndexed { index, ref ->
                map[ref.relId]?.let { OoxmlSupport.resolveTarget("xl", it) }
                    ?: "xl/worksheets/sheet${index + 1}.xml"
            }.toSet()
        }

        // Phase 6B-1 (S1-B): worksheets are streamed straight into the secure SAX reader and stop
        // at the preview ceiling, so an uncompressed sheet larger than the 8 MB per-entry cap no
        // longer has to be materialized -- or rejected. workbook/rels/sharedStrings stay on the
        // bounded byte path under the existing safe entry cap.
        OoxmlSupport.streamZipEntriesWithStreamingXml(
            input = input,
            entryFilter = { name ->
                name == "xl/workbook.xml" ||
                    name == "xl/_rels/workbook.xml.rels" ||
                    name == "xl/sharedStrings.xml" ||
                    (name.startsWith("xl/worksheets/") && name.endsWith(".xml") &&
                        (allowedSheetPaths == null || name in allowedSheetPaths!!))
            },
            shouldStream = { name ->
                name.startsWith("xl/worksheets/") && name.endsWith(".xml")
            },
            onEntryBytes = { name, bytes ->
                when (name) {
                    "xl/workbook.xml" -> {
                        workbookXml = bytes
                        sheetRefs = parseWorkbookSheets(bytes)
                        updateAllowedSheets()
                    }
                    "xl/_rels/workbook.xml.rels" -> {
                        rels = OoxmlSupport.parseRelationships(bytes)
                        updateAllowedSheets()
                    }
                    "xl/sharedStrings.xml" -> {
                        sharedStringsXml = bytes
                    }
                }
            },
            onEntryStream = { name, entryInput ->
                pendingSheets[name] = parseWorksheetStream(entryInput, maxRows, maxColumns)
            }
        )

        if (workbookXml == null) {
            throw IOException("This XLSX file is missing its workbook structure.")
        }

        val resolvedRefs = sheetRefs.orEmpty()
        if (resolvedRefs.isEmpty()) {
            throw IOException("This XLSX workbook contains no sheets.")
        }

        val resolvedRels = rels ?: emptyMap()
        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()

        val sheetsTruncated = resolvedRefs.size > maxSheets
        val limitedRefs = resolvedRefs.take(maxSheets)

        val sheets = limitedRefs.mapIndexed { index, ref ->
            val targetPath = resolvedRels[ref.relId]?.let { OoxmlSupport.resolveTarget("xl", it) }
                ?: "xl/worksheets/sheet${index + 1}.xml"
            val pending = pendingSheets[targetPath]
            if (pending == null) {
                PreviewContent.XlsxSheet(name = ref.name, rows = emptyList(), truncated = false)
            } else {
                PreviewContent.XlsxSheet(
                    name = ref.name,
                    rows = pending.rows.map { row ->
                        row.map { cell -> resolveCellValue(cell.raw, cell.type, sharedStrings) }
                    },
                    truncated = pending.truncated
                )
            }
        }

        return PreviewContent.Xlsx(sheets = sheets, sheetsTruncated = sheetsTruncated)
    }

    private fun parseWorkbookSheets(bytes: ByteArray): List<SheetRef> {
        val refs = mutableListOf<SheetRef>()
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
                if (name == "sheet") {
                    val sheetName = attributes.getValue("name")?.ifBlank { null }
                        ?: "Sheet ${refs.size + 1}"
                    val relId = attributes.getValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                        ?: attributes.getValue("r:id")
                        ?: ""
                    refs.add(SheetRef(sheetName, relId))
                }
            }
        })
        return refs
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            private var inSi = false
            private var inText = false
            private var inPhonetic = false
            private val buffer = StringBuilder()

            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String?,
                attributes: Attributes
            ) {
                if (strings.size >= MAX_SHARED_STRINGS) return
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "si" -> {
                        inSi = true
                        buffer.setLength(0)
                    }
                    "rPh" -> inPhonetic = true
                    "t" -> if (inSi && !inPhonetic) inText = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inText && !inPhonetic) {
                    val remaining = MAX_CELL_CHARS - buffer.length
                    if (remaining > 0) {
                        buffer.append(ch, start, minOf(length, remaining))
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                if (strings.size >= MAX_SHARED_STRINGS) return
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "t" -> inText = false
                    "rPh" -> inPhonetic = false
                    "si" -> {
                        strings.add(buffer.toString())
                        inSi = false
                        buffer.setLength(0)
                    }
                }
            }
        })
        return strings
    }

    /**
     * Phase 6B-1 (S1-B): streams one worksheet part into the secure SAX reader and stops the parse
     * the moment the preview ceiling is reached, so a sheet far larger than the old 8 MB per-entry
     * cap is never fully materialized and never has to be rejected outright.
     *
     * Security is unchanged: the part still goes through [OoxmlSupport.parseXmlStream], which
     * rejects DOCTYPE/ENTITY declarations fail-closed while streaming and enforces the streamed-byte
     * ceiling. Shared-string indices are left unresolved here (see [PendingCell]).
     */
    private fun parseWorksheetStream(
        input: InputStream,
        maxRows: Int,
        maxColumns: Int
    ): PendingSheet {
        val rows = mutableListOf<List<PendingCell>>()
        var truncated = false

        OoxmlSupport.parseXmlStream(input, object : DefaultHandler() {
            private var inRow = false
            private var inCell = false
            private var inValue = false
            private var inInlineText = false
            private var cellType: String? = null
            private var cellColumnIndex = -1
            private val currentRow = mutableListOf<PendingCell>()
            private val valueBuffer = StringBuilder()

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
                    "row" -> {
                        if (rows.size >= maxRows) {
                            truncated = true
                            throw EarlyStopParsingException()
                        }
                        inRow = true
                        currentRow.clear()
                        cellColumnIndex = -1
                    }
                    "c" -> if (inRow) {
                        inCell = true
                        cellType = attributes.getValue("t")
                        val ref = attributes.getValue("r")
                        val parsedCol = parseColumnIndex(ref)
                        cellColumnIndex = when {
                            parsedCol >= 0 -> parsedCol
                            cellColumnIndex < Int.MAX_VALUE -> cellColumnIndex + 1
                            else -> Int.MAX_VALUE
                        }
                        if (cellColumnIndex >= maxColumns) {
                            truncated = true
                        }
                        valueBuffer.setLength(0)
                    }
                    "v" -> if (inCell) {
                        inValue = true
                        valueBuffer.setLength(0)
                    }
                    "t" -> if (inCell && cellType == "inlineStr") {
                        inInlineText = true
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inValue || inInlineText) {
                    val remaining = MAX_CELL_CHARS - valueBuffer.length
                    if (remaining > 0) {
                        valueBuffer.append(ch, start, minOf(length, remaining))
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                when (name) {
                    "v" -> inValue = false
                    "t" -> inInlineText = false
                    "c" -> if (inRow && inCell) {
                        if (cellColumnIndex in 0 until maxColumns) {
                            while (currentRow.size <= cellColumnIndex) {
                                currentRow.add(PendingCell("", null))
                            }
                            currentRow[cellColumnIndex] = PendingCell(
                                raw = valueBuffer.toString(),
                                type = cellType
                            )
                        }
                        inCell = false
                        cellType = null
                        valueBuffer.setLength(0)
                    }
                    "row" -> if (inRow) {
                        if (currentRow.any { it.raw.isNotEmpty() }) {
                            rows.add(currentRow.toList())
                        }
                        inRow = false
                        currentRow.clear()
                    }
                }
            }
        }, maxStreamedBytes = OoxmlSupport.DEFAULT_MAX_STREAMED_XML_BYTES)

        return PendingSheet(rows = rows.toList(), truncated = truncated)
    }

    private fun resolveCellValue(
        raw: String,
        type: String?,
        sharedStrings: List<String>
    ): String {
        return when (type) {
            "s" -> {
                val index = raw.trim().toIntOrNull()
                if (index != null && index in sharedStrings.indices) sharedStrings[index] else raw
            }
            "b" -> if (raw.trim() == "1") "TRUE" else "FALSE"
            else -> raw
        }
    }

    internal fun parseColumnIndex(cellRef: String?): Int {
        if (cellRef.isNullOrBlank()) return -1
        var col = 0
        var hasLetters = false
        for (ch in cellRef) {
            val digit = when (ch) {
                in 'A'..'Z' -> ch - 'A' + 1
                in 'a'..'z' -> ch - 'a' + 1
                else -> break
            }
            hasLetters = true
            if (col > (Int.MAX_VALUE - digit) / 26) {
                return Int.MAX_VALUE
            }
            col = col * 26 + digit
        }
        return if (hasLetters) col - 1 else -1
    }
}
