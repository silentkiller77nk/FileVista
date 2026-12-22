package com.filevista.app.engine.code

/**
 * Languages supported by the pure-Kotlin O(n) Studio 6 tokenizer.
 */
enum class CodeLanguage(val displayLabel: String) {
    KOTLIN("Kotlin"),
    JAVA("Java"),
    PYTHON("Python"),
    JAVASCRIPT("JavaScript"),
    TYPESCRIPT("TypeScript"),
    CSS("CSS"),
    SQL("SQL"),
    CPP("C++"),
    CSHARP("C#"),
    JSON("JSON"),
    YAML("YAML"),
    XML("XML"),
    HTML("HTML"),
    LOG("Log"),
    PLAIN("Text");

    companion object {
        fun fromLabel(label: String?): CodeLanguage {
            val normalized = label?.trim()?.lowercase().orEmpty()
            return when (normalized) {
                "kotlin", "kt" -> KOTLIN
                "java" -> JAVA
                "python", "py", "pyw" -> PYTHON
                "javascript", "js" -> JAVASCRIPT
                "typescript", "ts" -> TYPESCRIPT
                "css" -> CSS
                "sql" -> SQL
                "c++", "cpp", "c", "h", "hpp" -> CPP
                "c#", "csharp", "cs" -> CSHARP
                "json" -> JSON
                "yaml", "yml" -> YAML
                "xml" -> XML
                "html", "htm" -> HTML
                "log" -> LOG
                else -> PLAIN
            }
        }
    }
}

enum class CodeTokenType {
    NORMAL,
    KEYWORD,
    TYPE,
    STRING,
    NUMBER,
    COMMENT,
    FUNCTION,
    PROPERTY_KEY,
    OPERATOR,
    PUNCTUATION,
    ANNOTATION,
    TAG,
    ATTRIBUTE,
    LOG_ERROR,
    LOG_WARN,
    LOG_INFO
}

data class CodeToken(
    val start: Int,
    val end: Int,
    val type: CodeTokenType
)

data class LineLexResult(
    val tokens: List<CodeToken>,
    val endsInBlockComment: Boolean
)

/**
 * Single-pass, regex-free O(n) per-line syntax tokenizer.
 * Pure Kotlin with zero Android dependencies and safe on 1+ MB documents.
 */
object CodeTokenLexer {

    fun tokenizeLine(
        line: CharSequence,
        language: CodeLanguage,
        inBlockComment: Boolean = false
    ): LineLexResult {
        val len = line.length
        if (len == 0) return LineLexResult(emptyList(), inBlockComment)

        return when (language) {
            CodeLanguage.XML, CodeLanguage.HTML -> tokenizeMarkup(line, inBlockComment)
            CodeLanguage.JSON -> tokenizeJson(line)
            CodeLanguage.YAML -> tokenizeYaml(line)
            CodeLanguage.LOG -> tokenizeLog(line)
            CodeLanguage.PLAIN -> LineLexResult(
                listOf(CodeToken(0, len, CodeTokenType.NORMAL)),
                endsInBlockComment = false
            )
            else -> tokenizeCode(line, language, inBlockComment)
        }
    }

