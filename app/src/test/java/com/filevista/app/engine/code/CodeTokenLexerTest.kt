package com.filevista.app.engine.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeTokenLexerTest {

    private fun tokenText(line: String, token: CodeToken): String =
        line.substring(token.start, token.end)

    private fun typesByText(line: String, language: CodeLanguage): List<Pair<String, CodeTokenType>> =
        CodeTokenLexer.tokenizeLine(line, language).tokens.map { tokenText(line, it) to it.type }

    @Test
    fun mapsAll15LanguagesFromDisplayNamesAndExtensions() {
        assertEquals(CodeLanguage.KOTLIN, CodeLanguage.fromLabel("Kotlin"))
        assertEquals(CodeLanguage.JAVA, CodeLanguage.fromLabel("Java"))
        assertEquals(CodeLanguage.PYTHON, CodeLanguage.fromLabel("Python"))
        assertEquals(CodeLanguage.JAVASCRIPT, CodeLanguage.fromLabel("JavaScript"))
        assertEquals(CodeLanguage.JAVASCRIPT, CodeLanguage.fromLabel("JS"))
        assertEquals(CodeLanguage.TYPESCRIPT, CodeLanguage.fromLabel("TypeScript"))
        assertEquals(CodeLanguage.TYPESCRIPT, CodeLanguage.fromLabel("TS"))
        assertEquals(CodeLanguage.CSS, CodeLanguage.fromLabel("CSS"))
        assertEquals(CodeLanguage.SQL, CodeLanguage.fromLabel("SQL"))
        assertEquals(CodeLanguage.CPP, CodeLanguage.fromLabel("C++"))
        assertEquals(CodeLanguage.CSHARP, CodeLanguage.fromLabel("C#"))
        assertEquals(CodeLanguage.JSON, CodeLanguage.fromLabel("JSON"))
        assertEquals(CodeLanguage.YAML, CodeLanguage.fromLabel("YAML"))
        assertEquals(CodeLanguage.YAML, CodeLanguage.fromLabel("yml"))
        assertEquals(CodeLanguage.XML, CodeLanguage.fromLabel("XML"))
        assertEquals(CodeLanguage.HTML, CodeLanguage.fromLabel("HTML"))
        assertEquals(CodeLanguage.LOG, CodeLanguage.fromLabel("Log"))
        assertEquals(CodeLanguage.PLAIN, CodeLanguage.fromLabel("TXT"))
        assertEquals(CodeLanguage.PLAIN, CodeLanguage.fromLabel(null))
    }

    @Test
    fun tokenizesKotlinKeywordsTypesAnnotationsFunctionsNumbersAndEscapedStrings() {
        val line = """@Composable fun render(count: Int = 0x2A, msg: String = "hi \"dev\"")"""
        val pairs = typesByText(line, CodeLanguage.KOTLIN).toMap()

        assertEquals(CodeTokenType.ANNOTATION, pairs["@Composable"])
        assertEquals(CodeTokenType.KEYWORD, pairs["fun"])
        assertEquals(CodeTokenType.FUNCTION, pairs["render"])
        assertEquals(CodeTokenType.TYPE, pairs["Int"])
        assertEquals(CodeTokenType.NUMBER, pairs["0x2A"])
        assertEquals(CodeTokenType.TYPE, pairs["String"])
        assertEquals(CodeTokenType.STRING, pairs["\"hi \\\"dev\\\"\""])
    }

    @Test
    fun tokenizesPythonJavaJsTsCppAndCSharp() {
        val py = typesByText("def greet(name: str): # comment", CodeLanguage.PYTHON).toMap()
        assertEquals(CodeTokenType.KEYWORD, py["def"])
        assertEquals(CodeTokenType.FUNCTION, py["greet"])
        assertEquals(CodeTokenType.TYPE, py["str"])
        assertEquals(CodeTokenType.COMMENT, py["# comment"])

        val java = typesByText("public class App { int x = 42; }", CodeLanguage.JAVA).toMap()
        assertEquals(CodeTokenType.KEYWORD, java["public"])
        assertEquals(CodeTokenType.KEYWORD, java["class"])
        assertEquals(CodeTokenType.TYPE, java["App"])
        assertEquals(CodeTokenType.TYPE, java["int"])
        assertEquals(CodeTokenType.NUMBER, java["42"])

        val ts = typesByText("const total: number = calc(3.14);", CodeLanguage.TYPESCRIPT).toMap()
        assertEquals(CodeTokenType.KEYWORD, ts["const"])
        assertEquals(CodeTokenType.TYPE, ts["number"])
        assertEquals(CodeTokenType.FUNCTION, ts["calc"])
        assertEquals(CodeTokenType.NUMBER, ts["3.14"])

        val js = typesByText("const s = `tpl`;", CodeLanguage.JAVASCRIPT).toMap()
        assertEquals(CodeTokenType.KEYWORD, js["const"])
        assertEquals(CodeTokenType.STRING, js["`tpl`"])

        val cpp = typesByText("auto ptr = nullptr;", CodeLanguage.CPP).toMap()
        assertEquals(CodeTokenType.KEYWORD, cpp["auto"])
        assertEquals(CodeTokenType.KEYWORD, cpp["nullptr"])

        val cs = typesByText("async Task<int> Run() => 1;", CodeLanguage.CSHARP).toMap()
        assertEquals(CodeTokenType.KEYWORD, cs["async"])
        assertEquals(CodeTokenType.TYPE, cs["Task"])
        assertEquals(CodeTokenType.FUNCTION, cs["Run"])
    }

    @Test
    fun tracksCrossLineBlockCommentsInCStyleAndMarkup() {
        val openLine = "val x = 1 /* start comment"
        val r1 = CodeTokenLexer.tokenizeLine(openLine, CodeLanguage.KOTLIN, inBlockComment = false)
        assertTrue(r1.endsInBlockComment)
        assertEquals(CodeTokenType.COMMENT, r1.tokens.last().type)

        val midLine = "still inside comment"
        val r2 = CodeTokenLexer.tokenizeLine(midLine, CodeLanguage.KOTLIN, inBlockComment = r1.endsInBlockComment)
        assertTrue(r2.endsInBlockComment)
        assertEquals(listOf(CodeTokenType.COMMENT), r2.tokens.map { it.type })

        val closeLine = "end */ val y = 2"
        val r3 = CodeTokenLexer.tokenizeLine(closeLine, CodeLanguage.KOTLIN, inBlockComment = r2.endsInBlockComment)
        assertFalse(r3.endsInBlockComment)
        val r3Map = r3.tokens.associate { tokenText(closeLine, it) to it.type }
        assertEquals(CodeTokenType.COMMENT, r3Map["end */"])
        assertEquals(CodeTokenType.KEYWORD, r3Map["val"])
        assertEquals(CodeTokenType.NUMBER, r3Map["2"])

        val htmlOpen = "<div><!-- multi"
        val h1 = CodeTokenLexer.tokenizeLine(htmlOpen, CodeLanguage.HTML, inBlockComment = false)
        assertTrue(h1.endsInBlockComment)
        val htmlClose = "end --><span>ok</span>"
        val h2 = CodeTokenLexer.tokenizeLine(htmlClose, CodeLanguage.HTML, inBlockComment = h1.endsInBlockComment)
        assertFalse(h2.endsInBlockComment)
        assertEquals(CodeTokenType.COMMENT, h2.tokens.first().type)
        assertTrue(h2.tokens.any { it.type == CodeTokenType.TAG })
    }

    @Test
    fun tokenizesJsonKeysStringsNumbersAndKeywords() {
        val line = """  "name": "FileVista", "count": 3, "offline": true, "extra": null"""
        val pairs = typesByText(line, CodeLanguage.JSON).toMap()

        assertEquals(CodeTokenType.PROPERTY_KEY, pairs["\"name\""])
        assertEquals(CodeTokenType.STRING, pairs["\"FileVista\""])
        assertEquals(CodeTokenType.PROPERTY_KEY, pairs["\"count\""])
        assertEquals(CodeTokenType.NUMBER, pairs["3"])
        assertEquals(CodeTokenType.PROPERTY_KEY, pairs["\"offline\""])
        assertEquals(CodeTokenType.KEYWORD, pairs["true"])
        assertEquals(CodeTokenType.PROPERTY_KEY, pairs["\"extra\""])
        assertEquals(CodeTokenType.KEYWORD, pairs["null"])
    }

    @Test
    fun tokenizesYamlKeysValuesKeywordsAndComments() {
        val line = "  enabled: true # offline mode"
        val pairs = typesByText(line, CodeLanguage.YAML).toMap()

        assertEquals(CodeTokenType.PROPERTY_KEY, pairs["enabled"])
        assertEquals(CodeTokenType.KEYWORD, pairs["true"])
        assertEquals(CodeTokenType.COMMENT, pairs["# offline mode"])

        val commentOnly = "  # top comment"
        val commentRes = CodeTokenLexer.tokenizeLine(commentOnly, CodeLanguage.YAML)
        assertEquals(CodeTokenType.COMMENT, commentRes.tokens.last().type)

        val seqLine = "  - retries: 5"
        val seqPairs = typesByText(seqLine, CodeLanguage.YAML).toMap()
        assertEquals(CodeTokenType.OPERATOR, seqPairs["-"])
        assertEquals(CodeTokenType.PROPERTY_KEY, seqPairs["retries"])
        assertEquals(CodeTokenType.NUMBER, seqPairs["5"])
    }

    @Test
    fun tokenizesSqlCssAndMarkup() {
        val sql = "SELECT id FROM users -- fetch ids"
        val sqlPairs = typesByText(sql, CodeLanguage.SQL).toMap()
        assertEquals(CodeTokenType.KEYWORD, sqlPairs["SELECT"])
        assertEquals(CodeTokenType.KEYWORD, sqlPairs["FROM"])
        assertEquals(CodeTokenType.COMMENT, sqlPairs["-- fetch ids"])

        val css = "color: #2563EB; padding: 12px;"
        val cssPairs = typesByText(css, CodeLanguage.CSS).toMap()
        assertEquals(CodeTokenType.PROPERTY_KEY, cssPairs["color"])
        assertEquals(CodeTokenType.NUMBER, cssPairs["#2563EB"])
        assertEquals(CodeTokenType.PROPERTY_KEY, cssPairs["padding"])
        assertEquals(CodeTokenType.NUMBER, cssPairs["12px"])

        val xml = """<item id="42" active="true"/>"""
        val xmlPairs = typesByText(xml, CodeLanguage.XML).toMap()
        assertEquals(CodeTokenType.TAG, xmlPairs["<item"])
        assertEquals(CodeTokenType.ATTRIBUTE, xmlPairs["id"])
        assertEquals(CodeTokenType.STRING, xmlPairs["\"42\""])
        assertEquals(CodeTokenType.ATTRIBUTE, xmlPairs["active"])
        assertEquals(CodeTokenType.STRING, xmlPairs["\"true\""])
    }

    @Test
    fun tokenizesLogSeverityLevels() {
        val err = typesByText("2026-12-23T04:00:00Z ERROR Disk full", CodeLanguage.LOG).toMap()
        assertEquals(CodeTokenType.NUMBER, err["2026-12-23T04:00:00Z"])
        assertEquals(CodeTokenType.LOG_ERROR, err["ERROR"])

        val warn = typesByText("WARN Retry threshold", CodeLanguage.LOG).toMap()
        assertEquals(CodeTokenType.LOG_WARN, warn["WARN"])

        val info = typesByText("INFO Startup complete", CodeLanguage.LOG).toMap()
        assertEquals(CodeTokenType.LOG_INFO, info["INFO"])
    }

    @Test
    fun pathological50KbLineCompletesFastWithoutBacktrackingOrExceptions() {
        val adversarial = "/*".repeat(12_500) + "\"".repeat(25_000)
        assertTrue(adversarial.length >= 50_000)

        val startNs = System.nanoTime()
        val result = CodeTokenLexer.tokenizeLine(adversarial, CodeLanguage.JAVASCRIPT)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue(result.tokens.isNotEmpty())
        assertTrue(
            "Expected linear scan < 200 ms, took ${elapsedMs} ms",
            elapsedMs < 200L
        )
    }
}
