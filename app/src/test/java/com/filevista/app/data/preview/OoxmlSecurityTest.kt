package com.filevista.app.data.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory

class OoxmlSecurityTest {

    @Test
    fun rejectsZipBombInSkippedUnmatchedEntry() {
        // Skipped entry "word/media/bomb.bin" is not selected by entryFilter,
        // but must still be bounded against maxEntryBytes / maxTotalBytes.
        val zipBytes = buildZipBytes(
            mapOf(
                "word/document.xml" to "<w:document/>".toByteArray(),
                "word/media/bomb.bin" to ByteArray(64 * 1024) { 'A'.code.toByte() }
            )
        )

        val err = assertThrows(IOException::class.java) {
            OoxmlSupport.readZipEntries(
                input = ByteArrayInputStream(zipBytes),
                entryFilter = { it == "word/document.xml" },
                maxEntryBytes = 8 * 1024,
                maxTotalBytes = 16 * 1024
            )
        }
        assertTrue(err.message?.contains("limit", ignoreCase = true) == true)
    }

    @Test
    fun rejectsHighCompressionRatioZipBomb() {
        // > 128 KB of zeros compresses into a few hundred bytes (~400:1+ ratio)
        val payload = ByteArray(256 * 1024) { 0 }
        val zipBytes = buildZipBytes(mapOf("word/document.xml" to payload))

        val err = assertThrows(IOException::class.java) {
            OoxmlSupport.readZipEntries(
                input = ByteArrayInputStream(zipBytes),
                entryFilter = { true },
                maxEntryBytes = 1024 * 1024,
                maxTotalBytes = 1024 * 1024,
                maxCompressionRatio = 50L
            )
        }
        assertTrue(err.message?.contains("compression ratio", ignoreCase = true) == true)
    }

    @Test
    fun rejectsArchiveExceedingMaxEntryCount() {
        val entries = (1..12).associate { "entry_$it.xml" to "<x/>".toByteArray() }
        val zipBytes = buildZipBytes(entries)

        val err = assertThrows(IOException::class.java) {
            OoxmlSupport.readZipEntries(
                input = ByteArrayInputStream(zipBytes),
                entryFilter = { true },
                maxEntries = 10
            )
        }
        assertTrue(err.message?.contains("too many entries", ignoreCase = true) == true)
    }

    @Test
    fun blocksDoctypeDeclarationsFailClosed() {
        val dtdXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE root [ <!ENTITY xxe "pwn"> ]>
            <root>&xxe;</root>
        """.trimIndent().toByteArray()

        assertThrows(IOException::class.java) {
            OoxmlSupport.parseXml(dtdXml, DefaultHandler())
        }
    }

    @Test
    fun createSecureXmlReaderFailsClosedWhenParserRejectsEntityFeatures() {
        val rejectingFactory = object : SAXParserFactory() {
            override fun newSAXParser(): SAXParser {
                throw AssertionError("Should not construct parser when required features fail")
            }

            override fun setFeature(name: String, value: Boolean) {
                if (name == "http://xml.org/sax/features/external-general-entities") {
                    throw IllegalArgumentException("Unsupported feature")
                }
            }

            override fun getFeature(name: String): Boolean = false
        }

        val err = assertThrows(IOException::class.java) {
            OoxmlSupport.createSecureXmlReader(rejectingFactory)
        }
        assertTrue(err.message?.contains("external entity", ignoreCase = true) == true)
    }

    @Test
    fun streamZipEntriesRejectsTotalBytesAccumulatedAcrossSkippedEntries() {
        val zipBytes = buildZipBytes(
            mapOf(
                "skip1.bin" to ByteArray(5000) { 1 },
                "skip2.bin" to ByteArray(5000) { 2 },
                "word/document.xml" to "<w:document/>".toByteArray()
            )
        )

        val err = assertThrows(IOException::class.java) {
            OoxmlSupport.streamZipEntries(
                input = ByteArrayInputStream(zipBytes),
                entryFilter = { it == "word/document.xml" },
                maxEntryBytes = 6000,
                maxTotalBytes = 8000
            ) { _, _ -> }
        }
        assertEquals("This document exceeds the safe preview memory limit.", err.message)
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