    private fun tokenizeCode(
        line: CharSequence,
        language: CodeLanguage,
        initialBlockComment: Boolean
    ): LineLexResult {
        val tokens = mutableListOf<CodeToken>()
        val len = line.length
        var i = 0
        var inBlock = initialBlockComment

        val supportsCBlockComments = language != CodeLanguage.PYTHON
        val supportsDoubleSlash = language != CodeLanguage.PYTHON && language != CodeLanguage.SQL
        val supportsHashComment = language == CodeLanguage.PYTHON
        val supportsDashComment = language == CodeLanguage.SQL
        val supportsBacktick = language == CodeLanguage.JAVASCRIPT ||
            language == CodeLanguage.TYPESCRIPT ||
            language == CodeLanguage.KOTLIN ||
            language == CodeLanguage.SQL
        val supportsTripleQuotes = language == CodeLanguage.PYTHON || language == CodeLanguage.KOTLIN
        val keywords = keywordsFor(language)
        val types = typesFor(language)
        val caseInsensitiveKeywords = language == CodeLanguage.SQL

        while (i < len) {
            if (inBlock) {
                val closeIdx = indexOfPair(line, i, '*', '/')
                if (closeIdx >= 0) {
                    emit(tokens, i, closeIdx + 2, CodeTokenType.COMMENT)
                    i = closeIdx + 2
                    inBlock = false
                } else {
                    emit(tokens, i, len, CodeTokenType.COMMENT)
                    return LineLexResult(tokens, endsInBlockComment = true)
                }
                continue
            }

            val ch = line[i]

            if (ch == ' ' || ch == '\t' || ch == '\r') {
                val start = i
                while (i < len && (line[i] == ' ' || line[i] == '\t' || line[i] == '\r')) i++
                emit(tokens, start, i, CodeTokenType.NORMAL)
                continue
            }

            // Line comments
            if ((supportsDoubleSlash && ch == '/' && i + 1 < len && line[i + 1] == '/') ||
                (supportsDashComment && ch == '-' && i + 1 < len && line[i + 1] == '-') ||
                (supportsHashComment && ch == '#')
            ) {
                emit(tokens, i, len, CodeTokenType.COMMENT)
                return LineLexResult(tokens, endsInBlockComment = false)
            }

            // Block comments
            if (supportsCBlockComments && ch == '/' && i + 1 < len && line[i + 1] == '*') {
                val closeIdx = indexOfPair(line, i + 2, '*', '/')
                if (closeIdx >= 0) {
                    emit(tokens, i, closeIdx + 2, CodeTokenType.COMMENT)
                    i = closeIdx + 2
                } else {
                    emit(tokens, i, len, CodeTokenType.COMMENT)
                    return LineLexResult(tokens, endsInBlockComment = true)
                }
                continue
            }

            // Triple-quoted strings (Python / Kotlin)
            if (supportsTripleQuotes &&
                i + 2 < len &&
                (ch == '"' || (language == CodeLanguage.PYTHON && ch == '\'')) &&
                line[i + 1] == ch && line[i + 2] == ch
            ) {
                val start = i
                i += 3
                while (i < len) {
                    if (line[i] == '\\' && i + 1 < len) {
                        i += 2
                        continue
                    }
                    if (i + 2 < len && line[i] == ch && line[i + 1] == ch && line[i + 2] == ch) {
                        i += 3
                        break
                    }
                    i++
                }
                emit(tokens, start, i, CodeTokenType.STRING)
                continue
            }

            // Single / double / backtick strings
            if (ch == '"' || ch == '\'' || (supportsBacktick && ch == '`')) {
                val start = i
                val quote = ch
                i++
                while (i < len) {
                    val c = line[i]
                    if (c == '\\' && i + 1 < len) {
                        i += 2
                        continue
                    }
                    i++
                    if (c == quote) break
                }
                emit(tokens, start, i, CodeTokenType.STRING)
                continue
            }

            // CSS hex color (#RGB / #RRGGBB / #RRGGBBAA)
            if (language == CodeLanguage.CSS && ch == '#') {
                val start = i
                i++
                while (i < len && isHexDigit(line[i])) i++
                val hexLen = i - start - 1
                val type = if (hexLen == 3 || hexLen == 4 || hexLen == 6 || hexLen == 8) {
                    CodeTokenType.NUMBER
                } else {
                    CodeTokenType.TAG
                }
                emit(tokens, start, i, type)
                continue
            }

            // Annotations / CSS at-rules
            if (ch == '@' && i + 1 < len && isIdentStart(line[i + 1])) {
                val start = i
                i++
                while (i < len && (isIdentPart(line[i]) || (language == CodeLanguage.CSS && line[i] == '-'))) i++
                emit(tokens, start, i, CodeTokenType.ANNOTATION)
                continue
            }

            // Numbers (hex, binary, decimal, float, exponent)
            if (ch in '0'..'9') {
                val start = i
                i = scanNumber(line, i)
                if (language == CodeLanguage.CSS) {
                    while (i < len && (line[i] in 'a'..'z' || line[i] in 'A'..'Z' || line[i] == '%')) i++
                }
                emit(tokens, start, i, CodeTokenType.NUMBER)
                continue
            }

            // Identifiers, keywords, types, functions, CSS properties
            if (isIdentStart(ch)) {
                val start = i
                i++
                while (i < len && (isIdentPart(line[i]) || (language == CodeLanguage.CSS && line[i] == '-'))) i++
                val word = line.subSequence(start, i).toString()
                val lookup = if (caseInsensitiveKeywords) word.lowercase() else word

                val nextNonWs = skipSpaces(line, i)
                val tokenType = when {
                    language == CodeLanguage.CSS && nextNonWs < len && line[nextNonWs] == ':' ->
                        CodeTokenType.PROPERTY_KEY
                    lookup in keywords -> CodeTokenType.KEYWORD
                    lookup in types -> CodeTokenType.TYPE
                    nextNonWs < len && line[nextNonWs] == '(' -> CodeTokenType.FUNCTION
                    word.first() in 'A'..'Z' && word.length > 1 && language != CodeLanguage.SQL && language != CodeLanguage.CSS ->
                        CodeTokenType.TYPE
                    else -> CodeTokenType.NORMAL
                }
                emit(tokens, start, i, tokenType)
                continue
            }

            // Punctuation vs Operator
            val type = when (ch) {
                '(', ')', '{', '}', '[', ']', ',', ';', '.', ':' -> CodeTokenType.PUNCTUATION
                '+', '-', '*', '/', '%', '=', '!', '<', '>', '&', '|', '^', '~', '?' -> CodeTokenType.OPERATOR
                else -> CodeTokenType.NORMAL
            }
            emit(tokens, i, i + 1, type)
            i++
        }

        return LineLexResult(tokens, endsInBlockComment = false)
    }

