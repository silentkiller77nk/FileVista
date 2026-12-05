package com.filevista.app.ui.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun MarkdownEditorPreview(source: String, modifier: Modifier = Modifier) {
    val lines = remember(source) { parseMarkdownLines(source) }
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "Basic preview. Raw HTML is displayed as text.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        SelectionContainer {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 16.dp,
                    vertical = 8.dp
                )
            ) {
                itemsIndexed(lines.items, key = { index, _ -> index }) { _, line ->
                    when (line.kind) {
                        MarkdownLineKind.CODE -> Surface(
                            modifier = Modifier.padding(vertical = 2.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = line.text.ifEmpty { " " },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        MarkdownLineKind.HEADING -> Text(
                            text = line.text,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                        else -> Text(
                            text = line.text.ifEmpty { " " },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
        if (lines.truncated) {
            Text(
                text = "Preview limited to the first 5,000 lines.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

private data class MarkdownLine(
    val text: String,
    val kind: MarkdownLineKind
)

private enum class MarkdownLineKind {
    BODY,
    HEADING,
    CODE
}

private data class MarkdownLines(
    val items: List<MarkdownLine>,
    val truncated: Boolean
)

private fun parseMarkdownLines(source: String): MarkdownLines {
    val sourceLines = source.lineSequence().take(MAX_MARKDOWN_LINES + 1).toList()
    val truncated = sourceLines.size > MAX_MARKDOWN_LINES
    val items = mutableListOf<MarkdownLine>()
    var inCodeBlock = false
    sourceLines.take(MAX_MARKDOWN_LINES).forEach { line ->
        if (line.trimStart().startsWith("```")) {
            inCodeBlock = !inCodeBlock
        } else if (inCodeBlock) {
            items.add(MarkdownLine(line, MarkdownLineKind.CODE))
        } else {
            val heading = line.takeWhile { it == '#' }.length.coerceIn(0, 6)
            val value = when {
                heading > 0 && line.getOrNull(heading) == ' ' -> line.drop(heading + 1)
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ") ->
                    "•  ${line.drop(2)}"
                line.startsWith("> ") -> "›  ${line.drop(2)}"
                else -> line
            }
            items.add(
                MarkdownLine(
                    value,
                    if (heading > 0 && line.getOrNull(heading) == ' ') {
                        MarkdownLineKind.HEADING
                    } else {
                        MarkdownLineKind.BODY
                    }
                )
            )
        }
    }
    return MarkdownLines(items, truncated)
}

private const val MAX_MARKDOWN_LINES = 5_000
