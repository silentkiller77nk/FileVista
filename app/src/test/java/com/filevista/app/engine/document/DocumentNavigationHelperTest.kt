package com.filevista.app.engine.document

import com.filevista.app.data.preview.PreviewContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentNavigationHelperTest {

    @Test
    fun extractOutlineCollectsOnlyNonBlankHeadingsWithAccurateIndices() {
        val doc = PreviewContent.Docx(
            blocks = listOf(
                PreviewContent.DocxBlock("Intro", headingLevel = 1),
                PreviewContent.DocxBlock("Body paragraph", headingLevel = null),
                PreviewContent.DocxBlock("   ", headingLevel = 2),
                PreviewContent.DocxBlock("Details", headingLevel = 3),
                PreviewContent.DocxBlock("Clamped", headingLevel = 9)
            )
        )

        val outline = DocumentNavigationHelper.extractOutline(doc)
        assertEquals(3, outline.size)
        assertEquals(DocumentOutlineItem(0, "Intro", 1, 0), outline[0])
        assertEquals(DocumentOutlineItem(1, "Details", 3, 3), outline[1])
        assertEquals(DocumentOutlineItem(2, "Clamped", 6, 4), outline[2])
    }

    @Test
    fun extractMarkdownOutlineIgnoresCodeFences() {
        val markdown = """
            # Main Title
            Some intro text
            ```bash
            # Not a heading inside backtick fence
            echo hi
            ```
            ## Second Section ##
            ~~~python
            ### Also not a heading
            ~~~
            ###### Deep Heading
        """.trimIndent()

        val outline = DocumentNavigationHelper.extractMarkdownOutline(markdown)
        assertEquals(3, outline.size)
        assertEquals("Main Title", outline[0].title)
        assertEquals(1, outline[0].level)
        assertEquals(0, outline[0].blockIndex)
        assertEquals("Second Section", outline[1].title)
        assertEquals(2, outline[1].level)
        assertEquals(6, outline[1].blockIndex)
        assertEquals("Deep Heading", outline[2].title)
        assertEquals(6, outline[2].level)
        assertEquals(10, outline[2].blockIndex)
    }

    @Test
    fun searchDocumentFindsCaseInsensitiveMatchesAndBuildsSnippets() {
        val blocks = listOf(
            PreviewContent.DocxBlock("FileVista is fast and offline. Offline means private."),
            PreviewContent.DocxBlock("No match here."),
            PreviewContent.DocxBlock("prefix ".repeat(10) + "OFFLINE" + " suffix".repeat(10))
        )

        val matches = DocumentNavigationHelper.searchDocument(blocks, "offline")
        assertEquals(3, matches.size)
        assertEquals(0, matches[0].blockIndex)
        assertEquals(22, matches[0].startOffset)
        assertEquals(29, matches[0].endOffset)
        assertEquals(0, matches[1].blockIndex)
        assertEquals(31, matches[1].startOffset)
        assertEquals(2, matches[2].blockIndex)
        assertTrue(matches[2].snippet.startsWith("…"))
        assertTrue(matches[2].snippet.endsWith("…"))
    }

    @Test
    fun searchPlainTextEnforcesMaxMatchesCap() {
        val lines = List(10) { "alpha beta alpha" }
        val matches = DocumentNavigationHelper.searchPlainText(lines, "alpha", maxMatches = 5)
        assertEquals(5, matches.size)
        assertEquals(0, matches[0].blockIndex)
        assertEquals(2, matches[4].blockIndex)
    }

    @Test
    fun searchReturnsEmptyForBlankQueryOrNonPositiveCap() {
        val blocks = listOf(PreviewContent.DocxBlock("Hello world"))
        assertTrue(DocumentNavigationHelper.searchDocument(blocks, "").isEmpty())
        assertTrue(DocumentNavigationHelper.searchDocument(blocks, "   ").isEmpty())
        assertTrue(DocumentNavigationHelper.searchDocument(blocks, "hello", maxMatches = 0).isEmpty())
        assertTrue(DocumentNavigationHelper.searchPlainText(listOf("hello"), "hello", maxMatches = -1).isEmpty())
    }
}
