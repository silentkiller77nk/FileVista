package com.filevista.app.ui.preview.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Vertically virtualized spreadsheet/CSV grid sharing a single horizontal [ScrollState]
 * across visible rows. Padding every row to [columnCount] keeps row widths uniform so
 * synchronized horizontal scrolling never clamps early on shorter rows.
 */
@Composable
fun VirtualizedTableGrid(
    rows: List<List<String>>,
    modifier: Modifier = Modifier
) {
    val columnCount = remember(rows) { rows.maxOfOrNull { it.size } ?: 0 }
    val horizontalScrollState = rememberScrollState()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        itemsIndexed(
            items = rows,
            key = { index, _ -> index }
        ) { rowIndex, row ->
            val isHeader = rowIndex == 0
            val cellColor = if (isHeader) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
            val textColor = if (isHeader) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(horizontalScrollState),
                horizontalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                for (colIndex in 0 until columnCount) {
                    val cellValue = row.getOrNull(colIndex).orEmpty()
                    Surface(
                        modifier = Modifier.width(CELL_WIDTH_DP.dp),
                        color = cellColor
                    ) {
                        Text(
                            text = cellValue,
                            modifier = Modifier
                                .width(CELL_WIDTH_DP.dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            color = textColor,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal
                            )
                        )
                    }
                }
            }
        }
    }
}

private const val CELL_WIDTH_DP = 160
