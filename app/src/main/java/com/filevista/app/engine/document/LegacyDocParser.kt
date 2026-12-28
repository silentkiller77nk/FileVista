package com.filevista.app.engine.document

import com.filevista.app.core.io.Ole2Container
import com.filevista.app.data.preview.PreviewContent
import java.io.IOException
import java.io.InputStream

/**
 * Pure-Kotlin parser for legacy Microsoft Word binary documents (`.doc`, Word 97–2003).
 * Uses [Ole2Container] and parses FIB + CLX + PlcPcd piece descriptors directly.
 */
object LegacyDocParser {
    const val MAX_BLOCKS = 2_000
    const val MAX_CHARS = 500_000
    const val MAX_PARAGRAPH_CHARS = 32_768
    private const val MAX_RAW_CHARS = MAX_CHARS * 2

    private const val ENCRYPTED_MESSAGE = "This DOC file is password-protected."
    private const val INVALID_MESSAGE = "Invalid or corrupted DOC file."

    private const val FIB_WORD97_MAGIC = 0xA5EC
    private const val FIB_WORD97_MIN_NFIB = 0x00C0
    private const val WORD97_CLX_OFFSET = 0x01A2
    private const val FLAG_ENCRYPTED = 0x0100
    private const val FLAG_WHICH_TABLE_STREAM = 0x0200
    private const val FC_CLX_INDEX = 33
    private const val CLX_GRPPRL = 0x01
    private const val CLX_PCDT = 0x02

    private val CP1252_HIGH = charArrayOf(
        '\u20AC', '\u0081', '\u201A', '\u0192', '\u201E', '\u2026', '\u2020', '\u2021',
        '\u02C6', '\u2030', '\u0160', '\u2039', '\u0152', '\u008D', '\u017D', '\u008F',
        '\u0090', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
        '\u02DC', '\u2122', '\u0161', '\u203A', '\u0153', '\u009D', '\u017E', '\u0178'
    )

    fun parse(input: InputStream): PreviewContent.Docx {
        val container = Ole2Container.open(input)
        return parse(container)
    }

    fun parse(bytes: ByteArray): PreviewContent.Docx {
        val container = Ole2Container.open(bytes)
        return parse(container)
    }

    private fun parse(container: Ole2Container): PreviewContent.Docx {
        if (container.isEncryptedOoxmlPackage()) {
            throw IOException(ENCRYPTED_MESSAGE)
        }
        val wordDoc = container.readStream("WordDocument") ?: throw IOException(INVALID_MESSAGE)
        if (wordDoc.size < 34) {
            throw IOException(INVALID_MESSAGE)
        }
        val wIdent = readUInt16LE(wordDoc, 0)
        if (wIdent != FIB_WORD97_MAGIC) {
            throw IOException(INVALID_MESSAGE)
        }

        val flags = readUInt16LE(wordDoc, 10)
        if ((flags and FLAG_ENCRYPTED) != 0) {
            throw IOException(ENCRYPTED_MESSAGE)
        }

        val tableStreamName = if ((flags and FLAG_WHICH_TABLE_STREAM) != 0) "1Table" else "0Table"
        val tableStream = container.readStream(tableStreamName) ?: throw IOException(INVALID_MESSAGE)

        val (fcClx, lcbClx) = readClxLocation(wordDoc, tableStream.size.toLong())
        if (lcbClx <= 0L || fcClx < 0L || fcClx + lcbClx > tableStream.size.toLong()) {
            throw IOException(INVALID_MESSAGE)
        }

        val (rawText, pieceTruncated) = extractPieceText(
            wordDoc = wordDoc,
            tableStream = tableStream,
            fcClx = fcClx.toInt(),
            lcbClx = lcbClx.toInt()
        )
        val (blocks, blocksTruncated) = buildBlocksFromWordText(rawText)
        if (blocks.isEmpty()) {
            throw IOException("This DOC file contains no readable text.")
        }
        return PreviewContent.Docx(
            blocks = blocks,
            truncated = pieceTruncated || blocksTruncated
        )
    }

