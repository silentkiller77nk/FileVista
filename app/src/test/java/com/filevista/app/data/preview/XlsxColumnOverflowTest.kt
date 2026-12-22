package com.filevista.app.data.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XlsxColumnOverflowTest {

    @Test
    fun parseColumnIndexHandlesStandardAndOverflowingRefsWithoutWraparound() {
        assertEquals(0, XlsxParser.parseColumnIndex("A1"))
        assertEquals(25, XlsxParser.parseColumnIndex("Z1"))
        assertEquals(26, XlsxParser.parseColumnIndex("AA1"))
        assertEquals(16383, XlsxParser.parseColumnIndex("XFD1048576"))
        assertEquals(-1, XlsxParser.parseColumnIndex(null))
        assertEquals(-1, XlsxParser.parseColumnIndex("123"))

        // Huge column refs that would overflow signed 32-bit Int must saturate to Int.MAX_VALUE
        assertEquals(Int.MAX_VALUE, XlsxParser.parseColumnIndex("ZZZZZZZZ1"))
        assertEquals(Int.MAX_VALUE, XlsxParser.parseColumnIndex("FXSHRXX1"))
    }

    @Test
    fun worksheetWithOverflowingColumnReferenceMarksTruncatedSafely() {
        val workbook = """
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets><sheet name="S1" sheetId="1" r:id="rId1"/></sheets>
            </workbook>
        """.trimIndent()
        val rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
            </Relationships>
        """.trimIndent()
        val sheet1 = """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="inlineStr"><is><t>Keep</t></is></c>
                  <c r="ZZZZZZZZ1" t="inlineStr"><is><t>Overflow</t></is></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "xl/workbook.xml" to workbook,
                "xl/_rels/workbook.xml.rels" to rels,
                "xl/worksheets/sheet1.xml" to sheet1
            )
        )

        val result = XlsxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(1, result.sheets.size)
        assertTrue(result.sheets[0].truncated)
        assertEquals(listOf(listOf("Keep")), result.sheets[0].rows)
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
