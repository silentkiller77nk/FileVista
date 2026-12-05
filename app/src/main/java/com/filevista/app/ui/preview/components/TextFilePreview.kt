package com.filevista.app.ui.preview.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.filevista.app.data.preview.PreviewContent

@Composable
fun TextFilePreview(content: PreviewContent.Text, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize()) {
        content.warning?.let { warning ->
            Text(
                text = warning,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Text(
                text = if (content.language == null || content.isHtml) {
                    buildAnnotatedString { append(content.value) }
                } else {
                    highlightSource(content.value, content.language)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = if (content.language == null || content.isHtml) {
                        FontFamily.Default
                    } else {
                        FontFamily.Monospace
                    }
                )
            )
        }
        if (content.truncated) {
            Text(
                text = "Preview limited to the first 512 KB.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

private fun highlightSource(source: String, language: String) = buildAnnotatedString {
    append(source)
    val commentColor = Color(0xFF6B7280)
    val stringColor = Color(0xFF059669)
    val keywordColor = Color(0xFF7C3AED)
    val numberColor = Color(0xFF2563EB)
    val stringOrComment = Regex(
        """(?s)(//[^\n]*|/\*.*?\*/|<!--.*?-->|# [^\n]*|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`)"""
    )
    val occupied = mutableListOf<IntRange>()
    stringOrComment.findAll(source).forEach { match ->
        val value = match.value
        val color = if (
            value.startsWith("//") || value.startsWith("/*") ||
            value.startsWith("<!--") || value.startsWith("# ")
        ) {
            commentColor
        } else {
            stringColor
        }
        addStyle(SpanStyle(color = color), match.range.first, match.range.last + 1)
        occupied.add(match.range)
    }
    val keywords = when (language.lowercase()) {
        "json" -> Regex("""\b(true|false|null)\b""")
        "xml", "html" -> Regex("""</?[\w:-]+|[\w:-]+(?==)""")
        "sql" -> Regex(
            """\b(select|from|where|join|insert|into|values|update|set|delete|create|table|order|by|group|limit|as|and|or|null|not)\b""",
            RegexOption.IGNORE_CASE
        )
        else -> Regex(
            """\b(class|object|fun|val|var|const|let|function|return|if|else|for|while|import|from|def|async|await|public|private|static|void|new|true|false|null|None|self|this|package|extends|implements|try|catch|throw|SELECT|FROM|WHERE)\b"""
        )
    }
    keywords.findAll(source).forEach { match ->
        if (occupied.none { match.range.first in it }) {
            addStyle(SpanStyle(color = keywordColor), match.range.first, match.range.last + 1)
            occupied.add(match.range)
        }
    }
    Regex("""\b\d+(?:\.\d+)?\b""").findAll(source).forEach { match ->
        if (occupied.none { match.range.first in it }) {
            addStyle(SpanStyle(color = numberColor), match.range.first, match.range.last + 1)
        }
    }
}
