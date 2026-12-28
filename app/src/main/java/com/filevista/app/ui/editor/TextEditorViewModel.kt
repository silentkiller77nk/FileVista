package com.filevista.app.ui.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.filevista.app.data.editor.EditorDraftStore
import com.filevista.app.data.editor.EditorSaveValidation
import com.filevista.app.data.editor.EditorTextState
import com.filevista.app.data.editor.PendingEditorBackup
import com.filevista.app.data.editor.SaveRollbackFailedException
import com.filevista.app.data.editor.TextEditorStorage
import com.filevista.app.data.editor.TextEditorValidation
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.util.ArrayDeque
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TextEditorUiState(
    val file: FileItem,
    val editorText: EditorTextState = EditorTextState(""),
    val validation: EditorSaveValidation = TextEditorValidation.validate(file.name, "", file.mimeType),
    val isLoading: Boolean = true,
    val isLoaded: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val markdownPreview: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val lastSaveWasSaveAs: Boolean = false,
    val saveCompletedCount: Int = 0,
    val pendingBackup: PendingEditorBackup? = null,
    val isRecoveringBackup: Boolean = false,
    val conflictingDraftText: String? = null
)

private data class PendingDraftFlush(
    val uriString: String,
    val text: String,
    val sourceSize: Long,
    val sourceLastModified: Long
)

