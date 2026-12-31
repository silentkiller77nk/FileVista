package com.filevista.app.engine.nativecore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class NativeCoreBridgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun jvmFallbackReportsUnavailableWithoutCrashing() {
        assertFalse(NativeCoreBridge.isAvailable)
        assertEquals("unavailable", NativeCoreBridge.engineVersion())
        assertNull(NativeCoreBridge.parseSpreadsheet("missing.xlsx"))
        assertNull(NativeCoreBridge.parseDocx("missing.docx"))
        assertNull(NativeCoreBridge.parsePptx("missing.pptx"))
        assertNull(NativeCoreBridge.readTextWindow("missing.log"))
        assertNull(NativeCoreBridge.searchTextFile("missing.log", "ERROR"))
    }

    @Test
    fun decodeSpreadsheetParsesSheetsRowsAndTamilStrings() {
        val json = """
            {
              "ok": true,
              "sheets": [
                {
                  "name": "விற்பனை",
                  "totalRows": 2,
                  "totalCols": 2,
                  "rows": [
                    ["Item", "Amount"],
                    ["Plan \"Pro\"", "1490"]
                  ],
                  "truncated": false
                }
              ],
              "sheetsTruncated": false,
              "error": null
            }
        """.trimIndent()
        val parsed = NativeCoreBridge.decodeSpreadsheet(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.sheets.size)
        assertEquals("விற்பனை", parsed.sheets[0].name)
        assertEquals(listOf("Plan \"Pro\"", "1490"), parsed.sheets[0].rows[1])
        assertFalse(parsed.sheetsTruncated)
    }

    @Test
    fun decodeDocxParsesHeadingsAndParagraphs() {
        val json = """
            {
              "ok": true,
              "blocks": [
                {"text": "Executive Summary", "headingLevel": 1},
                {"text": "Line 1\nLine 2 · தமிழ்", "headingLevel": null}
              ],
              "truncated": true,
              "error": null
            }
        """.trimIndent()
        val parsed = NativeCoreBridge.decodeDocx(json)
        assertNotNull(parsed)
        assertTrue(parsed!!.truncated)
        assertEquals(2, parsed.blocks.size)
        assertEquals(1, parsed.blocks[0].headingLevel)
        assertEquals("Line 1\nLine 2 · தமிழ்", parsed.blocks[1].text)
    }

    @Test
    fun decodePptxParsesSlidesGroupsAndSpeakerNotes() {
        val json = """
            {
              "ok": true,
              "slides": [
                {
                  "slideNumber": 1,
                  "groups": [
                    {"text": "Q4 Review", "isTitle": true},
                    {"text": "Offline engine", "isTitle": false}
                  ],
                  "notes": "Mention Rust speed\\benchmark"
                }
              ],
              "truncated": false,
              "error": null
            }
        """.trimIndent()
        val parsed = NativeCoreBridge.decodePptx(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.slides.size)
        assertEquals(1, parsed.slides[0].slideNumber)
        assertTrue(parsed.slides[0].groups[0].isTitle)
        assertEquals("Mention Rust speed\\benchmark", parsed.slides[0].notes)
    }

    @Test
    fun decodeTextWindowAndSearchPreserveEscapedUnicode() {
        val windowJson = """
            {
              "ok": true,
              "text": "hello\n\u0BB5\u0BA3\u0B95\u0BCD\u0B95\u0BAE\u0BCD",
              "totalLines": 1000,
              "returnedLines": 2,
              "startLine": 0,
              "truncated": true,
              "error": null
            }
        """.trimIndent()
        val window = NativeCoreBridge.decodeTextWindow(windowJson)
        assertNotNull(window)
        assertEquals("hello\nவணக்கம்", window!!.text)
        assertEquals(1000, window.totalLines)
        assertTrue(window.truncated)

        val searchJson = """
            {
              "ok": true,
              "totalLines": 500,
              "totalMatches": 1,
              "matches": [
                {"lineNumber": 42, "snippet": "ERROR timeout", "byteOffset": 2048}
              ],
              "truncated": false,
              "error": null
            }
        """.trimIndent()
        val search = NativeCoreBridge.decodeTextSearch(searchJson)
        assertNotNull(search)
        assertEquals(1, search!!.totalMatches)
        assertEquals(42, search.matches[0].lineNumber)
        assertEquals(2048L, search.matches[0].byteOffset)
    }

    @Test
    fun decodersRejectErrorEnvelopesAndMalformedJson() {
        val errorEnvelope = """{"ok":false,"error":"corrupted archive"}"""
        assertNull(NativeCoreBridge.decodeSpreadsheet(errorEnvelope))
        assertNull(NativeCoreBridge.decodeDocx(errorEnvelope))
        assertNull(NativeCoreBridge.decodePptx(errorEnvelope))
        assertNull(NativeCoreBridge.decodeTextWindow(errorEnvelope))
        assertNull(NativeCoreBridge.decodeTextSearch(errorEnvelope))

        assertNull(NativeCoreBridge.decodeSpreadsheet("{not json"))
        assertNull(NativeCoreBridge.decodeDocx("[]"))
        assertNull(NativeCoreBridge.decodePptx(""))
    }

    @Test
    fun fileStagingStreamsCleansUpAndEnforcesMaxBytes() {
        val cacheDir = tempFolder.newFolder("cache")
        var stagedPathInside: java.io.File? = null
        val content = "alpha\nbeta\n".toByteArray(Charsets.UTF_8)

        val result = NativeFileStaging.withStagedStream(
            cacheDir = cacheDir,
            extension = "log",
            maxBytes = 1024L,
            openStream = { ByteArrayInputStream(content) },
            block = { file ->
                stagedPathInside = file
                assertTrue(file.exists())
                file.readText(Charsets.UTF_8)
            }
        )
        assertEquals("alpha\nbeta\n", result)
        assertNotNull(stagedPathInside)
        assertFalse(stagedPathInside!!.exists())

        val rejected = NativeFileStaging.withStagedStream(
            cacheDir = cacheDir,
            extension = "log",
            maxBytes = 4L,
            openStream = { ByteArrayInputStream(content) },
            block = { "should not run" }
        )
        assertNull(rejected)
    }
}
