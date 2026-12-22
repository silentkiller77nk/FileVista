package com.filevista.app.ui.preview.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.preview.DocxParser
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.TestTags

@Composable
fun DocxPreview(content: PreviewContent.Docx, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_DOCX)
    ) {
        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(content.blocks) { block ->
                    val style = when (block.headingLevel) {
                        1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                        3 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        else -> MaterialTheme.typography.bodyMedium
                    }
                    val blockModifier = if (block.headingLevel != null) {
                        Modifier
                            .fillMaxWidth()
                            .semantics { heading() }
                    } else {
                        Modifier.fillMaxWidth()
                    }
                    Text(
                        text = block.text,
                        style = style,
                        modifier = blockModifier
                    )
                }
            }
        }
        if (content.truncated) {
            Text(
                text = stringResource(R.string.preview_docx_truncated, DocxParser.DEFAULT_MAX_BLOCKS),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