    private fun tokenizeJson(line: CharSequence): LineLexResult {
        val tokens = mutableListOf<CodeToken>()
        val len = line.length
        var i = 0
        while (i < len) {
            val ch = line[i]
            when {
                ch == ' ' || ch == '\t' || ch == '\r' -> {
                    val start = i
                    while (i < len && (line[i] == ' ' || line[i] == '\t' || line[i] == '\r')) i++
                    emit(tokens, start, i, CodeTokenType.NORMAL)
                }
                ch == '"' -> {
                    val start = i
                    i++
                    while (i < len) {
                        val c = line[i]
                        if (c == '\\' && i + 1 < len) {
                            i += 2
                            continue
                        }
                        i++
                        if (c == '"') break
                    }
                    val nextNonWs = skipSpaces(line, i)
                    val type = if (nextNonWs < len && line[nextNonWs] == ':') {
                        CodeTokenType.PROPERTY_KEY
                    } else {
                        CodeTokenType.STRING
                    }
                    emit(tokens, start, i, type)
                }
                ch in '0'..'9' || (ch == '-' && i + 1 < len && line[i + 1] in '0'..'9') -> {
                    val start = i
                    if (ch == '-') i++
                    i = scanNumber(line, i)
                    emit(tokens, start, i, CodeTokenType.NUMBER)
                }
                isIdentStart(ch) -> {
                    val start = i
                    while (i < len && isIdentPart(line[i])) i++
                    val word = line.subSequence(start, i).toString()
                    val type = if (word == "true" || word == "false" || word == "null") {
                        CodeTokenType.KEYWORD
                    } else {
                        CodeTokenType.NORMAL
                    }
                    emit(tokens, start, i, type)
                }
                ch == '{' || ch == '}' || ch == '[' || ch == ']' || ch == ':' || ch == ',' -> {
                    emit(tokens, i, i + 1, CodeTokenType.PUNCTUATION)
                    i++
                }
                else -> {
                    emit(tokens, i, i + 1, CodeTokenType.NORMAL)
                    i++
                }
            }
        }
        return LineLexResult(tokens, endsInBlockComment = false)
    }

