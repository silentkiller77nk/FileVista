package com.filevista.app.ui.preview.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.data.preview.XlsxParser

@Composable
fun XlsxPreview(content: PreviewContent.Xlsx, modifier: Modifier = Modifier) {
    var selectedSheetIndex by remember(content) { mutableIntStateOf(0) }
    val safeIndex = selectedSheetIndex.coerceIn(0, (content.sheets.size - 1).coerceAtLeast(0))
    val activeSheet = content.sheets.getOrNull(safeIndex)

    Column(modifier = modifier.fillMaxSize()) {
        if (content.sheets.size > 1) {
            ScrollableTabRow(
                selectedTabIndex = safeIndex,
                edgePadding = 12.dp
            ) {
                content.sheets.forEachIndexed { index, sheet ->
                    Tab(
                        selected = index == safeIndex,
                        onClick = { selectedSheetIndex = index },
                        text = { Text(sheet.name, maxLines = 1) }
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
                    text = "This sheet is empty.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .verticalScroll(rememberScrollState())
            ) {
                activeSheet.rows.forEachIndexed { rowIndex, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        row.forEach { cell ->
                            Surface(
                                modifier = Modifier.width(160.dp),
                                color = if (rowIndex == 0) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ) {
                                Text(
                                    text = cell,
                                    modifier = Modifier
                                        .width(160.dp)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    maxLines = 3,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (rowIndex == 0) FontWeight.Bold else FontWeight.Normal
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val limitMessages = buildList {
            if (content.sheetsTruncated) {
                add("Showing first ${content.sheets.size} sheets.")
            }
            if (activeSheet?.truncated == true) {
                add("Sheet preview limited to ${XlsxParser.DEFAULT_MAX_ROWS} rows and ${XlsxParser.DEFAULT_MAX_COLUMNS} columns.")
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
