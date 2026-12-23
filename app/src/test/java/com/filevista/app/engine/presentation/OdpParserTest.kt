package com.filevista.app.engine.presentation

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

class OdpParserTest {

    @Test
    fun parsesMultiSlideOdpWithTitlesListsTablesNotesAndUnicode() {
        val contentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
                xmlns:presentation="urn:oasis:names:tc:opendocument:xmlns:presentation:1.0"
                xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body>
                <office:presentation>
                  <draw:page draw:name="Slide 1">
                    <draw:frame presentation:class="title">
                      <draw:text-box><text:p>Launch வணக்கம்</text:p></draw:text-box>
                    </draw:frame>
                    <draw:frame presentation:class="outline">
                      <draw:text-box>
                        <text:list>
                          <text:list-item><text:p>Offline first</text:p></text:list-item>
                          <text:list-item><text:p>Fast rendering</text:p></text:list-item>
                        </text:list>
                      </draw:text-box>
                    </draw:frame>
                    <draw:frame>
                      <table:table>
                        <table:table-row>
                          <table:table-cell><text:p>Q1</text:p></table:table-cell>
                          <table:table-cell><text:p>100</text:p></table:table-cell>
                        </table:table-row>
                      </table:table>
                    </draw:frame>
                    <presentation:notes>
                      <draw:frame>
                        <draw:text-box>
                          <text:p>Emphasize privacy.<text:page-number>1</text:page-number></text:p>
                        </draw:text-box>
                      </draw:frame>
                    </presentation:notes>
                  </draw:page>
                  <draw:page draw:name="Slide 2">
                    <draw:frame><draw:text-box><text:p>Summary</text:p></draw:text-box></draw:frame>
                  </draw:page>
                </office:presentation>
              </office:body>
            </office:document-content>
        """.trimIndent()

        val result = OdpParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to contentXml))))
        assertFalse(result.truncated)
        assertEquals(2, result.slides.size)

        val slide1 = result.slides[0]
        assertEquals(1, slide1.slideNumber)
        assertTrue(slide1.groups[0].isTitle)
        assertEquals("Launch வணக்கம்", slide1.groups[0].text)
        assertEquals("• Offline first\n• Fast rendering", slide1.groups[1].text)
        assertEquals("Q1 | 100", slide1.groups[2].text)
        assertEquals("Emphasize privacy.", slide1.notes)

        assertEquals(2, result.slides[1].slideNumber)
        assertEquals("Summary", result.slides[1].groups[0].text)
        assertNull(result.slides[1].notes)
    }

    @Test
    fun detectsEncryptedOdpManifest() {
        val manifest = """
            <?xml version="1.0" encoding="UTF-8"?>
            <manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0">
              <manifest:file-entry manifest:full-path="content.xml">
                <manifest:encryption-data manifest:checksum="abc"/>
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
            OdpParser.parse(ByteArrayInputStream(bytes))
            fail("Expected password-protected IOException")
        } catch (expected: IOException) {
            assertEquals("This ODP file is password-protected.", expected.message)
        }
    }

    @Test
    fun blocksXxeDoctypeAndEntityPayloads() {
        val malicious = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body><office:presentation><draw:page><text:p>&xxe;</text:p></draw:page></office:presentation></office:body>
            </office:document-content>
        """.trimIndent()
        try {
            OdpParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to malicious))))
            fail("Expected IOException rejecting XXE")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }

    @Test
    fun rejectsMissingContentXmlAndCorruptZip() {
        try {
            OdpParser.parse(ByteArrayInputStream(buildZip(mapOf("mimetype" to "odp"))))
            fail("Expected IOException for missing content.xml")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        try {
            OdpParser.parse(ByteArrayInputStream("corrupt".toByteArray(StandardCharsets.UTF_8)))
            fail("Expected IOException for corrupt archive")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("corrupted"))
        }
    }

    @Test
    fun throwsOnPresentationWithNoSlides() {
        val empty = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0">
              <office:body><office:presentation/></office:body>
            </office:document-content>
        """.trimIndent()
        try {
            OdpParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to empty))))
            fail("Expected IOException for empty presentation")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("no slides"))
        }
    }

    @Test
    fun enforcesMaxSlidesCap() {
        val pages = (1..5).joinToString("") { idx ->
            """<draw:page><draw:frame><draw:text-box><text:p>Slide $idx</text:p></draw:text-box></draw:frame></draw:page>"""
        }
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <office:document-content
                xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
                xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
              <office:body><office:presentation>$pages</office:presentation></office:body>
            </office:document-content>
        """.trimIndent()

        val result = OdpParser.parse(ByteArrayInputStream(buildZip(mapOf("content.xml" to xml))), maxSlides = 2)
        assertTrue(result.truncated)
        assertEquals(2, result.slides.size)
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