    private fun tokenizeYaml(line: CharSequence): LineLexResult {
        val tokens = mutableListOf<CodeToken>()
        val len = line.length
        var i = 0

        // Leading indentation
        while (i < len && (line[i] == ' ' || line[i] == '\t')) i++
        if (i > 0) emit(tokens, 0, i, CodeTokenType.NORMAL)
        if (i >= len) return LineLexResult(tokens, endsInBlockComment = false)

        if (line[i] == '#') {
            emit(tokens, i, len, CodeTokenType.COMMENT)
            return LineLexResult(tokens, endsInBlockComment = false)
        }

        // Document separator
        if ((i + 2 < len && line[i] == '-' && line[i + 1] == '-' && line[i + 2] == '-') ||
            (i + 2 < len && line[i] == '.' && line[i + 1] == '.' && line[i + 2] == '.')
        ) {
            emit(tokens, i, len, CodeTokenType.PUNCTUATION)
            return LineLexResult(tokens, endsInBlockComment = false)
        }

        // Sequence bullet
        if (line[i] == '-' && (i + 1 >= len || line[i + 1] == ' ')) {
            emit(tokens, i, i + 1, CodeTokenType.OPERATOR)
            i++
            val wsStart = i
            while (i < len && line[i] == ' ') i++
            if (i > wsStart) emit(tokens, wsStart, i, CodeTokenType.NORMAL)
        }

        // Check mapping key (unquoted or quoted) before ':'
        val keyEnd = findYamlKeyEnd(line, i)
        if (keyEnd > i) {
            emit(tokens, i, keyEnd, CodeTokenType.PROPERTY_KEY)
            val colonPos = skipSpaces(line, keyEnd)
            if (colonPos > keyEnd) emit(tokens, keyEnd, colonPos, CodeTokenType.NORMAL)
            emit(tokens, colonPos, colonPos + 1, CodeTokenType.PUNCTUATION)
            i = colonPos + 1
        }

        // Remaining value portion
        while (i < len) {
            val ch = line[i]
            when {
                ch == ' ' || ch == '\t' -> {
                    val start = i
                    while (i < len && (line[i] == ' ' || line[i] == '\t')) i++
                    emit(tokens, start, i, CodeTokenType.NORMAL)
                }
                ch == '#' && (i == 0 || line[i - 1] == ' ' || line[i - 1] == '\t') -> {
                    emit(tokens, i, len, CodeTokenType.COMMENT)
                    return LineLexResult(tokens, endsInBlockComment = false)
                }
                ch == '"' || ch == '\'' -> {
                    val start = i
                    val quote = ch
                    i++
                    while (i < len) {
                        val c = line[i]
                        if (quote == '"' && c == '\\' && i + 1 < len) {
                            i += 2
                            continue
                        }
                        i++
                        if (c == quote) break
                    }
                    emit(tokens, start, i, CodeTokenType.STRING)
                }
                ch in '0'..'9' || (ch == '-' && i + 1 < len && line[i + 1] in '0'..'9') -> {
                    val start = i
                    if (ch == '-') i++
                    i = scanNumber(line, i)
                    emit(tokens, start, i, CodeTokenType.NUMBER)
                }
                ch == '[' || ch == ']' || ch == '{' || ch == '}' || ch == ',' -> {
                    emit(tokens, i, i + 1, CodeTokenType.PUNCTUATION)
                    i++
                }
                else -> {
                    val start = i
                    while (i < len && line[i] != ' ' && line[i] != '\t' &&
                        line[i] != ',' && line[i] != '[' && line[i] != ']' &&
                        line[i] != '{' && line[i] != '}'
                    ) {
                        if (line[i] == '#' && i > start && line[i - 1] == ' ') break
                        i++
                    }
                    val word = line.subSequence(start, i).toString()
                    val lower = word.lowercase()
                    val type = when (lower) {
                        "true", "false", "null", "~", "yes", "no" -> CodeTokenType.KEYWORD
                        else -> CodeTokenType.STRING
                    }
                    emit(tokens, start, i, type)
                }
            }
        }
        return LineLexResult(tokens, endsInBlockComment = false)
    }

