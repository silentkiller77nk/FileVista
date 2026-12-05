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

    private data class SheetRef(val name: String, val relId: String)

    fun parse(
        input: InputStream,
        maxSheets: Int = DEFAULT_MAX_SHEETS,
        maxRows: Int = DEFAULT_MAX_ROWS,
        maxColumns: Int = DEFAULT_MAX_COLUMNS
    ): PreviewContent.Xlsx {
        val entries = OoxmlSupport.readZipEntries(
            input = input,
            entryFilter = { name ->
                name == "xl/workbook.xml" ||
                    name == "xl/_rels/workbook.xml.rels" ||
                    name == "xl/sharedStrings.xml" ||
                    (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))
            }
        )

        val workbookXml = entries["xl/workbook.xml"]
            ?: throw IOException("This XLSX file is missing its workbook structure.")

        val sheetRefs = parseWorkbookSheets(workbookXml)
        if (sheetRefs.isEmpty()) {
            throw IOException("This XLSX workbook contains no sheets.")
        }

        val rels = entries["xl/_rels/workbook.xml.rels"]
            ?.let { OoxmlSupport.parseRelationships(it) }
            ?: emptyMap()

        val sharedStrings = entries["xl/sharedStrings.xml"]
            ?.let { parseSharedStrings(it) }
            ?: emptyList()

        val sheetsTruncated = sheetRefs.size > maxSheets
        val limitedRefs = sheetRefs.take(maxSheets)

        val sheets = limitedRefs.mapIndexed { index, ref ->
            val targetPath = rels[ref.relId]?.let { OoxmlSupport.resolveTarget("xl", it) }
                ?: "xl/worksheets/sheet${index + 1}.xml"
            val sheetXml = entries[targetPath]
            if (sheetXml == null) {
                PreviewContent.XlsxSheet(name = ref.name, rows = emptyList(), truncated = false)
            } else {
                parseWorksheet(ref.name, sheetXml, sharedStrings, maxRows, maxColumns)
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
                    buffer.append(ch, start, length)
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

    private fun parseWorksheet(
        sheetName: String,
        bytes: ByteArray,
        sharedStrings: List<String>,
        maxRows: Int,
        maxColumns: Int
    ): PreviewContent.XlsxSheet {
        val rows = mutableListOf<List<String>>()
        var truncated = false

        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            private var inRow = false
            private var inCell = false
            private var inValue = false
            private var inInlineText = false
            private var cellType: String? = null
            private var cellColumnIndex = -1
            private val currentRow = mutableListOf<String>()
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
                            return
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
                        cellColumnIndex = if (parsedCol >= 0) parsedCol else cellColumnIndex + 1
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
                    valueBuffer.append(ch, start, length)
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
                                currentRow.add("")
                            }
                            currentRow[cellColumnIndex] = resolveCellValue(
                                raw = valueBuffer.toString(),
                                type = cellType,
                                sharedStrings = sharedStrings
                            )
                        }
                        inCell = false
                        cellType = null
                        valueBuffer.setLength(0)
                    }
                    "row" -> if (inRow) {
                        if (currentRow.any { it.isNotEmpty() }) {
                            rows.add(currentRow.toList())
                        }
                        inRow = false
                        currentRow.clear()
                    }
                }
            }
        })

        return PreviewContent.XlsxSheet(
            name = sheetName,
            rows = rows,
            truncated = truncated
        )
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

    private fun parseColumnIndex(cellRef: String?): Int {
        if (cellRef.isNullOrBlank()) return -1
        var col = 0
        var hasLetters = false
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                hasLetters = true
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                hasLetters = true
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return if (hasLetters) col - 1 else -1
    }
}
