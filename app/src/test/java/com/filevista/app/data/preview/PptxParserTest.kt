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

class PptxParserTest {
    @Test
    fun parsesSlidesInPresentationOrderWithTitleAndBodyGrouping() {
        val presentation = """
            <?xml version="1.0" encoding="UTF-8"?>
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst>
                <p:sldId id="256" r:id="rId2"/>
                <p:sldId id="257" r:id="rId1"/>
              </p:sldIdLst>
            </p:presentation>
        """.trimIndent()
        val rels = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides/slide2.xml"/>
              <Relationship Id="rId2" Target="slides/slide1.xml"/>
            </Relationships>
        """.trimIndent()
        val slide1 = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree>
                <p:sp>
                  <p:nvSpPr><p:nvPr><p:ph type="ctrTitle"/></p:nvPr></p:nvSpPr>
                  <p:txBody><a:p><a:r><a:t>வணக்கம் Slide 1</a:t></a:r></a:p></p:txBody>
                </p:sp>
                <p:sp>
                  <p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr>
                  <p:txBody>
                    <a:p><a:r><a:t>Point A</a:t><a:br/><a:t>Point B</a:t></a:r></a:p>
                  </p:txBody>
                </p:sp>
              </p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val slide2 = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree>
                <p:sp>
                  <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                  <p:txBody><a:p><a:r><a:t>Second Slide</a:t></a:r></a:p></p:txBody>
                </p:sp>
              </p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "ppt/presentation.xml" to presentation,
                "ppt/_rels/presentation.xml.rels" to rels,
                "ppt/slides/slide1.xml" to slide1,
                "ppt/slides/slide2.xml" to slide2
            )
        )

        val result = PptxParser.parse(ByteArrayInputStream(bytes))

        assertFalse(result.truncated)
        assertEquals(2, result.slides.size)
        assertEquals(1, result.slides[0].slideNumber)
        assertEquals(
            listOf(
                PreviewContent.PptxSlideGroup("வணக்கம் Slide 1", isTitle = true),
                PreviewContent.PptxSlideGroup("Point A\nPoint B", isTitle = false)
            ),
            result.slides[0].groups
        )
        assertEquals(2, result.slides[1].slideNumber)
        assertEquals(
            listOf(PreviewContent.PptxSlideGroup("Second Slide", isTitle = true)),
            result.slides[1].groups
        )
    }

    @Test
    fun enforcesMaxSlidesLimit() {
        val presentation = """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst>
                <p:sldId id="1" r:id="rId1"/>
                <p:sldId id="2" r:id="rId2"/>
                <p:sldId id="3" r:id="rId3"/>
              </p:sldIdLst>
            </p:presentation>
        """.trimIndent()
        val rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides/slide1.xml"/>
              <Relationship Id="rId2" Target="slides/slide2.xml"/>
              <Relationship Id="rId3" Target="slides/slide3.xml"/>
            </Relationships>
        """.trimIndent()
        val slide = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "ppt/presentation.xml" to presentation,
                "ppt/_rels/presentation.xml.rels" to rels,
                "ppt/slides/slide1.xml" to slide,
                "ppt/slides/slide2.xml" to slide,
                "ppt/slides/slide3.xml" to slide
            )
        )

        val result = PptxParser.parse(ByteArrayInputStream(bytes), maxSlides = 2)
        assertTrue(result.truncated)
        assertEquals(2, result.slides.size)
    }

    @Test
    fun extractsSpeakerNotesViaSlideRelsAndSkipsSlideNumberPlaceholders() {
        val presentation = """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst>
                <p:sldId id="1" r:id="rId1"/>
                <p:sldId id="2" r:id="rId2"/>
              </p:sldIdLst>
            </p:presentation>
        """.trimIndent()
        val presRels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides/slide1.xml"/>
              <Relationship Id="rId2" Target="slides/slide2.xml"/>
            </Relationships>
        """.trimIndent()
        val slide = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Slide Content</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val slide1Rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdNote" Target="../notesSlides/notesSlide1.xml"/>
            </Relationships>
        """.trimIndent()
        val notesSlide1 = """
            <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                     xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree>
                <p:sp>
                  <p:nvSpPr><p:nvPr><p:ph type="body"/></p:nvPr></p:nvSpPr>
                  <p:txBody>
                    <a:p><a:r><a:t>Mention offline privacy first.</a:t></a:r></a:p>
                    <a:p><a:r><a:t>வணக்கம் demo cue.</a:t></a:r></a:p>
                  </p:txBody>
                </p:sp>
                <p:sp>
                  <p:nvSpPr><p:nvPr><p:ph type="sldNum"/></p:nvPr></p:nvSpPr>
                  <p:txBody><a:p><a:r><a:t>1</a:t></a:r></a:p></p:txBody>
                </p:sp>
              </p:spTree></p:cSld>
            </p:notes>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "ppt/presentation.xml" to presentation,
                "ppt/_rels/presentation.xml.rels" to presRels,
                "ppt/slides/slide1.xml" to slide,
                "ppt/slides/slide2.xml" to slide,
                "ppt/slides/_rels/slide1.xml.rels" to slide1Rels,
                "ppt/notesSlides/notesSlide1.xml" to notesSlide1
            )
        )

        val result = PptxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(2, result.slides.size)
        assertEquals("Mention offline privacy first.\nவணக்கம் demo cue.", result.slides[0].notes)
        assertEquals(null, result.slides[1].notes)
    }

    @Test(expected = IOException::class)
    fun rejectsEmptyInput() {
        PptxParser.parse(ByteArrayInputStream(ByteArray(0)))
    }

    @Test
    fun detectsEncryptedPptx() {
        val oleHeader = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
        )
        val error = runCatching { PptxParser.parse(ByteArrayInputStream(oleHeader)) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertTrue(error?.message?.contains("encrypted", ignoreCase = true) == true)
    }

    @Test
    fun rejectsSlideRelsPathTraversalOutsidePptDirectory() {
        val presentation = """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst>
                <p:sldId id="1" r:id="rId1"/>
                <p:sldId id="2" r:id="rId2"/>
              </p:sldIdLst>
            </p:presentation>
        """.trimIndent()
        val presRels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides/slide1.xml"/>
              <Relationship Id="rId2" Target="slides/slide2.xml"/>
            </Relationships>
        """.trimIndent()
        val slide = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Safe Slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val traversalSlide1Rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdNote" Target="../../META-INF/secret.xml"/>
            </Relationships>
        """.trimIndent()
        val traversalSlide2Rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdNote" Target="../secret.xml"/>
            </Relationships>
        """.trimIndent()
        val secretNotesXml = """
            <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                     xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody>
                <a:p><a:r><a:t>LEAKED SECRET</a:t></a:r></a:p>
              </p:txBody></p:sp></p:spTree></p:cSld>
            </p:notes>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "ppt/presentation.xml" to presentation,
                "ppt/_rels/presentation.xml.rels" to presRels,
                "ppt/slides/slide1.xml" to slide,
                "ppt/slides/slide2.xml" to slide,
                "ppt/slides/_rels/slide1.xml.rels" to traversalSlide1Rels,
                "ppt/slides/_rels/slide2.xml.rels" to traversalSlide2Rels,
                "META-INF/secret.xml" to secretNotesXml,
                "ppt/secret.xml" to secretNotesXml,
                "ppt/notesSlides/notesSlide1.xml" to secretNotesXml
            )
        )

        val result = PptxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(2, result.slides.size)
        assertEquals(null, result.slides[0].notes)
        assertEquals(null, result.slides[1].notes)
        assertEquals(null, PptxParser.resolveSafePptTarget("ppt/slides", "../../META-INF/secret.xml"))
        assertEquals(null, PptxParser.resolveSafePptTarget("ppt/slides", "../../ppt/notesSlides/notesSlide1.xml"))
        assertEquals(null, PptxParser.resolveSafePptTarget("ppt/slides", "/../ppt/notesSlides/notesSlide1.xml"))
    }

    @Test
    fun normalizesWindowsBackslashesInValidSlideNotesTarget() {
        val presentation = """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <p:sldIdLst>
                <p:sldId id="1" r:id="rId1"/>
              </p:sldIdLst>
            </p:presentation>
        """.trimIndent()
        val presRels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Target="slides\\slide1.xml"/>
            </Relationships>
        """.trimIndent()
        val slide = """
            <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                   xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>Backslash Slide</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>
            </p:sld>
        """.trimIndent()
        val slide1Rels = """
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rIdNote" Target="..\\notesSlides\\notesSlide1.xml"/>
            </Relationships>
        """.trimIndent()
        val notesSlide1 = """
            <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                     xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
              <p:cSld><p:spTree><p:sp><p:txBody>
                <a:p><a:r><a:t>Backslash note resolved.</a:t></a:r></a:p>
              </p:txBody></p:sp></p:spTree></p:cSld>
            </p:notes>
        """.trimIndent()

        val bytes = buildZip(
            mapOf(
                "ppt/presentation.xml" to presentation,
                "ppt/_rels/presentation.xml.rels" to presRels,
                "ppt/slides/slide1.xml" to slide,
                "ppt/slides/_rels/slide1.xml.rels" to slide1Rels,
                "ppt/notesSlides/notesSlide1.xml" to notesSlide1
            )
        )

        val result = PptxParser.parse(ByteArrayInputStream(bytes))
        assertEquals(1, result.slides.size)
        assertEquals("Backslash note resolved.", result.slides[0].notes)
        assertEquals(
            "ppt/notesSlides/notesSlide1.xml",
            PptxParser.resolveSafePptTarget("ppt/slides", "..\\notesSlides\\notesSlide1.xml")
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