    private fun findYamlKeyEnd(line: CharSequence, start: Int): Int {
        val len = line.length
        if (start >= len) return -1
        if (line[start] == '"' || line[start] == '\'') {
            val quote = line[start]
            var i = start + 1
            while (i < len) {
                if (quote == '"' && line[i] == '\\' && i + 1 < len) {
                    i += 2
                    continue
                }
                if (line[i] == quote) {
                    val end = i + 1
                    val after = skipSpaces(line, end)
                    return if (after < len && line[after] == ':' && (after + 1 >= len || line[after + 1] == ' ')) {
                        end
                    } else {
                        -1
                    }
                }
                i++
            }
            return -1
        }
        var i = start
        while (i < len) {
            val ch = line[i]
            if (ch == ':' && (i + 1 >= len || line[i + 1] == ' ' || line[i + 1] == '\t')) {
                return i
            }
            if (ch == '#' || ch == '[' || ch == '{') return -1
            i++
        }
        return -1
    }

    private fun tokenizeMarkup(line: CharSequence, initialBlockComment: Boolean): LineLexResult {
        val tokens = mutableListOf<CodeToken>()
        val len = line.length
        var i = 0
        var inComment = initialBlockComment

        while (i < len) {
            if (inComment) {
                val closeIdx = indexOfTriple(line, i, '-', '-', '>')
                if (closeIdx >= 0) {
                    emit(tokens, i, closeIdx + 3, CodeTokenType.COMMENT)
                    i = closeIdx + 3
                    inComment = false
                } else {
                    emit(tokens, i, len, CodeTokenType.COMMENT)
                    return LineLexResult(tokens, endsInBlockComment = true)
                }
                continue
            }

            val ch = line[i]
            if (ch == '<') {
                if (i + 3 < len && line[i + 1] == '!' && line[i + 2] == '-' && line[i + 3] == '-') {
                    val closeIdx = indexOfTriple(line, i + 4, '-', '-', '>')
                    if (closeIdx >= 0) {
                        emit(tokens, i, closeIdx + 3, CodeTokenType.COMMENT)
                        i = closeIdx + 3
                    } else {
                        emit(tokens, i, len, CodeTokenType.COMMENT)
                        return LineLexResult(tokens, endsInBlockComment = true)
                    }
                    continue
                }
                val start = i
                i++
                if (i < len && (line[i] == '/' || line[i] == '?' || line[i] == '!')) i++
                while (i < len && isMarkupNameChar(line[i])) i++
                emit(tokens, start, i, CodeTokenType.TAG)

                // Attributes inside tag until '>'
                while (i < len && line[i] != '>') {
                    val c = line[i]
                    when {
                        c == ' ' || c == '\t' -> {
                            val wsStart = i
                            while (i < len && (line[i] == ' ' || line[i] == '\t')) i++
                            emit(tokens, wsStart, i, CodeTokenType.NORMAL)
                        }
                        c == '/' || c == '?' -> {
                            emit(tokens, i, i + 1, CodeTokenType.TAG)
                            i++
                        }
                        c == '=' -> {
                            emit(tokens, i, i + 1, CodeTokenType.OPERATOR)
                            i++
                        }
                        c == '"' || c == '\'' -> {
                            val qStart = i
                            val quote = c
                            i++
                            while (i < len) {
                                val sc = line[i]
                                i++
                                if (sc == quote) break
                            }
                            emit(tokens, qStart, i, CodeTokenType.STRING)
                        }
                        isMarkupNameChar(c) -> {
                            val aStart = i
                            while (i < len && isMarkupNameChar(line[i])) i++
                            emit(tokens, aStart, i, CodeTokenType.ATTRIBUTE)
                        }
                        else -> {
                            emit(tokens, i, i + 1, CodeTokenType.NORMAL)
                            i++
                        }
                    }
                }
                if (i < len && line[i] == '>') {
                    emit(tokens, i, i + 1, CodeTokenType.TAG)
                    i++
                }
                continue
            }

            // Text content between tags
            val start = i
            while (i < len && line[i] != '<') i++
            emit(tokens, start, i, CodeTokenType.NORMAL)
        }

        return LineLexResult(tokens, endsInBlockComment = false)
    }

