package com.filevista.app.ui.editor

import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.viewinterop.AndroidView
import com.filevista.app.R
import com.filevista.app.data.editor.EditorSaveValidation
import com.filevista.app.data.editor.PendingEditorBackup
import com.filevista.app.data.editor.TextEditorValidation
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.engine.code.CodeLanguage
import com.filevista.app.engine.code.CodeStudioSchemes
import com.filevista.app.engine.code.SoraCodeLanguage
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor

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
    val isAppDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var useDarkCodeTheme by rememberSaveable(isAppDark) { mutableStateOf(isAppDark) }
    var wordWrap by rememberSaveable { mutableStateOf(false) }
    var cursorLine by rememberSaveable { mutableIntStateOf(1) }
    var cursorCol by rememberSaveable { mutableIntStateOf(1) }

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

    val editorBarBg = if (!state.markdownPreview) {
        if (useDarkCodeTheme) Color(0xFF161B22) else Color(0xFFF8FAFC)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val editorBarContent = if (!state.markdownPreview) {
        if (useDarkCodeTheme) Color(0xFFE2E8F0) else Color(0xFF0F172A)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val editorBarMuted = if (!state.markdownPreview) {
        if (useDarkCodeTheme) Color(0xFF94A3B8) else Color(0xFF475569)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val editorStatusColor = when {
        state.isLoading || !state.isLoaded -> editorBarMuted
        state.editorText.isDirty -> MaterialTheme.colorScheme.primary
        else -> editorBarMuted
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.EDITOR_SCREEN),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = editorBarBg,
                        titleContentColor = editorBarContent,
                        navigationIconContentColor = editorBarContent,
                        actionIconContentColor = editorBarContent
                    ),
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
                                color = editorStatusColor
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
                if (state.conflictingDraftText != null) {
                    DraftConflictBanner(
                        actionsEnabled = !state.isSaving && !state.isRecoveringBackup,
                        onRestoreDraft = viewModel::restoreConflictingDraft,
                        onLoadLatest = viewModel::loadLatestDiscardDraft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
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
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag(TestTags.EDITOR_MARKDOWN_TOGGLE)
                    )
                }
                if (state.markdownPreview) {
                    MarkdownEditorPreview(
                        source = state.editorText.text,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .testTag(TestTags.EDITOR_MARKDOWN_PREVIEW)
                    )
                } else {
                    val codeLanguage = remember(state.file.fileType) {
                        CodeLanguage.fromLabel(state.file.fileType.displayName)
                    }
                    val useMonospace = state.file.fileType != FileType.TXT &&
                        state.file.fileType != FileType.MD
                    SoraEditableCodeView(
                        source = state.editorText.text,
                        language = codeLanguage,
                        editable = !state.isSaving && !state.isRecoveringBackup,
                        darkScheme = useDarkCodeTheme,
                        wordWrap = wordWrap,
                        useMonospace = useMonospace,
                        onTextChanged = viewModel::edit,
                        onCursorChanged = { line, col ->
                            cursorLine = line
                            cursorCol = col
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag(TestTags.EDITOR_TEXT_FIELD)
                    )
                }
                if (!state.markdownPreview) {
                    EditorUtilityBar(
                        wordWrap = wordWrap,
                        onToggleWordWrap = { wordWrap = !wordWrap },
                        darkCodeTheme = useDarkCodeTheme,
                        onToggleTheme = { useDarkCodeTheme = !useDarkCodeTheme },
                        cursorLine = cursorLine,
                        cursorCol = cursorCol,
                        utf8Bytes = state.editorText.utf8ByteCount,
                        maxBytes = TextEditorValidation.MAX_EDITABLE_BYTES
                    )
                }
                state.errorMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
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
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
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
                        viewModel.discardDraft()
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

private class EditorSyncState(
    var isProgrammaticUpdate: Boolean = false,
    var lastAppliedText: String = "",
    var lastLanguage: CodeLanguage = CodeLanguage.PLAIN,
    var lastDarkScheme: Boolean = false,
    var lastWordWrap: Boolean = false,
    var lastMonospace: Boolean = true
)

@Composable
private fun SoraEditableCodeView(
    source: String,
    language: CodeLanguage,
    editable: Boolean,
    darkScheme: Boolean,
    wordWrap: Boolean,
    useMonospace: Boolean,
    onTextChanged: (String) -> Unit,
    onCursorChanged: (Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnTextChanged by rememberUpdatedState(onTextChanged)
    val latestOnCursorChanged by rememberUpdatedState(onCursorChanged)
    var editorRef by remember { mutableStateOf<CodeEditor?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            editorRef?.release()
            editorRef = null
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                val minSpPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    10f,
                    context.resources.displayMetrics
                )
                val maxSpPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    22f,
                    context.resources.displayMetrics
                )
                val syncState = EditorSyncState(
                    isProgrammaticUpdate = true,
                    lastAppliedText = source,
                    lastLanguage = language,
                    lastDarkScheme = darkScheme,
                    lastWordWrap = wordWrap,
                    lastMonospace = useMonospace
                )
                CodeEditor(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    tag = syncState
                    isEditable = editable
                    val typeface = if (useMonospace) Typeface.MONOSPACE else Typeface.SANS_SERIF
                    setTypefaceText(typeface)
                    setTypefaceLineNumber(Typeface.MONOSPACE)
                    setTextSize(13f)
                    setScalable(true)
                    setScaleTextSizes(minSpPx, maxSpPx)
                    setLineNumberEnabled(true)
                    setPinLineNumber(true)
                    setLineNumberAlign(Paint.Align.RIGHT)
                    setLineNumberMarginLeft(
                        TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_DIP,
                            10f,
                            context.resources.displayMetrics
                        )
                    )
                    setDividerMargin(
                        TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_DIP,
                            8f,
                            context.resources.displayMetrics
                        ),
                        TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_DIP,
                            12f,
                            context.resources.displayMetrics
                        )
                    )
                    setDividerWidth(
                        TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_DIP,
                            1f,
                            context.resources.displayMetrics
                        )
                    )
                    setHighlightCurrentLine(true)
                    setBlockLineEnabled(true)
                    setHighlightBracketPair(true)
                    setTabWidth(4)
                    setWordwrap(wordWrap)
                    setColorScheme(
                        if (darkScheme) {
                            CodeStudioSchemes.obsidianOneDark()
                        } else {
                            CodeStudioSchemes.fileVistaDaylight()
                        }
                    )
                    setEditorLanguage(SoraCodeLanguage(language))
                    setText(source)
                    syncState.isProgrammaticUpdate = false

                    subscribeEvent(ContentChangeEvent::class.java) { event, _ ->
                        val state = tag as? EditorSyncState ?: return@subscribeEvent
                        if (state.isProgrammaticUpdate ||
                            event.action == ContentChangeEvent.ACTION_SET_NEW_TEXT
                        ) {
                            return@subscribeEvent
                        }
                        val updated = text.toString()
                        state.lastAppliedText = updated
                        latestOnTextChanged(updated)
                    }
                    subscribeEvent(SelectionChangeEvent::class.java) { event, _ ->
                        latestOnCursorChanged(event.left.line + 1, event.left.column + 1)
                    }
                    editorRef = this
                }
            },
            update = { editor ->
                val syncState = editor.tag as? EditorSyncState ?: EditorSyncState().also { editor.tag = it }
                if (editor.isEditable != editable) {
                    editor.isEditable = editable
                }
                if (syncState.lastDarkScheme != darkScheme) {
                    editor.setColorScheme(
                        if (darkScheme) {
                            CodeStudioSchemes.obsidianOneDark()
                        } else {
                            CodeStudioSchemes.fileVistaDaylight()
                        }
                    )
                    syncState.lastDarkScheme = darkScheme
                }
                if (syncState.lastWordWrap != wordWrap) {
                    editor.setWordwrap(wordWrap)
                    syncState.lastWordWrap = wordWrap
                }
                if (syncState.lastMonospace != useMonospace) {
                    editor.setTypefaceText(if (useMonospace) Typeface.MONOSPACE else Typeface.SANS_SERIF)
                    syncState.lastMonospace = useMonospace
                }
                if (syncState.lastLanguage != language) {
                    editor.setEditorLanguage(SoraCodeLanguage(language))
                    syncState.lastLanguage = language
                }
                val currentText = editor.text.toString()
                if (currentText != source) {
                    val prevLine = editor.cursor.leftLine
                    val prevColumn = editor.cursor.leftColumn
                    syncState.isProgrammaticUpdate = true
                    try {
                        editor.setText(source)
                        val maxLine = (editor.text.lineCount - 1).coerceAtLeast(0)
                        val targetLine = prevLine.coerceIn(0, maxLine)
                        val targetCol = prevColumn.coerceIn(0, editor.text.getColumnCount(targetLine))
                        editor.setSelection(targetLine, targetCol)
                        syncState.lastAppliedText = source
                    } finally {
                        syncState.isProgrammaticUpdate = false
                    }
                }
            },
            onRelease = { editor ->
                editor.release()
                if (editorRef === editor) {
                    editorRef = null
                }
            }
        )
    }
}

