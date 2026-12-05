package com.filevista.app.data.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XlsxParserTest {
    @Test
    fun parsesSheetsInWorkbookOrderWithSharedAndInlineStrings() {
        val workbook = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="Summary" sheetId="1" r:id="rId2"/>
                <sheet name="தமிழ் தாள்" sheetId="2" r:id="rId1"/>
              </sheets>
            </workbook>
        """.trimIndent()
        val rels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="worksheets/sheet2.xml"/>
              <Relationship Id="rId2" Target="worksheets/sheet1.xml"/>
            </Relationships>
        """.trimIndent()
        val sharedStrings = """
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>Name</t></si>
              <si><r><t>வணக்கம் </t></r><r><t>தமிழ்</t></r></si>
            </sst>
        """.trimIndent()
        val sheet1 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="C1" t="inlineStr"><is><t>Total</t></is></c>
                </row>
                <row r="2">
                  <c r="A2" t="b"><v>1</v></c>
                  <c r="B2"><v>42</v></c>
                  <c r="C2" t="str"><v>OK</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()
        val sheet2 = """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>1</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to rels,
                "xl/sharedStrings.xml" to sharedStrings,
                "xl/worksheets/sheet1.xml" to sheet1,
                "xl/worksheets/sheet2.xml" to sheet2
            )
        )

        val result = XlsxParser.parse(ByteArrayInputStream(bytes))

        assertFalse(result.sheetsTruncated)
        assertEquals(2, result.sheets.size)
        assertEquals("Summary", result.sheets[0].name)
        assertEquals(
            listOf(
                listOf("Name", "", "Total"),
                listOf("TRUE", "42", "OK")
            ),
            result.sheets[0].rows
        )
        assertEquals("தமிழ் தாள்", result.sheets[1].name)
        assertEquals(listOf(listOf("வணக்கம் தமிழ்")), result.sheets[1].rows)
    }

    @Test
    fun enforcesSheetRowAndColumnLimits() {
        val workbook = """
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets>
                <sheet name="S1" sheetId="1" r:id="rId1"/>
                <sheet name="S2" sheetId="2" r:id="rId2"/>
                <sheet name="S3" sheetId="3" r:id="rId3"/>
              </sheets>
            </workbook>
        """.trimIndent()
        val rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
              <Relationship Id="rId2" Target="worksheets/sheet2.xml"/>
              <Relationship Id="rId3" Target="worksheets/sheet3.xml"/>
            </Relationships>
        """.trimIndent()
        val sheet1 = """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1"><v>1</v></c><c r="B1"><v>2</v></c><c r="C1"><v>3</v></c></row>
                <row r="2"><c r="A2"><v>4</v></c></row>
                <row r="3"><c r="A3"><v>5</v></c></row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to rels,
                "xl/worksheets/sheet1.xml" to sheet1,
                "xl/worksheets/sheet2.xml" to sheet1,
                "xl/worksheets/sheet3.xml" to sheet1
            )
        )

        val result = XlsxParser.parse(
            ByteArrayInputStream(bytes),
            maxSheets = 2,
            maxRows = 2,
            maxColumns = 2
        )

        assertTrue(result.sheetsTruncated)
        assertEquals(2, result.sheets.size)
        assertTrue(result.sheets[0].truncated)
        assertEquals(2, result.sheets[0].rows.size)
        assertEquals(listOf("1", "2"), result.sheets[0].rows[0])
    }

    @Test(expected = IOException::class)
    fun rejectsCorruptedWorkbook() {
        XlsxParser.parse(ByteArrayInputStream("corrupt".toByteArray()))
    }

    @Test
    fun detectsEncryptedXlsx() {
        val oleHeader = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
        )
        val error = runCatching { XlsxParser.parse(ByteArrayInputStream(oleHeader)) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message?.contains("encrypted", ignoreCase = true) == true)
    }

    private fun buildZip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
