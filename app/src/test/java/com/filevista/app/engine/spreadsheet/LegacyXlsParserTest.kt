package com.filevista.app.engine.spreadsheet

import com.filevista.app.core.io.Ole2CompoundReaderTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class LegacyXlsParserTest {

    @Test
    fun parsesMultiSheetWorkbookWithSstContinueAndAllCellRecordTypes() {
        val tamilText = "வணக்கம்"
        val workbookBytes = buildSyntheticWorkbook(
            includeFilePass = false,
            tamilSstString = tamilText
        )
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Workbook" to padToMinRegularStream(workbookBytes))
        )

        val result = LegacyXlsParser.parse(ByteArrayInputStream(ole2))
        assertFalse(result.sheetsTruncated)
        assertEquals(2, result.sheets.size)
        assertEquals("Sales", result.sheets[0].name)
        assertEquals("Notes", result.sheets[1].name)

        val rows0 = result.sheets[0].rows
        assertEquals("HeaderA", rows0[0][0])           // LABELSST (Latin-1 in SST)
        assertEquals(tamilText, rows0[0][1])           // LABELSST (UTF-16LE across CONTINUE)
        assertEquals("Inline", rows0[1][0])            // LABEL
        assertEquals("42", rows0[1][1])                // NUMBER (integer formatted cleanly)
        assertEquals("12.5", rows0[2][0])              // RK (int 1250 / 100)
        assertEquals("7", rows0[2][1])                 // MULRK col 1 (int 7)
        assertEquals("2.5", rows0[2][2])               // MULRK col 2 (IEEE float top-30 bits)
        assertEquals("TRUE", rows0[3][0])              // BOOLERR boolean
        assertEquals("#DIV/0!", rows0[3][1])           // BOOLERR error
        assertEquals("99", rows0[4][0])                // FORMULA numeric
        assertEquals("SumOK", rows0[4][1])             // FORMULA + follow-up STRING

        assertEquals(listOf(listOf("SecondSheet")), result.sheets[1].rows)
    }

    @Test
    fun decodesRkPackedIntegersFloatsAndPercentScale() {
        // Integer 250 without div100: (250 << 2) | 0x02
        assertEquals(250.0, LegacyXlsParser.decodeRk((250 shl 2) or 0x02), 1e-9)
        // Integer 12345 with div100: (12345 << 2) | 0x03
        assertEquals(123.45, LegacyXlsParser.decodeRk((12345 shl 2) or 0x03), 1e-9)
        // IEEE float 3.5: top 32 bits of Double.doubleToRawLongBits(3.5)
        val ieeeTop = (java.lang.Double.doubleToRawLongBits(3.5) ushr 32).toInt() and 0xFFFFFFFC.toInt()
        assertEquals(3.5, LegacyXlsParser.decodeRk(ieeeTop), 1e-9)
        assertEquals(0.035, LegacyXlsParser.decodeRk(ieeeTop or 0x01), 1e-9)
    }

    @Test
    fun rejectsFilePassAndAgileEncryptedOoxmlWrapper() {
        val encryptedWorkbook = buildSyntheticWorkbook(includeFilePass = true, tamilSstString = "x")
        val ole2WithFilePass = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Workbook" to padToMinRegularStream(encryptedWorkbook))
        )
        try {
            LegacyXlsParser.parse(ole2WithFilePass)
            fail("Expected password-protected IOException for FILEPASS")
        } catch (expected: IOException) {
            assertEquals("This XLS file is password-protected.", expected.message)
        }

        val agile = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf(
                "EncryptionInfo" to ByteArray(4_200),
                "EncryptedPackage" to ByteArray(4_200)
            )
        )
        try {
            LegacyXlsParser.parse(agile)
            fail("Expected password-protected IOException for encrypted OOXML")
        } catch (expected: IOException) {
            assertEquals("This XLS file is password-protected.", expected.message)
        }
    }

    @Test
    fun rejectsMissingWorkbookStream() {
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Other" to ByteArray(4_200))
        )
        try {
            LegacyXlsParser.parse(ole2)
            fail("Expected IOException for missing Workbook/Book stream")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    @Test
    fun rejectsInvalidBofAndTruncatedStream() {
        val badHeader = ByteArray(4_200)
        // Record id 0x0001 instead of BOF (0x0809)
        badHeader[0] = 0x01
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Workbook" to badHeader)
        )
        try {
            LegacyXlsParser.parse(ole2)
            fail("Expected IOException when stream does not start with BOF")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        val tiny = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Workbook" to byteArrayOf(0x09, 0x08))
        )
        try {
            LegacyXlsParser.parse(tiny)
            fail("Expected IOException for truncated Workbook stream")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    @Test
    fun supportsBookStreamFallbackName() {
        val wb = buildSyntheticWorkbook(includeFilePass = false, tamilSstString = "OK")
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Book" to padToMinRegularStream(wb))
        )
        val parsed = LegacyXlsParser.parse(ole2)
        assertEquals(2, parsed.sheets.size)
        assertEquals("Sales", parsed.sheets[0].name)
    }

    @Test
    fun parsesSpreadsheetMl2003XmlAndRejectsXxePayloads() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
                      xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
              <Worksheet ss:Name="தமிழ்">
                <Table>
                  <Row>
                    <Cell><Data ss:Type="String">Header</Data></Cell>
                    <Cell ss:Index="3"><Data ss:Type="String">வணக்கம்</Data></Cell>
                  </Row>
                  <Row>
                    <Cell><Data ss:Type="Number">125.5</Data></Cell>
                  </Row>
                </Table>
              </Worksheet>
            </Workbook>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val parsed = LegacyXlsParser.parse(ByteArrayInputStream(xml))
        assertFalse(parsed.sheetsTruncated)
        assertEquals(1, parsed.sheets.size)
        assertEquals("தமிழ்", parsed.sheets[0].name)
        assertEquals(listOf("Header", "", "வணக்கம்"), parsed.sheets[0].rows[0])
        assertEquals(listOf("125.5"), parsed.sheets[0].rows[1])

        val xxe = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE workbook [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet">
              <Worksheet Name="Evil"><Table><Row><Cell><Data>&xxe;</Data></Cell></Row></Table></Worksheet>
            </Workbook>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        try {
            LegacyXlsParser.parse(xxe)
            fail("Expected IOException rejecting DOCTYPE/ENTITY in SpreadsheetML")
        } catch (expected: IOException) {
            assertTrue(
                expected.message!!.contains("DOCTYPE") || expected.message!!.contains("ENTITY")
            )
        }
    }

    @Test
    fun parsesHtmlTableDisguisedXlsWithEntities() {
        val html = """
            <!DOCTYPE html>
            <html><body>
              <table>
                <tr><th>Item &amp; Tag</th><th>Note</th></tr>
                <tr><td>A&nbsp;&lt;&nbsp;B</td><td><b>OK</b></td></tr>
              </table>
            </body></html>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val parsed = LegacyXlsParser.parse(ByteArrayInputStream(html))
        assertFalse(parsed.sheetsTruncated)
        assertEquals(1, parsed.sheets.size)
        assertEquals("Sheet 1", parsed.sheets[0].name)
        assertEquals(listOf("Item & Tag", "Note"), parsed.sheets[0].rows[0])
        assertEquals(listOf("A < B", "OK"), parsed.sheets[0].rows[1])
    }

    @Test
    fun fallsBackToSequentialBofScanWhenBoundSheetPositionIsZero() {
        val wb = buildSyntheticWorkbook(includeFilePass = false, tamilSstString = "FallbackOK")
        // Zero out lbPlyPos in every BOUNDSHEET (0x0085) record inside workbook globals.
        var offset = 0
        while (offset + 4 <= wb.size) {
            val recId = (wb[offset].toInt() and 0xFF) or ((wb[offset + 1].toInt() and 0xFF) shl 8)
            val recLen = (wb[offset + 2].toInt() and 0xFF) or ((wb[offset + 3].toInt() and 0xFF) shl 8)
            val dataStart = offset + 4
            if (recId == 0x0085 && recLen >= 4 && dataStart + 4 <= wb.size) {
                wb[dataStart] = 0
                wb[dataStart + 1] = 0
                wb[dataStart + 2] = 0
                wb[dataStart + 3] = 0
            }
            if (recId == 0x000A) break
            offset = dataStart + recLen
        }

        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Workbook" to padToMinRegularStream(wb))
        )
        val parsed = LegacyXlsParser.parse(ole2)
        assertEquals(2, parsed.sheets.size)
        assertEquals("Sales", parsed.sheets[0].name)
        assertEquals("HeaderA", parsed.sheets[0].rows[0][0])
        assertEquals("FallbackOK", parsed.sheets[0].rows[0][1])
        assertEquals("Notes", parsed.sheets[1].name)
        assertEquals(listOf(listOf("SecondSheet")), parsed.sheets[1].rows)
    }

    @Test
    fun rejectsNonOle2BinaryGarbageWithNulOrHighControlByteRatio() {
        val csvWithNul = "col1,col2\nval1,val2\u0000more,data".toByteArray(StandardCharsets.UTF_8)
        try {
            LegacyXlsParser.parse(csvWithNul)
            fail("Expected IOException rejecting NUL-containing binary garbage")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted XLS file.", expected.message)
        }

        val highControlBytes = ByteArray(100) { idx ->
            if (idx < 6) 0x01 else if (idx % 5 == 0) ','.code.toByte() else 'a'.code.toByte()
        }
        try {
            LegacyXlsParser.parse(highControlBytes)
            fail("Expected IOException rejecting >= 5% control bytes")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted XLS file.", expected.message)
        }

        val csvPrefixThenLateNul = ("a,b\n".repeat(1_200) + "\u0000end").toByteArray(StandardCharsets.UTF_8)
        assertTrue(csvPrefixThenLateNul.size > 4_096)
        try {
            LegacyXlsParser.parse(csvPrefixThenLateNul)
            fail("Expected IOException rejecting late NUL byte beyond 4 KB probe")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted XLS file.", expected.message)
        }
    }

    @Test
    fun rejectsEmptyInputCleanly() {
        try {
            LegacyXlsParser.parse(ByteArray(0))
            fail("Expected IOException for 0-byte XLS input")
        } catch (expected: IOException) {
            assertEquals("This file is empty.", expected.message)
        }
    }

    private fun buildSyntheticWorkbook(
        includeFilePass: Boolean,
        tamilSstString: String
    ): ByteArray {
        // Build SST split across SST + CONTINUE to exercise per-chunk compression byte.
        val firstStr = "HeaderA"
        val sstPart = ByteArrayOutputStream().apply {
            write(int32LE(2)) // cstTotal
            write(int32LE(2)) // cstUnique
            // Entry 0: compressed Latin-1
            write(uint16LE(firstStr.length))
            write(0x00)
            write(firstStr.toByteArray(StandardCharsets.ISO_8859_1))
            // Entry 1 header only (character bytes placed inside CONTINUE record!)
            write(uint16LE(tamilSstString.length))
            write(0x01)
        }.toByteArray()
        val continuePart = ByteArrayOutputStream().apply {
            write(0x01) // UTF-16LE option byte at start of CONTINUE chunk
            write(tamilSstString.toByteArray(StandardCharsets.UTF_16LE))
        }.toByteArray()

        // Build Sheet 1 records
        val sheet1Bytes = ByteArrayOutputStream().apply {
            writeRec(this, 0x0809, bofPayload(0x0010))
            // Row 0: LABELSST(0,0,0), LABELSST(0,1,1)
            writeRec(this, 0x00FD, uint16LE(0) + uint16LE(0) + uint16LE(0) + int32LE(0))
            writeRec(this, 0x00FD, uint16LE(0) + uint16LE(1) + uint16LE(0) + int32LE(1))
            // Row 1: LABEL(1,0,"Inline"), NUMBER(1,1,42.0)
            writeRec(this, 0x0204, uint16LE(1) + uint16LE(0) + uint16LE(0) + biffShortStr("Inline"))
            writeRec(this, 0x0203, uint16LE(1) + uint16LE(1) + uint16LE(0) + doubleLE(42.0))
            // Row 2: RK(2,0,12.5), MULRK(2,1..2,[7, 2.5])
            val rk1250 = (1250 shl 2) or 0x03
            writeRec(this, 0x027E, uint16LE(2) + uint16LE(0) + uint16LE(0) + int32LE(rk1250))
            val rk7 = (7 shl 2) or 0x02
            val rk25 = (java.lang.Double.doubleToRawLongBits(2.5) ushr 32).toInt() and 0xFFFFFFFC.toInt()
            writeRec(
                this,
                0x00BD,
                uint16LE(2) + uint16LE(1) + uint16LE(0) + int32LE(rk7) + uint16LE(0) + int32LE(rk25) + uint16LE(2)
            )
            // Row 3: BOOLERR(3,0,TRUE), BOOLERR(3,1,#DIV/0!)
            writeRec(this, 0x0205, uint16LE(3) + uint16LE(0) + uint16LE(0) + byteArrayOf(1, 0))
            writeRec(this, 0x0205, uint16LE(3) + uint16LE(1) + uint16LE(0) + byteArrayOf(0x07, 1))
            // Row 4: FORMULA numeric (99.0), FORMULA string + STRING ("SumOK")
            writeRec(this, 0x0006, uint16LE(4) + uint16LE(0) + uint16LE(0) + doubleLE(99.0) + ByteArray(6))
            writeRec(
                this,
                0x0006,
                uint16LE(4) + uint16LE(1) + uint16LE(0) +
                    byteArrayOf(0, 0, 0, 0, 0, 0, 0xFF.toByte(), 0xFF.toByte()) + ByteArray(6)
            )
            writeRec(this, 0x0207, biffShortStr("SumOK"))
            writeRec(this, 0x000A, ByteArray(0))
        }.toByteArray()

        val sheet2Bytes = ByteArrayOutputStream().apply {
            writeRec(this, 0x0809, bofPayload(0x0010))
            writeRec(this, 0x0204, uint16LE(0) + uint16LE(0) + uint16LE(0) + biffShortStr("SecondSheet"))
            writeRec(this, 0x000A, ByteArray(0))
        }.toByteArray()

        // Assemble globals with placeholder BOUNDSHEET offsets, then patch exact offsets.
        val globalsBase = ByteArrayOutputStream().apply {
            writeRec(this, 0x0809, bofPayload(0x0005))
            if (includeFilePass) {
                writeRec(this, 0x002F, ByteArray(4))
            }
        }.toByteArray()
        val bs1PayloadLen = 8 + "Sales".length
        val bs2PayloadLen = 8 + "Notes".length
        val globalsRest = ByteArrayOutputStream().apply {
            writeRec(this, 0x00FC, sstPart)
            writeRec(this, 0x003C, continuePart)
            writeRec(this, 0x000A, ByteArray(0))
        }.toByteArray()

        val sheet1Pos = globalsBase.size + (4 + bs1PayloadLen) + (4 + bs2PayloadLen) + globalsRest.size
        val sheet2Pos = sheet1Pos + sheet1Bytes.size

        return ByteArrayOutputStream().apply {
            write(globalsBase)
            writeRec(this, 0x0085, boundSheetPayload(sheet1Pos, "Sales"))
            writeRec(this, 0x0085, boundSheetPayload(sheet2Pos, "Notes"))
            write(globalsRest)
            write(sheet1Bytes)
            write(sheet2Bytes)
        }.toByteArray()
    }

    private fun padToMinRegularStream(data: ByteArray): ByteArray =
        if (data.size >= 4_200) data else data.copyOf(4_200)

    private fun writeRec(out: ByteArrayOutputStream, recId: Int, payload: ByteArray) {
        out.write(uint16LE(recId))
        out.write(uint16LE(payload.size))
        out.write(payload)
    }

    private fun bofPayload(substreamType: Int): ByteArray =
        uint16LE(0x0600) + uint16LE(substreamType) + ByteArray(12)

    private fun boundSheetPayload(pos: Int, name: String): ByteArray =
        int32LE(pos) + byteArrayOf(0x00, 0x00, name.length.toByte(), 0x00) +
            name.toByteArray(StandardCharsets.ISO_8859_1)

    private fun biffShortStr(text: String): ByteArray =
        uint16LE(text.length) + byteArrayOf(0x00) + text.toByteArray(StandardCharsets.ISO_8859_1)

    private fun uint16LE(value: Int): ByteArray =
        byteArrayOf((value and 0xFF).toByte(), ((value ushr 8) and 0xFF).toByte())

    private fun int32LE(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun doubleLE(value: Double): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(value).array()
}
