package com.filevista.app.engine.spreadsheet

import com.filevista.app.core.io.Ole2Container
import com.filevista.app.data.preview.BoundedInputReader
import com.filevista.app.data.preview.CsvParser
import com.filevista.app.data.preview.OoxmlSupport
import com.filevista.app.data.preview.PreviewContent
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.IOException
import java.io.InputStream
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin parser for legacy Microsoft Excel BIFF8/BIFF5 binary workbooks (`.xls`).
 * Uses [Ole2Container] and parses records sequentially with strict bounds checking.
 */
object LegacyXlsParser {
    const val DEFAULT_MAX_SHEETS = 20
    const val DEFAULT_MAX_ROWS = 500
    const val DEFAULT_MAX_COLUMNS = 48
    const val DEFAULT_MAX_CELL_CHARS = 4_000
    private const val MAX_SHARED_STRINGS = 100_000
    private const val MAX_RECORDS = 500_000

    private const val ENCRYPTED_MESSAGE = "This XLS file is password-protected."
    private const val INVALID_MESSAGE = "Invalid or corrupted XLS file."

    private const val REC_BOF_BIFF8 = 0x0809
    private const val REC_BOF_BIFF4 = 0x0409
    private const val REC_BOF_BIFF3 = 0x0209
    private const val REC_BOF_BIFF2 = 0x0009
    private const val REC_EOF = 0x000A
    private const val REC_FILEPASS = 0x002F
    private const val REC_CONTINUE = 0x003C
    private const val REC_BOUNDSHEET = 0x0085
    private const val REC_SST = 0x00FC
    private const val REC_LABELSST = 0x00FD
    private const val REC_LABEL = 0x0204
    private const val REC_RSTRING = 0x00D6
    private const val REC_NUMBER = 0x0203
    private const val REC_RK = 0x027E
    private const val REC_MULRK = 0x00BD
    private const val REC_BOOLERR = 0x0205
    private const val REC_FORMULA = 0x0006
    private const val REC_STRING = 0x0207

    private data class BoundSheet(val name: String, val position: Int)

    fun parse(
        input: InputStream,
        maxSheets: Int = DEFAULT_MAX_SHEETS,
        maxRows: Int = DEFAULT_MAX_ROWS,
        maxColumns: Int = DEFAULT_MAX_COLUMNS,
        maxCellChars: Int = DEFAULT_MAX_CELL_CHARS
    ): PreviewContent.Xlsx {
        val bounded = BoundedInputReader.read(input, Ole2Container.MAX_CONTAINER_BYTES)
        if (bounded.truncated) {
            throw IOException("This Office binary file exceeds the safe size limit.")
        }
        return parse(bounded.bytes, maxSheets, maxRows, maxColumns, maxCellChars)
    }

    fun parse(
        bytes: ByteArray,
        maxSheets: Int = DEFAULT_MAX_SHEETS,
        maxRows: Int = DEFAULT_MAX_ROWS,
        maxColumns: Int = DEFAULT_MAX_COLUMNS,
        maxCellChars: Int = DEFAULT_MAX_CELL_CHARS
    ): PreviewContent.Xlsx {
        if (!Ole2Container.hasOle2Signature(bytes)) {
            return parseNonOle2Fallback(bytes, maxSheets, maxRows, maxColumns, maxCellChars)
        }
        val container = Ole2Container.open(bytes)
        return parse(container, maxSheets, maxRows, maxColumns, maxCellChars)
    }