@Composable
private fun EditorUtilityBar(
    wordWrap: Boolean,
    onToggleWordWrap: () -> Unit,
    darkCodeTheme: Boolean,
    onToggleTheme: () -> Unit,
    cursorLine: Int,
    cursorCol: Int,
    utf8Bytes: Int,
    maxBytes: Int
) {
    val barBg = if (darkCodeTheme) Color(0xFF161B22) else Color(0xFFF8FAFC)
    val barBorder = if (darkCodeTheme) Color(0xFF242B3D) else Color(0xFFE2E8F0)
    val barContent = if (darkCodeTheme) Color(0xFFCBD5E1) else Color(0xFF334155)
    val barAccent = FileVistaTheme.colors.primaryAccent
    val overLimit = utf8Bytes > maxBytes
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = barBorder)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            color = barBg
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val wrapBg = if (wordWrap) {
                    barAccent.copy(alpha = 0.16f)
                } else {
                    Color.Transparent
                }
                val wrapBorder = if (wordWrap) {
                    barAccent
                } else {
                    barBorder
                }
                val wrapTint = if (wordWrap) {
                    barAccent
                } else {
                    barContent
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(wrapBg)
                        .border(1.dp, wrapBorder, RoundedCornerShape(14.dp))
                        .clickable(onClick = onToggleWordWrap)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.WrapText,
                        contentDescription = null,
                        tint = wrapTint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Wrap",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = wrapTint
                    )
                }

                IconButton(
                    onClick = onToggleTheme,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (darkCodeTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = if (darkCodeTheme) {
                            "Switch to Daylight code theme"
                        } else {
                            "Switch to Obsidian Dark code theme"
                        },
                        tint = barContent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    text = "Ln $cursorLine, Col $cursorCol",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = barContent,
                    maxLines = 1
                )
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelSmall,
                    color = barContent
                )
                Text(
                    text = "${formatByteSize(utf8Bytes)} / ${maxBytes / 1024} KB",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (overLimit) {
                        MaterialTheme.colorScheme.error
                    } else {
                        barContent
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatByteSize(bytes: Int): String {
    return if (bytes < 1024) {
        "$bytes B"
    } else {
        val kb = bytes / 1024.0
        String.format("%.1f KB", kb)
    }
}

@Composable
private fun DraftConflictBanner(
    actionsEnabled: Boolean,
    onRestoreDraft: () -> Unit,
    onLoadLatest: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Source file changed externally",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "A saved FileVista draft is available, but this file was updated outside the app.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRestoreDraft,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Restore Draft")
                }
                OutlinedButton(
                    onClick = onLoadLatest,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Load Latest")
                }
            }
        }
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
