package com.filevista.app.ui.preview.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.data.preview.XlsxParser
import com.filevista.app.ui.TestTags

@Composable
fun XlsxPreview(content: PreviewContent.Xlsx, modifier: Modifier = Modifier) {
    val sheetSignature = content.sheets.joinToString("|") { it.name }
    var selectedSheetIndex by rememberSaveable(sheetSignature) { mutableIntStateOf(0) }
    val safeIndex = selectedSheetIndex.coerceIn(0, (content.sheets.size - 1).coerceAtLeast(0))
    val activeSheet = content.sheets.getOrNull(safeIndex)

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PREVIEW_XLSX_TABLE)
    ) {
        if (content.sheets.size > 1) {
            ScrollableTabRow(
                selectedTabIndex = safeIndex,
                edgePadding = 12.dp
            ) {
                content.sheets.forEachIndexed { index, sheet ->
                    Tab(
                        selected = index == safeIndex,
                        onClick = { selectedSheetIndex = index },
                        text = {
                            Text(
                                text = sheet.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        } else if (activeSheet != null) {
            Text(
                text = activeSheet.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (activeSheet == null || activeSheet.rows.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.preview_xlsx_empty_sheet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            VirtualizedTableGrid(
                rows = activeSheet.rows,
                modifier = Modifier.weight(1f)
            )
        }

        val limitMessages = buildList {
            if (content.sheetsTruncated) {
                add(stringResource(R.string.preview_xlsx_sheets_truncated, content.sheets.size))
            }
            if (activeSheet?.truncated == true) {
                add(
                    stringResource(
                        R.string.preview_xlsx_rows_truncated,
                        XlsxParser.DEFAULT_MAX_ROWS,
                        XlsxParser.DEFAULT_MAX_COLUMNS
                    )
                )
            }
        }
        if (limitMessages.isNotEmpty()) {
            Text(
                text = limitMessages.joinToString(" "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
