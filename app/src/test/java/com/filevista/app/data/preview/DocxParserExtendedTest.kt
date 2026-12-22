package com.filevista.app.data.preview

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxParserExtendedTest {

    @Test
    fun extractsListItemsNoBreakHyphensAlternateContentAndHeadersFootersFootnotes() {
        val documentXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006">
              <w:body>
                <w:p>
                  <w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr>
                  <w:r><w:t>Read</w:t><w:noBreakHyphen/><w:t>only bullet</w:t></w:r>
                </w:p>
                <w:p>
                  <mc:AlternateContent>
                    <mc:Choice Requires="w14"><w:r><w:t>Modern Choice</w:t></w:r></mc:Choice>
                    <mc:Fallback><w:r><w:t>Legacy Fallback</w:t></w:r></mc:Fallback>
                  </mc:AlternateContent>
                </w:p>
                <w:p>
                  <w:del><w:r><w:t>Removed Text</w:t></w:r></w:del>
                  <w:r><w:t>Final Text</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val headerXml = """
            <w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:p><w:r><w:t>Header Title</w:t></w:r></w:p>
            </w:hdr>
        """.trimIndent()
        val footnotesXml = """
            <w:footnotes xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:footnote w:id="1"><w:p><w:r><w:t>Footnote 1</w:t></w:r></w:p></w:footnote>
            </w:footnotes>
        """.trimIndent()
        val footerXml = """
            <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:p><w:r><w:t>Footer Note</w:t></w:r></w:p>
            </w:ftr>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "word/document.xml" to documentXml,
                "word/header1.xml" to headerXml,
                "word/footnotes.xml" to footnotesXml,
                "word/footer1.xml" to footerXml
            )
        )

        val result = DocxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(
            listOf(
                PreviewContent.DocxBlock("• Read-only bullet"),
                PreviewContent.DocxBlock("Modern Choice"),
                PreviewContent.DocxBlock("Final Text"),
                PreviewContent.DocxBlock("Header Title"),
                PreviewContent.DocxBlock("Footnote 1"),
                PreviewContent.DocxBlock("Footer Note")
            ),
            result.blocks
        )
    }

    @Test
    fun handlesNestedTablesWithoutCorruptingOuterCellState() {
        val documentXml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:tbl>
                  <w:tr>
                    <w:tc>
                      <w:p><w:r><w:t>Outer A</w:t></w:r></w:p>
                      <w:tbl>
                        <w:tr>
                          <w:tc><w:p><w:r><w:t>Inner 1</w:t></w:r></w:p></w:tc>
                          <w:tc><w:p><w:r><w:t>Inner 2</w:t></w:r></w:p></w:tc>
                        </w:tr>
                      </w:tbl>
                    </w:tc>
                    <w:tc><w:p><w:r><w:t>Outer B</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val result = DocxParser.parse(ByteArrayInputStream(buildZip(mapOf("word/document.xml" to documentXml))))
        assertEquals(
            listOf(PreviewContent.DocxBlock("Outer A\nInner 1 | Inner 2 | Outer B")),
            result.blocks
        )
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
