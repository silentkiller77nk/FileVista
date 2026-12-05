package com.filevista.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ime
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.data.editor.EditorSaveValidation
import com.filevista.app.data.editor.TextEditorValidation
import com.filevista.app.data.model.FileType

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(
    viewModel: TextEditorViewModel,
    onBack: () -> Unit,
    onSaveAs: () -> Unit,
    onSaved: (com.filevista.app.data.model.FileItem, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var showOverwriteConfirmation by remember { mutableStateOf(false) }
    var showSaveAsConfirmation by remember { mutableStateOf(false) }
    var showDiscardConfirmation by remember { mutableStateOf(false) }
    val canSave = state.isLoaded && !state.isSaving &&
        state.editorText.isDirty &&
        TextEditorValidation.validate(state.file.name, state.editorText.text) == EditorSaveValidation.VALID
    val canSaveAs = state.isLoaded && !state.isSaving &&
        TextEditorValidation.validate(state.file.name, state.editorText.text) == EditorSaveValidation.VALID
    val extension = state.file.name.substringAfterLast('.', "").uppercase().ifBlank { "TXT" }

    fun requestClose() {
        if (state.isSaving) return
        if (state.editorText.isDirty) showDiscardConfirmation = true else onBack()
    }

    BackHandler(enabled = !showOverwriteConfirmation && !showSaveAsConfirmation && !showDiscardConfirmation) {
        requestClose()
    }

    LaunchedEffect(state.saveCompletedCount) {
        if (state.saveCompletedCount > 0) onSaved(state.file, state.lastSaveWasSaveAs)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.file.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "$extension · ${if (state.editorText.isDirty) "Unsaved changes" else "Saved"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.editorText.isDirty) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::requestClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::undo,
                        enabled = state.canUndo && !state.isSaving
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(
                        onClick = viewModel::redo,
                        enabled = state.canRedo && !state.isSaving
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.isLoading -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
                Text("Loading text file…", modifier = Modifier.padding(top = 12.dp))
            }
            !state.isLoaded -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    state.errorMessage ?: "Unable to open this text file.",
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(onClick = viewModel::load) { Text("Retry") }
                TextButton(onClick = onBack) { Text("Back") }
            }
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                if (state.file.fileType == FileType.MD) {
                    FilterChip(
                        selected = state.markdownPreview,
                        onClick = { viewModel.setMarkdownPreview(!state.markdownPreview) },
                        label = { Text(if (state.markdownPreview) "Preview" else "Markdown preview") }
                    )
                }
                if (state.markdownPreview) {
                    MarkdownEditorPreview(
                        source = state.editorText.text,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = state.editorText.text,
                        onValueChange = viewModel::edit,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(bottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()),
                        enabled = !state.isSaving,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        placeholder = { Text("Start typing…") },
                        supportingText = {
                            Text(
                                "${state.editorText.characterCount} characters · " +
                                    "${state.editorText.lineCount} lines"
                            )
                        }
                    )
                }
                state.errorMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (TextEditorValidation.validate(state.file.name, state.editorText.text) ==
                    EditorSaveValidation.TOO_LARGE
                ) {
                    Text(
                        text = "Text exceeds the 512 KB editor limit. Reduce its size before saving.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { showOverwriteConfirmation = true },
                        enabled = canSave,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isSaving) CircularProgressIndicator(
                            modifier = Modifier.height(18.dp),
                            strokeWidth = 2.dp
                        ) else Text("Save")
                    }
                    OutlinedButton(
                        onClick = { showSaveAsConfirmation = true },
                        enabled = canSaveAs,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save As")
                    }
                    TextButton(
                        onClick = ::requestClose,
                        enabled = !state.isSaving,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }
                }
            }
        }
    }

    if (showOverwriteConfirmation) {
        AlertDialog(
            onDismissRequest = { showOverwriteConfirmation = false },
            title = { Text("Replace original file?") },
            text = {
                Text("Saving will replace the contents of ${state.file.name}. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOverwriteConfirmation = false
                        viewModel.save()
                    }
                ) { Text("Replace and Save") }
            },
            dismissButton = {
                TextButton(onClick = { showOverwriteConfirmation = false }) { Text("Keep Editing") }
            }
        )
    }

    if (showSaveAsConfirmation) {
        AlertDialog(
            onDismissRequest = { showSaveAsConfirmation = false },
            title = { Text("Save a separate copy?") },
            text = {
                Text("Choose a destination for a new TXT or Markdown file. If it already exists, confirm replacement in the system picker.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSaveAsConfirmation = false
                        onSaveAs()
                    }
                ) { Text("Choose Destination") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveAsConfirmation = false }) { Text("Cancel") }
            }
        )
    }

    if (showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmation = false },
            title = { Text("Discard unsaved changes?") },
            text = { Text("Your edits will be lost if you leave this editor.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirmation = false
                        onBack()
                    }
                ) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirmation = false }) { Text("Continue Editing") }
            }
        )
    }
}
