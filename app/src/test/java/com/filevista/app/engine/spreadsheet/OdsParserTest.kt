package com.filevista.app.engine.spreadsheet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OdsParserTest {

    @Test
    fun parsesMultiSheetOdsWithParagraphsAttributeFallbackAndUnicode() {
        val contentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body>
                <office:spreadsheet>
                  <table:table table:name="Summary வணக்கம்">
                    <table:table-row>
                      <table:table-cell><text:p>Item</text:p></table:table-cell>
                      <table:table-cell><text:p>Amount</text:p></table:table-cell>
                      <table:table-cell><text:p>Date</text:p></table:table-cell>
                    </table:table-row>
                    <table:table-row>
                      <table:table-cell><text:p>Tea தேநீர்</text:p></table:table-cell>
                      <table:table-cell office:value="42.50"/>
                      <table:table-cell office:date-value="2026-12-23"/>
                    </table:table-row>
                  </table:table>
                  <table:table table:name="Second">
                    <table:table-row>
                      <table:table-cell><text:p>OK</text:p></table:table-cell>
                    </table:table-row>
                  </table:table>
                </office:spreadsheet>
              </office:body>
            </office:document-content>
        """.trimIndent()

        val result = OdsParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to contentXml))))
        assertFalse(result.sheetsTruncated)
        assertEquals(2, result.sheets.size)
        assertEquals("Summary வணக்கம்", result.sheets[0].name)
        assertEquals(listOf("Item", "Amount", "Date"), result.sheets[0].rows[0])
        assertEquals(listOf("Tea தேநீர்", "42.50", "2026-12-23"), result.sheets[0].rows[1])
        assertEquals("Second", result.sheets[1].name)
        assertEquals(listOf(listOf("OK")), result.sheets[1].rows)
    }

    @Test
    fun ignoresMassiveTrailingEmptyRepeatBombsSafely() {
        val contentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body>
                <office:spreadsheet>
                  <table:table table:name="Sparse">
                    <table:table-row>
                      <table:table-cell><text:p>A1</text:p></table:table-cell>
                      <table:table-cell table:number-columns-repeated="2"><text:p></text:p></table:table-cell>
                      <table:table-cell><text:p>D1</text:p></table:table-cell>
                      <table:table-cell table:number-columns-repeated="1024"/>
                    </table:table-row>
                    <table:table-row table:number-rows-repeated="1048576">
                      <table:table-cell table:number-columns-repeated="1024"/>
                    </table:table-row>
                  </table:table>
                </office:spreadsheet>
              </office:body>
            </office:document-content>
        """.trimIndent()

        val result = OdsParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to contentXml))))
        assertEquals(1, result.sheets.size)
        assertEquals(1, result.sheets[0].rows.size)
        assertEquals(listOf("A1", "", "", "D1"), result.sheets[0].rows[0])
        assertFalse(result.sheets[0].truncated)
    }

    @Test
    fun detectsEncryptedOdsManifest() {
        val manifest = """
            <?xml version="1.0" encoding="UTF-8"?>
            <manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">
              <manifest:file-entry manifest:full-path="content.xml">
                <manifest:encryption-data manifest:checksum="xyz"/>
              </manifest:file-entry>
            </manifest:manifest>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "META-INF/manifest.xml" to manifest,
                "content.xml" to "<office:document-content/>"
            )
        )
        try {
            OdsParser.parse(ByteArrayInputStream(bytes))
            fail("Expected password-protected IOException")
        } catch (expected: IOException) {
            assertEquals("This ODS file is password-protected.", expected.message)
        }
    }

    @Test
    fun blocksXxeDoctypeAndEntityPayloads() {
        val malicious = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body><office:spreadsheet><table:table table:name="S">
                <table:table-row><table:table-cell><text:p>&xxe;</text:p></table:table-cell></table:table-row>
              </table:table></office:spreadsheet></office:body>
            </office:document-content>
        """.trimIndent()

        try {
            OdsParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to malicious))))
            fail("Expected IOException rejecting XXE")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }

    @Test
    fun rejectsMissingContentXmlAndCorruptZip() {
        try {
            OdsParser.parse(ByteArrayInputStream(buildZip(mapOf("mimetype" to "ods"))))
            fail("Expected IOException for missing content.xml")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        try {
            OdsParser.parse(ByteArrayInputStream("not a zip".toByteArray(StandardCharsets.UTF_8)))
            fail("Expected IOException for corrupt archive")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("corrupted"))
        }
    }

    @Test
    fun enforcesSheetRowAndColumnCaps() {
        val contentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body>
                <office:spreadsheet>
                  <table:table table:name="S1">
                    <table:table-row>
                      <table:table-cell table:number-columns-repeated="5"><text:p>X</text:p></table:table-cell>
                    </table:table-row>
                    <table:table-row table:number-rows-repeated="4">
                      <table:table-cell><text:p>Y</text:p></table:table-cell>
                    </table:table-row>
                  </table:table>
                  <table:table table:name="S2">
                    <table:table-row><table:table-cell><text:p>Z</text:p></table:table-cell></table:table-row>
                  </table:table>
                </office:spreadsheet>
              </office:body>
            </office:document-content>
        """.trimIndent()

        val result = OdsParser.parse(
            input = ByteArrayInputStream(buildZip(mapOf("content.xml" to contentXml))),
            maxSheets = 1,
            maxRows = 3,
            maxColumns = 2
        )
        assertTrue(result.sheetsTruncated)
        assertEquals(1, result.sheets.size)
        assertTrue(result.sheets[0].truncated)
        assertEquals(3, result.sheets[0].rows.size)
        assertEquals(listOf("X", "X"), result.sheets[0].rows[0])
    }

    private fun buildZip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, body) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
