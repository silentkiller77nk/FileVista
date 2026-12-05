package com.filevista.app.data.preview

import org.xml.sax.Attributes
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.io.StringReader
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

internal object OoxmlSupport {
    private val OLE2_MAGIC = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
    )

    const val DEFAULT_MAX_ENTRY_BYTES = 8 * 1024 * 1024
    const val DEFAULT_MAX_TOTAL_BYTES = 32 * 1024 * 1024
    const val DEFAULT_MAX_ENTRIES = 500

    fun readZipEntries(
        input: InputStream,
        entryFilter: (String) -> Boolean,
        maxEntryBytes: Int = DEFAULT_MAX_ENTRY_BYTES,
        maxTotalBytes: Int = DEFAULT_MAX_TOTAL_BYTES,
        maxEntries: Int = DEFAULT_MAX_ENTRIES
    ): Map<String, ByteArray> {
        val pushback = PushbackInputStream(input, 8)
        val header = ByteArray(8)
        val readCount = readFullyUpTo(pushback, header)
        if (readCount == 0) {
            throw IOException("This file is empty.")
        }
        if (readCount >= OLE2_MAGIC.size && header.copyOf(OLE2_MAGIC.size).contentEquals(OLE2_MAGIC)) {
            throw IOException("This document is encrypted or password-protected and cannot be previewed.")
        }
        if (readCount < 2 || header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
            throw IOException("This file is corrupted or not a valid Office Open XML document.")
        }
        pushback.unread(header, 0, readCount)

        val entries = linkedMapOf<String, ByteArray>()
        var totalBytes = 0
        var seenEntries = 0

        try {
            ZipInputStream(pushback).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    seenEntries++
                    if (seenEntries > maxEntries) {
                        throw IOException("This document contains too many entries to preview safely.")
                    }
                    val normalizedName = entry.name.trimStart('/')
                    if (!entry.isDirectory && entryFilter(normalizedName)) {
                        val bounded = BoundedInputReader.read(zip, maxEntryBytes)
                        if (bounded.truncated) {
                            throw IOException("A section of this document exceeds the safe preview size limit.")
                        }
                        totalBytes += bounded.bytes.size
                        if (totalBytes > maxTotalBytes) {
                            throw IOException("This document exceeds the safe preview memory limit.")
                        }
                        entries[normalizedName] = bounded.bytes
                    }
                    zip.closeEntry()
                }
            }
        } catch (error: ZipException) {
            throw IOException("This document is corrupted or has an invalid archive structure.", error)
        }
        return entries
    }

    fun parseXml(bytes: ByteArray, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            trySetFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            trySetFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            trySetFeature("http://xml.org/sax/features/external-general-entities", false)
            trySetFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        try {
            val parser = factory.newSAXParser()
            val reader = parser.xmlReader
            reader.entityResolver = EntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.contentHandler = handler
            reader.parse(InputSource(ByteArrayInputStream(bytes)))
        } catch (error: SAXException) {
            throw IOException("This document contains malformed XML and cannot be previewed.", error)
        }
    }

    fun parseRelationships(bytes: ByteArray): Map<String, String> {
        val rels = linkedMapOf<String, String>()
        parseXml(bytes, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                val name = localName?.takeIf { it.isNotEmpty() }
                    ?: qName?.substringAfter(':')
                    ?: return
                if (name == "Relationship") {
                    val id = attributes.getValue("Id")
                    val target = attributes.getValue("Target")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        rels[id] = target
                    }
                }
            }
        })
        return rels
    }

    fun resolveTarget(baseDir: String, target: String): String {
        val trimmed = target.trimStart('/')
        if (target.startsWith("/")) return trimmed
        val combined = if (baseDir.isEmpty()) trimmed else "${baseDir.trimEnd('/')}/$trimmed"
        val parts = mutableListOf<String>()
        combined.split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    private fun readFullyUpTo(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun SAXParserFactory.trySetFeature(name: String, value: Boolean) {
        try {
            setFeature(name, value)
        } catch (_: Exception) {
            // Some Android XML parsers do not support every Xerces feature URI.
        }
    }
}