    private fun readClxLocation(wordDoc: ByteArray, tableStreamSize: Long): Pair<Long, Long> {
        val csw = readUInt16LE(wordDoc, 32)
        val cslwOffset = 34 + csw * 2
        if (cslwOffset + 2 <= wordDoc.size) {
            val cslw = readUInt16LE(wordDoc, cslwOffset)
            val cbRgFcLcbOffset = cslwOffset + 2 + cslw * 4
            if (cbRgFcLcbOffset + 2 <= wordDoc.size) {
                val cbRgFcLcb = readUInt16LE(wordDoc, cbRgFcLcbOffset)
                if (cbRgFcLcb > FC_CLX_INDEX) {
                    val clxEntryOffset = cbRgFcLcbOffset + 2 + FC_CLX_INDEX * 8
                    if (clxEntryOffset + 8 > wordDoc.size) throw IOException(INVALID_MESSAGE)
                    val fcClx = readUInt32LE(wordDoc, clxEntryOffset)
                    val lcbClx = readUInt32LE(wordDoc, clxEntryOffset + 4)
                    return fcClx to lcbClx
                }
                // Minimal Word 97+ FIBs written with zeroed section counts store fcClx/lcbClx
                // at the canonical fixed offset 0x01A2 (418).
                val nFib = readUInt16LE(wordDoc, 2)
                if (csw == 0 && cslw == 0 && cbRgFcLcb == 0 &&
                    nFib >= FIB_WORD97_MIN_NFIB &&
                    wordDoc.size >= WORD97_CLX_OFFSET + 8
                ) {
                    val fcClx = readUInt32LE(wordDoc, WORD97_CLX_OFFSET)
                    val lcbClx = readUInt32LE(wordDoc, WORD97_CLX_OFFSET + 4)
                    if (lcbClx > 0L && fcClx + lcbClx <= tableStreamSize) {
                        return fcClx to lcbClx
                    }
                }
            }
        }
        throw IOException(INVALID_MESSAGE)
    }

    private fun extractPieceText(
        wordDoc: ByteArray,
        tableStream: ByteArray,
        fcClx: Int,
        lcbClx: Int
    ): Pair<String, Boolean> {
        val clxEnd = fcClx + lcbClx
        var cursor = fcClx
        while (cursor < clxEnd) {
            val tag = tableStream[cursor].toInt() and 0xFF
            cursor++
            if (tag == CLX_GRPPRL) {
                if (cursor + 2 > clxEnd) throw IOException(INVALID_MESSAGE)
                val cbGrpprl = readUInt16LE(tableStream, cursor)
                cursor += 2 + cbGrpprl
            } else if (tag == CLX_PCDT) {
                if (cursor + 4 > clxEnd) throw IOException(INVALID_MESSAGE)
                val lcb = readUInt32LE(tableStream, cursor)
                cursor += 4
                if (lcb < 16L || cursor + lcb > clxEnd.toLong() || (lcb - 4L) % 12L != 0L) {
                    throw IOException(INVALID_MESSAGE)
                }
                val pieceCount = ((lcb - 4L) / 12L).toInt()
                val cpBase = cursor
                val pcdBase = cpBase + (pieceCount + 1) * 4

                val out = StringBuilder()
                var truncated = false

                for (i in 0 until pieceCount) {
                    val cpStart = readUInt32LE(tableStream, cpBase + i * 4)
                    val cpEnd = readUInt32LE(tableStream, cpBase + (i + 1) * 4)
                    if (cpEnd < cpStart) throw IOException(INVALID_MESSAGE)
                    val charCountLong = cpEnd - cpStart
                    if (charCountLong == 0L) continue

                    val pcdOffset = pcdBase + i * 8
                    val fcRaw = readUInt32LE(tableStream, pcdOffset + 2)
                    val isCompressed = (fcRaw and 0x40000000L) != 0L
                    val fcAddr = if (isCompressed) {
                        (fcRaw and 0x3FFFFFFFL) / 2L
                    } else {
                        fcRaw
                    }

                    val remainingRaw = MAX_RAW_CHARS - out.length
                    if (remainingRaw <= 0) {
                        truncated = true
                        break
                    }
                    val charsToRead = charCountLong.coerceAtMost(remainingRaw.toLong()).toInt()
                    if (charsToRead.toLong() < charCountLong) {
                        truncated = true
                    }

                    if (isCompressed) {
                        if (fcAddr < 0L || fcAddr + charsToRead.toLong() > wordDoc.size.toLong()) {
                            throw IOException(INVALID_MESSAGE)
                        }
                        val base = fcAddr.toInt()
                        for (j in 0 until charsToRead) {
                            val byteVal = wordDoc[base + j].toInt() and 0xFF
                            out.append(decodeCp1252Byte(byteVal))
                        }
                    } else {
                        val byteLen = charsToRead.toLong() * 2L
                        if (fcAddr < 0L || fcAddr + byteLen > wordDoc.size.toLong()) {
                            throw IOException(INVALID_MESSAGE)
                        }
                        val base = fcAddr.toInt()
                        for (j in 0 until charsToRead) {
                            val lo = wordDoc[base + j * 2].toInt() and 0xFF
                            val hi = wordDoc[base + j * 2 + 1].toInt() and 0xFF
                            out.append(((hi shl 8) or lo).toChar())
                        }
                    }
                }
                return out.toString() to truncated
            } else {
                throw IOException(INVALID_MESSAGE)
            }
        }
        throw IOException(INVALID_MESSAGE)
    }

