package com.filevista.app.engine.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

class RtfParserTest {

    @Test
    fun acceptsBomAndLeadingWhitespaceAndRejectsNonRtf() {
        val bomPrefixed = "\uFEFF  \n{\\rtf1\\ansi Hello World\\par}"
        val doc = RtfParser.parse(ByteArrayInputStream(bomPrefixed.toByteArray(StandardCharsets.UTF_8)))
        assertFalse(doc.truncated)
        assertEquals(1, doc.blocks.size)
        assertEquals("Hello World", doc.blocks[0].text)

        try {
            RtfParser.parse("Plain text without RTF header".toByteArray(StandardCharsets.UTF_8))
            fail("Expected IOException for non-RTF input")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted RTF file.", expected.message)
        }
    }

    @Test
    fun skipsNonContentDestinationGroups() {
        val rtf = """
            {\rtf1\ansi
              {\fonttbl{\f0 Arial;}}
              {\colortbl;\red0\green0\blue0;}
              {\stylesheet{\s0 Normal;}}
              {\info{\title Hidden Title}}
              {\*\generator FakeGen 1.0}
              {\pict deadbeef}
              {\header Header text}
              {\footer Footer text}
              {\field{\*\fldinst HYPERLINK "https://example.com"}{\fldrslt Visible Link}}
              \par Body line
            }
        """.trimIndent()

        val doc = RtfParser.parse(rtf.toByteArray(StandardCharsets.ISO_8859_1))
        val joined = doc.blocks.joinToString("\n") { it.text }
        assertTrue(joined.contains("Visible Link"))
        assertTrue(joined.contains("Body line"))
        assertFalse(joined.contains("Arial"))
        assertFalse(joined.contains("Hidden Title"))
        assertFalse(joined.contains("FakeGen"))
        assertFalse(joined.contains("deadbeef"))
        assertFalse(joined.contains("Header text"))
        assertFalse(joined.contains("Footer text"))
        assertFalse(joined.contains("HYPERLINK"))
    }

    @Test
    fun decodesUnicodeEscapesRespectingUcSkipCount() {
        val rtf = """{\rtf1\ansi\uc2 \u2997??\u-32768??\uc1 \u233? done\\\{ok\}}"""
        val doc = RtfParser.parse(rtf.toByteArray(StandardCharsets.ISO_8859_1))
        val text = doc.blocks.single().text
        assertTrue("Expected Tamil 'வ'", text.contains('\u0BB5'))
        assertTrue("Expected signed negative code unit U+8000", text.contains('\u8000'))
        assertTrue("Expected é", text.contains('é'))
        assertTrue("Expected literal backslash/braces", text.contains("""done\{ok}"""))
    }

    @Test
    fun decodesWindows1252HexEscapesAndTypography() {
        val rtf = """{\rtf1\ansi \'93Quoted\'94 \'97 \'80 100\tab end\line line2}"""
        val doc = RtfParser.parse(rtf.toByteArray(StandardCharsets.ISO_8859_1))
        assertEquals("“Quoted” — € 100\tend\nline2", doc.blocks.single().text)
    }

    @Test
    fun infersHeadingsFromOutlineLevelAndBoldLargeFont() {
        val rtf = """
            {\rtf1\ansi
              {\pard\outlinelevel0 Explicit H1\par}
              {\pard\b\fs40 Big Bold Title\par}
              {\pard\b\fs36 Sub Heading\par}
              {\pard\b0\fs24 Regular body paragraph.\par}
            }
        """.trimIndent()
        val doc = RtfParser.parse(rtf.toByteArray(StandardCharsets.ISO_8859_1))
        assertEquals(4, doc.blocks.size)
        assertEquals(1, doc.blocks[0].headingLevel)
        assertEquals(1, doc.blocks[1].headingLevel)
        assertEquals(2, doc.blocks[2].headingLevel)
        assertNull(doc.blocks[3].headingLevel)
    }

    @Test
    fun formatsListsAndTableRows() {
        val rtf = """
            {\rtf1\ansi
              {\pard\ls1 First item\par}
              {\pard\intbl ColA\cell ColB\cell\row}
            }
        """.trimIndent()
        val doc = RtfParser.parse(rtf.toByteArray(StandardCharsets.ISO_8859_1))
        assertEquals("• First item", doc.blocks[0].text)
        assertEquals("ColA | ColB", doc.blocks[1].text)
    }

    @Test
    fun rejectsExcessivelyNestedGroupsSafely() {
        val deep = "{\\rtf1" + "{".repeat(RtfParser.MAX_GROUP_DEPTH + 10) + "x" +
            "}".repeat(RtfParser.MAX_GROUP_DEPTH + 11)
        try {
            RtfParser.parse(deep.toByteArray(StandardCharsets.ISO_8859_1))
            fail("Expected IOException for excessive brace nesting")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted RTF file.", expected.message)
        }
    }
}
