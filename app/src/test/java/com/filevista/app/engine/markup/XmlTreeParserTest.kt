package com.filevista.app.engine.markup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XmlTreeParserTest {

    @Test
    fun parsesNestedXmlWithAttributesUnicodeAndExactOneBasedXPaths() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <manifest package="com.filevista.app">
              <application label="தமிழ்">
                <activity name=".MainActivity">Home</activity>
                <activity name=".ViewerActivity">Preview</activity>
              </application>
            </manifest>
        """.trimIndent()

        val result = XmlTreeParser.parse(xml)
        assertNull(result.errorMessage)
        assertFalse(result.truncated)
        assertEquals(4, result.totalNodes)

        val manifest = result.roots.single()
        assertEquals("/manifest", manifest.xpath)
        assertEquals("com.filevista.app", manifest.attributes.single { it.name == "package" }.value)

        val app = manifest.children.single()
        assertEquals("/manifest/application", app.xpath)
        assertEquals("தமிழ்", app.attributes.single { it.name == "label" }.value)

        assertEquals(2, app.children.size)
        assertEquals("/manifest/application/activity[1]", app.children[0].xpath)
        assertEquals("Home", app.children[0].textPreview)
        assertEquals("/manifest/application/activity[2]", app.children[1].xpath)
        assertEquals("Preview", app.children[1].textPreview)
    }

    @Test
    fun rejectsDoctypeAndEntityDeclarationsSafely() {
        val xxe = """
            <!DOCTYPE foo [
              <!ENTITY xxe SYSTEM "file:///etc/passwd">
            ]>
            <root>&xxe;</root>
        """.trimIndent()
        val xxeResult = XmlTreeParser.parse(xxe)
        assertNotNull(xxeResult.errorMessage)
        assertTrue(xxeResult.errorMessage!!.contains("DOCTYPE", ignoreCase = true))
        assertTrue(xxeResult.roots.isEmpty())

        val billionLaughs = """
            <!DOCTYPE lolz [
              <!ENTITY lol "lol">
              <!ENTITY lol2 "&lol;&lol;&lol;">
            ]>
            <lolz>&lol2;</lolz>
        """.trimIndent()
        val bombResult = XmlTreeParser.parse(billionLaughs)
        assertNotNull(bombResult.errorMessage)
        assertTrue(bombResult.roots.isEmpty())
    }

    @Test
    fun flattenVisibleAndCollectAllExpandableIdsWorkAccurately() {
        val xml = """
            <root>
              <branch>
                <leaf>A</leaf>
              </branch>
              <single>B</single>
            </root>
        """.trimIndent()
        val result = XmlTreeParser.parse(xml)
        assertNull(result.errorMessage)

        val expandable = XmlTreeParser.collectAllExpandableIds(result.roots)
        assertEquals(setOf("/root", "/root/branch"), expandable)

        val collapsed = XmlTreeParser.flattenVisible(result.roots, emptySet())
        assertEquals(listOf("/root"), collapsed.map { it.node.xpath })
        assertTrue(collapsed.single().hasChildren)
        assertFalse(collapsed.single().isExpanded)

        val rootExpanded = XmlTreeParser.flattenVisible(result.roots, setOf("/root"))
        assertEquals(listOf("/root", "/root/branch", "/root/single"), rootExpanded.map { it.node.xpath })

        val allExpanded = XmlTreeParser.flattenVisible(result.roots, expandable)
        assertEquals(
            listOf("/root", "/root/branch", "/root/branch/leaf", "/root/single"),
            allExpanded.map { it.node.xpath }
        )
    }

    @Test
    fun enforcesMaxDepthGuardWithoutStackOverflow() {
        val depth = XmlTreeParser.MAX_DEPTH + 10
        val xml = (0 until depth).joinToString("") { "<n>" } +
            "deep" +
            (0 until depth).joinToString("") { "</n>" }

        val result = XmlTreeParser.parse(xml)
        assertTrue(result.truncated)
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("depth", ignoreCase = true))
        assertTrue(result.totalNodes <= XmlTreeParser.MAX_DEPTH)
    }

    @Test
    fun enforcesMaxNodesCapGracefully() {
        val sb = StringBuilder("<root>")
        for (i in 0 until XmlTreeParser.MAX_NODES + 200) {
            sb.append("<i/>")
        }
        sb.append("</root>")

        val result = XmlTreeParser.parse(sb.toString())
        assertTrue(result.truncated)
        assertEquals(XmlTreeParser.MAX_NODES, result.totalNodes)
        assertTrue(result.roots.isNotEmpty())
    }

    @Test
    fun malformedAndUnclosedXmlReturnsStructuredErrorWithoutThrowing() {
        val unclosed = XmlTreeParser.parse("<root><child>text</root>")
        assertNotNull(unclosed.errorMessage)

        val truncated = XmlTreeParser.parse("<root><open")
        assertNotNull(truncated.errorMessage)
    }

    @Test
    fun blankXmlReturnsCleanErrorMessage() {
        val result = XmlTreeParser.parse("   \n\t  ")
        assertNotNull(result.errorMessage)
        assertTrue(result.roots.isEmpty())
        assertEquals(0, result.totalNodes)
    }
}
