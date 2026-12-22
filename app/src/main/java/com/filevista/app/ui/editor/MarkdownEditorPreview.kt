package com.filevista.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun MarkdownEditorPreview(
    source: String,
    modifier: Modifier = Modifier,
    showPreviewNotice: Boolean = true
) {
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val linkColor = MaterialTheme.colorScheme.primary
    var parsed by remember(source) { mutableStateOf(MarkdownDocument(emptyList(), false)) }
    LaunchedEffect(source, inlineCodeBg, linkColor) {
        parsed = withContext(Dispatchers.Default) {
            parseMarkdownDocument(source, inlineCodeBg, linkColor)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (showPreviewNotice) {
            Text(
                text = stringResource(R.string.markdown_preview_notice),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(parsed.blocks, key = { index, _ -> index }) { _, block ->
                    when (block) {
                        is MarkdownBlock.CodeBlock -> Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = block.code.ifEmpty { " " },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        is MarkdownBlock.Heading -> {
                            val style = when (block.level) {
                                1 -> MaterialTheme.typography.headlineSmall
                                2 -> MaterialTheme.typography.titleLarge
                                3 -> MaterialTheme.typography.titleMedium
                                else -> MaterialTheme.typography.titleSmall
                            }
                            Text(
                                text = block.text,
                                style = style,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 2.dp)
                                    .semantics { heading() }
                            )
                        }

                        is MarkdownBlock.Quote -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(2.dp)
                                    )
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = block.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 2.dp)
                            )
                        }

                        is MarkdownBlock.ListItem -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (block.indentLevel * 12 + 4).dp, top = 1.dp, bottom = 1.dp)
                        ) {
                            Text(
                                text = block.marker,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = block.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        MarkdownBlock.Divider -> HorizontalDivider(
                            modifier = Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outline
                        )

                        is MarkdownBlock.Paragraph -> {
                            if (block.text.isEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                            } else {
                                Text(
                                    text = block.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
        if (parsed.truncated) {
            Text(
                text = stringResource(R.string.markdown_preview_truncated),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: AnnotatedString) : MarkdownBlock
    data class Paragraph(val text: AnnotatedString) : MarkdownBlock
    data class Quote(val text: AnnotatedString) : MarkdownBlock
    data class ListItem(val marker: String, val text: AnnotatedString, val indentLevel: Int) : MarkdownBlock
    data class CodeBlock(val code: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

private data class MarkdownDocument(
    val blocks: List<MarkdownBlock>,
    val truncated: Boolean
)

private fun parseMarkdownDocument(
    source: String,
    inlineCodeBg: androidx.compose.ui.graphics.Color,
    linkColor: androidx.compose.ui.graphics.Color
): MarkdownDocument {
    val sourceLines = source.lineSequence().take(MAX_MARKDOWN_LINES + 1).toList()
    val truncated = sourceLines.size > MAX_MARKDOWN_LINES
    val blocks = mutableListOf<MarkdownBlock>()
    val codeBuffer = StringBuilder()
    var inCodeBlock = false

    fun flushCodeBlock() {
        if (codeBuffer.isNotEmpty()) {
            blocks.add(MarkdownBlock.CodeBlock(codeBuffer.toString().trimEnd('\n')))
            codeBuffer.clear()
        }
    }

    sourceLines.take(MAX_MARKDOWN_LINES).forEach { rawLine ->
        val trimmedStart = rawLine.trimStart()
        if (trimmedStart.startsWith("```") || trimmedStart.startsWith("~~~")) {
            if (inCodeBlock) {
                flushCodeBlock()
                inCodeBlock = false
            } else {
                inCodeBlock = true
            }
        } else if (inCodeBlock) {
            if (codeBuffer.isNotEmpty()) codeBuffer.append('\n')
            codeBuffer.append(rawLine)
        } else {
            val trimmed = rawLine.trim()
            val headingLevel = trimmedStart.takeWhile { it == '#' }.length
            val orderedMatch = ORDERED_LIST_REGEX.matchEntire(rawLine)
            when {
                trimmed.isEmpty() -> blocks.add(MarkdownBlock.Paragraph(AnnotatedString("")))
                trimmed == "---" || trimmed == "***" || trimmed == "___" ->
                    blocks.add(MarkdownBlock.Divider)
                headingLevel in 1..6 && trimmedStart.getOrNull(headingLevel) == ' ' -> {
                    val headingText = trimmedStart.drop(headingLevel + 1).trimEnd('#').trim()
                    blocks.add(
                        MarkdownBlock.Heading(
                            level = headingLevel,
                            text = formatInlineMarkdown(headingText, inlineCodeBg, linkColor)
                        )
                    )
                }
                trimmedStart.startsWith("> ") -> {
                    val quoteText = trimmedStart.drop(2)
                    blocks.add(
                        MarkdownBlock.Quote(
                            formatInlineMarkdown(quoteText, inlineCodeBg, linkColor)
                        )
                    )
                }
                trimmedStart.startsWith("- ") || trimmedStart.startsWith("* ") || trimmedStart.startsWith("+ ") -> {
                    val leadingSpaces = rawLine.length - trimmedStart.length
                    val indentLevel = (leadingSpaces / 2).coerceIn(0, 4)
                    blocks.add(
                        MarkdownBlock.ListItem(
                            marker = "•",
                            text = formatInlineMarkdown(trimmedStart.drop(2), inlineCodeBg, linkColor),
                            indentLevel = indentLevel
                        )
                    )
                }
                orderedMatch != null -> {
                    val leadingSpaces = orderedMatch.groupValues[1].length
                    val number = orderedMatch.groupValues[2]
                    val body = orderedMatch.groupValues[3]
                    blocks.add(
                        MarkdownBlock.ListItem(
                            marker = "$number.",
                            text = formatInlineMarkdown(body, inlineCodeBg, linkColor),
                            indentLevel = (leadingSpaces / 2).coerceIn(0, 4)
                        )
                    )
                }
                else -> blocks.add(
                    MarkdownBlock.Paragraph(
                        formatInlineMarkdown(rawLine, inlineCodeBg, linkColor)
                    )
                )
            }
        }
    }
    if (inCodeBlock) {
        flushCodeBlock()
    }
    return MarkdownDocument(blocks, truncated)
}

private fun formatInlineMarkdown(
    text: String,
    inlineCodeBg: androidx.compose.ui.graphics.Color,
    linkColor: androidx.compose.ui.graphics.Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = inlineCodeBg
                        )
                    )
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            text.startsWith("__", i) -> {
                val end = text.indexOf("__", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append("__")
                    i += 2
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('*')
                    i++
                }
            }
            text[i] == '[' -> {
                val closeBracket = text.indexOf(']', i + 1)
                if (closeBracket > i + 1 &&
                    closeBracket + 1 < text.length &&
                    text[closeBracket + 1] == '('
                ) {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = text.substring(i + 1, closeBracket)
                        pushStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline
                            )
                        )
                        append(label)
                        pop()
                        i = closeParen + 1
                    } else {
                        append('[')
                        i++
                    }
                } else {
                    append('[')
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private val ORDERED_LIST_REGEX = Regex("""^(\s*)(\d+)\.\s+(.*)$""")
private const val MAX_MARKDOWN_LINES = 5_000
