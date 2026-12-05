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

class DocxParserTest {
    @Test
    fun parsesParagraphsHeadingsLineBreaksAndTablesInOrder() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                  <w:r><w:t>Project Overview</w:t></w:r>
                </w:p>
                <w:p>
                  <w:r><w:t xml:space="preserve">Line one</w:t><w:br/><w:t>Line two</w:t></w:r>
                  <w:hyperlink><w:r><w:t> link</w:t></w:r></w:hyperlink>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>Col A</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>Col B</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val bytes = buildZip(mapOf("word/document.xml" to xml))
        val result = DocxParser.parse(ByteArrayInputStream(bytes))

        assertFalse(result.truncated)
        assertEquals(3, result.blocks.size)
        assertEquals(PreviewContent.DocxBlock("Project Overview", headingLevel = 1), result.blocks[0])
        assertEquals(PreviewContent.DocxBlock("Line one\nLine two link", headingLevel = null), result.blocks[1])
        assertEquals(PreviewContent.DocxBlock("Col A | Col B", headingLevel = null), result.blocks[2])
    }

    @Test
    fun preservesTamilAndUnicodeText() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>வணக்கம் உலகம் — தமிழ் ஆவணம் 📄</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()

        val bytes = buildZip(mapOf("word/document.xml" to xml))
        val result = DocxParser.parse(ByteArrayInputStream(bytes))

        assertEquals(listOf(PreviewContent.DocxBlock("வணக்கம் உலகம் — தமிழ் ஆவணம் 📄")), result.blocks)
    }

    @Test(expected = IOException::class)
    fun rejectsEmptyInput() {
        DocxParser.parse(ByteArrayInputStream(ByteArray(0)))
    }

    @Test(expected = IOException::class)
    fun rejectsMalformedZip() {
        DocxParser.parse(ByteArrayInputStream("not-a-zip".toByteArray()))
    }

    @Test
    fun detectsEncryptedOle2Document() {
        val oleHeader = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
            0, 0, 0, 0
        )
        val error = runCatching { DocxParser.parse(ByteArrayInputStream(oleHeader)) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message?.contains("encrypted", ignoreCase = true) == true)
    }

    @Test
    fun truncatesAtMaxBlocksWithoutCrashing() {
        val paragraphs = (1..30).joinToString("") { "<w:p><w:r><w:t>Para $it</w:t></w:r></w:p>" }
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>$paragraphs</w:body>
            </w:document>
        """.trimIndent()

        val bytes = buildZip(mapOf("word/document.xml" to xml))
        val result = DocxParser.parse(ByteArrayInputStream(bytes), maxBlocks = 10)

        assertTrue(result.truncated)
        assertEquals(10, result.blocks.size)
        assertEquals("Para 1", result.blocks.first().text)
        assertEquals("Para 10", result.blocks.last().text)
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
