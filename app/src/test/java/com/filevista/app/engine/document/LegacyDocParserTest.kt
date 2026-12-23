package com.filevista.app.engine.document

import com.filevista.app.core.io.Ole2CompoundReaderTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

class LegacyDocParserTest {

    @Test
    fun decodesCompressedCp1252PieceAndParagraphs() {
        val docText = "First \u0093quoted\u0094 paragraph\rSecond line\u000Bwrapped\r"
        val docBytes = buildSyntheticDoc(
            text = docText,
            compressed = true,
            useOneTable = false
        )

        val result = LegacyDocParser.parse(ByteArrayInputStream(docBytes))
        assertFalse(result.truncated)
        assertEquals(2, result.blocks.size)
        assertEquals("First “quoted” paragraph", result.blocks[0].text)
        assertEquals("Second line\nwrapped", result.blocks[1].text)
    }

    @Test
    fun decodesUncompressedUtf16PieceFromOneTableStream() {
        val docText = "Tamil வணக்கம்\rEnglish row\r"
        val docBytes = buildSyntheticDoc(
            text = docText,
            compressed = false,
            useOneTable = true
        )

        val result = LegacyDocParser.parse(docBytes)
        assertEquals(2, result.blocks.size)
        assertEquals("Tamil வணக்கம்", result.blocks[0].text)
        assertEquals("English row", result.blocks[1].text)
    }

    @Test
    fun stripsWordFieldInstructionsAndFormatsTableRows() {
        val docText = "Before \u0013 HYPERLINK \"http://x\" \u0014Click Here\u0015 After\r" +
            "Name\u0007Age\u0007\u0007"
        val docBytes = buildSyntheticDoc(
            text = docText,
            compressed = true,
            useOneTable = false
        )

        val result = LegacyDocParser.parse(docBytes)
        assertEquals(2, result.blocks.size)
        assertEquals("Before Click Here After", result.blocks[0].text)
        assertEquals("Name | Age", result.blocks[1].text)
    }

    @Test
    fun rejectsEncryptedFibAndAgileOoxmlWrapper() {
        val encryptedDoc = buildSyntheticDoc(
            text = "Secret",
            compressed = true,
            useOneTable = false,
            encryptedFlag = true
        )
        try {
            LegacyDocParser.parse(encryptedDoc)
            fail("Expected password-protected IOException for FIB fEncrypted")
        } catch (expected: IOException) {
            assertEquals("This DOC file is password-protected.", expected.message)
        }

        val agileEncrypted = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf(
                "EncryptionInfo" to ByteArray(4_200),
                "EncryptedPackage" to ByteArray(4_200)
            )
        )
        try {
            LegacyDocParser.parse(agileEncrypted)
            fail("Expected password-protected IOException for encrypted OOXML wrapper")
        } catch (expected: IOException) {
            assertEquals("This DOC file is password-protected.", expected.message)
        }
    }

    @Test
    fun rejectsMissingWordDocumentStream() {
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("OtherStream" to ByteArray(4_200))
        )
        try {
            LegacyDocParser.parse(ole2)
            fail("Expected IOException for missing WordDocument stream")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    @Test
    fun rejectsInvalidFibMagicAndTruncatedFib() {
        val badMagic = buildSyntheticDoc(
            text = "Hello",
            compressed = true,
            useOneTable = false,
            wIdent = 0x1234
        )
        try {
            LegacyDocParser.parse(badMagic)
            fail("Expected IOException for invalid wIdent")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        val truncatedFib = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("WordDocument" to ByteArray(16))
        )
        try {
            LegacyDocParser.parse(truncatedFib)
            fail("Expected IOException for truncated FIB")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    private fun buildSyntheticDoc(
        text: String,
        compressed: Boolean,
        useOneTable: Boolean,
        encryptedFlag: Boolean = false,
        wIdent: Int = 0xA5EC
    ): ByteArray {
        val textOffset = 0x0400 // 1024
        val textBytes = if (compressed) {
            ByteArray(text.length) { idx -> text[idx].code.toByte() }
        } else {
            text.toByteArray(StandardCharsets.UTF_16LE)
        }

        val wordDocSize = maxOf(4_200, textOffset + textBytes.size)
        val wordDoc = ByteArray(wordDocSize)
        writeUInt16LE(wordDoc, 0, wIdent)
        var flags = 0
        if (encryptedFlag) flags = flags or 0x0100
        if (useOneTable) flags = flags or 0x0200
        writeUInt16LE(wordDoc, 10, flags)

        // FIB layout: csw=0 at 32, cslw=0 at 34, cbRgFcLcb=34 at 36, rgFcLcb starts at 38
        writeUInt16LE(wordDoc, 32, 0)
        writeUInt16LE(wordDoc, 34, 0)
        writeUInt16LE(wordDoc, 36, 34)
        val clxEntryOff = 38 + 33 * 8
        val clxLength = 1 + 4 + 8 + 8 // Pcdt tag + lcb + 2 CPs + 1 PCD
        writeInt32LE(wordDoc, clxEntryOff, 0)
        writeInt32LE(wordDoc, clxEntryOff + 4, clxLength)

        System.arraycopy(textBytes, 0, wordDoc, textOffset, textBytes.size)

        val tableStream = ByteArray(4_200)
        tableStream[0] = 0x02 // CLX_PCDT
        writeInt32LE(tableStream, 1, 16) // (n+1)*4 + n*8 with n=1 => 16
        writeInt32LE(tableStream, 5, 0) // cp0
        writeInt32LE(tableStream, 9, text.length) // cp1
        val fcRaw = if (compressed) {
            (textOffset * 2) or 0x40000000
        } else {
            textOffset
        }
        writeInt32LE(tableStream, 13 + 2, fcRaw)

        val tableName = if (useOneTable) "1Table" else "0Table"
        return Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf(
                "WordDocument" to wordDoc,
                tableName to tableStream
            )
        )
    }

    private fun writeUInt16LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeInt32LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
