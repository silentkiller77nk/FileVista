package com.filevista.app.engine.code

import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.styling.Styles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoraCodeLanguageTest {

    private fun analyzeDocument(source: String, language: CodeLanguage): Styles {
        val manager = SoraCodeLanguage(language).analyzeManager
        check(manager is SimpleAnalyzeManager<*>) {
            "Expected SimpleAnalyzeManager, got ${manager.javaClass.name}"
        }
        val delegate = manager.Delegate<Any?>(0L)
        val analyzeMethod = manager.javaClass.getDeclaredMethod(
            "analyze",
            StringBuilder::class.java,
            delegate.javaClass
        ).apply { isAccessible = true }
        return analyzeMethod.invoke(manager, StringBuilder(source), delegate) as Styles
    }

    @Test
    fun bypassesTokenizationForMinifiedLineExceeding10000Chars() {
        val minifiedJson = "{" + "\"key\":\"value\",".repeat(860) + "\"end\":true}"
        assertTrue(minifiedJson.length > 12_000)

        val styles = analyzeDocument(minifiedJson, CodeLanguage.JSON)
        val reader = styles.spans.read()
        reader.moveToLine(0)

        assertEquals(1, reader.spanCount)
        val span = reader.getSpanAt(0)
        assertEquals(0, span.column)
        assertEquals(
            CodeStudioSchemes.colorIdFor(CodeTokenType.NORMAL),
            span.foregroundColorId
        )
        assertFalse(span.styleBits != 0L)
    }

    @Test
    fun preservesHighlightingOnSubsequentShortLineAfterOversizedLine() {
        val longLine = "{" + "\"a\":1,".repeat(2_000) + "\"z\":2}"
        assertTrue(longLine.length > 10_000)
        val doc = "$longLine\n{\"ok\": true}"

        val styles = analyzeDocument(doc, CodeLanguage.JSON)
        val reader = styles.spans.read()

        reader.moveToLine(0)
        assertEquals(1, reader.spanCount)
        assertEquals(
            CodeStudioSchemes.colorIdFor(CodeTokenType.NORMAL),
            reader.getSpanAt(0).foregroundColorId
        )

        reader.moveToLine(1)
        val line1ColorIds = reader.getSpansOnLine(1).map { it.foregroundColorId }.toSet()
        assertTrue(reader.spanCount > 1)
        assertTrue(CodeStudioSchemes.colorIdFor(CodeTokenType.PROPERTY_KEY) in line1ColorIds)
        assertTrue(CodeStudioSchemes.colorIdFor(CodeTokenType.KEYWORD) in line1ColorIds)
    }
}