    private fun tokenizeLog(line: CharSequence): LineLexResult {
        val tokens = mutableListOf<CodeToken>()
        val len = line.length
        var i = 0

        while (i < len) {
            val ch = line[i]
            when {
                ch == ' ' || ch == '\t' -> {
                    val start = i
                    while (i < len && (line[i] == ' ' || line[i] == '\t')) i++
                    emit(tokens, start, i, CodeTokenType.NORMAL)
                }
                ch == '"' || ch == '\'' -> {
                    val start = i
                    val quote = ch
                    i++
                    while (i < len) {
                        val c = line[i]
                        if (c == '\\' && i + 1 < len) {
                            i += 2
                            continue
                        }
                        i++
                        if (c == quote) break
                    }
                    emit(tokens, start, i, CodeTokenType.STRING)
                }
                ch in '0'..'9' -> {
                    val start = i
                    while (i < len && (line[i] in '0'..'9' || line[i] == '-' || line[i] == ':' || line[i] == '.' || line[i] == 'T' || line[i] == 'Z')) {
                        i++
                    }
                    emit(tokens, start, i, CodeTokenType.NUMBER)
                }
                isIdentStart(ch) -> {
                    val start = i
                    while (i < len && isIdentPart(line[i])) i++
                    val word = line.subSequence(start, i).toString().uppercase()
                    val type = when (word) {
                        "ERROR", "FATAL", "SEVERE", "CRITICAL", "EXCEPTION", "FAIL", "FAILED" ->
                            CodeTokenType.LOG_ERROR
                        "WARN", "WARNING" -> CodeTokenType.LOG_WARN
                        "INFO", "DEBUG", "TRACE", "NOTICE" -> CodeTokenType.LOG_INFO
                        else -> CodeTokenType.NORMAL
                    }
                    emit(tokens, start, i, type)
                }
                else -> {
                    emit(tokens, i, i + 1, CodeTokenType.PUNCTUATION)
                    i++
                }
            }
        }
        return LineLexResult(tokens, endsInBlockComment = false)
    }

    private fun emit(tokens: MutableList<CodeToken>, start: Int, end: Int, type: CodeTokenType) {
        if (end <= start) return
        val last = tokens.lastOrNull()
        if (last != null && last.type == type && last.end == start) {
            tokens[tokens.lastIndex] = last.copy(end = end)
        } else {
            tokens.add(CodeToken(start, end, type))
        }
    }

    private fun scanNumber(line: CharSequence, start: Int): Int {
        val len = line.length
        var i = start
        if (i + 1 < len && line[i] == '0' && (line[i + 1] == 'x' || line[i + 1] == 'X')) {
            i += 2
            while (i < len && (isHexDigit(line[i]) || line[i] == '_')) i++
            return i
        }
        if (i + 1 < len && line[i] == '0' && (line[i + 1] == 'b' || line[i + 1] == 'B')) {
            i += 2
            while (i < len && (line[i] == '0' || line[i] == '1' || line[i] == '_')) i++
            return i
        }
        while (i < len && (line[i] in '0'..'9' || line[i] == '_')) i++
        if (i + 1 < len && line[i] == '.' && line[i + 1] in '0'..'9') {
            i++
            while (i < len && (line[i] in '0'..'9' || line[i] == '_')) i++
        }
        if (i < len && (line[i] == 'e' || line[i] == 'E')) {
            var exp = i + 1
            if (exp < len && (line[exp] == '+' || line[exp] == '-')) exp++
            if (exp < len && line[exp] in '0'..'9') {
                i = exp
                while (i < len && line[i] in '0'..'9') i++
            }
        }
        while (i < len && (line[i] == 'L' || line[i] == 'l' || line[i] == 'f' || line[i] == 'F' || line[i] == 'd' || line[i] == 'D' || line[i] == 'u' || line[i] == 'U')) {
            i++
        }
        return i
    }

    private fun skipSpaces(line: CharSequence, start: Int): Int {
        var i = start
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
        return i
    }

