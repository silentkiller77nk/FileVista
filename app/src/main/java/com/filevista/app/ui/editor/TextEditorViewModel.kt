package com.filevista.app.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.filevista.app.data.editor.EditorSaveValidation
import com.filevista.app.data.editor.EditorTextState
import com.filevista.app.data.editor.TextEditorStorage
import com.filevista.app.data.editor.TextEditorValidation
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import java.io.IOException
import java.util.ArrayDeque
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TextEditorUiState(
    val file: FileItem,
    val editorText: EditorTextState = EditorTextState(""),
    val isLoading: Boolean = true,
    val isLoaded: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val markdownPreview: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val lastSaveWasSaveAs: Boolean = false,
    val saveCompletedCount: Int = 0
)

class TextEditorViewModel(
    file: FileItem,
    private val storage: TextEditorStorage
) : ViewModel() {
    private val _state = MutableStateFlow(TextEditorUiState(file))
    val state: StateFlow<TextEditorUiState> = _state.asStateFlow()
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    init {
        load()
    }

    fun load() {
        val file = _state.value.file
        viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, isLoaded = false, errorMessage = null)
            try {
                val text = withContext(Dispatchers.IO) {
                    storage.load(file.uriString, file.name)
                }
                _state.value = _state.value.copy(
                    editorText = EditorTextState(text),
                    isLoading = false,
                    isLoaded = true,
                    errorMessage = null,
                    canUndo = false,
                    canRedo = false
                )
                undoStack.clear()
                redoStack.clear()
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = "Access was denied. Re-select this file and try again."
                )
            } catch (error: IOException) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = error.message ?: "Unable to load this text file."
                )
            } catch (error: IllegalArgumentException) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = "This file cannot be edited."
                )
            } catch (error: UnsupportedOperationException) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = "This provider cannot open this file for editing."
                )
            } catch (error: IllegalStateException) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    errorMessage = "This provider could not load the text file."
                )
            }
        }
    }

    fun edit(text: String) {
        val current = _state.value
        if (current.isLoading || current.isSaving || text == current.editorText.text) return
        push(undoStack, current.editorText.text)
        redoStack.clear()
        _state.value = current.copy(
            editorText = current.editorText.edit(text),
            errorMessage = null,
            markdownPreview = false,
            canUndo = undoStack.isNotEmpty(),
            canRedo = false
        )
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val current = _state.value
        push(redoStack, current.editorText.text)
        _state.value = current.copy(
            editorText = current.editorText.edit(undoStack.removeLast()),
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            errorMessage = null
        )
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val current = _state.value
        push(undoStack, current.editorText.text)
        _state.value = current.copy(
            editorText = current.editorText.edit(redoStack.removeLast()),
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            errorMessage = null
        )
    }

    fun setMarkdownPreview(enabled: Boolean) {
        if (_state.value.file.fileType == FileType.MD) {
            _state.value = _state.value.copy(markdownPreview = enabled)
        }
    }

    fun save() {
        val current = _state.value
        if (!canSave(current, requireDirty = true)) return
        _state.value = current.copy(isSaving = true, errorMessage = null)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    storage.save(
                        current.file.uriString,
                        current.file.name,
                        current.editorText.text
                    )
                }
                completeSave(current.file, wasSaveAs = false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                failSave("Write access was denied. Use Save As to create an editable copy.")
            } catch (error: IOException) {
                failSave(error.message ?: "Unable to save. Your changes are still available.")
            } catch (error: IllegalArgumentException) {
                failSave("This file cannot be saved. Your changes are still available.")
            } catch (error: UnsupportedOperationException) {
                failSave("This provider does not support writing. Use Save As instead.")
            } catch (error: IllegalStateException) {
                failSave("This provider could not save the file. Your changes are still available.")
            }
        }
    }

    fun saveAs(uriString: String) {
        val current = _state.value
        if (!canSave(current, requireDirty = false)) return
        _state.value = current.copy(isSaving = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val savedName = withContext(Dispatchers.IO) {
                    storage.saveAs(
                        uriString,
                        current.file.name,
                        current.editorText.text
                    )
                }
                val savedFile = current.file.copy(
                    id = uriString,
                    name = savedName,
                    uriString = uriString,
                    fileType = FileType.fromFileName(savedName),
                    sizeBytes = current.editorText.text.toByteArray(Charsets.UTF_8).size.toLong(),
                    lastModified = System.currentTimeMillis()
                )
                completeSave(savedFile, wasSaveAs = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                failSave("Write access was denied. Your changes are still available.")
            } catch (error: IOException) {
                failSave(error.message ?: "Save As failed. Your changes are still available.")
            } catch (error: IllegalArgumentException) {
                failSave("Choose a TXT or Markdown destination. Your changes are still available.")
            } catch (error: UnsupportedOperationException) {
                failSave("This provider does not support writing. Your changes are still available.")
            } catch (error: IllegalStateException) {
                failSave("This provider could not save the copy. Your changes are still available.")
            }
        }
    }

    private fun canSave(current: TextEditorUiState, requireDirty: Boolean): Boolean {
        if (current.isLoading || !current.isLoaded || current.isSaving) {
            return false
        }
        if (requireDirty && !current.editorText.isDirty) return false
        return TextEditorValidation.validate(current.file.name, current.editorText.text) ==
            EditorSaveValidation.VALID
    }

    private fun completeSave(file: FileItem, wasSaveAs: Boolean) {
        val current = _state.value
        _state.value = current.copy(
            file = file,
            editorText = current.editorText.markSaved(),
            isSaving = false,
            errorMessage = null,
            markdownPreview = current.markdownPreview && file.fileType == FileType.MD,
            canUndo = false,
            canRedo = false,
            lastSaveWasSaveAs = wasSaveAs,
            saveCompletedCount = current.saveCompletedCount + 1
        )
        undoStack.clear()
        redoStack.clear()
    }

    private fun failSave(message: String) {
        val current = _state.value
        _state.value = current.copy(
            editorText = current.editorText.saveFailed(message),
            isSaving = false,
            errorMessage = message
        )
    }

    private fun push(stack: ArrayDeque<String>, text: String) {
        if (stack.size == MAX_UNDO_STEPS) stack.removeFirst()
        stack.addLast(text)
    }

    companion object {
        private const val MAX_UNDO_STEPS = 20
    }
}

class TextEditorViewModelFactory(
    private val file: FileItem,
    private val storage: TextEditorStorage
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(TextEditorViewModel::class.java)) {
            throw IllegalArgumentException("Unsupported editor ViewModel type: ${modelClass.name}")
        }
        return modelClass.cast(TextEditorViewModel(file, storage))
    }
}
