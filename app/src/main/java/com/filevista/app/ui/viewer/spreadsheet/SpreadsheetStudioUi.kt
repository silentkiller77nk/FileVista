package com.filevista.app.ui.viewer.spreadsheet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.engine.spreadsheet.SpreadsheetHelper
import com.filevista.app.engine.spreadsheet.SpreadsheetSearchMatch
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SEARCH_DEBOUNCE_MS = 150L

private val EMERALD_ACCENT = Color(0xFF10B981)
private val MATCH_BG = Color(0xFFFDE68A)
private val ACTIVE_MATCH_BG = Color(0xFFF59E0B)
private val CELL_WIDTH_DP = 148.dp
private val ROW_NUM_WIDTH_DP = 46.dp
private val HEADER_HEIGHT_DP = 32.dp
private val ROW_MIN_HEIGHT_DP = 34.dp

/**
 * Studio 2 (Spreadsheet Pro) viewer for multi-sheet workbooks (`XLSX`, `ODS`, `XLS`).
 * Preserves [TestTags.PREVIEW_XLSX_TABLE] on the root container.
 */
@Composable
fun WorkbookSpreadsheetStudioUi(
    content: PreviewContent.Xlsx,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetSignature = remember(content.sheets) {
        content.sheets.joinToString("|") { it.name }
    }
    var selectedSheetIndex by rememberSaveable(sheetSignature) { mutableIntStateOf(0) }
    val safeIndex = selectedSheetIndex.coerceIn(0, (content.sheets.size - 1).coerceAtLeast(0))
    val activeSheet = content.sheets.getOrNull(safeIndex)

    SpreadsheetStudioBody(
        rows = activeSheet?.rows.orEmpty(),
        sheets = content.sheets,
        selectedSheetIndex = safeIndex,
        onSelectSheet = { selectedSheetIndex = it },
        sheetsTruncated = content.sheetsTruncated,
        activeSheetTruncated = activeSheet?.truncated == true,
        emptyMessage = stringResource(R.string.preview_xlsx_empty_sheet),
        rootTestTag = TestTags.PREVIEW_XLSX_TABLE,
        searchOpen = searchOpen,
        onCloseSearch = onCloseSearch,
        modifier = modifier
    )
}

/**
 * Studio 2 (Spreadsheet Pro) viewer for delimited tables (`CSV`).
 * Preserves [TestTags.PREVIEW_CSV_TABLE] on the root container.
 */
@Composable
fun CsvSpreadsheetStudioUi(
    content: PreviewContent.Csv,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    SpreadsheetStudioBody(
        rows = content.rows,
        sheets = emptyList(),
        selectedSheetIndex = 0,
        onSelectSheet = {},
        sheetsTruncated = false,
        activeSheetTruncated = content.truncated,
        emptyMessage = "This CSV table is empty.",
        rootTestTag = TestTags.PREVIEW_CSV_TABLE,
        searchOpen = searchOpen,
        onCloseSearch = onCloseSearch,
        modifier = modifier
    )
}

