package com.filevista.app.ui.preview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.preview.FilePreviewRepository
import com.filevista.app.data.preview.PreviewContent
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PreviewUiState {
    data object Loading : PreviewUiState
    data class Ready(val content: PreviewContent) : PreviewUiState
    data class Error(val message: String) : PreviewUiState
}

class FilePreviewViewModel(
    val file: FileItem,
    private val repository: FilePreviewRepository
) : ViewModel() {
    private val _state = MutableStateFlow<PreviewUiState>(PreviewUiState.Loading)
    val state: StateFlow<PreviewUiState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = PreviewUiState.Loading
            try {
                val content = withContext(Dispatchers.IO) { repository.load(file) }
                _state.value = PreviewUiState.Ready(content)
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                _state.value = PreviewUiState.Error("Access to this file was denied. Select it again to restore access.")
            } catch (error: IOException) {
                _state.value = PreviewUiState.Error(
                    error.message ?: "This file could not be previewed."
                )
            } catch (error: IllegalArgumentException) {
                _state.value = PreviewUiState.Error("This file is corrupted or uses an unsupported format.")
            } catch (error: IllegalStateException) {
                _state.value = PreviewUiState.Error("This file could not be rendered.")
            }
        }
    }

    fun showPdfPage(pageIndex: Int) {
        val current = (_state.value as? PreviewUiState.Ready)?.content as? PreviewContent.Pdf
            ?: return
        val requestedPage = pageIndex.coerceIn(0, current.pageCount - 1)
        if (requestedPage == current.pageIndex) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = PreviewUiState.Loading
            try {
                val page = withContext(Dispatchers.IO) {
                    repository.renderPdfPage(file, requestedPage)
                }
                _state.value = PreviewUiState.Ready(page)
            } catch (error: CancellationException) {
                throw error
            } catch (error: SecurityException) {
                _state.value = PreviewUiState.Error("Access to this PDF was denied.")
            } catch (error: IOException) {
                _state.value = PreviewUiState.Error(
                    error.message ?: "This PDF page could not be rendered."
                )
            } catch (error: IllegalArgumentException) {
                _state.value = PreviewUiState.Error("This PDF page is corrupted or unavailable.")
            } catch (error: IllegalStateException) {
                _state.value = PreviewUiState.Error("This PDF page could not be rendered.")
            }
        }
    }

    override fun onCleared() {
        repository.close()
    }
}

class FilePreviewViewModelFactory(
    private val file: FileItem,
    private val repository: FilePreviewRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(FilePreviewViewModel::class.java)) {
            throw IllegalArgumentException("Unsupported preview ViewModel type: ${modelClass.name}")
        }
        return modelClass.cast(FilePreviewViewModel(file, repository))
    }
}