    private fun parse(
        container: Ole2Container,
        maxSheets: Int,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): PreviewContent.Xlsx {
        if (container.isEncryptedOoxmlPackage()) {
            throw IOException(ENCRYPTED_MESSAGE)
        }
        val stream = container.readStream("Workbook")
            ?: container.readStream("Book")
            ?: throw IOException(INVALID_MESSAGE)

        if (stream.size < 4) {
            throw IOException(INVALID_MESSAGE)
        }

        val boundSheets = mutableListOf<BoundSheet>()
        var sharedStrings: List<String> = emptyList()

        // Pass 1: parse workbook globals until EOF (also checks FILEPASS anywhere in globals).
        var offset = 0
        var seenRecords = 0
        var firstBof = true
        var isBiff5OrOlder = false
        while (offset.toLong() + 4L <= stream.size.toLong() && seenRecords < MAX_RECORDS) {
            val recId = readUInt16LE(stream, offset)
            val recLen = readUInt16LE(stream, offset + 2)
            val dataStartLong = offset.toLong() + 4L
            val dataEndLong = dataStartLong + recLen.toLong()
            if (dataEndLong > stream.size.toLong()) break
            val dataStart = dataStartLong.toInt()
            val dataEnd = dataEndLong.toInt()
            seenRecords++

            if (firstBof) {
                if (!isBofRecord(recId)) {
                    throw IOException(INVALID_MESSAGE)
                }
                if (recLen >= 2) {
                    val biffVersion = readUInt16LE(stream, dataStart)
                    isBiff5OrOlder = biffVersion < 0x0600
                }
                firstBof = false
            }

            when (recId) {
                REC_FILEPASS -> throw IOException(ENCRYPTED_MESSAGE)
                REC_BOUNDSHEET -> {
                    parseBoundSheet(stream, dataStart, recLen, isBiff5OrOlder)?.let { boundSheets.add(it) }
                }
                REC_SST -> {
                    val chunks = mutableListOf(stream.copyOfRange(dataStart, dataEnd))
                    var nextOffset = dataEnd
                    while (nextOffset.toLong() + 4L <= stream.size.toLong() && seenRecords < MAX_RECORDS) {
                        val nextId = readUInt16LE(stream, nextOffset)
                        val nextLen = readUInt16LE(stream, nextOffset + 2)
                        val contStartLong = nextOffset.toLong() + 4L
                        val contEndLong = contStartLong + nextLen.toLong()
                        if (nextId != REC_CONTINUE || contEndLong > stream.size.toLong()) break
                        val contStart = contStartLong.toInt()
                        val contEnd = contEndLong.toInt()
                        chunks.add(stream.copyOfRange(contStart, contEnd))
                        nextOffset = contEnd
                        seenRecords++
                    }
                    sharedStrings = parseSst(chunks, maxCellChars)
                    offset = nextOffset
                    continue
                }
                REC_EOF -> break
            }
            offset = dataEnd
        }

        val effectiveMaxSheets = maxSheets.coerceAtLeast(1)
        val effectiveMaxRows = maxRows.coerceAtLeast(1)
        val effectiveMaxCols = maxColumns.coerceAtLeast(1)
        val effectiveMaxChars = maxCellChars.coerceAtLeast(1)
        val sheetsTruncated = boundSheets.size > effectiveMaxSheets
        val sheets = if (boundSheets.isNotEmpty()) {
            val sequentialFallback by lazy {
                scanSequentialWorksheets(
                    stream = stream,
                    sharedStrings = sharedStrings,
                    maxSheets = effectiveMaxSheets,
                    maxRows = effectiveMaxRows,
                    maxColumns = effectiveMaxCols,
                    maxCellChars = effectiveMaxChars
                )
            }
            boundSheets.take(effectiveMaxSheets).mapIndexed { index, ref ->
                val name = ref.name.ifBlank { "Sheet ${index + 1}" }
                val sheetStart = if (ref.position in 0 until stream.size) ref.position else -1
                if (sheetStart > 0 && sheetStart.toLong() + 4L <= stream.size.toLong() && isBofRecord(readUInt16LE(stream, sheetStart))) {
                    parseWorksheetSubstream(
                        stream = stream,
                        startOffset = sheetStart,
                        sheetName = name,
                        sharedStrings = sharedStrings,
                        maxRows = effectiveMaxRows,
                        maxColumns = effectiveMaxCols,
                        maxCellChars = effectiveMaxChars
                    )
                } else {
                    sequentialFallback.getOrNull(index)?.copy(name = name)
                        ?: PreviewContent.XlsxSheet(
                            name = name,
                            rows = emptyList(),
                            truncated = false
                        )
                }
            }
        } else {
            // Fallback: scan sequentially for worksheet substreams if BOUNDSHEET was omitted.
            val scanned = scanSequentialWorksheets(
                stream = stream,
                sharedStrings = sharedStrings,
                maxSheets = effectiveMaxSheets,
                maxRows = effectiveMaxRows,
                maxColumns = effectiveMaxCols,
                maxCellChars = effectiveMaxChars
            )
            if (scanned.isNotEmpty()) {
                scanned
            } else {
                // Single-sheet BIFF2/3/4 fallback starting at offset 0.
                listOf(
                    parseWorksheetSubstream(
                        stream = stream,
                        startOffset = 0,
                        sheetName = "Sheet 1",
                        sharedStrings = sharedStrings,
                        maxRows = effectiveMaxRows,
                        maxColumns = effectiveMaxCols,
                        maxCellChars = effectiveMaxChars
                    )
                ).filter { it.rows.isNotEmpty() }
            }
        }

        if (sheets.isEmpty()) {
            return PreviewContent.Xlsx(
                sheets = listOf(
                    PreviewContent.XlsxSheet(
                        name = "Sheet 1",
                        rows = emptyList(),
                        truncated = false
                    )
                ),
                sheetsTruncated = false
            )
        }
        return PreviewContent.Xlsx(sheets = sheets, sheetsTruncated = sheetsTruncated)
    }

    private fun isBofRecord(recId: Int): Boolean =
        recId == REC_BOF_BIFF8 ||
            recId == REC_BOF_BIFF4 ||
            recId == REC_BOF_BIFF3 ||
            recId == REC_BOF_BIFF2

    private fun scanSequentialWorksheets(
        stream: ByteArray,
        sharedStrings: List<String>,
        maxSheets: Int,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): List<PreviewContent.XlsxSheet> {
        val result = mutableListOf<PreviewContent.XlsxSheet>()
        var offset = 0
        var seen = 0
        while (offset.toLong() + 4L <= stream.size.toLong() && seen < MAX_RECORDS && result.size < maxSheets) {
            val recId = readUInt16LE(stream, offset)
            val recLen = readUInt16LE(stream, offset + 2)
            val nextOffsetLong = offset.toLong() + 4L + recLen.toLong()
            if (nextOffsetLong > stream.size.toLong()) break
            seen++
            if (isBofRecord(recId) && recLen >= 4) {
                val substreamType = readUInt16LE(stream, offset + 6)
                if (substreamType == 0x0010) {
                    result.add(
                        parseWorksheetSubstream(
                            stream = stream,
                            startOffset = offset,
                            sheetName = "Sheet ${result.size + 1}",
                            sharedStrings = sharedStrings,
                            maxRows = maxRows,
                            maxColumns = maxColumns,
                            maxCellChars = maxCellChars
                        )
                    )
                }
            }
            offset = nextOffsetLong.toInt()
        }
        return result
    }

