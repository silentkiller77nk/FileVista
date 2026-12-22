package com.filevista.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.filevista.app.R
import com.filevista.app.data.editor.EditorSaveValidation
import com.filevista.app.data.editor.PendingEditorBackup
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.ui.TestTags

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(
    viewModel: TextEditorViewModel,
    onBack: () -> Unit,
    onSaveAs: () -> Unit,
    onSaved: (FileItem, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var showOverwriteConfirmation by rememberSaveable { mutableStateOf(false) }
    var showSaveAsConfirmation by rememberSaveable { mutableStateOf(false) }
    var showDiscardConfirmation by rememberSaveable { mutableStateOf(false) }
    var handledSaveCount by rememberSaveable { mutableIntStateOf(0) }

    val canSave = state.isLoaded && !state.isSaving &&
        state.editorText.isDirty &&
        state.validation == EditorSaveValidation.VALID
    val canSaveAs = state.isLoaded && !state.isSaving &&
        state.validation == EditorSaveValidation.VALID
    val extension = state.file.name.substringAfterLast('.', "").uppercase()
        .ifBlank { state.file.fileType.displayName }

    // Phase 6B-2 (S1-A): the header status must never claim "Saved" while the
    // document is still loading or failed to load.
    val statusLabel = when {
        state.isLoading -> stringResource(R.string.editor_loading)
        !state.isLoaded -> "Unavailable"
        state.editorText.isDirty -> stringResource(R.string.editor_status_dirty)
        else -> stringResource(R.string.editor_status_saved)
    }
    val statusColor = when {
        state.isLoading || !state.isLoaded -> MaterialTheme.colorScheme.onSurfaceVariant
        state.editorText.isDirty -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    fun requestClose() {
        if (state.isSaving) return
        if (state.editorText.isDirty) showDiscardConfirmation = true else onBack()
    }

    BackHandler(enabled = !showOverwriteConfirmation && !showSaveAsConfirmation && !showDiscardConfirmation) {
        requestClose()
    }

    LaunchedEffect(state.saveCompletedCount) {
        if (state.saveCompletedCount > handledSaveCount) {
            handledSaveCount = state.saveCompletedCount
            onSaved(state.file, state.lastSaveWasSaveAs)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.EDITOR_SCREEN),
        topBar = {
            Column {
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
                                text = "$extension · $statusLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = ::requestClose,
                            modifier = Modifier.testTag(TestTags.EDITOR_BACK_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = viewModel::undo,
                            enabled = state.canUndo && !state.isSaving,
                            modifier = Modifier.testTag(TestTags.EDITOR_UNDO_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.cd_undo)
                            )
                        }
                        IconButton(
                            onClick = viewModel::redo,
                            enabled = state.canRedo && !state.isSaving,
                            modifier = Modifier.testTag(TestTags.EDITOR_REDO_BUTTON)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Redo,
                                contentDescription = stringResource(R.string.cd_redo)
                            )
                        }
                    }
                )
                state.pendingBackup?.let { pending ->
                    EditorRecoveryBanner(
                        pending = pending,
                        actionsEnabled = !state.isSaving && !state.isRecoveringBackup,
                        onRestore = viewModel::restorePendingBackup,
                        onLoadForSaveCopy = viewModel::loadPendingBackupIntoEditor,
                        onDiscard = viewModel::discardPendingBackup,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    ) { padding ->
        when {
            state.isLoading -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag(TestTags.EDITOR_LOADING),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
                Text(
                    text = stringResource(R.string.editor_loading),
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
            !state.isLoaded -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp)
                    .testTag(TestTags.EDITOR_LOAD_ERROR),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = state.errorMessage ?: stringResource(R.string.editor_load_fallback_error),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    onClick = viewModel::load,
                    modifier = Modifier.testTag(TestTags.EDITOR_RETRY_BUTTON)
                ) {
                    Text(stringResource(R.string.action_retry))
                }
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_back))
                }
            }
            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                if (state.file.fileType == FileType.MD) {
                    FilterChip(
                        selected = state.markdownPreview,
                        onClick = { viewModel.setMarkdownPreview(!state.markdownPreview) },
                        label = {
                            Text(
                                stringResource(
                                    if (state.markdownPreview) {
                                        R.string.editor_markdown_preview_active
                                    } else {
                                        R.string.editor_markdown_preview_toggle
                                    }
                                )
                            )
                        },
                        modifier = Modifier.testTag(TestTags.EDITOR_MARKDOWN_TOGGLE)
                    )
                }
                if (state.markdownPreview) {
                    MarkdownEditorPreview(
                        source = state.editorText.text,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag(TestTags.EDITOR_MARKDOWN_PREVIEW)
                    )
                } else {
                    OutlinedTextField(
                        value = state.editorText.text,
                        onValueChange = viewModel::edit,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag(TestTags.EDITOR_TEXT_FIELD),
                        enabled = !state.isSaving,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = if (state.file.fileType == FileType.TXT || state.file.fileType == FileType.MD) {
                                FontFamily.Default
                            } else {
                                FontFamily.Monospace
                            }
                        ),
                        placeholder = { Text(stringResource(R.string.editor_placeholder)) },
                        supportingText = {
                            Text(
                                stringResource(
                                    R.string.editor_stats,
                                    state.editorText.characterCount,
                                    state.editorText.lineCount
                                )
                            )
                        }
                    )
                }
                state.errorMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .testTag(TestTags.EDITOR_ERROR_TEXT)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                if (state.validation == EditorSaveValidation.TOO_LARGE) {
                    Text(
                        text = stringResource(R.string.editor_too_large),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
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
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag(TestTags.EDITOR_SAVE_BUTTON)
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.action_save),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { showSaveAsConfirmation = true },
                        enabled = canSaveAs,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag(TestTags.EDITOR_SAVE_AS_BUTTON)
                    ) {
                        Text(
                            text = stringResource(R.string.action_save_copy),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = ::requestClose,
                        enabled = !state.isSaving,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(TestTags.EDITOR_CANCEL_BUTTON)
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showOverwriteConfirmation) {
        AlertDialog(
            onDismissRequest = { showOverwriteConfirmation = false },
            modifier = Modifier.testTag(TestTags.EDITOR_OVERWRITE_DIALOG),
            title = { Text(stringResource(R.string.editor_replace_title)) },
            text = { Text(stringResource(R.string.editor_replace_message, state.file.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showOverwriteConfirmation = false
                        viewModel.save()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.editor_replace_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showOverwriteConfirmation = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.editor_keep_editing))
                }
            }
        )
    }

    if (showSaveAsConfirmation) {
        AlertDialog(
            onDismissRequest = { showSaveAsConfirmation = false },
            modifier = Modifier.testTag(TestTags.EDITOR_SAVE_AS_DIALOG),
            title = { Text(stringResource(R.string.editor_save_copy_title)) },
            text = { Text(stringResource(R.string.editor_save_copy_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSaveAsConfirmation = false
                        onSaveAs()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.editor_choose_destination))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSaveAsConfirmation = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showDiscardConfirmation) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmation = false },
            modifier = Modifier.testTag(TestTags.EDITOR_DISCARD_DIALOG),
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirmation = false
                        onBack()
                    },
                    modifier = Modifier.testTag(TestTags.DIALOG_CONFIRM_BUTTON)
                ) {
                    Text(stringResource(R.string.editor_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardConfirmation = false },
                    modifier = Modifier.testTag(TestTags.DIALOG_DISMISS_BUTTON)
                ) {
                    Text(stringResource(R.string.editor_continue_editing))
                }
            }
        )
    }
}

@Composable
private fun EditorRecoveryBanner(
    pending: PendingEditorBackup,
    actionsEnabled: Boolean,
    onRestore: () -> Unit,
    onLoadForSaveCopy: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Interrupted save safety backup",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "A verified copy of ${pending.fileName} from before the interrupted save is available.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onRestore,
                enabled = actionsEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text("Restore Original")
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onLoadForSaveCopy,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "Load for Save a Copy",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onDiscard,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "Discard Backup",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
