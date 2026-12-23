package com.filevista.app.engine.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OdtParserTest {

    @Test
    fun parsesHeadingsParagraphsListsTablesNotesAndUnicode() {
        val contentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
                xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0">
              <office:body>
                <office:text>
                  <text:h text:outline-level="1">Title வணக்கம்</text:h>
                  <text:h text:outline-level="9">Clamped Heading</text:h>
                  <text:p>Alpha<text:s text:c="2"/>Beta<text:tab/>Gamma<text:line-break/>Line2</text:p>
                  <text:list>
                    <text:list-item>
                      <text:p>Top item</text:p>
                      <text:list>
                        <text:list-item><text:p>Nested item</text:p></text:list-item>
                      </text:list>
                    </text:list-item>
                  </text:list>
                  <table:table>
                    <table:table-row>
                      <table:table-cell><text:p>Name</text:p></table:table-cell>
                      <table:table-cell><text:p>Score</text:p></table:table-cell>
                    </table:table-row>
                    <table:table-row>
                      <table:table-cell><text:p>Asha</text:p></table:table-cell>
                      <table:table-cell><text:p>98</text:p></table:table-cell>
                    </table:table-row>
                  </table:table>
                  <text:note-body><text:p>Footnote text</text:p></text:note-body>
                </office:text>
              </office:body>
            </office:document-content>
        """.trimIndent()

        val odtBytes = buildZip(mapOf("content.xml" to contentXml))
        val doc = OdtParser.parse(ByteArrayInputStream(odtBytes))

        assertFalse(doc.truncated)
        assertEquals("Title வணக்கம்", doc.blocks[0].text)
        assertEquals(1, doc.blocks[0].headingLevel)
        assertEquals("Clamped Heading", doc.blocks[1].text)
        assertEquals(6, doc.blocks[1].headingLevel)
        assertTrue(doc.blocks[2].text.contains("Alpha Beta\tGamma\nLine2"))
        assertNull(doc.blocks[2].headingLevel)
        assertEquals("• Top item", doc.blocks[3].text)
        assertEquals("  • Nested item", doc.blocks[4].text)
        assertEquals("Name | Score", doc.blocks[5].text)
        assertEquals("Asha | 98", doc.blocks[6].text)
        assertEquals("Footnote text", doc.blocks[7].text)
    }

    @Test
    fun detectsPasswordProtectedOdtManifest() {
        val manifestXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">
              <manifest:file-entry manifest:full-path="content.xml">
                <manifest:encryption-data manifest:checksum="abc"/>
              </manifest:file-entry>
            </manifest:manifest>
        """.trimIndent()

        val odtBytes = buildZip(
            mapOf(
                "META-INF/manifest.xml" to manifestXml,
                "content.xml" to "<office:document-content/>"
            )
        )
        try {
            OdtParser.parse(ByteArrayInputStream(odtBytes))
            fail("Expected password-protected IOException")
        } catch (expected: IOException) {
            assertEquals("This ODT file is password-protected.", expected.message)
        }
    }

    @Test
    fun blocksXxeDoctypeAndEntityPayloads() {
        val maliciousXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body><office:text><text:p>&xxe;</text:p></office:text></office:body>
            </office:document-content>
        """.trimIndent()

        val odtBytes = buildZip(mapOf("content.xml" to maliciousXml))
        try {
            OdtParser.parse(ByteArrayInputStream(odtBytes))
            fail("Expected IOException rejecting DOCTYPE/ENTITY")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }

    @Test
    fun rejectsMissingContentXmlAndCorruptZip() {
        val missingContent = buildZip(mapOf("mimetype" to "application/vnd.oasis.opendocument.text"))
        try {
            OdtParser.parse(ByteArrayInputStream(missingContent))
            fail("Expected IOException for missing content.xml")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        val corrupt = "not a zip archive".toByteArray(StandardCharsets.UTF_8)
        try {
            OdtParser.parse(ByteArrayInputStream(corrupt))
            fail("Expected IOException for corrupt archive")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted") || expected.message!!.contains("corrupted"))
        }
    }

    @Test
    fun throwsOnEmptyReadableText() {
        val emptyXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body><office:text><text:p>   </text:p></office:text></office:body>
            </office:document-content>
        """.trimIndent()
        val odtBytes = buildZip(mapOf("content.xml" to emptyXml))
        try {
            OdtParser.parse(ByteArrayInputStream(odtBytes))
            fail("Expected IOException for empty ODT text")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("no readable text"))
        }
    }

    @Test
    fun truncatesGracefullyWhenExceedingMaxBlocks() {
        val sb = StringBuilder()
        sb.append(
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" """ +
                """xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"><office:body><office:text>"""
        )
        repeat(OdtParser.MAX_BLOCKS + 50) { idx ->
            sb.append("<text:p>Row ").append(idx).append("</text:p>")
        }
        sb.append("</office:text></office:body></office:document-content>")

        val doc = OdtParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to sb.toString()))))
        assertTrue(doc.truncated)
        assertEquals(OdtParser.MAX_BLOCKS, doc.blocks.size)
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