    private fun parseWorksheetSubstream(
        stream: ByteArray,
        startOffset: Int,
        sheetName: String,
        sharedStrings: List<String>,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): PreviewContent.XlsxSheet {
        val rowsMap = sortedMapOf<Int, MutableList<String>>()
        var truncated = false
        var pendingFormulaCoord: Pair<Int, Int>? = null

        fun putCell(row: Int, col: Int, rawValue: String) {
            if (row < 0 || col < 0) return
            if (row >= maxRows || col >= maxColumns) {
                truncated = true
                return
            }
            val value = if (rawValue.length > maxCellChars) {
                rawValue.substring(0, maxCellChars)
            } else {
                rawValue
            }
            if (value.isEmpty()) return
            val targetRow = rowsMap.getOrPut(row) { mutableListOf() }
            while (targetRow.size <= col) {
                targetRow.add("")
            }
            targetRow[col] = value
        }

        var offset = startOffset
        var seen = 0
        var inside = false
        while (offset.toLong() + 4L <= stream.size.toLong() && seen < MAX_RECORDS) {
            val recId = readUInt16LE(stream, offset)
            val recLen = readUInt16LE(stream, offset + 2)
            val dataStartLong = offset.toLong() + 4L
            val dataEndLong = dataStartLong + recLen.toLong()
            if (dataEndLong > stream.size.toLong()) break
            val dataStart = dataStartLong.toInt()
            val dataEnd = dataEndLong.toInt()
            seen++

            if (!inside) {
                if (isBofRecord(recId)) inside = true
                offset = dataEnd
                continue
            }
            if (recId == REC_EOF) break

            when (recId) {
                REC_FILEPASS -> throw IOException(ENCRYPTED_MESSAGE)
                REC_LABELSST -> if (recLen >= 10) {
                    val row = readUInt16LE(stream, dataStart)
                    val col = readUInt16LE(stream, dataStart + 2)
                    val sstIndex = readInt32LE(stream, dataStart + 6)
                    if (sstIndex in sharedStrings.indices) {
                        putCell(row, col, sharedStrings[sstIndex])
                    }
                    pendingFormulaCoord = null
                }
                REC_LABEL, REC_RSTRING -> if (recLen >= 8) {
                    val row = readUInt16LE(stream, dataStart)
                    val col = readUInt16LE(stream, dataStart + 2)
                    val text = readBiffString(stream, dataStart + 6, dataEnd, maxCellChars)
                    putCell(row, col, text)
                    pendingFormulaCoord = null
                }
                REC_NUMBER -> if (recLen >= 14) {
                    val row = readUInt16LE(stream, dataStart)
                    val col = readUInt16LE(stream, dataStart + 2)
                    val num = readDoubleLE(stream, dataStart + 6)
                    putCell(row, col, formatNumber(num))
                    pendingFormulaCoord = null
                }
                REC_RK -> if (recLen >= 10) {
                    val row = readUInt16LE(stream, dataStart)
                    val col = readUInt16LE(stream, dataStart + 2)
                    val rk = readInt32LE(stream, dataStart + 6)
                    putCell(row, col, formatNumber(decodeRk(rk)))
                    pendingFormulaCoord = null
                }
                REC_MULRK -> if (recLen >= 6) {
                    val row = readUInt16LE(stream, dataStart)
                    val firstCol = readUInt16LE(stream, dataStart + 2)
                    val lastCol = readUInt16LE(stream, dataEnd - 2)
                    var cursor = dataStart + 4
                    var col = firstCol
                    while (col <= lastCol && cursor.toLong() + 6L <= dataEnd.toLong() - 2L) {
                        val rk = readInt32LE(stream, cursor + 2)
                        putCell(row, col, formatNumber(decodeRk(rk)))
                        cursor += 6
                        col++
                    }
                    pendingFormulaCoord = null
                }
                REC_BOOLERR -> if (recLen >= 8) {
                    val row = readUInt16LE(stream, dataStart)
                    val col = readUInt16LE(stream, dataStart + 2)
                    val raw = stream[dataStart + 6].toInt() and 0xFF
                    val isError = (stream[dataStart + 7].toInt() and 0xFF) != 0
                    putCell(row, col, if (isError) excelErrorCode(raw) else if (raw != 0) "TRUE" else "FALSE")
                    pendingFormulaCoord = null
                }
                REC_FORMULA -> if (recLen >= 14) {
                    val row = readUInt16LE(stream, dataStart)
                    val col = readUInt16LE(stream, dataStart + 2)
                    val tagHi = stream[dataStart + 12].toInt() and 0xFF
                    val tagLo = stream[dataStart + 13].toInt() and 0xFF
                    if (tagHi == 0xFF && tagLo == 0xFF) {
                        val resultType = stream[dataStart + 6].toInt() and 0xFF
                        val resultVal = stream[dataStart + 8].toInt() and 0xFF
                        when (resultType) {
                            0 -> pendingFormulaCoord = row to col
                            1 -> {
                                putCell(row, col, if (resultVal != 0) "TRUE" else "FALSE")
                                pendingFormulaCoord = null
                            }
                            2 -> {
                                putCell(row, col, excelErrorCode(resultVal))
                                pendingFormulaCoord = null
                            }
                            else -> pendingFormulaCoord = null
                        }
                    } else {
                        putCell(row, col, formatNumber(readDoubleLE(stream, dataStart + 6)))
                        pendingFormulaCoord = null
                    }
                }
                REC_STRING -> {
                    val coord = pendingFormulaCoord
                    if (coord != null && recLen >= 2) {
                        val str = readBiffString(stream, dataStart, dataEnd, maxCellChars)
                        putCell(coord.first, coord.second, str)
                    }
                    pendingFormulaCoord = null
                }
                else -> {
                    if (recId != 0x0221) { // SHRFMLA can sit between FORMULA and STRING in some files
                        pendingFormulaCoord = null
                    }
                }
            }
            offset = dataEnd
        }

        val finalRows = if (rowsMap.isEmpty()) {
            emptyList()
        } else {
            val maxRowIndex = rowsMap.lastKey()
            val list = ArrayList<List<String>>(maxRowIndex + 1)
            for (r in 0..maxRowIndex) {
                list.add(rowsMap[r]?.toList() ?: emptyList())
            }
            // Drop any completely empty leading-only artifacts? Preserve row alignment up to last populated row.
            list
        }
        return PreviewContent.XlsxSheet(
            name = sheetName,
            rows = finalRows,
            truncated = truncated
        )
    }

