package com.filevista.app.engine.code

enum class StructuredNodeType {
    OBJECT,
    ARRAY,
    STRING,
    NUMBER,
    BOOLEAN,
    NULL
}

data class StructuredNode(
    val id: String,
    val key: String,
    val valuePreview: String,
    val type: StructuredNodeType,
    val depth: Int,
    val path: String,
    val childCount: Int,
    val hasChildren: Boolean,
    val children: List<StructuredNode> = emptyList()
)

sealed interface StructuredParseResult {
    data class Success(
        val roots: List<StructuredNode>,
        val totalNodes: Int,
        val truncated: Boolean = false
    ) : StructuredParseResult

    data class Error(val message: String) : StructuredParseResult
}

/**
 * Pure Kotlin recursive-descent JSON and indentation-based YAML tree parser.
 * Zero Android dependencies so it runs directly inside JVM unit tests.
 */
object StructuredTreeParser {
    const val MAX_DEPTH = 64
    const val MAX_NODES = 5_000
    private const val MAX_PREVIEW_CHARS = 120

    fun parseJson(source: String): StructuredParseResult {
        if (source.isBlank()) {
            return StructuredParseResult.Error("JSON document is empty.")
        }
        return try {
            val parser = JsonReader(source)
            val root = parser.parseRoot()
            parser.skipWhitespace()
            if (!parser.isAtEnd()) {
                return StructuredParseResult.Error("Unexpected trailing content after JSON root.")
            }
            StructuredParseResult.Success(
                roots = listOf(root),
                totalNodes = parser.nodeCount,
                truncated = parser.truncated
            )
        } catch (error: ParseLimitException) {
            StructuredParseResult.Error(error.message ?: "JSON exceeds safe tree limits.")
        } catch (error: JsonSyntaxException) {
            StructuredParseResult.Error(error.message ?: "Invalid JSON syntax.")
        }
    }

    fun parseYaml(source: String): StructuredParseResult {
        if (source.isBlank()) {
            return StructuredParseResult.Error("YAML document is empty.")
        }
        val lines = source.removePrefix("\uFEFF").split('\n').mapIndexedNotNull { idx, raw ->
            val trimmedEnd = raw.trimEnd('\r')
            val trimmed = trimmedEnd.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed == "---" || trimmed == "...") {
                null
            } else {
                val indent = countLeadingSpaces(trimmedEnd)
                if (indent < 0) {
                    return StructuredParseResult.Error("YAML line ${idx + 1} uses tabs for indentation.")
                }
                YamlLine(lineNumber = idx + 1, indent = indent, text = trimmed)
            }
        }
        if (lines.isEmpty()) {
            return StructuredParseResult.Error("YAML document contains no structured entries.")
        }

