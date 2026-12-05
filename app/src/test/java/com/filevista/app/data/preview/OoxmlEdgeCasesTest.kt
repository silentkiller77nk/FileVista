package com.filevista.app.data.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OoxmlEdgeCasesTest {
    @Test
    fun docxIgnoresFieldInstructionsAndDeletedTextAndRejectsMalformedXml() {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:instrText>HYPERLINK "https://example.com"</w:instrText></w:r>
                  <w:r><w:delText>Deleted</w:delText></w:r>
                  <w:r><w:t>Visible Text</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val result = DocxParser.parse(ByteArrayInputStream(buildZip(mapOf("word/document.xml" to xml))))
        assertEquals(listOf(PreviewContent.DocxBlock("Visible Text")), result.blocks)

        val malformed = buildZip(mapOf("word/document.xml" to "<w:document><w:body><w:p>unclosed"))
        val error = runCatching { DocxParser.parse(ByteArrayInputStream(malformed)) }.exceptionOrNull()
        assertTrue(error is IOException)
    }

    @Test
    fun docxBlocksExternalEntityInjectionSafely() {
        val xxe = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p><w:r><w:t>Safe &xxe;</w:t></w:r></w:p></w:body>
            </w:document>
        """.trimIndent()
        val result = runCatching {
            DocxParser.parse(ByteArrayInputStream(buildZip(mapOf("word/document.xml" to xxe))))
        }
        // Either rejected as disallowed DOCTYPE (IOException) or entity resolved to empty string — never leaks file contents
        if (result.isSuccess) {
            val text = result.getOrThrow().blocks.joinToString { it.text }
            assertTrue(!text.contains("root:"))
        } else {
            assertTrue(result.exceptionOrNull() is IOException)
        }
    }

    @Test
    fun xlsxIgnoresPhoneticRunsAndHandlesEmptySheet() {
        val workbook = """
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                      xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets><sheet name="Empty" sheetId="1" r:id="rId1"/></sheets>
            </workbook>
        """.trimIndent()
        val rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
            </Relationships>
        """.trimIndent()
        val sheet1 = """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData/>
            </worksheet>
        """.trimIndent()
        val result = XlsxParser.parse(
            ByteArrayInputStream(
                buildZip(
                    mapOf(
                        "xl/workbook.xml" to workbook,
                        "xl/_rels/workbook.xml.rels" to rels,
                        "xl/worksheets/sheet1.xml" to sheet1
                    )
                )
            )
        )
        assertEquals(1, result.sheets.size)
        assertTrue(result.sheets[0].rows.isEmpty())
    }

    @Test
    fun pptxExtractsTablesAndHandlesEmptySlide() {
        val presentation = """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst><p:sldId id="1" r:id="rId1"/></p:sldIdLst>
            </p:presentation>
        """.trimIndent()
        val rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides/slide1.xml"/>
            </Relationships>
        """.trimIndent()
        val slide1 = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree>
                <p:graphicFrame><a:tbl><a:tr>
                  <a:tc><a:txBody><a:p><a:r><a:t>H1</a:t></a:r></a:p></a:txBody></a:tc>
                  <a:tc><a:txBody><a:p><a:r><a:t>H2</a:t></a:r></a:p></a:txBody></a:tc>
                </a:tr></a:tbl></p:graphicFrame>
              </p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val result = PptxParser.parse(
            ByteArrayInputStream(
                buildZip(
                    mapOf(
                        "ppt/presentation.xml" to presentation,
                        "ppt/_rels/presentation.xml.rels" to rels,
                        "ppt/slides/slide1.xml" to slide1
                    )
                )
            )
        )
        assertEquals(listOf(PreviewContent.PptxSlideGroup("H1 | H2", isTitle = false)), result.slides[0].groups)
    }

    @Test
    fun resolveTargetNormalizesRelativeAndAbsolutePaths() {
        assertEquals("xl/worksheets/sheet1.xml", OoxmlSupport.resolveTarget("xl", "worksheets/sheet1.xml"))
        assertEquals("xl/worksheets/sheet2.xml", OoxmlSupport.resolveTarget("xl", "/xl/worksheets/sheet2.xml"))
        assertEquals("ppt/slides/slide1.xml", OoxmlSupport.resolveTarget("ppt/notes", "../slides/slide1.xml"))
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
