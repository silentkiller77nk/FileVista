package com.filevista.app.ui.files

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.filevista.app.data.model.FileBrowserQuery
import com.filevista.app.data.model.FileCategory
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileSortOrder
import com.filevista.app.ui.components.FileCard

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    files: List<FileItem>,
    initialCategory: FileCategory,
    onSelectFiles: () -> Unit,
    onFileClick: (FileItem) -> Unit,
    onToggleFavorite: (FileItem) -> Unit = {},
    onRemoveRecent: (FileItem) -> Unit = {},
    onClearRecent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var category by remember(initialCategory) { mutableStateOf(initialCategory) }
    var search by remember { mutableStateOf("") }
    var sortOrder by remember { mutableStateOf(FileSortOrder.MODIFIED) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val categories = listOf(
        FileCategory.ALL,
        FileCategory.DOCUMENTS,
        FileCategory.CODE,
        FileCategory.IMAGES,
        FileCategory.NOTES,
        FileCategory.SHEETS
    )
    val filteredFiles = remember(files, category, search, sortOrder) {
        FileBrowserQuery.apply(files, category, search, sortOrder)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Your files", fontWeight = FontWeight.Bold)
                        Text(
                            "${files.size} saved locally",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (files.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Clear recent files")
                        }
                    }
                    TextButton(onClick = onSelectFiles) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Text(" Add files")
                    }
                }
            )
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
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                placeholder = { Text("Search file names") },
                shape = RoundedCornerShape(16.dp)
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories) { fileCategory ->
                    FilterChip(
                        selected = category == fileCategory,
                        onClick = { category = fileCategory },
                        label = { Text(fileCategory.displayName) }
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
                    "${filteredFiles.size} ${if (filteredFiles.size == 1) "file" else "files"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text("Sort by", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { sortMenuExpanded = true }) {
                    Text(sortOrder.label)
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    FileSortOrder.entries.forEach { order ->
                        DropdownMenuItem(
                            text = { Text(order.label) },
                            onClick = {
                                sortOrder = order
                                sortMenuExpanded = false
                            }
                        )
                    }
                }
            }
            if (filteredFiles.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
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
                        if (files.isEmpty()) "No files yet" else "No matching files",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (files.isEmpty()) {
                            "Choose files from your device. They stay on this device."
                        } else {
                            "Try another search or file category."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    if (files.isEmpty()) {
                        OutlinedButton(onClick = onSelectFiles) {
                            Text("Choose files")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                search = ""
                                category = FileCategory.ALL
                            }
                        ) {
                            Text("Clear filters")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredFiles, key = { it.id }) { file ->
                        FileCard(
                            file = file,
                            onClick = { onFileClick(file) },
                            onToggleFavorite = { onToggleFavorite(file) },
                            onRemove = { onRemoveRecent(file) },
                            removeContentDescription = "Remove from recent"
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear recent files?") },
            text = {
                Text("This clears your recent files list in FileVista. Your original files on the device are not deleted.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearRecent()
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun FileDetailsDialog(file: FileItem, onDismiss: () -> Unit) {
    val extension = file.name.substringAfterLast('.', "").takeIf { it.isNotBlank() }
        ?.uppercase() ?: "Unknown"
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Description, contentDescription = null) },
        title = { Text(file.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow("Type", "${file.fileType.displayName} ($extension)")
                DetailRow("Size", file.formattedSize)
                DetailRow("Modified", file.formattedDate)
                if (file.fileType == com.filevista.app.data.model.FileType.UNKNOWN) {
                    Text(
                        "This file type is not supported for viewing in this phase.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "This preview is read-only. The original file is not modified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium)
    }
}

private val FileSortOrder.label: String
    get() = when (this) {
        FileSortOrder.NAME -> "Name"
        FileSortOrder.TYPE -> "Type"
        FileSortOrder.MODIFIED -> "Modified"
    }