        return try {
            val builder = YamlTreeBuilder(lines)
            val roots = builder.parseRoot()
            StructuredParseResult.Success(
                roots = roots,
                totalNodes = builder.nodeCount,
                truncated = builder.truncated
            )
        } catch (error: ParseLimitException) {
            StructuredParseResult.Error(error.message ?: "YAML exceeds safe tree limits.")
        } catch (error: YamlSyntaxException) {
            StructuredParseResult.Error(error.message ?: "Invalid YAML syntax.")
        }
    }

    /**
     * Iterative DFS returning only currently visible nodes for [expandedIds].
     * Safe for deep trees without recursion stack growth.
     */
    fun flattenVisible(
        roots: List<StructuredNode>,
        expandedIds: Set<String>
    ): List<StructuredNode> {
        val result = ArrayList<StructuredNode>()
        val stack = ArrayDeque<StructuredNode>()
        for (i in roots.lastIndex downTo 0) {
            stack.addLast(roots[i])
        }
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            result.add(node)
            if (node.hasChildren && node.id in expandedIds) {
                for (i in node.children.lastIndex downTo 0) {
                    stack.addLast(node.children[i])
                }
            }
        }
        return result
    }

    private fun countLeadingSpaces(line: String): Int {
        var count = 0
        for (ch in line) {
            when (ch) {
                ' ' -> count++
                '\t' -> return -1
                else -> break
            }
        }
        return count
    }

    private class ParseLimitException(message: String) : RuntimeException(message)
    private class JsonSyntaxException(message: String) : RuntimeException(message)
    private class YamlSyntaxException(message: String) : RuntimeException(message)

    private class JsonReader(private val source: String) {
        private var index = 0
        var nodeCount = 0
            private set
        var truncated = false
            private set

        init {
            if (source.startsWith("\uFEFF")) index = 1
        }

        fun parseRoot(): StructuredNode = parseValue(key = "root", path = "$", depth = 0)

        fun isAtEnd(): Boolean = index >= source.length

        fun skipWhitespace() {
            while (index < source.length) {
                val ch = source[index]
                if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') index++ else break
            }
        }

        private fun parseValue(key: String, path: String, depth: Int): StructuredNode {
            if (depth > MAX_DEPTH) {
                throw ParseLimitException("JSON nesting exceeds maximum depth of $MAX_DEPTH.")
            }
            skipWhitespace()
            if (index >= source.length) {
                throw JsonSyntaxException("Unexpected end of JSON input at $path.")
            }
            return when (source[index]) {
                '{' -> parseObject(key, path, depth)
                '[' -> parseArray(key, path, depth)
                '"' -> {
                    val str = readString()
                    countNode()
                    StructuredNode(
                        id = path,
                        key = key,
                        valuePreview = truncatePreview("\"$str\""),
                        type = StructuredNodeType.STRING,
                        depth = depth,
                        path = path,
                        childCount = 0,
                        hasChildren = false
                    )
                }
                't' -> {
                    expectLiteral("true")
                    countNode()
                    StructuredNode(path, key, "true", StructuredNodeType.BOOLEAN, depth, path, 0, false)
                }
                'f' -> {
                    expectLiteral("false")
                    countNode()
                    StructuredNode(path, key, "false", StructuredNodeType.BOOLEAN, depth, path, 0, false)
                }
                'n' -> {
                    expectLiteral("null")
                    countNode()
                    StructuredNode(path, key, "null", StructuredNodeType.NULL, depth, path, 0, false)
                }
                '-', in '0'..'9' -> {
                    val num = readNumber()
                    countNode()
                    StructuredNode(path, key, num, StructuredNodeType.NUMBER, depth, path, 0, false)
                }
                else -> throw JsonSyntaxException("Unexpected character '${source[index]}' at position $index.")
            }
        }

        private fun parseObject(key: String, path: String, depth: Int): StructuredNode {
            expectChar('{')
            countNode()
            val children = mutableListOf<StructuredNode>()
            skipWhitespace()
            if (index < source.length && source[index] == '}') {
                index++
                return StructuredNode(path, key, "{0 keys}", StructuredNodeType.OBJECT, depth, path, 0, false)
            }
            while (true) {
                skipWhitespace()
                if (index >= source.length || source[index] != '"') {
                    throw JsonSyntaxException("Expected object key string at position $index.")
                }
                val childKey = readString()
                skipWhitespace()
                expectChar(':')
                val childPath = appendObjectPath(path, childKey)
                if (nodeCount >= MAX_NODES) {
                    truncated = true
                    skipAnyValue(depth + 1)
                } else {
                    children.add(parseValue(childKey, childPath, depth + 1))
                }
                skipWhitespace()
                if (index >= source.length) {
                    throw JsonSyntaxException("Unclosed JSON object at $path.")
                }
                val sep = source[index]
                if (sep == ',') {
                    index++
                } else if (sep == '}') {
                    index++
                    break
                } else {
                    throw JsonSyntaxException("Expected ',' or '}' in object at position $index.")
                }
            }
            val label = if (children.size == 1) "{1 key}" else "{${children.size} keys}"
            return StructuredNode(
                id = path,
                key = key,
                valuePreview = if (truncated) "$label (truncated)" else label,
                type = StructuredNodeType.OBJECT,
                depth = depth,
                path = path,
                childCount = children.size,
                hasChildren = children.isNotEmpty(),
                children = children
            )
        }

        private fun parseArray(key: String, path: String, depth: Int): StructuredNode {
            expectChar('[')
            countNode()
            val children = mutableListOf<StructuredNode>()
            var elemIndex = 0
            skipWhitespace()
            if (index < source.length && source[index] == ']') {
                index++
                return StructuredNode(path, key, "[0 items]", StructuredNodeType.ARRAY, depth, path, 0, false)
            }
            while (true) {
                val childPath = "$path[$elemIndex]"
                if (nodeCount >= MAX_NODES) {
                    truncated = true
                    skipAnyValue(depth + 1)
                } else {
                    children.add(parseValue("[$elemIndex]", childPath, depth + 1))
                }
                elemIndex++
                skipWhitespace()
                if (index >= source.length) {
                    throw JsonSyntaxException("Unclosed JSON array at $path.")
                }
                val sep = source[index]
                if (sep == ',') {
                    index++
                } else if (sep == ']') {
                    index++
                    break
                } else {
                    throw JsonSyntaxException("Expected ',' or ']' in array at position $index.")
                }
            }
            val label = if (children.size == 1) "[1 item]" else "[${children.size} items]"
            return StructuredNode(
                id = path,
                key = key,
                valuePreview = if (truncated) "$label (truncated)" else label,
                type = StructuredNodeType.ARRAY,
                depth = depth,
                path = path,
                childCount = children.size,
                hasChildren = children.isNotEmpty(),
                children = children
            )
        }

        private fun skipAnyValue(depth: Int) {
            if (depth > MAX_DEPTH) {
                throw ParseLimitException("JSON nesting exceeds maximum depth of $MAX_DEPTH.")
            }
            skipWhitespace()
            if (index >= source.length) return
            when (source[index]) {
                '{' -> {
                    index++
                    var braceDepth = 1
                    while (index < source.length && braceDepth > 0) {
                        when (source[index]) {
                            '"' -> readString()
                            '{' -> {
                                braceDepth++
                                index++
                            }
                            '}' -> {
                                braceDepth--
                                index++
                            }
                            else -> index++
                        }
                    }
                }
                '[' -> {
                    index++
                    var bracketDepth = 1
                    while (index < source.length && bracketDepth > 0) {
                        when (source[index]) {
                            '"' -> readString()
                            '[' -> {
                                bracketDepth++
                                index++
                            }
                            ']' -> {
                                bracketDepth--
                                index++
                            }
                            else -> index++
                        }
                    }
                }
                '"' -> readString()
                't' -> expectLiteral("true")
                'f' -> expectLiteral("false")
                'n' -> expectLiteral("null")
                '-', in '0'..'9' -> readNumber()
                else -> throw JsonSyntaxException("Unexpected character '${source[index]}' at position $index.")
            }
        }

        private fun readString(): String {
            expectChar('"')
            val sb = StringBuilder()
            while (index < source.length) {
                val ch = source[index++]
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    if (index >= source.length) {
                        throw JsonSyntaxException("Unterminated escape sequence.")
                    }
                    when (val esc = source[index++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (index + 4 > source.length) {
                                throw JsonSyntaxException("Incomplete unicode escape.")
                            }
                            val code = source.substring(index, index + 4).toIntOrNull(16)
                                ?: throw JsonSyntaxException("Invalid unicode escape.")
                            sb.append(code.toChar())
                            index += 4
                        }
                        else -> throw JsonSyntaxException("Invalid escape '\\$esc'.")
                    }
                } else {
                    sb.append(ch)
                }
            }
            throw JsonSyntaxException("Unterminated JSON string.")
        }

        private fun readNumber(): String {
            val start = index
            if (index < source.length && source[index] == '-') index++
            if (index >= source.length || source[index] !in '0'..'9') {
                throw JsonSyntaxException("Invalid number at position $start.")
            }
            if (source[index] == '0') {
                index++
            } else {
                while (index < source.length && source[index] in '0'..'9') index++
            }
            if (index < source.length && source[index] == '.') {
                index++
                if (index >= source.length || source[index] !in '0'..'9') {
                    throw JsonSyntaxException("Invalid fractional number at position $start.")
                }
                while (index < source.length && source[index] in '0'..'9') index++
            }
            if (index < source.length && (source[index] == 'e' || source[index] == 'E')) {
                index++
                if (index < source.length && (source[index] == '+' || source[index] == '-')) index++
                if (index >= source.length || source[index] !in '0'..'9') {
                    throw JsonSyntaxException("Invalid exponent at position $start.")
                }
                while (index < source.length && source[index] in '0'..'9') index++
            }
            return source.substring(start, index)
        }

        private fun expectChar(expected: Char) {
            if (index >= source.length || source[index] != expected) {
                throw JsonSyntaxException("Expected '$expected' at position $index.")
            }
            index++
        }

        private fun expectLiteral(literal: String) {
            if (!source.regionMatches(index, literal, 0, literal.length)) {
                throw JsonSyntaxException("Expected '$literal' at position $index.")
            }
            index += literal.length
        }

        private fun countNode() {
            nodeCount++
        }
    }

    private data class YamlLine(val lineNumber: Int, val indent: Int, val text: String)

    private class YamlTreeBuilder(private val lines: List<YamlLine>) {
        private var pos = 0
        var nodeCount = 0
            private set
        var truncated = false
            private set

        fun parseRoot(): List<StructuredNode> {
            val baseIndent = lines[0].indent
            return parseBlock(baseIndent, parentPath = "$", depth = 0)
        }

        private fun parseBlock(minIndent: Int, parentPath: String, depth: Int): List<StructuredNode> {
            if (depth > MAX_DEPTH) {
                throw ParseLimitException("YAML nesting exceeds maximum depth of $MAX_DEPTH.")
            }
            val nodes = mutableListOf<StructuredNode>()
            var arrayIndex = 0
            while (pos < lines.size) {
                val line = lines[pos]
                if (line.indent < minIndent) break
                if (line.indent > minIndent) {
                    throw YamlSyntaxException("Unexpected indentation on line ${line.lineNumber}.")
                }
                if (nodeCount >= MAX_NODES) {
                    truncated = true
                    // Stop walking immediately so indented children of the skipped entry
                    // never trigger a spurious "Unexpected indentation" error while unwinding.
                    pos = lines.size
                    break
                }

                if (line.text == "-" || line.text.startsWith("- ")) {
                    val rest = line.text.removePrefix("-").trim()
                    val itemKey = "[$arrayIndex]"
                    val itemPath = "$parentPath[$arrayIndex]"
                    arrayIndex++
                    pos++
                    nodes.add(parseSequenceItem(itemKey, itemPath, rest, line.indent, depth))
                } else {
                    val kv = splitYamlKeyValue(line.text)
                        ?: throw YamlSyntaxException("Expected mapping entry on line ${line.lineNumber}.")
                    val (key, rawValue) = kv
                    val nodePath = appendObjectPath(parentPath, key)
                    pos++
                    if (rawValue.isEmpty()) {
                        val children = if (pos < lines.size && lines[pos].indent > line.indent) {
                            parseBlock(lines[pos].indent, nodePath, depth + 1)
                        } else {
                            emptyList()
                        }
                        val isArray = children.isNotEmpty() && children.all { it.key.startsWith("[") && it.key.endsWith("]") }
                        val type = if (isArray) StructuredNodeType.ARRAY else StructuredNodeType.OBJECT
                        val preview = if (isArray) {
                            if (children.size == 1) "[1 item]" else "[${children.size} items]"
                        } else {
                            if (children.size == 1) "{1 key}" else "{${children.size} keys}"
                        }
                        countNode()
                        nodes.add(
                            StructuredNode(
                                id = nodePath,
                                key = key,
                                valuePreview = if (truncated) "$preview (truncated)" else preview,
                                type = type,
                                depth = depth,
                                path = nodePath,
                                childCount = children.size,
                                hasChildren = children.isNotEmpty(),
                                children = children
                            )
                        )
                    } else {
                        nodes.add(makeScalarOrInlineNode(key, nodePath, stripInlineComment(rawValue), depth))
                    }
                }
            }
            return nodes
        }

        private fun parseSequenceItem(
            itemKey: String,
            itemPath: String,
            rest: String,
            dashIndent: Int,
            depth: Int
        ): StructuredNode {
            if (rest.isEmpty()) {
                val children = if (pos < lines.size && lines[pos].indent > dashIndent && nodeCount < MAX_NODES) {
                    parseBlock(lines[pos].indent, itemPath, depth + 1)
                } else {
                    emptyList()
                }
                countNode()
                val preview = if (children.size == 1) "{1 key}" else "{${children.size} keys}"
                return StructuredNode(
                    id = itemPath,
                    key = itemKey,
                    valuePreview = preview,
                    type = StructuredNodeType.OBJECT,
                    depth = depth,
                    path = itemPath,
                    childCount = children.size,
                    hasChildren = children.isNotEmpty(),
                    children = children
                )
            }
            val inlineKv = splitYamlKeyValue(rest)
            if (inlineKv != null) {
                val (k, v) = inlineKv
                val firstChildPath = appendObjectPath(itemPath, k)
                val children = mutableListOf<StructuredNode>()
                if (v.isEmpty()) {
                    val nested = if (pos < lines.size && lines[pos].indent > dashIndent && nodeCount < MAX_NODES) {
                        parseBlock(lines[pos].indent, firstChildPath, depth + 2)
                    } else {
                        emptyList()
                    }
                    countNode()
                    children.add(
                        StructuredNode(
                            id = firstChildPath,
                            key = k,
                            valuePreview = if (nested.size == 1) "{1 key}" else "{${nested.size} keys}",
                            type = StructuredNodeType.OBJECT,
                            depth = depth + 1,
                            path = firstChildPath,
                            childCount = nested.size,
                            hasChildren = nested.isNotEmpty(),
                            children = nested
                        )
                    )
                } else {
                    children.add(makeScalarOrInlineNode(k, firstChildPath, stripInlineComment(v), depth + 1))
                }
                if (pos < lines.size && lines[pos].indent > dashIndent && nodeCount < MAX_NODES) {
                    children.addAll(parseBlock(lines[pos].indent, itemPath, depth + 1))
                }
                countNode()
                val preview = if (children.size == 1) "{1 key}" else "{${children.size} keys}"
                return StructuredNode(
                    id = itemPath,
                    key = itemKey,
                    valuePreview = preview,
                    type = StructuredNodeType.OBJECT,
                    depth = depth,
                    path = itemPath,
                    childCount = children.size,
                    hasChildren = children.isNotEmpty(),
                    children = children
                )
            }
            return makeScalarOrInlineNode(itemKey, itemPath, stripInlineComment(rest), depth)
        }

        private fun makeScalarOrInlineNode(
            key: String,
            path: String,
            rawValue: String,
            depth: Int
        ): StructuredNode {
            if (rawValue.startsWith("[") && rawValue.endsWith("]")) {
                val inner = rawValue.substring(1, rawValue.length - 1).trim()
                val items = if (inner.isEmpty()) emptyList() else inner.split(',').map { it.trim() }
                val children = items.mapIndexed { idx, elem ->
                    makeScalarNode("[$idx]", "$path[$idx]", elem, depth + 1)
                }
                countNode()
                return StructuredNode(
                    id = path,
                    key = key,
                    valuePreview = if (children.size == 1) "[1 item]" else "[${children.size} items]",
                    type = StructuredNodeType.ARRAY,
                    depth = depth,
                    path = path,
                    childCount = children.size,
                    hasChildren = children.isNotEmpty(),
                    children = children
                )
            }
            return makeScalarNode(key, path, rawValue, depth)
        }

        private fun makeScalarNode(
            key: String,
            path: String,
            raw: String,
            depth: Int
        ): StructuredNode {
            countNode()
            val lower = raw.lowercase()
            val (type, preview) = when {
                raw.startsWith("\"") && raw.endsWith("\"") && raw.length >= 2 ->
                    StructuredNodeType.STRING to raw
                raw.startsWith("'") && raw.endsWith("'") && raw.length >= 2 ->
                    StructuredNodeType.STRING to "\"${raw.substring(1, raw.length - 1)}\""
                lower == "null" || raw == "~" -> StructuredNodeType.NULL to "null"
                lower == "true" || lower == "false" -> StructuredNodeType.BOOLEAN to lower
                raw.toDoubleOrNull() != null -> StructuredNodeType.NUMBER to raw
                else -> StructuredNodeType.STRING to raw
            }
            return StructuredNode(
                id = path,
                key = key,
                valuePreview = truncatePreview(preview),
                type = type,
                depth = depth,
                path = path,
                childCount = 0,
                hasChildren = false
            )
        }

        private fun splitYamlKeyValue(text: String): Pair<String, String>? {
            var inQuote: Char? = null
            for (i in text.indices) {
                val ch = text[i]
                if (inQuote != null) {
                    if (ch == '\\' && inQuote == '"' && i + 1 < text.length) continue
                    if (ch == inQuote) inQuote = null
                    continue
                }
                if (ch == '"' || ch == '\'') {
                    inQuote = ch
                } else if (ch == ':' && (i + 1 >= text.length || text[i + 1] == ' ' || text[i + 1] == '\t')) {
                    val key = text.substring(0, i).trim().trim('"', '\'')
                    if (key.isEmpty()) return null
                    val value = text.substring(i + 1).trim()
                    return key to value
                }
            }
            return null
        }

        private fun countNode() {
            if (nodeCount < MAX_NODES) {
                nodeCount++
            } else {
                truncated = true
            }
        }

        private fun stripInlineComment(value: String): String {
            var inQuote: Char? = null
            for (i in value.indices) {
                val ch = value[i]
                if (inQuote != null) {
                    if (ch == inQuote) inQuote = null
                    continue
                }
                if (ch == '"' || ch == '\'') {
                    inQuote = ch
                } else if (ch == '#' && i > 0 && (value[i - 1] == ' ' || value[i - 1] == '\t')) {
                    return value.substring(0, i).trimEnd()
                }
            }
            return value
        }
    }

    private fun appendObjectPath(base: String, key: String): String {
        val simpleIdentifier = key.isNotEmpty() &&
            (key[0] in 'a'..'z' || key[0] in 'A'..'Z' || key[0] == '_') &&
            key.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }
        return if (simpleIdentifier) {
            "$base.$key"
        } else {
            "$base[\"${key.replace("\\", "\\\\").replace("\"", "\\\"")}\"]"
        }
    }

    private fun truncatePreview(value: String): String =
        if (value.length <= MAX_PREVIEW_CHARS) value else value.take(MAX_PREVIEW_CHARS - 1) + "…"
}
