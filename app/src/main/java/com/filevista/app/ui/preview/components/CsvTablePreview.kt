package com.filevista.app.ui.preview.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.TestTags

@Composable
fun CsvTablePreview(content: PreviewContent.Csv, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_CSV_TABLE)
    ) {
        VirtualizedTableGrid(
            rows = content.rows,
            modifier = Modifier.weight(1f)
        )
        if (content.truncated) {
            Text(
                text = stringResource(R.string.preview_csv_truncated),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
