package com.filevista.app.ui.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.model.FileBrowserQuery
import com.filevista.app.data.model.FileCategory
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileSortOrder
import com.filevista.app.data.model.FileType
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.billing.SafeAdBannerSlot
import com.filevista.app.ui.components.FileCard
import com.filevista.app.ui.components.FileGridCard
import com.filevista.app.ui.theme.FileVistaTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    files: List<FileItem>,
    initialCategory: FileCategory,
    onSelectFiles: () -> Unit,
    onFileClick: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
    onToggleFavorite: (FileItem) -> Unit = {},
    onRemoveRecent: (FileItem) -> Unit = {},
    onClearRecent: () -> Unit = {},
    showAdBanner: Boolean = false,
    onAdImpression: () -> Unit = {},
    onUpgradeClick: () -> Unit = {}
) {
    var category by rememberSaveable(initialCategory) { mutableStateOf(initialCategory) }
    var search by rememberSaveable { mutableStateOf("") }
    var sortOrder by rememberSaveable { mutableStateOf(FileSortOrder.MODIFIED) }
    var sortMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var isGridView by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val categories = remember {
        listOf(
            FileCategory.ALL,
            FileCategory.DOCUMENTS,
            FileCategory.CODE,
            FileCategory.IMAGES,
            FileCategory.NOTES,
            FileCategory.SHEETS
        )
    }
    val filteredFiles = remember(files, category, search, sortOrder) {
        FileBrowserQuery.apply(files, category, search, sortOrder)
    }

    val extendedColors = FileVistaTheme.colors
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.FILES_SCREEN),
        containerColor = extendedColors.canvasBackdrop,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = extendedColors.chromeSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.files_title),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (files.size == 1) {
                                    stringResource(R.string.files_saved_count_one, files.size)
                                } else {
                                    stringResource(R.string.files_saved_count_other, files.size)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        if (files.isNotEmpty()) {
                            IconButton(
                                onClick = { showClearConfirm = true },
                                modifier = Modifier.testTag(TestTags.FILES_CLEAR_BUTTON)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_clear_recents)
                                )
                            }
                        }
                        TextButton(
                            onClick = onSelectFiles,
                            modifier = Modifier.testTag(TestTags.FILES_ADD_BUTTON)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Text(" ${stringResource(R.string.files_add)}")
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = extendedColors.borderHairline)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag(TestTags.FILES_SEARCH_FIELD),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(
                            onClick = { search = "" },
                            modifier = Modifier.testTag(TestTags.FILES_SEARCH_CLEAR)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_clear_search)
                            )
                        }
                    }
                },
                placeholder = { Text(stringResource(R.string.files_search_placeholder)) },
                shape = RoundedCornerShape(16.dp)
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = categories,
                    key = { it.name },
                    contentType = { "category_chip" }
                ) { fileCategory ->
                    FilterChip(
                        selected = category == fileCategory,
                        onClick = { category = fileCategory },
                        label = { Text(fileCategoryLabel(fileCategory)) },
                        modifier = Modifier.testTag(TestTags.filesCategoryChip(fileCategory.name))
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (filteredFiles.size == 1) {
                        stringResource(R.string.files_count_one, filteredFiles.size)
                    } else {
                        stringResource(R.string.files_count_other, filteredFiles.size)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                val sortLabel = sortOrderLabel(sortOrder)
                val sortDescription = stringResource(R.string.files_sort_summary, sortLabel)
                TextButton(
                    onClick = { sortMenuExpanded = true },
                    modifier = Modifier
                        .testTag(TestTags.FILES_SORT_BUTTON)
                        .semantics(mergeDescendants = true) {
                            contentDescription = sortDescription
                        }
                ) {
                    Text(
                        text = "${stringResource(R.string.files_sort_by)}: $sortLabel",
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null
                    )
                }
                IconButton(
                    onClick = { isGridView = !isGridView }
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                        contentDescription = if (isGridView) "Switch to list view" else "Switch to grid view",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                    modifier = Modifier.testTag(TestTags.FILES_SORT_MENU)
                ) {
                    FileSortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(sortOrderLabel(order)) },
                            trailingIcon = if (order == sortOrder) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                sortOrder = order
                                sortMenuExpanded = false
                            },
                            modifier = Modifier.testTag(TestTags.filesSortOption(order.name))
                        )
                    }
                }
            }
            if (filteredFiles.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp)
                        .testTag(TestTags.FILES_EMPTY_STATE),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(
                            if (files.isEmpty()) R.string.files_empty_title else R.string.files_no_match_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            if (files.isEmpty()) R.string.files_empty_desc else R.string.files_no_match_desc
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    if (files.isEmpty()) {
                        OutlinedButton(
                            onClick = onSelectFiles,
                            modifier = Modifier.testTag(TestTags.FILES_CHOOSE_BUTTON)
                        ) {
                            Text(stringResource(R.string.files_choose))
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                search = ""
                                category = FileCategory.ALL
                            },
                            modifier = Modifier.testTag(TestTags.FILES_CLEAR_FILTERS_BUTTON)
                        ) {
                            Text(stringResource(R.string.files_clear_filters))
                        }
                    }
                }
            } else if (isGridView) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 164.dp),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(TestTags.FILES_LIST),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    gridItems(
                        items = filteredFiles,
                        key = { it.uriString },
                        contentType = { "file_grid_tile" }
                    ) { file ->
                        FileGridCard(
                            file = file,
                            onClick = { onFileClick(file) },
                            onToggleFavorite = { onToggleFavorite(file) },
                            onRemove = { onRemoveRecent(file) },
                            removeContentDescription = stringResource(R.string.cd_remove_recent)
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(TestTags.FILES_LIST),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(
                        items = filteredFiles,
                        key = { it.uriString },
                        contentType = { "file_card" }
                    ) { file ->
                        FileCard(
                            file = file,
                            onClick = { onFileClick(file) },
                            onToggleFavorite = { onToggleFavorite(file) },
                            onRemove = { onRemoveRecent(file) },
                            removeContentDescription = stringResource(R.string.cd_remove_recent)
                        )
                    }
                }
            }
            if (showAdBanner) {
                SafeAdBannerSlot(
                    visible = true,
                    onImpressionRecorded = onAdImpression,
                    onUpgradeClick = onUpgradeClick,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_recents_title)) },
            text = { Text(stringResource(R.string.dialog_clear_recents_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearRecent()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.btn_clear))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
fun FileDetailsDialog(file: FileItem, onDismiss: () -> Unit) {
    val extension = file.name.substringAfterLast('.', "").takeIf { it.isNotBlank() }
        ?.uppercase() ?: stringResource(R.string.unknown_extension)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(TestTags.PREVIEW_INFO_DIALOG),
        icon = { Icon(Icons.Default.Description, contentDescription = null) },
        title = { Text(file.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(stringResource(R.string.details_type), "${file.fileType.displayName} ($extension)")
                DetailRow(stringResource(R.string.details_size), file.formattedSize)
                DetailRow(stringResource(R.string.details_modified), file.formattedDate)
                val statusMessage = when {
                    file.fileType == FileType.UNKNOWN -> stringResource(R.string.details_unsupported)
                    file.fileType.canEdit -> stringResource(R.string.details_editable)
                    else -> stringResource(R.string.details_readonly)
                }
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
            ) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun fileCategoryLabel(category: FileCategory): String = when (category) {
    FileCategory.ALL -> stringResource(R.string.cat_all)
    FileCategory.DOCUMENTS -> stringResource(R.string.cat_documents)
    FileCategory.CODE -> stringResource(R.string.cat_code)
    FileCategory.IMAGES -> stringResource(R.string.cat_images)
    FileCategory.NOTES -> stringResource(R.string.cat_notes)
    FileCategory.SHEETS -> stringResource(R.string.cat_sheets)
}

@Composable
private fun sortOrderLabel(order: FileSortOrder): String = when (order) {
    FileSortOrder.NAME -> stringResource(R.string.files_sort_name)
    FileSortOrder.TYPE -> stringResource(R.string.files_sort_type)
    FileSortOrder.MODIFIED -> stringResource(R.string.files_sort_modified)
}