    private fun buildBlocksFromWordText(raw: String): Pair<List<PreviewContent.DocxBlock>, Boolean> {
        val blocks = mutableListOf<PreviewContent.DocxBlock>()
        var totalChars = 0
        var truncated = false

        // Tracks nested Word fields: true = in instruction region (skip), false = in display result (keep).
        val fieldStack = ArrayDeque<Boolean>()
        val currentPara = StringBuilder()
        val currentRow = mutableListOf<String>()

        fun addBlock(text: String) {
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
            blocks.add(PreviewContent.DocxBlock(text = bounded, headingLevel = null))
            totalChars += bounded.length
            if (blocks.size >= MAX_BLOCKS || totalChars >= MAX_CHARS) {
                truncated = true
            }
        }

        fun flushParagraph() {
            val trimmed = currentPara.toString().trim()
            currentPara.setLength(0)
            if (trimmed.isNotEmpty()) {
                addBlock(trimmed)
            }
        }

        fun flushRow() {
            while (currentRow.isNotEmpty() && currentRow.last().isEmpty()) {
                currentRow.removeAt(currentRow.lastIndex)
            }
            if (currentRow.any { it.isNotEmpty() }) {
                addBlock(currentRow.joinToString(" | "))
            }
            currentRow.clear()
        }

        var idx = 0
        while (idx < raw.length && !truncated) {
            val ch = raw[idx]
            when (ch.code) {
                0x13 -> {
                    // Begin field instruction.
                    fieldStack.addLast(true)
                }
                0x14 -> {
                    // Separator: switch top field from instruction to visible result.
                    if (fieldStack.isNotEmpty()) {
                        fieldStack.removeLast()
                        fieldStack.addLast(false)
                    }
                }
                0x15 -> {
                    // End field.
                    if (fieldStack.isNotEmpty()) {
                        fieldStack.removeLast()
                    }
                }
                else -> {
                    val skippingFieldInstruction = fieldStack.any { it }
                    if (!skippingFieldInstruction) {
                        when (ch.code) {
                            0x07 -> {
                                val cellText = currentPara.toString().trim()
                                currentPara.setLength(0)
                                val nextIsRowEnd = cellText.isEmpty() && currentRow.isNotEmpty()
                                if (nextIsRowEnd) {
                                    flushRow()
                                } else {
                                    currentRow.add(cellText)
                                }
                            }
                            0x0D -> {
                                if (currentRow.isNotEmpty()) {
                                    // Inside table cell: treat CR as line break within cell.
                                    if (currentPara.isNotEmpty()) currentPara.append(' ')
                                } else {
                                    flushParagraph()
                                }
                            }
                            0x0C -> {
                                if (currentRow.isNotEmpty()) {
                                    flushRow()
                                }
                                flushParagraph()
                            }
                            0x0B -> {
                                if (currentPara.length < MAX_PARAGRAPH_CHARS) {
                                    currentPara.append('\n')
                                } else {
                                    truncated = true
                                }
                            }
                            0x09 -> {
                                if (currentPara.length < MAX_PARAGRAPH_CHARS) {
                                    currentPara.append('\t')
                                }
                            }
                            else -> {
                                if (ch.code >= 0x20) {
                                    if (currentPara.length < MAX_PARAGRAPH_CHARS) {
                                        currentPara.append(ch)
                                    } else {
                                        truncated = true
                                    }
                                }
                            }
                        }
                    }
                }
            }
            idx++
        }

        if (currentRow.isNotEmpty()) {
            val tail = currentPara.toString().trim()
            if (tail.isNotEmpty()) currentRow.add(tail)
            flushRow()
        } else {
            flushParagraph()
        }

        return blocks to truncated
    }

    private fun decodeCp1252Byte(byteVal: Int): Char = when (byteVal) {
        in 0x80..0x9F -> CP1252_HIGH[byteVal - 0x80]
        else -> byteVal.toChar()
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }
}