    private fun indexOfPair(line: CharSequence, start: Int, first: Char, second: Char): Int {
        var i = start
        val limit = line.length - 1
        while (i < limit) {
            if (line[i] == first && line[i + 1] == second) return i
            i++
        }
        return -1
    }

    private fun indexOfTriple(
        line: CharSequence,
        start: Int,
        first: Char,
        second: Char,
        third: Char
    ): Int {
        var i = start
        val limit = line.length - 2
        while (i < limit) {
            if (line[i] == first && line[i + 1] == second && line[i + 2] == third) return i
            i++
        }
        return -1
    }

    private fun isIdentStart(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch == '_' || ch == '$'

    private fun isIdentPart(ch: Char): Boolean =
        isIdentStart(ch) || ch in '0'..'9'

    private fun isHexDigit(ch: Char): Boolean =
        ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

    private fun isMarkupNameChar(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
            ch == '-' || ch == '_' || ch == ':' || ch == '.'

    private fun keywordsFor(language: CodeLanguage): Set<String> = when (language) {
        CodeLanguage.KOTLIN -> KOTLIN_KEYWORDS
        CodeLanguage.JAVA -> JAVA_KEYWORDS
        CodeLanguage.PYTHON -> PYTHON_KEYWORDS
        CodeLanguage.JAVASCRIPT -> JS_KEYWORDS
        CodeLanguage.TYPESCRIPT -> TS_KEYWORDS
        CodeLanguage.CSS -> CSS_KEYWORDS
        CodeLanguage.SQL -> SQL_KEYWORDS
        CodeLanguage.CPP -> CPP_KEYWORDS
        CodeLanguage.CSHARP -> CSHARP_KEYWORDS
        else -> emptySet()
    }

    private fun typesFor(language: CodeLanguage): Set<String> = when (language) {
        CodeLanguage.KOTLIN -> KOTLIN_TYPES
        CodeLanguage.JAVA -> JAVA_TYPES
        CodeLanguage.PYTHON -> PYTHON_TYPES
        CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT -> TS_TYPES
        CodeLanguage.SQL -> SQL_TYPES
        CodeLanguage.CPP -> CPP_TYPES
        CodeLanguage.CSHARP -> CSHARP_TYPES
        else -> emptySet()
    }

    private val KOTLIN_KEYWORDS = setOf(
        "package", "import", "class", "interface", "object", "fun", "val", "var", "typealias",
        "if", "else", "when", "for", "while", "do", "try", "catch", "finally", "throw", "return",
        "break", "continue", "in", "is", "as", "this", "super", "null", "true", "false",
        "private", "protected", "public", "internal", "open", "abstract", "override", "final",
        "data", "sealed", "enum", "companion", "suspend", "inline", "crossinline", "noinline",
        "lateinit", "by", "const", "init", "constructor", "out", "reified", "where"
    )
    private val KOTLIN_TYPES = setOf(
        "Int", "Long", "Short", "Byte", "Double", "Float", "Boolean", "Char", "String", "Unit",
        "Any", "Nothing", "List", "MutableList", "Set", "MutableSet", "Map", "MutableMap",
        "Array", "ByteArray", "IntArray", "Pair", "Triple", "Result", "Flow", "StateFlow"
    )
    private val JAVA_KEYWORDS = setOf(
        "package", "import", "class", "interface", "enum", "record", "extends", "implements",
        "public", "private", "protected", "static", "final", "abstract", "synchronized", "volatile",
        "if", "else", "switch", "case", "default", "for", "while", "do", "try", "catch", "finally",
        "throw", "throws", "return", "break", "continue", "new", "this", "super", "null",
        "true", "false", "instanceof", "void"
    )
    private val JAVA_TYPES = setOf(
        "int", "long", "short", "byte", "double", "float", "boolean", "char",
        "String", "Object", "Integer", "Long", "Double", "Float", "Boolean",
        "List", "ArrayList", "Map", "HashMap", "Set", "HashSet", "Optional"
    )
    private val PYTHON_KEYWORDS = setOf(
        "def", "class", "import", "from", "as", "if", "elif", "else", "for", "while", "break",
        "continue", "return", "yield", "try", "except", "finally", "raise", "with", "pass",
        "lambda", "and", "or", "not", "in", "is", "global", "nonlocal", "assert", "del",
        "async", "await", "match", "case", "True", "False", "None"
    )
    private val PYTHON_TYPES = setOf(
        "int", "float", "str", "bool", "list", "dict", "set", "tuple", "bytes", "object",
        "Any", "Optional", "List", "Dict", "Set", "Tuple", "Callable"
    )
    private val JS_KEYWORDS = setOf(
        "const", "let", "var", "function", "return", "if", "else", "switch", "case", "default",
        "for", "while", "do", "break", "continue", "try", "catch", "finally", "throw", "new",
        "class", "extends", "super", "this", "import", "export", "from", "as", "async", "await",
        "typeof", "instanceof", "in", "of", "void", "delete", "null", "undefined", "true", "false"
    )
    private val TS_KEYWORDS = JS_KEYWORDS + setOf(
        "interface", "type", "enum", "implements", "public", "private", "protected",
        "readonly", "abstract", "namespace", "declare", "keyof", "infer", "is", "satisfies"
    )
    private val TS_TYPES = setOf(
        "string", "number", "boolean", "any", "unknown", "never", "void", "object", "symbol",
        "bigint", "Array", "Record", "Promise", "Partial", "Required", "Readonly", "Map", "Set"
    )
    private val CSS_KEYWORDS = setOf(
        "important", "inherit", "initial", "unset", "none", "auto", "block", "inline", "flex",
        "grid", "absolute", "relative", "fixed", "sticky", "solid", "dashed", "dotted", "center"
    )
    private val SQL_KEYWORDS = setOf(
        "select", "from", "where", "join", "inner", "left", "right", "full", "outer", "on",
        "insert", "into", "values", "update", "set", "delete", "create", "alter", "drop", "table",
        "index", "view", "primary", "key", "foreign", "references", "unique", "not", "null",
        "and", "or", "in", "is", "as", "like", "between", "order", "by", "group", "having",
        "limit", "offset", "distinct", "union", "all", "case", "when", "then", "else", "end",
        "asc", "desc", "true", "false", "exists", "begin", "commit", "rollback"
    )
    private val SQL_TYPES = setOf(
        "int", "integer", "bigint", "smallint", "text", "varchar", "char", "boolean", "bool",
        "real", "double", "float", "decimal", "numeric", "blob", "date", "time", "timestamp", "json"
    )
    private val CPP_KEYWORDS = setOf(
        "include", "define", "if", "else", "switch", "case", "default", "for", "while", "do",
        "break", "continue", "return", "goto", "try", "catch", "throw", "class", "struct", "union",
        "enum", "namespace", "using", "template", "typename", "public", "private", "protected",
        "virtual", "override", "final", "const", "constexpr", "static", "extern", "inline",
        "new", "delete", "this", "nullptr", "true", "false", "auto", "sizeof", "typedef"
    )
    private val CPP_TYPES = setOf(
        "void", "bool", "char", "short", "int", "long", "float", "double", "signed", "unsigned",
        "size_t", "int8_t", "int16_t", "int32_t", "int64_t", "uint8_t", "uint16_t", "uint32_t",
        "uint64_t", "string", "vector", "map", "unordered_map", "set", "unique_ptr", "shared_ptr"
    )
    private val CSHARP_KEYWORDS = setOf(
        "using", "namespace", "class", "struct", "interface", "record", "enum", "public", "private",
        "protected", "internal", "static", "readonly", "const", "abstract", "virtual", "override",
        "sealed", "async", "await", "if", "else", "switch", "case", "default", "for", "foreach",
        "while", "do", "break", "continue", "return", "try", "catch", "finally", "throw", "new",
        "this", "base", "null", "true", "false", "var", "in", "out", "ref", "is", "as", "get", "set"
    )
    private val CSHARP_TYPES = setOf(
        "void", "bool", "byte", "sbyte", "short", "ushort", "int", "uint", "long", "ulong",
        "float", "double", "decimal", "char", "string", "object", "Task", "List", "Dictionary",
        "IEnumerable", "IReadOnlyList"
    )
}