@Composable
private fun SpreadsheetStudioBody(
    rows: List<List<String>>,
    sheets: List<PreviewContent.XlsxSheet>,
    selectedSheetIndex: Int,
    onSelectSheet: (Int) -> Unit,
    sheetsTruncated: Boolean,
    activeSheetTruncated: Boolean,
    emptyMessage: String,
    rootTestTag: String,
    searchOpen: Boolean,
    onCloseSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = FileVistaTheme.colors
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val clipboardManager = LocalClipboardManager.current
    val density = LocalDensity.current

    val columnCount = remember(rows) { rows.maxOfOrNull { it.size } ?: 0 }
    var selectedRow by rememberSaveable(selectedSheetIndex) { mutableIntStateOf(0) }
    var selectedCol by rememberSaveable(selectedSheetIndex) { mutableIntStateOf(0) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeMatchIndex by rememberSaveable { mutableIntStateOf(0) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var showTruncationInfo by rememberSaveable { mutableStateOf(false) }

    val safeRow = if (rows.isEmpty()) 0 else selectedRow.coerceIn(0, rows.lastIndex)
    val safeCol = if (columnCount == 0) 0 else selectedCol.coerceIn(0, columnCount - 1)
    val activeCellValue = rows.getOrNull(safeRow)?.getOrNull(safeCol).orEmpty()
    val activeCellRef = SpreadsheetHelper.cellAddress(safeRow, safeCol)

    val listState = rememberLazyListState()
    val horizontalScrollState = rememberScrollState()

    var matches by remember(rows) { mutableStateOf<List<SpreadsheetSearchMatch>>(emptyList()) }
    LaunchedEffect(rows, searchQuery, searchOpen) {
        if (!searchOpen || searchQuery.isBlank()) {
            matches = emptyList()
            return@LaunchedEffect
        }
        delay(SEARCH_DEBOUNCE_MS)
        matches = withContext(Dispatchers.Default) {
            SpreadsheetHelper.searchRows(rows, searchQuery)
        }
    }
    val matchLookup = remember(matches) {
        matches.withIndex().associate { it.value.rowIndex to it.value.colIndex to it.index }
    }

    LaunchedEffect(searchQuery, selectedSheetIndex) {
        activeMatchIndex = 0
    }
    LaunchedEffect(activeMatchIndex, matches) {
        val target = matches.getOrNull(activeMatchIndex) ?: return@LaunchedEffect
        selectedRow = target.rowIndex
        selectedCol = target.colIndex
        listState.animateScrollToItem(target.rowIndex)
        val colPx = with(density) { (CELL_WIDTH_DP * target.colIndex).roundToPx() }
        horizontalScrollState.animateScrollTo(colPx.coerceAtLeast(0))
    }
    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1_400L)
            copiedFeedback = false
        }
    }

    val activeTint = EMERALD_ACCENT.copy(alpha = if (isDark) 0.22f else 0.12f)
    val zebraColor = if (isDark) Color(0xFF141821) else Color(0xFFF8FAFC)
    val headerBg = if (isDark) Color(0xFF111622) else Color(0xFFF1F5F9)
    val gridBorder = extendedColors.borderHairline

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(extendedColors.canvasBackdrop)
            .testTag(rootTestTag)
    ) {
        // Active Cell Formula/Value Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(extendedColors.chromeSurface)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(EMERALD_ACCENT.copy(alpha = 0.16f))
                    .border(1.dp, EMERALD_ACCENT.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activeCellRef,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = EMERALD_ACCENT
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (copiedFeedback) "Copied to clipboard" else activeCellValue.ifEmpty { "Empty cell" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = if (SpreadsheetHelper.isNumericCell(activeCellValue)) {
                            FontFamily.Monospace
                        } else {
                            FontFamily.Default
                        }
                    ),
                    color = when {
                        copiedFeedback -> EMERALD_ACCENT
                        activeCellValue.isEmpty() -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1
                )
            }
            IconButton(
                onClick = {
                    if (activeCellValue.isNotEmpty()) {
                        clipboardManager.setText(AnnotatedString(activeCellValue))
                        copiedFeedback = true
                    }
                },
                enabled = activeCellValue.isNotEmpty(),
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy cell value",
                    tint = if (activeCellValue.isNotEmpty()) {
                        EMERALD_ACCENT
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = gridBorder)

        // Inline Search Bar
        AnimatedVisibility(visible = searchOpen) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(extendedColors.chromeSurface)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        placeholder = { Text("Find in sheet…") },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (matches.isNotEmpty()) {
                                    activeMatchIndex = (activeMatchIndex + 1) % matches.size
                                }
                            }
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (searchQuery.isBlank()) "" else if (matches.isEmpty()) "0" else "${activeMatchIndex + 1}/${matches.size}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    IconButton(
                        onClick = {
                            if (matches.isNotEmpty()) {
                                activeMatchIndex = (activeMatchIndex - 1 + matches.size) % matches.size
                            }
                        },
                        enabled = matches.isNotEmpty(),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous match")
                    }
                    IconButton(
                        onClick = {
                            if (matches.isNotEmpty()) {
                                activeMatchIndex = (activeMatchIndex + 1) % matches.size
                            }
                        },
                        enabled = matches.isNotEmpty(),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next match")
                    }
                    IconButton(
                        onClick = {
                            searchQuery = ""
                            onCloseSearch()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close search")
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = gridBorder)
            }
        }

        if (rows.isEmpty() || columnCount == 0) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            // Sticky Frozen Column Letters Row (A, B, C...)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(HEADER_HEIGHT_DP)
                    .background(headerBg)
            ) {
                Box(
                    modifier = Modifier
                        .width(ROW_NUM_WIDTH_DP)
                        .height(HEADER_HEIGHT_DP)
                        .border(0.5.dp, gridBorder)
                        .background(headerBg)
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalScrollState)
                ) {
                    for (col in 0 until columnCount) {
                        val isColActive = col == safeCol
                        Box(
                            modifier = Modifier
                                .width(CELL_WIDTH_DP)
                                .height(HEADER_HEIGHT_DP)
                                .background(if (isColActive) activeTint else headerBg)
                                .border(0.5.dp, gridBorder),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = SpreadsheetHelper.columnIndexToLetters(col),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = if (isColActive) EMERALD_ACCENT else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Virtualized Grid Rows with Frozen Row Numbers
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(extendedColors.paperSurface)
            ) {
                itemsIndexed(
                    items = rows,
                    key = { index, _ -> index }
                ) { rowIndex, row ->
                    val isRowHeader = rowIndex == 0
                    val isRowActive = rowIndex == safeRow
                    val rowBg = when {
                        isRowHeader -> if (isDark) Color(0xFF192434) else Color(0xFFECFDF5)
                        rowIndex % 2 == 1 -> zebraColor
                        else -> extendedColors.paperSurface
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Frozen Row Number
                        Box(
                            modifier = Modifier
                                .width(ROW_NUM_WIDTH_DP)
                                .height(ROW_MIN_HEIGHT_DP)
                                .background(if (isRowActive) activeTint else headerBg)
                                .border(0.5.dp, gridBorder),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (rowIndex + 1).toString(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isRowActive) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (isRowActive) EMERALD_ACCENT else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Synchronized Horizontal Data Cells
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(horizontalScrollState)
                        ) {
                            for (colIndex in 0 until columnCount) {
                                val cellText = row.getOrNull(colIndex).orEmpty()
                                val isSelected = isRowActive && colIndex == safeCol
                                val matchIdx = matchLookup[rowIndex to colIndex]
                                val isActiveMatch = matchIdx != null && matchIdx == activeMatchIndex
                                val isNumeric = !isRowHeader && SpreadsheetHelper.isNumericCell(cellText)

                                val cellBg = when {
                                    isActiveMatch -> ACTIVE_MATCH_BG.copy(alpha = 0.72f)
                                    matchIdx != null -> MATCH_BG.copy(alpha = 0.55f)
                                    isSelected -> EMERALD_ACCENT.copy(alpha = if (isDark) 0.25f else 0.14f)
                                    isRowActive || colIndex == safeCol -> rowBg.let {
                                        if (isDark) Color(0xFF17202D) else Color(0xFFF0FDF4)
                                    }
                                    else -> rowBg
                                }
                                val cellTextColor = if (matchIdx != null) {
                                    Color(0xFF111827)
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }

                                Box(
                                    modifier = Modifier
                                        .width(CELL_WIDTH_DP)
                                        .height(ROW_MIN_HEIGHT_DP)
                                        .background(cellBg)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 0.5.dp,
                                            color = if (isSelected) EMERALD_ACCENT else gridBorder
                                        )
                                        .clickable {
                                            selectedRow = rowIndex
                                            selectedCol = colIndex
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = if (isNumeric) {
                                        Alignment.CenterEnd
                                    } else {
                                        Alignment.CenterStart
                                    }
                                ) {
                                    Text(
                                        text = cellText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = if (isNumeric) TextAlign.End else TextAlign.Start,
                                        color = cellTextColor,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (isRowHeader) FontWeight.Bold else FontWeight.Normal,
                                            fontFamily = if (isNumeric) FontFamily.Monospace else FontFamily.Default,
                                            fontFeatureSettings = if (isNumeric) "tnum" else null
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Multi-Sheet Tab Bar & Status Pill
        HorizontalDivider(thickness = 1.dp, color = gridBorder)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = extendedColors.chromeSurface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (sheets.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        sheets.forEachIndexed { index, sheet ->
                            val selected = index == selectedSheetIndex
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    EMERALD_ACCENT.copy(alpha = 0.16f)
                                } else {
                                    Color.Transparent
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) EMERALD_ACCENT else gridBorder
                                ),
                                modifier = Modifier.clickable { onSelectSheet(index) }
                            ) {
                                Text(
                                    text = sheet.name,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) {
                                        EMERALD_ACCENT
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                Text(
                    text = "${rows.size} rows × $columnCount cols",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                if (activeSheetTruncated || sheetsTruncated) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = EMERALD_ACCENT.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, EMERALD_ACCENT.copy(alpha = 0.5f)),
                        modifier = Modifier.clickable { showTruncationInfo = true }
                    ) {
                        Text(
                            text = "Truncated",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = EMERALD_ACCENT,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }

    if (showTruncationInfo) {
        val message = buildString {
            if (activeSheetTruncated) {
                append("Showing first ${rows.size} rows for fast offline viewing.")
            } else {
                append("Additional sheets were omitted for fast offline viewing.")
            }
            if (activeSheetTruncated && sheetsTruncated) {
                append("\nAdditional sheets were also omitted to stay within safe offline memory limits.")
            }
        }
        AlertDialog(
            onDismissRequest = { showTruncationInfo = false },
            title = { Text("Preview limit") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { showTruncationInfo = false }) {
                    Text("Got it")
                }
            }
        )
    }
}