class TextEditorViewModel(
    file: FileItem,
    private val storage: TextEditorStorage,
    private val savedStateHandle: SavedStateHandle? = null,
    private val draftStore: EditorDraftStore? = null,
    private val refreshSourceMetadata: (suspend (FileItem) -> FileItem?)? = null
) : ViewModel() {
    private val _state = MutableStateFlow(TextEditorUiState(file))
    val state: StateFlow<TextEditorUiState> = _state.asStateFlow()

    private val historyLock = Any()
    private val undoStack = ArrayDeque<TextEditDelta>()
    private val redoStack = ArrayDeque<TextEditDelta>()
    private var loadJob: Job? = null
    private var draftSaveJob: Job? = null
    @Volatile
    private var pendingDraftFlush: PendingDraftFlush? = null

    init {
        val restoredMarkdownPreview = savedStateHandle?.get<Boolean>(KEY_MARKDOWN_PREVIEW) ?: false
        if (restoredMarkdownPreview && file.fileType == FileType.MD) {
            _state.value = _state.value.copy(markdownPreview = true)
        }
        load()
    }

    fun load() {
        loadJob?.cancel()
        val file = _state.value.file
        val restoreMarkdownPreview =
            (savedStateHandle?.get<Boolean>(KEY_MARKDOWN_PREVIEW) ?: false) &&
                file.fileType == FileType.MD
        loadJob = viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, isLoaded = false, errorMessage = null)
            try {
                val (latestFile, originalText, savedDraft) = withContext(Dispatchers.IO) {
                    val refreshedFile = try {
                        refreshSourceMetadata?.invoke(file)
                    } catch (_: Exception) {
                        null
                    } ?: file
                    val loadedOriginal = storage.load(refreshedFile.uriString, refreshedFile.name)
                    val diskDraft = draftStore?.readDraftWithMetadata(refreshedFile.uriString)
                    Triple(refreshedFile, loadedOriginal, diskDraft)
                }
                val hasDiffDraft = savedDraft != null && savedDraft.text != originalText
                val isExternalConflict = hasDiffDraft &&
                    EditorDraftStore.hasExternalModification(
                        draft = savedDraft,
                        currentSize = latestFile.sizeBytes,
                        currentLastModified = latestFile.lastModified
                    )
                if (draftStore != null && savedDraft != null && !hasDiffDraft) {
                    withContext(Dispatchers.IO) {
                        draftStore.clearDraft(latestFile.uriString)
                    }
                }
                synchronized(historyLock) {
                    undoStack.clear()
                    redoStack.clear()
                    val nextEditorState = if (hasDiffDraft && !isExternalConflict) {
                        EditorTextState(originalText = originalText, text = savedDraft.text)
                    } else {
                        EditorTextState(originalText)
                    }
                    savedStateHandle?.set(KEY_HAS_DRAFT, nextEditorState.isDirty)
                    savedStateHandle?.set(KEY_MARKDOWN_PREVIEW, restoreMarkdownPreview)
                    _state.value = _state.value.copy(
                        file = latestFile,
                        editorText = nextEditorState,
                        validation = TextEditorValidation.validate(
                            latestFile.name,
                            nextEditorState.text,
                            latestFile.mimeType
                        ),
                        isLoading = false,
                        isLoaded = true,
                        errorMessage = null,
                        markdownPreview = restoreMarkdownPreview,
                        canUndo = false,
                        canRedo = false,
                        conflictingDraftText = if (isExternalConflict) savedDraft?.text else null
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = mapLoadError(error)
                )
            }
            // FV-001: surface any staged pre-write backup even when the SAF
            // load itself failed, so the user can still recover the original.
            refreshPendingBackup()
        }
    }

    fun edit(text: String) {
        synchronized(historyLock) {
            val current = _state.value
            if (
                current.isLoading || current.isSaving || current.isRecoveringBackup ||
                text == current.editorText.text
            ) return
            val delta = computeDelta(current.editorText.text, text)
            push(undoStack, delta)
            redoStack.clear()
            val nextEditorState = current.editorText.edit(text)
            persistDraft(nextEditorState, markdownPreview = false)
            _state.value = current.copy(
                editorText = nextEditorState,
                validation = TextEditorValidation.validate(current.file.name, text, current.file.mimeType),
                errorMessage = null,
                markdownPreview = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false
            )
        }
    }

    fun undo() {
        synchronized(historyLock) {
            if (undoStack.isEmpty()) return
            val current = _state.value
            if (current.isLoading || current.isSaving || current.isRecoveringBackup) return
            val undoDelta = undoStack.removeLast()
            val (restoredText, redoDelta) = applyDelta(current.editorText.text, undoDelta)
            push(redoStack, redoDelta)
            val nextEditorState = current.editorText.edit(restoredText)
            persistDraft(nextEditorState, current.markdownPreview)
            _state.value = current.copy(
                editorText = nextEditorState,
                validation = TextEditorValidation.validate(
                    current.file.name,
                    restoredText,
                    current.file.mimeType
                ),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                errorMessage = null
            )
        }
    }

    fun redo() {
        synchronized(historyLock) {
            if (redoStack.isEmpty()) return
            val current = _state.value
            if (current.isLoading || current.isSaving || current.isRecoveringBackup) return
            val redoDelta = redoStack.removeLast()
            val (restoredText, undoDelta) = applyDelta(current.editorText.text, redoDelta)
            push(undoStack, undoDelta)
            val nextEditorState = current.editorText.edit(restoredText)
            persistDraft(nextEditorState, current.markdownPreview)
            _state.value = current.copy(
                editorText = nextEditorState,
                validation = TextEditorValidation.validate(
                    current.file.name,
                    restoredText,
                    current.file.mimeType
                ),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                errorMessage = null
            )
        }
    }

    fun setMarkdownPreview(enabled: Boolean) {
        val current = _state.value
        if (current.file.fileType == FileType.MD) {
            savedStateHandle?.set(KEY_MARKDOWN_PREVIEW, enabled)
            _state.value = current.copy(markdownPreview = enabled)
        }
    }

    /**
     * FV-001: rewrites the document with the verified ORIGINAL (pre-write)
     * bytes from the staged backup, then clears the backup. On failure the
     * backup is kept so recovery can be retried.
     */
    fun restorePendingBackup() {
        beginRecoveryAction()?.let { snapshot ->
            viewModelScope.launch {
                try {
                    val restoredText = withContext(Dispatchers.IO) {
                        storage.restorePendingBackup(snapshot.file.uriString)
                    }
                    synchronized(historyLock) {
                        val current = _state.value
                        val nextEditorState = EditorTextState(restoredText)
                        clearDraftAsync(current.file.uriString, markdownPreview = false)
                        _state.value = current.copy(
                            editorText = nextEditorState,
                            validation = TextEditorValidation.validate(
                                current.file.name,
                                restoredText,
                                current.file.mimeType
                            ),
                            isLoading = false,
                            isLoaded = true,
                            isRecoveringBackup = false,
                            pendingBackup = null,
                            errorMessage = null,
                            markdownPreview = false,
                            canUndo = false,
                            canRedo = false
                        )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    failRecoveryAction(error)
                }
            }
        }
    }

    /**
     * FV-001: loads the backed-up original text into the editor as a dirty
     * draft so the user can keep it via Save a Copy. The backup is kept.
     */
    fun loadPendingBackupIntoEditor() {
        beginRecoveryAction()?.let { snapshot ->
            viewModelScope.launch {
                try {
                    val backupText = withContext(Dispatchers.IO) {
                        storage.readPendingBackupText(snapshot.file.uriString)
                    }
                    synchronized(historyLock) {
                        val current = _state.value
                        if (backupText == null) {
                            // The backup vanished or is unreadable; drop the banner.
                            _state.value = current.copy(
                                isRecoveringBackup = false,
                                pendingBackup = null
                            )
                        } else {
                            val nextEditorState = EditorTextState(
                                originalText = current.editorText.originalText,
                                text = backupText
                            )
                            persistDraft(nextEditorState, markdownPreview = false)
                            _state.value = current.copy(
                                editorText = nextEditorState,
                                validation = TextEditorValidation.validate(
                                    current.file.name,
                                    backupText,
                                    current.file.mimeType
                                ),
                                isLoading = false,
                                isLoaded = true,
                                isRecoveringBackup = false,
                                errorMessage = null,
                                markdownPreview = false,
                                canUndo = false,
                                canRedo = false
                            )
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    failRecoveryAction(error)
                }
            }
        }
    }

    /** FV-001: deletes the staged backup without touching the document. */
    fun discardPendingBackup() {
        beginRecoveryAction()?.let { snapshot ->
            viewModelScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        storage.discardPendingBackup(snapshot.file.uriString)
                    }
                    synchronized(historyLock) {
                        _state.value = _state.value.copy(
                            pendingBackup = null,
                            isRecoveringBackup = false
                        )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    failRecoveryAction(error)
                }
            }
        }
    }

    fun save() {
        val snapshot = synchronized(historyLock) {
            val current = _state.value
            if (!canSave(current, requireDirty = true)) return
            _state.value = current.copy(isSaving = true, errorMessage = null)
            current
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    storage.save(
                        snapshot.file.uriString,
                        snapshot.file.name,
                        snapshot.editorText.text
                    )
                }
                completeSave(snapshot.file, wasSaveAs = false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failSave(mapSaveError(error, isSaveAs = false))
            }
        }
    }

    fun saveAs(uriString: String) {
        val snapshot = synchronized(historyLock) {
            val current = _state.value
            if (!canSave(current, requireDirty = false)) return
            _state.value = current.copy(isSaving = true, errorMessage = null)
            current
        }
        viewModelScope.launch {
            try {
                val savedName = withContext(Dispatchers.IO) {
                    storage.saveAs(
                        uriString,
                        snapshot.file.name,
                        snapshot.editorText.text
                    )
                }
                val savedType = FileType.fromFileName(savedName)
                val savedFile = snapshot.file.copy(
                    id = uriString,
                    name = savedName,
                    uriString = uriString,
                    fileType = savedType,
                    sizeBytes = TextEditorValidation.utf8ByteLength(snapshot.editorText.text).toLong(),
                    lastModified = System.currentTimeMillis(),
                    mimeType = savedType.mimeType
                )
                completeSave(savedFile, wasSaveAs = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failSave(mapSaveError(error, isSaveAs = true))
            }
        }
    }

    /**
     * FV-001: re-reads the staged backup state from the store without mutating
     * the document; used on load, after failed saves and after process restore.
     */
    private fun refreshPendingBackup() {
        val uriString = _state.value.file.uriString
        viewModelScope.launch {
            val pending = withContext(Dispatchers.IO) {
                try {
                    storage.findPendingBackup(uriString)
                } catch (error: Exception) {
                    null
                }
            }
            synchronized(historyLock) {
                _state.value = _state.value.copy(pendingBackup = pending)
            }
        }
    }

    /**
     * Guards concurrent recovery actions against save/load. Returns the state
     * snapshot to act on, or null when no backup exists or another operation
     * is already in flight.
     */
    private fun beginRecoveryAction(): TextEditorUiState? {
        return synchronized(historyLock) {
            val current = _state.value
            if (
                current.pendingBackup == null ||
                current.isLoading ||
                current.isSaving ||
                current.isRecoveringBackup
            ) {
                null
            } else {
                _state.value = current.copy(isRecoveringBackup = true, errorMessage = null)
                current
            }
        }
    }

    private fun failRecoveryAction(error: Throwable) {
        synchronized(historyLock) {
            _state.value = _state.value.copy(
                isRecoveringBackup = false,
                errorMessage = mapSaveError(error, isSaveAs = false)
            )
        }
    }

    private fun canSave(current: TextEditorUiState, requireDirty: Boolean): Boolean {
        if (current.isLoading || !current.isLoaded || current.isSaving || current.isRecoveringBackup) {
            return false
        }
        if (requireDirty && !current.editorText.isDirty) return false
        return current.validation == EditorSaveValidation.VALID
    }

    /**
     * FV-001: on verified save success the storage layer has already cleared
     * its staged backup, so the banner state is dropped here.
     */
    private fun completeSave(file: FileItem, wasSaveAs: Boolean) {
        synchronized(historyLock) {
            val current = _state.value
            val previousUri = current.file.uriString
            val nextEditorState = EditorTextState(current.editorText.text)
            clearDraftAsync(
                uriString = previousUri,
                markdownPreview = current.markdownPreview,
                secondaryUriToClear = if (wasSaveAs && file.uriString != previousUri) file.uriString else null
            )
            _state.value = current.copy(
                file = file,
                editorText = nextEditorState,
                validation = TextEditorValidation.validate(file.name, nextEditorState.text, file.mimeType),
                isSaving = false,
                pendingBackup = null,
                lastSaveWasSaveAs = wasSaveAs,
                saveCompletedCount = current.saveCompletedCount + 1,
                errorMessage = null
            )
        }
    }

    /**
     * Restores the saved draft when the underlying source file changed externally.
     */
    fun restoreConflictingDraft() {
        synchronized(historyLock) {
            val current = _state.value
            val draftText = current.conflictingDraftText ?: return
            val nextEditorState = EditorTextState(
                originalText = current.editorText.originalText,
                text = draftText
            )
            undoStack.clear()
            redoStack.clear()
            persistDraft(nextEditorState, markdownPreview = false)
            _state.value = current.copy(
                editorText = nextEditorState,
                validation = TextEditorValidation.validate(
                    current.file.name,
                    draftText,
                    current.file.mimeType
                ),
                markdownPreview = false,
                canUndo = false,
                canRedo = false,
                conflictingDraftText = null,
                errorMessage = null
            )
        }
    }

    /**
     * Keeps the freshly loaded external file contents and discards the stale draft.
     */
    fun loadLatestDiscardDraft() {
        synchronized(historyLock) {
            val current = _state.value
            clearDraftAsync(current.file.uriString, markdownPreview = current.markdownPreview)
            _state.value = current.copy(conflictingDraftText = null)
        }
    }

    /**
     * Clears any persisted disk draft for the current document (e.g., when the user
     * confirms discarding unsaved edits).
     */
    fun discardDraft() {
        val uriString = _state.value.file.uriString
        clearDraftAsync(uriString, markdownPreview = _state.value.markdownPreview)
    }

    private fun failSave(message: String) {
        synchronized(historyLock) {
            _state.value = _state.value.copy(isSaving = false, errorMessage = message)
        }
        // FV-001: staging may have changed while the save was failing; refresh
        // the banner so the user can still recover if a backup now exists.
        refreshPendingBackup()
    }

    private fun persistDraft(editorState: EditorTextState, markdownPreview: Boolean) {
        val activeFile = _state.value.file
        val uriString = activeFile.uriString
        savedStateHandle?.set(KEY_MARKDOWN_PREVIEW, markdownPreview)
        savedStateHandle?.set(KEY_HAS_DRAFT, editorState.isDirty)
        val store = draftStore ?: return
        draftSaveJob?.cancel()
        val textToSave = editorState.text
        val isDirty = editorState.isDirty
        pendingDraftFlush = if (isDirty) {
            PendingDraftFlush(
                uriString = uriString,
                text = textToSave,
                sourceSize = activeFile.sizeBytes,
                sourceLastModified = activeFile.lastModified
            )
        } else {
            null
        }
        draftSaveJob = viewModelScope.launch(Dispatchers.IO) {
            if (isDirty) {
                delay(DRAFT_SAVE_DEBOUNCE_MS)
                store.saveDraft(
                    uriString = uriString,
                    text = textToSave,
                    sourceSize = activeFile.sizeBytes,
                    sourceLastModified = activeFile.lastModified
                )
                pendingDraftFlush = null
            } else {
                store.clearDraft(uriString)
            }
        }
    }

    private fun clearDraftAsync(
        uriString: String,
        markdownPreview: Boolean,
        secondaryUriToClear: String? = null
    ) {
        draftSaveJob?.cancel()
        pendingDraftFlush = null
        savedStateHandle?.set(KEY_MARKDOWN_PREVIEW, markdownPreview)
        savedStateHandle?.set(KEY_HAS_DRAFT, false)
        val store = draftStore ?: return
        viewModelScope.launch(Dispatchers.IO) {
            store.clearDraft(uriString)
            if (secondaryUriToClear != null) {
                store.clearDraft(secondaryUriToClear)
            }
        }
    }

    override fun onCleared() {
        val pending = pendingDraftFlush
        if (pending != null && draftStore != null) {
            pendingDraftFlush = null
            draftStore.saveDraft(
                uriString = pending.uriString,
                text = pending.text,
                sourceSize = pending.sourceSize,
                sourceLastModified = pending.sourceLastModified
            )
        }
        super.onCleared()
    }

    private fun push(stack: ArrayDeque<TextEditDelta>, delta: TextEditDelta) {
        stack.addLast(delta)
        if (stack.size > MAX_HISTORY_SIZE) {
            stack.removeFirst()
        }
    }

    private fun computeDelta(before: String, after: String): TextEditDelta {
        val commonPrefix = before.commonPrefixWith(after).length
        val commonSuffix = before.length.coerceAtLeast(commonPrefix).let { _ ->
            val maxSuffix = minOf(before.length - commonPrefix, after.length - commonPrefix)
            var suffix = 0
            while (suffix < maxSuffix) {
                val b = before[before.length - 1 - suffix]
                val a = after[after.length - 1 - suffix]
                if (b != a) break
                suffix++
            }
            suffix
        }
        val removedText = before.substring(
            commonPrefix,
            before.length - commonSuffix
        )
        val insertedText = after.substring(
            commonPrefix,
            after.length - commonSuffix
        )
        return TextEditDelta(
            offset = commonPrefix,
            removedText = removedText,
            insertedText = insertedText
        )
    }

    private fun applyDelta(text: String, delta: TextEditDelta): Pair<String, TextEditDelta> {
        val updated = StringBuilder(text)
            .replace(
                delta.offset,
                delta.offset + delta.removedText.length,
                delta.insertedText
            )
            .toString()
        val inverse = TextEditDelta(
            offset = delta.offset,
            removedText = delta.insertedText,
            insertedText = delta.removedText
        )
        return updated to inverse
    }

    /**
     * Phase 6B-2 (S1-A): surfaces the safe, actionable causes produced by our own
     * repository layer (>2 MB size limit, non-UTF-8 encoding, unsupported editable
     * type, missing document) instead of swallowing them into a generic message.
     * Only messages emitted by TextEditorRepository are ever passed through; unknown
     * or raw OS/provider IOExceptions keep the generic fallback so provider paths
     * and URIs are never leaked to the UI.
     */
    private fun mapLoadError(error: Throwable): String {
        return when {
            error is SecurityException -> "Access to this file was denied."
            error is CharacterCodingException ->
                "This file is not valid UTF-8 and cannot be safely edited."
            error is FileNotFoundException ->
                "This file could not be found. It may have been moved or deleted."
            error is IOException -> when {
                error.message?.contains("2 MB") == true ->
                    "This file is larger than the 2 MB editor limit."
                error.message?.contains("not valid UTF-8") == true ->
                    "This file is not valid UTF-8 and cannot be safely edited."
                error.message?.contains("cannot be edited") == true ->
                    "This file type cannot be edited."
                else -> "The file could not be read. It may be unavailable."
            }
            else -> "An unexpected error occurred while loading the file."
        }
    }

    private fun mapSaveError(error: Throwable, isSaveAs: Boolean): String {
        return when (error) {
            is SecurityException ->
                "Access was denied while writing to this location."
            is SaveRollbackFailedException ->
                if (isSaveAs) {
                    "Save a Copy failed and the destination file could not be restored cleanly. Try Save a Copy to a new file."
                } else {
                    "Save failed and the original file could not be restored cleanly. Keep this editor open and use Save a Copy immediately to protect your text."
                }
            is IOException ->
                if (isSaveAs) {
                    "The file could not be written to the selected location."
                } else {
                    "The file could not be written. Your changes are kept in the editor."
                }
            else -> "An unexpected error occurred while saving."
        }
    }

    data class TextEditDelta(
        val offset: Int,
        val removedText: String,
        val insertedText: String
    )

    companion object {
        const val MAX_HISTORY_SIZE = 500
        const val DRAFT_SAVE_DEBOUNCE_MS = 250L
        const val KEY_HAS_DRAFT = "editor_has_draft"
        const val KEY_MARKDOWN_PREVIEW = "editor_markdown_preview"
    }
}

