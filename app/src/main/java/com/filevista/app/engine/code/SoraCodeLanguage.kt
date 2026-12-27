package com.filevista.app.engine.code

import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.SpanFactory
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle

/**
 * Sora Editor language adapter powered by [CodeTokenLexer].
 * Performs O(n) single-pass per-line highlighting with cross-line block-comment state
 * and brace/bracket code-folding blocks.
 */
class SoraCodeLanguage(
    val codeLanguage: CodeLanguage
) : EmptyLanguage() {

    private val manager = CodeAnalyzeManager(codeLanguage)

    override fun getAnalyzeManager(): AnalyzeManager = manager

    private class CodeAnalyzeManager(
        private val language: CodeLanguage
    ) : SimpleAnalyzeManager<Unit>() {

        private data class FoldStart(val delimiter: Char, val line: Int, val column: Int)

        override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
            val totalLength = text.length
            val lineCountEstimate = estimateLineCount(text)
            val spansBuilder = MappedSpans.Builder(lineCountEstimate)
            val styles = Styles()
            val foldStack = ArrayDeque<FoldStart>()
            val supportsFolding = language != CodeLanguage.YAML &&
                language != CodeLanguage.LOG &&
                language != CodeLanguage.PLAIN &&
                language != CodeLanguage.XML &&
                language != CodeLanguage.HTML

            var lineIndex = 0
            var lineStart = 0
            var inBlockComment = false
            var blockCount = 0

            while (lineStart <= totalLength) {
                if (delegate.isCancelled) {
                    return Styles(MappedSpans.Builder().build())
                }

                var lineEnd = lineStart
                while (lineEnd < totalLength && text[lineEnd] != '\n') {
                    lineEnd++
                }
                val contentEnd = if (lineEnd > lineStart && text[lineEnd - 1] == '\r') {
                    lineEnd - 1
                } else {
                    lineEnd
                }

                val slice = SliceCharSequence(text, lineStart, contentEnd)
                if (slice.length > MAX_HIGHLIGHT_LINE_LENGTH) {
                    // WHY: Extremely long minified lines (e.g. 1.8 MB single-line JSON) stall
                    // span creation and canvas rendering; keep them plain without regex/token work.
                    spansBuilder.addIfNeeded(
                        lineIndex,
                        0,
                        TextStyle.makeStyle(CodeStudioSchemes.colorIdFor(CodeTokenType.NORMAL))
                    )
                } else {
                    val lexResult = CodeTokenLexer.tokenizeLine(slice, language, inBlockComment)
                    inBlockComment = lexResult.endsInBlockComment

                    if (lexResult.tokens.isEmpty()) {
                        spansBuilder.addIfNeeded(
                            lineIndex,
                            0,
                            TextStyle.makeStyle(CodeStudioSchemes.colorIdFor(CodeTokenType.NORMAL))
                        )
                    } else {
                        for (token in lexResult.tokens) {
                            val colorId = CodeStudioSchemes.colorIdFor(token.type)
                            val bold = token.type == CodeTokenType.KEYWORD || token.type == CodeTokenType.LOG_ERROR
                            val italic = token.type == CodeTokenType.COMMENT
                            val style = TextStyle.makeStyle(colorId, 0, bold, italic, false)
                            spansBuilder.add(lineIndex, SpanFactory.obtain(token.start, style))

                            if (supportsFolding &&
                                token.type == CodeTokenType.PUNCTUATION &&
                                blockCount < MAX_FOLD_BLOCKS
                            ) {
                                for (pos in token.start until token.end) {
                                    val ch = slice[pos]
                                    when (ch) {
                                        '{', '[' -> foldStack.addLast(FoldStart(ch, lineIndex, pos))
                                        '}', ']' -> {
                                            val expected = if (ch == '}') '{' else '['
                                            if (foldStack.isNotEmpty() && foldStack.last().delimiter == expected) {
                                                val open = foldStack.removeLast()
                                                if (lineIndex > open.line) {
                                                    val block = CodeBlock().apply {
                                                        startLine = open.line
                                                        startColumn = open.column
                                                        endLine = lineIndex
                                                        endColumn = pos
                                                        toBottomOfEndLine = true
                                                    }
                                                    styles.addCodeBlock(block)
                                                    blockCount++
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                lineIndex++
                if (lineEnd >= totalLength) break
                lineStart = lineEnd + 1
            }

            spansBuilder.addNormalIfNull()
            spansBuilder.determine(lineIndex)
            styles.spans = spansBuilder.build()
            styles.finishBuilding()
            return styles
        }

        private fun estimateLineCount(text: StringBuilder): Int {
            var count = 1
            for (i in 0 until text.length) {
                if (text[i] == '\n') count++
            }
            return count
        }
    }

    private class SliceCharSequence(
        private val source: CharSequence,
        private val startOffset: Int,
        private val endOffset: Int
    ) : CharSequence {
        override val length: Int = (endOffset - startOffset).coerceAtLeast(0)

        override fun get(index: Int): Char = source[startOffset + index]

        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
            SliceCharSequence(source, startOffset + startIndex, startOffset + endIndex)

        override fun toString(): String = source.subSequence(startOffset, endOffset).toString()
    }

    private companion object {
        const val MAX_FOLD_BLOCKS = 2_000
        const val MAX_HIGHLIGHT_LINE_LENGTH = 10_000
    }
}