    private fun parseBoundSheet(
        stream: ByteArray,
        dataStart: Int,
        recLen: Int,
        isBiff5OrOlder: Boolean
    ): BoundSheet? {
        if (recLen < 7) return null
        val position = readInt32LE(stream, dataStart)
        val sheetType = stream[dataStart + 5].toInt() and 0xFF
        // Only include worksheets (0x00), skip charts/macros.
        if (sheetType != 0x00) return null
        val charCount = stream[dataStart + 6].toInt() and 0xFF
        if (isBiff5OrOlder) {
            // BIFF5/7 BOUNDSHEET stores a 1-byte length followed directly by 8-bit chars (no flags byte).
            val nameStartLong = dataStart.toLong() + 7L
            val byteLenLong = charCount.toLong()
            if (nameStartLong + byteLenLong > dataStart.toLong() + recLen.toLong()) return null
            val name = String(stream, nameStartLong.toInt(), byteLenLong.toInt(), StandardCharsets.ISO_8859_1)
            return BoundSheet(name = name, position = position)
        }
        if (recLen < 8) return null
        val flags = stream[dataStart + 7].toInt() and 0xFF
        val isUtf16 = (flags and 0x01) != 0
        val nameStartLong = dataStart.toLong() + 8L
        val byteLenLong = if (isUtf16) charCount.toLong() * 2L else charCount.toLong()
        if (nameStartLong + byteLenLong > dataStart.toLong() + recLen.toLong()) return null
        val nameStart = nameStartLong.toInt()
        val byteLen = byteLenLong.toInt()
        val name = if (isUtf16) {
            String(stream, nameStart, byteLen, StandardCharsets.UTF_16LE)
        } else {
            String(stream, nameStart, byteLen, StandardCharsets.ISO_8859_1)
        }
        return BoundSheet(name = name, position = position)
    }

    private fun parseSst(chunks: List<ByteArray>, maxCellChars: Int): List<String> {
        if (chunks.isEmpty() || chunks[0].size < 8) return emptyList()
        val cursor = ChunkCursor(chunks)
        cursor.readInt32LE() // cstTotal
        val uniqueCount = cursor.readInt32LE().coerceIn(0, MAX_SHARED_STRINGS)
        val result = ArrayList<String>(minOf(uniqueCount, 1024))

        repeat(uniqueCount) {
            if (!cursor.hasBytes(3)) return result
            val charCount = cursor.readUInt16LE()
            val flags = cursor.readUInt8()
            var isUtf16 = (flags and 0x01) != 0
            val hasExt = (flags and 0x04) != 0
            val hasRich = (flags and 0x08) != 0
            val richRuns = if (hasRich) cursor.readUInt16LE() else 0
            val extLen = if (hasExt) cursor.readInt32LE().coerceAtLeast(0) else 0

            val sb = StringBuilder(minOf(charCount, maxCellChars))
            var remainingChars = charCount
            while (remainingChars > 0) {
                if (cursor.isAtChunkBoundary()) {
                    if (!cursor.advanceChunk()) return result
                    // Per BIFF8 spec, each CONTINUE chunk starts with a new compression option byte.
                    if (!cursor.hasBytes(1)) return result
                    isUtf16 = (cursor.readUInt8() and 0x01) != 0
                }
                val bytesPerChar = if (isUtf16) 2 else 1
                val availChars = cursor.remainingInCurrentChunk() / bytesPerChar
                if (availChars <= 0) {
                    if (!cursor.advanceChunk()) return result
                    if (!cursor.hasBytes(1)) return result
                    isUtf16 = (cursor.readUInt8() and 0x01) != 0
                    continue
                }
                val take = minOf(remainingChars, availChars)
                for (k in 0 until take) {
                    val ch = if (isUtf16) {
                        val lo = cursor.readUInt8()
                        val hi = cursor.readUInt8()
                        ((hi shl 8) or lo).toChar()
                    } else {
                        cursor.readUInt8().toChar()
                    }
                    if (sb.length < maxCellChars) sb.append(ch)
                }
                remainingChars -= take
            }
            cursor.skipBytes(richRuns.toLong() * 4L + extLen.toLong())
            result.add(sb.toString())
        }
        return result
    }