/**
 * Default factory used by the editor screen. Keeps the pre-FV-001 constructor
 * shape (file + storage) and, when the caller supplies creation extras, hands
 * the editor a real SavedStateHandle for lightweight UI flags while disk drafts
 * live in [draftStore].
 */
class TextEditorViewModelFactory(
    private val file: FileItem,
    private val storage: TextEditorStorage,
    private val draftStore: EditorDraftStore? = null,
    private val refreshSourceMetadata: (suspend (FileItem) -> FileItem?)? = null
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(TextEditorViewModel::class.java)) {
            throw IllegalArgumentException("Unsupported editor ViewModel type: ${modelClass.name}")
        }
        @Suppress("UNCHECKED_CAST")
        return modelClass.cast(
            TextEditorViewModel(
                file = file,
                storage = storage,
                draftStore = draftStore,
                refreshSourceMetadata = refreshSourceMetadata
            )
        )
    }

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        if (!modelClass.isAssignableFrom(TextEditorViewModel::class.java)) {
            throw IllegalArgumentException("Unsupported editor ViewModel type: ${modelClass.name}")
        }
        @Suppress("UNCHECKED_CAST")
        return modelClass.cast(
            TextEditorViewModel(
                file = file,
                storage = storage,
                savedStateHandle = extras.createSavedStateHandle(),
                draftStore = draftStore,
                refreshSourceMetadata = refreshSourceMetadata
            )
        )
    }
}

