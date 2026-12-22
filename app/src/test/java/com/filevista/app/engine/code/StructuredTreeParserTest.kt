package com.filevista.app.engine.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuredTreeParserTest {

    @Test
    fun parsesNestedJsonObjectsArraysPrimitivesAndExactJsonPaths() {
        val json = """
            {
              "app": "FileVista",
              "version": 2,
              "offline": true,
              "notes": null,
              "users": [
                { "name": "Alice" }
              ],
              "special key": "value"
            }
        """.trimIndent()

        val result = StructuredTreeParser.parseJson(json)
        assertTrue(result is StructuredParseResult.Success)
        val success = result as StructuredParseResult.Success
        assertFalse(success.truncated)

        val root = success.roots.single()
        assertEquals("$", root.path)
        assertEquals(StructuredNodeType.OBJECT, root.type)
        assertEquals(6, root.childCount)

        val users = root.children.first { it.key == "users" }
        assertEquals("$.users", users.path)
        assertEquals(StructuredNodeType.ARRAY, users.type)

        val user0 = users.children.single()
        assertEquals("$.users[0]", user0.path)
        val userName = user0.children.single()
        assertEquals("$.users[0].name", userName.path)
        assertEquals("\"Alice\"", userName.valuePreview)
        assertEquals(StructuredNodeType.STRING, userName.type)

        val special = root.children.first { it.key == "special key" }
        assertEquals("""$["special key"]""", special.path)
    }

    @Test
    fun parsesNestedYamlMappingsSequencesInlineCommentsAndPaths() {
        val yaml = """
            # Root config
            app: FileVista # offline
            version: 2
            features:
              - name: code_studio
                enabled: true
              - name: tree_view
                enabled: false
            tags: [offline, saf]
        """.trimIndent()

        val result = StructuredTreeParser.parseYaml(yaml)
        assertTrue(result is StructuredParseResult.Success)
        val success = result as StructuredParseResult.Success

        val byKey = success.roots.associateBy { it.key }
        assertEquals("FileVista", byKey.getValue("app").valuePreview)
        assertEquals("$.app", byKey.getValue("app").path)
        assertEquals(StructuredNodeType.NUMBER, byKey.getValue("version").type)

        val features = byKey.getValue("features")
        assertEquals(StructuredNodeType.ARRAY, features.type)
        assertEquals("$.features", features.path)
        assertEquals(2, features.childCount)
        assertEquals("$.features[0]", features.children[0].path)
        val firstEnabled = features.children[0].children.first { it.key == "enabled" }
        assertEquals("$.features[0].enabled", firstEnabled.path)
        assertEquals(StructuredNodeType.BOOLEAN, firstEnabled.type)
        assertEquals("true", firstEnabled.valuePreview)

        val tags = byKey.getValue("tags")
        assertEquals(StructuredNodeType.ARRAY, tags.type)
        assertEquals(2, tags.childCount)
        assertEquals("$.tags[1]", tags.children[1].path)
    }

    @Test
    fun flattenVisibleExpandsAndCollapsesNodesAccurately() {
        val json = """{"a":{"b":1},"c":[2,3]}"""
        val success = StructuredTreeParser.parseJson(json) as StructuredParseResult.Success

        val collapsed = StructuredTreeParser.flattenVisible(success.roots, emptySet())
        assertEquals(listOf("$"), collapsed.map { it.path })

        val rootExpanded = StructuredTreeParser.flattenVisible(success.roots, setOf("$"))
        assertEquals(listOf("$", "$.a", "$.c"), rootExpanded.map { it.path })

        val withAExpanded = StructuredTreeParser.flattenVisible(success.roots, setOf("$", "$.a"))
        assertEquals(listOf("$", "$.a", "$.a.b", "$.c"), withAExpanded.map { it.path })

        val allExpanded = StructuredTreeParser.flattenVisible(success.roots, setOf("$", "$.a", "$.c"))
        assertEquals(listOf("$", "$.a", "$.a.b", "$.c", "$.c[0]", "$.c[1]"), allExpanded.map { it.path })
    }

    @Test
    fun jsonDepthGuardRejectsNestingBeyondMaxDepthWithoutStackOverflow() {
        val deep = "[".repeat(StructuredTreeParser.MAX_DEPTH + 5) +
            "1" +
            "]".repeat(StructuredTreeParser.MAX_DEPTH + 5)

        val result = StructuredTreeParser.parseJson(deep)
        assertTrue(result is StructuredParseResult.Error)
        assertTrue((result as StructuredParseResult.Error).message.contains("depth", ignoreCase = true))
    }

    @Test
    fun jsonNodeCapTruncatesLargeDocumentsSafely() {
        val count = StructuredTreeParser.MAX_NODES + 200
        val largeArray = (0 until count).joinToString(prefix = "[", postfix = "]") { it.toString() }

        val result = StructuredTreeParser.parseJson(largeArray)
        assertTrue(result is StructuredParseResult.Success)
        val success = result as StructuredParseResult.Success
        assertTrue(success.truncated)
        assertTrue(success.totalNodes <= StructuredTreeParser.MAX_NODES)
    }

    @Test
    fun yamlNodeCapTruncatesLargeDocumentsSafely() {
        val sb = StringBuilder()
        for (i in 0 until StructuredTreeParser.MAX_NODES + 100) {
            sb.append("k").append(i).append(": ").append(i).append('\n')
        }

        val result = StructuredTreeParser.parseYaml(sb.toString())
        assertTrue(result is StructuredParseResult.Success)
        val success = result as StructuredParseResult.Success
        assertTrue(success.truncated)
        assertTrue(success.totalNodes <= StructuredTreeParser.MAX_NODES)
    }

    @Test
    fun malformedAndTruncatedJsonAndYamlReturnStructuredErrors() {
        listOf("", "{", """{"a": [1, 2}""", """{"a": 1} trailing""").forEach { badJson ->
            assertTrue(
                "Expected error for bad JSON: $badJson",
                StructuredTreeParser.parseJson(badJson) is StructuredParseResult.Error
            )
        }

        listOf("", "\tbad: indent", "just scalar without colon").forEach { badYaml ->
            assertTrue(
                "Expected error for bad YAML: $badYaml",
                StructuredTreeParser.parseYaml(badYaml) is StructuredParseResult.Error
            )
        }
    }
}