    private class ChunkCursor(private val chunks: List<ByteArray>) {
        private var chunkIdx = 0
        private var pos = 0

        fun remainingInCurrentChunk(): Int =
            if (chunkIdx < chunks.size) chunks[chunkIdx].size - pos else 0

        fun isAtChunkBoundary(): Boolean =
            chunkIdx < chunks.size && pos >= chunks[chunkIdx].size

        fun advanceChunk(): Boolean {
            if (chunkIdx + 1 >= chunks.size) return false
            chunkIdx++
            pos = 0
            return true
        }

        fun hasBytes(count: Int): Boolean {
            var remaining = count
            var idx = chunkIdx
            var p = pos
            while (remaining > 0 && idx < chunks.size) {
                val avail = chunks[idx].size - p
                if (avail >= remaining) return true
                remaining -= avail
                idx++
                p = 0
            }
            return remaining <= 0
        }

        fun readUInt8(): Int {
            while (chunkIdx < chunks.size && pos >= chunks[chunkIdx].size) {
                chunkIdx++
                pos = 0
            }
            if (chunkIdx >= chunks.size) return 0
            return chunks[chunkIdx][pos++].toInt() and 0xFF
        }

        fun readUInt16LE(): Int {
            val b0 = readUInt8()
            val b1 = readUInt8()
            return b0 or (b1 shl 8)
        }

        fun readInt32LE(): Int {
            val b0 = readUInt8()
            val b1 = readUInt8()
            val b2 = readUInt8()
            val b3 = readUInt8()
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }

        fun skipBytes(count: Long) {
            var left = count.coerceAtLeast(0L)
            while (left > 0L && chunkIdx < chunks.size) {
                val avail = (chunks[chunkIdx].size - pos).toLong()
                if (avail <= left) {
                    left -= avail
                    chunkIdx++
                    pos = 0
                } else {
                    pos += left.toInt()
                    left = 0L
                }
            }
        }
    }

    private fun readBiffString(bytes: ByteArray, start: Int, end: Int, maxChars: Int): String {
        if (start < 0 || start.toLong() + 3L > end.toLong() || end > bytes.size) return ""
        val charCount = readUInt16LE(bytes, start)
        val flags = bytes[start + 2].toInt() and 0xFF
        val isUtf16 = (flags and 0x01) != 0
        val strStart = start + 3
        val cappedChars = charCount.coerceAtMost(maxChars)
        val byteLenLong = if (isUtf16) cappedChars.toLong() * 2L else cappedChars.toLong()
        val safeLen = byteLenLong.coerceAtMost((end.toLong() - strStart.toLong()).coerceAtLeast(0L)).toInt()
        val alignedLen = if (isUtf16) safeLen - (safeLen % 2) else safeLen
        if (alignedLen <= 0) return ""
        return if (isUtf16) {
            String(bytes, strStart, alignedLen, StandardCharsets.UTF_16LE)
        } else {
            String(bytes, strStart, alignedLen, StandardCharsets.ISO_8859_1)
        }
    }

    internal fun decodeRk(rk: Int): Double {
        val isDiv100 = (rk and 0x01) != 0
        val isInt = (rk and 0x02) != 0
        val base = if (isInt) {
            (rk shr 2).toDouble()
        } else {
            val bits = (rk and 0xFFFFFFFC.toInt()).toLong() shl 32
            java.lang.Double.longBitsToDouble(bits)
        }
        return if (isDiv100) base / 100.0 else base
    }

    private fun formatNumber(value: Double): String {
        if (!value.isFinite()) return value.toString()
        val longVal = value.toLong()
        if (value == longVal.toDouble() && value >= Long.MIN_VALUE.toDouble() && value <= Long.MAX_VALUE.toDouble()) {
            return longVal.toString()
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    private fun excelErrorCode(code: Int): String = when (code) {
        0x00 -> "#NULL!"
        0x07 -> "#DIV/0!"
        0x0F -> "#VALUE!"
        0x17 -> "#REF!"
        0x1D -> "#NAME?"
        0x24 -> "#NUM!"
        0x2A -> "#N/A"
        else -> "#ERR"
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset.toLong() + 2L > bytes.size.toLong()) throw IOException(INVALID_MESSAGE)
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readInt32LE(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset.toLong() + 4L > bytes.size.toLong()) throw IOException(INVALID_MESSAGE)
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readDoubleLE(bytes: ByteArray, offset: Int): Double {
        if (offset < 0 || offset.toLong() + 8L > bytes.size.toLong()) throw IOException(INVALID_MESSAGE)
        return ByteBuffer.wrap(bytes, offset, 8).order(ByteOrder.LITTLE_ENDIAN).double
    }

    private fun parseNonOle2Fallback(
        bytes: ByteArray,
        maxSheets: Int,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): PreviewContent.Xlsx {
        if (bytes.isEmpty()) {
            throw IOException("This file is empty.")
        }
        val effectiveMaxSheets = maxSheets.coerceAtLeast(1)
        val effectiveMaxRows = maxRows.coerceAtLeast(1)
        val effectiveMaxCols = maxColumns.coerceAtLeast(1)
        val effectiveMaxChars = maxCellChars.coerceAtLeast(1)

        // Decode UTF-16LE/BE SpreadsheetML/HTML XML before binary-garbage screening so NUL bytes
        // inherent in UTF-16 text do not cause valid Excel Unicode exports to be rejected.
        val normalizedBytes = decodeUtf16BomToUtf8IfPresent(bytes) ?: bytes

        // Support raw non-OLE2 BIFF2/3/4/5 single-sheet streams starting directly with a BOF record.
        if (normalizedBytes === bytes && isRawBiffStream(bytes)) {
            val sheet = parseWorksheetSubstream(
                stream = bytes,
                startOffset = 0,
                sheetName = "Sheet 1",
                sharedStrings = emptyList(),
                maxRows = effectiveMaxRows,
                maxColumns = effectiveMaxCols,
                maxCellChars = effectiveMaxChars
            )
            return PreviewContent.Xlsx(sheets = listOf(sheet), sheetsTruncated = false)
        }

        // Reject binary garbage (NUL bytes or high control-byte ratio) before any text/CSV fallback.
        if (containsBinaryGarbage(normalizedBytes)) {
            throw IOException(INVALID_MESSAGE)
        }

        val probeLen = minOf(normalizedBytes.size, 8_192)
        val probe = String(normalizedBytes, 0, probeLen, StandardCharsets.UTF_8)
            .removePrefix("\uFEFF")
            .trimStart()
        val probeLower = probe.lowercase(Locale.ROOT)

        val isSpreadsheetMl = (probeLower.startsWith("<?xml") || probeLower.startsWith("<workbook")) &&
            (probeLower.contains("<workbook") || probeLower.contains("urn:schemas-microsoft-com:office:spreadsheet") || probeLower.contains("<worksheet"))
        if (isSpreadsheetMl) {
            return parseSpreadsheetMlXml(normalizedBytes, effectiveMaxSheets, effectiveMaxRows, effectiveMaxCols, effectiveMaxChars)
        }

        val isHtmlTable = probeLower.startsWith("<!doctype html") ||
            probeLower.startsWith("<html") ||
            probeLower.startsWith("<table") ||
            (probeLower.contains("<table") && probeLower.contains("<tr"))
        if (isHtmlTable) {
            val source = String(normalizedBytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
            return parseHtmlTableXls(source, effectiveMaxRows, effectiveMaxCols, effectiveMaxChars)
        }

        if (isProbablyDelimitedText(normalizedBytes)) {
            val source = String(normalizedBytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")
            val parsed = parseDelimitedText(source, effectiveMaxRows, effectiveMaxCols, effectiveMaxChars)
            if (parsed.rows.isNotEmpty()) {
                return PreviewContent.Xlsx(
                    sheets = listOf(
                        PreviewContent.XlsxSheet(
                            name = "Sheet 1",
                            rows = parsed.rows,
                            truncated = parsed.truncated
                        )
                    ),
                    sheetsTruncated = false
                )
            }
        }

        throw IOException(INVALID_MESSAGE)
    }

    private fun parseSpreadsheetMlXml(
        bytes: ByteArray,
        maxSheets: Int,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): PreviewContent.Xlsx {
        val sheets = mutableListOf<PreviewContent.XlsxSheet>()
        var sheetsTruncated = false

        var currentSheetName: String? = null
        var currentRows = mutableListOf<List<String>>()
        var currentSheetTruncated = false
        var currentRow = mutableListOf<String>()
        var currentRowTruncated = false
        var inCell = false
        var inData = false
        val cellText = StringBuilder()

        fun localNameOf(localName: String?, qName: String?): String =
            localName?.takeIf { it.isNotEmpty() } ?: qName?.substringAfter(':') ?: ""

        fun getAttr(attributes: Attributes, target: String): String? {
            for (i in 0 until attributes.length) {
                val attrLocal = attributes.getLocalName(i)
                val attrQ = attributes.getQName(i)
                if (attrLocal.equals(target, ignoreCase = true) ||
                    attrQ.substringAfter(':').equals(target, ignoreCase = true)
                ) {
                    return attributes.getValue(i)
                }
            }
            return null
        }

        OoxmlSupport.parseXml(bytes, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                when (localNameOf(localName, qName)) {
                    "Worksheet" -> {
                        if (sheets.size >= maxSheets) {
                            sheetsTruncated = true
                            currentSheetName = null
                        } else {
                            currentSheetName = getAttr(attributes, "Name")?.ifBlank { null }
                                ?: "Sheet ${sheets.size + 1}"
                            currentRows = mutableListOf()
                            currentSheetTruncated = false
                        }
                    }
                    "Row" -> if (currentSheetName != null) {
                        if (currentRows.size >= maxRows) {
                            currentSheetTruncated = true
                            currentRowTruncated = true
                        } else {
                            val idxAttr = getAttr(attributes, "Index")?.toIntOrNull()
                            if (idxAttr != null && idxAttr > currentRows.size + 1) {
                                val target = (idxAttr - 1).coerceAtMost(maxRows)
                                while (currentRows.size < target) {
                                    currentRows.add(emptyList())
                                }
                                if (idxAttr - 1 > maxRows) {
                                    currentSheetTruncated = true
                                }
                            }
                            currentRow = mutableListOf()
                            currentRowTruncated = false
                        }
                    }
                    "Cell" -> if (currentSheetName != null && !currentRowTruncated) {
                        val idxAttr = getAttr(attributes, "Index")?.toIntOrNull()
                        if (idxAttr != null && idxAttr > currentRow.size + 1) {
                            val target = (idxAttr - 1).coerceAtMost(maxColumns)
                            while (currentRow.size < target) {
                                currentRow.add("")
                            }
                            if (idxAttr - 1 > maxColumns) {
                                currentSheetTruncated = true
                            }
                        }
                        inCell = true
                        cellText.setLength(0)
                    }
                    "Data" -> if (inCell) {
                        inData = true
                        cellText.setLength(0)
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (!inData || cellText.length >= maxCellChars) return
                val allowed = minOf(length, maxCellChars - cellText.length)
                cellText.append(ch, start, allowed)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (localNameOf(localName, qName)) {
                    "Data" -> inData = false
                    "Cell" -> if (inCell) {
                        if (currentRow.size < maxColumns) {
                            currentRow.add(cellText.toString().trim())
                        } else {
                            currentSheetTruncated = true
                        }
                        inCell = false
                        inData = false
                        cellText.setLength(0)
                    }
                    "Row" -> if (currentSheetName != null && !currentRowTruncated && currentRows.size < maxRows) {
                        currentRows.add(currentRow.toList())
                    }
                    "Worksheet" -> {
                        val name = currentSheetName
                        if (name != null) {
                            sheets.add(
                                PreviewContent.XlsxSheet(
                                    name = name,
                                    rows = currentRows.toList(),
                                    truncated = currentSheetTruncated
                                )
                            )
                            currentSheetName = null
                        }
                    }
                }
            }
        })

        if (sheets.isEmpty()) {
            return PreviewContent.Xlsx(
                sheets = listOf(
                    PreviewContent.XlsxSheet(
                        name = "Sheet 1",
                        rows = emptyList(),
                        truncated = false
                    )
                ),
                sheetsTruncated = false
            )
        }
        return PreviewContent.Xlsx(sheets = sheets, sheetsTruncated = sheetsTruncated)
    }

    private fun parseHtmlTableXls(
        source: String,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): PreviewContent.Xlsx {
        val rows = mutableListOf<List<String>>()
        var truncated = false
        val lower = source.lowercase(Locale.ROOT)
        var pos = 0
        while (pos < lower.length) {
            val trStart = findTagOpen(lower, "tr", pos)
            if (trStart < 0) break
            val trContentStart = source.indexOf('>', trStart)
            if (trContentStart < 0) break
            val trEnd = findTagClose(lower, "tr", trContentStart + 1)
            val trBodyEnd = if (trEnd >= 0) trEnd else source.length
            val nextTrStart = findTagOpen(lower, "tr", trContentStart + 1)
            val effectiveEnd = if (nextTrStart in (trContentStart + 1) until trBodyEnd) nextTrStart else trBodyEnd

            if (rows.size >= maxRows) {
                truncated = true
                break
            }

            val cells = mutableListOf<String>()
            var cPos = trContentStart + 1
            while (cPos < effectiveEnd) {
                val tdStart = findTagOpen(lower, "td", cPos)
                val thStart = findTagOpen(lower, "th", cPos)
                val cellTagStart = when {
                    tdStart in 0 until effectiveEnd && thStart in 0 until effectiveEnd -> minOf(tdStart, thStart)
                    tdStart in 0 until effectiveEnd -> tdStart
                    thStart in 0 until effectiveEnd -> thStart
                    else -> break
                }
                val isTh = cellTagStart == thStart
                val tagName = if (isTh) "th" else "td"
                val cellContentStart = source.indexOf('>', cellTagStart)
                if (cellContentStart < 0 || cellContentStart >= effectiveEnd) break
                val closeTag = findTagClose(lower, tagName, cellContentStart + 1)
                val cellBodyEnd = if (closeTag in (cellContentStart + 1)..effectiveEnd) closeTag else effectiveEnd
                if (cells.size < maxColumns) {
                    val rawCell = source.substring(cellContentStart + 1, cellBodyEnd)
                    val cleaned = stripHtmlTagsAndDecode(rawCell, maxCellChars)
                    cells.add(cleaned)
                } else {
                    truncated = true
                }
                cPos = if (closeTag >= 0 && closeTag < effectiveEnd) {
                    val afterClose = source.indexOf('>', closeTag)
                    if (afterClose >= 0) afterClose + 1 else cellBodyEnd + 1
                } else {
                    cellBodyEnd
                }
            }
            if (cells.isNotEmpty()) {
                rows.add(cells)
            }
            pos = if (trEnd >= 0 && trEnd == effectiveEnd) {
                val afterTrClose = source.indexOf('>', trEnd)
                if (afterTrClose >= 0) afterTrClose + 1 else effectiveEnd + 1
            } else {
                effectiveEnd
            }
        }

        if (rows.isEmpty()) {
            throw IOException("This XLS workbook contains no readable table rows.")
        }
        return PreviewContent.Xlsx(
            sheets = listOf(
                PreviewContent.XlsxSheet(
                    name = "Sheet 1",
                    rows = rows,
                    truncated = truncated
                )
            ),
            sheetsTruncated = false
        )
    }

    private fun findTagOpen(lower: String, tagName: String, from: Int): Int {
        var idx = from
        val needle = "<$tagName"
        while (idx < lower.length) {
            val found = lower.indexOf(needle, idx)
            if (found < 0) return -1
            val after = found + needle.length
            if (after >= lower.length) return found
            val ch = lower[after]
            if (ch == '>' || ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n' || ch == '/') {
                return found
            }
            idx = after
        }
        return -1
    }

    private fun findTagClose(lower: String, tagName: String, from: Int): Int {
        var idx = from
        val needle = "</$tagName"
        while (idx < lower.length) {
            val found = lower.indexOf(needle, idx)
            if (found < 0) return -1
            val after = found + needle.length
            if (after >= lower.length) return found
            val ch = lower[after]
            if (ch == '>' || ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                return found
            }
            idx = after
        }
        return -1
    }

    private fun stripHtmlTagsAndDecode(raw: String, maxChars: Int): String {
        val sb = StringBuilder(minOf(raw.length, maxChars))
        var inTag = false
        var i = 0
        while (i < raw.length && sb.length < maxChars) {
            val ch = raw[i]
            if (inTag) {
                if (ch == '>') inTag = false
            } else if (ch == '<') {
                inTag = true
            } else {
                sb.append(ch)
            }
            i++
        }
        return sb.toString()
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&apos;", "'", ignoreCase = true)
            .replace(Regex("\\s+"), " ")
            .trim()
            .let { if (it.length > maxChars) it.substring(0, maxChars) else it }
    }

    private fun decodeUtf16BomToUtf8IfPresent(bytes: ByteArray): ByteArray? {
        if (bytes.size < 2) return null
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val charset = when {
            b0 == 0xFF && b1 == 0xFE -> StandardCharsets.UTF_16LE
            b0 == 0xFE && b1 == 0xFF -> StandardCharsets.UTF_16BE
            else -> return null
        }
        val bodyLen = bytes.size - 2
        val alignedLen = bodyLen - (bodyLen % 2)
        if (alignedLen <= 0) return ByteArray(0)
        return String(bytes, 2, alignedLen, charset).toByteArray(StandardCharsets.UTF_8)
    }

    private fun isRawBiffStream(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val recId = readUInt16LE(bytes, 0)
        val recLen = readUInt16LE(bytes, 2)
        return isBofRecord(recId) && recLen in 4..64 && 4L + recLen.toLong() <= bytes.size.toLong()
    }

    private fun containsBinaryGarbage(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        var controlCount = 0
        for (rawByte in bytes) {
            val b = rawByte.toInt() and 0xFF
            if (b == 0) return true
            if (b < 0x09 || b in 0x0E..0x1F) controlCount++
        }
        return controlCount.toLong() * 20L >= bytes.size.toLong()
    }

    private fun isProbablyDelimitedText(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 4_096)
        if (sampleLen == 0) return false
        var controlCount = 0
        var hasDelimiter = false
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b < 0x09 || (b in 0x0E..0x1F)) controlCount++
            if (b == ','.code || b == '\t'.code || b == ';'.code) hasDelimiter = true
        }
        return hasDelimiter && controlCount * 20 < sampleLen
    }

    private fun parseDelimitedText(
        source: String,
        maxRows: Int,
        maxColumns: Int,
        maxCellChars: Int
    ): CsvParser.Result {
        val firstLine = source.lineSequence().firstOrNull().orEmpty()
        val tabs = firstLine.count { it == '\t' }
        val commas = firstLine.count { it == ',' }
        if (tabs > commas && tabs > 0) {
            val rows = mutableListOf<List<String>>()
            var truncated = false
            for (line in source.lineSequence()) {
                if (rows.size >= maxRows) {
                    truncated = true
                    break
                }
                if (line.isEmpty() && rows.isNotEmpty()) continue
                val parts = line.split('\t')
                if (parts.size > maxColumns) truncated = true
                rows.add(
                    parts.take(maxColumns).map { cell ->
                        if (cell.length > maxCellChars) cell.substring(0, maxCellChars) else cell
                    }
                )
            }
            return CsvParser.Result(rows = rows, truncated = truncated)
        }
        return CsvParser.parse(source, maxRows, maxColumns, maxCellChars)
    }
}
