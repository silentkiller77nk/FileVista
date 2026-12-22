package com.filevista.app.ui.preview

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.preview.FilePreviewRepository
import com.filevista.app.data.preview.FilePreviewRouter
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.data.preview.PreviewKind
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PreviewUiState {
    data object Loading : PreviewUiState
    data class Ready(val content: PreviewContent) : PreviewUiState
    /**
     * Phase 6B-2 (S2-B): [isRetryable] is `true` by default for full source
     * compatibility. Phase 7B also sets it to `false` for deterministic preview
     * failures (unsupported kinds, permanent size/format limits, invalid text), where
     * retrying can never succeed.
     */
    data class Error(
        val message: String,
        val isRetryable: Boolean = true
    ) : PreviewUiState
}

class FilePreviewViewModel(
    initialFile: FileItem,
    private val loadContent: suspend (FileItem) -> PreviewContent,
    private val renderPdfPageContent: suspend (FileItem, Int) -> PreviewContent.Pdf,
    private val refreshMetadata: (suspend (FileItem) -> FileItem?)? = null,
    private val closeResources: () -> Unit = {}
) : ViewModel() {
    constructor(
        file: FileItem,
        repository: FilePreviewRepository,
        refreshMetadata: (suspend (FileItem) -> FileItem?)? = null
    ) : this(
        initialFile = file,
        loadContent = { item -> repository.load(item) },
        renderPdfPageContent = { item, pageIndex -> repository.renderPdfPage(item, pageIndex) },
        refreshMetadata = refreshMetadata,
        closeResources = { repository.closeAsync() }
    )

    private val _currentFile = MutableStateFlow(initialFile)
    val currentFile: StateFlow<FileItem> = _currentFile.asStateFlow()
    val file: FileItem
        get() = _currentFile.value

    private val _state = MutableStateFlow<PreviewUiState>(PreviewUiState.Loading)
    val state: StateFlow<PreviewUiState> = _state.asStateFlow()

    private val _isPaging = MutableStateFlow(false)
    val isPaging: StateFlow<Boolean> = _isPaging.asStateFlow()

    private var loadJob: Job? = null
    private var recycleJob: Job? = null
    private var lastFailedPdfPage: Int? = null
    private var activePdfBitmap: Bitmap? = null
    private var pendingRecycleBitmap: Bitmap? = null

    init {
        load()
    }

    fun retry() {
        val failedPage = lastFailedPdfPage
        if (failedPage != null) {
            retryPdfPage(failedPage)
        } else {
            load(forceMetadataRefresh = true)
        }
    }

    fun load(forceMetadataRefresh: Boolean = false) {
        loadJob?.cancel()
        lastFailedPdfPage = null
        _isPaging.value = false
        loadJob = viewModelScope.launch {
            _state.value = PreviewUiState.Loading
            try {
                val targetFile = resolveTargetFile(forceMetadataRefresh)
                val content = withContext(Dispatchers.IO) { loadContent(targetFile) }
                trackPdfBitmap((content as? PreviewContent.Pdf)?.bitmap)
                _state.value = PreviewUiState.Ready(content)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _state.value = PreviewUiState.Error(
                    message = mapLoadError(error),
                    isRetryable = isRetryableLoadError(error)
                )
            }
        }
    }

    fun showPdfPage(pageIndex: Int) {
        val current = (_state.value as? PreviewUiState.Ready)?.content as? PreviewContent.Pdf
            ?: return
        val requestedPage = pageIndex.coerceIn(0, (current.pageCount - 1).coerceAtLeast(0))
        if (requestedPage == current.pageIndex) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _isPaging.value = true
            try {
                val page = withContext(Dispatchers.IO) {
                    renderPdfPageContent(_currentFile.value, requestedPage)
                }
                lastFailedPdfPage = null
                trackPdfBitmap(page.bitmap)
                _state.value = PreviewUiState.Ready(page)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastFailedPdfPage = requestedPage
                _state.value = PreviewUiState.Error(mapPdfError(error))
            } finally {
                _isPaging.value = false
            }
        }
    }

    private fun retryPdfPage(pageIndex: Int) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = PreviewUiState.Loading
            _isPaging.value = false
            try {
                val targetFile = resolveTargetFile(forceMetadataRefresh = true)
                val page = withContext(Dispatchers.IO) {
                    renderPdfPageContent(targetFile, pageIndex)
                }
                lastFailedPdfPage = null
                trackPdfBitmap(page.bitmap)
                _state.value = PreviewUiState.Ready(page)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastFailedPdfPage = pageIndex
                _state.value = PreviewUiState.Error(mapPdfError(error))
            }
        }
    }

    private suspend fun resolveTargetFile(forceMetadataRefresh: Boolean): FileItem {
        return withContext(Dispatchers.IO) {
            val current = _currentFile.value
            val needsMetadata = forceMetadataRefresh ||
                current.sizeBytes < 0L ||
                current.mimeType.isNullOrBlank()
            if (needsMetadata && refreshMetadata != null) {
                val refreshed = refreshMetadata.invoke(current)
                    ?: throw SecurityException("File is no longer accessible.")
                _currentFile.value = refreshed
                refreshed
            } else {
                current
            }
        }
    }

    private fun trackPdfBitmap(newBitmap: Bitmap?) {
        val oldActive = activePdfBitmap
        if (oldActive != null && oldActive !== newBitmap) {
            pendingRecycleBitmap?.let { stale ->
                if (stale !== newBitmap) safeRecycle(stale)
            }
            pendingRecycleBitmap = oldActive
            recycleJob?.cancel()
            recycleJob = viewModelScope.launch {
                delay(BITMAP_RECYCLE_DELAY_MS)
                val toRecycle = pendingRecycleBitmap
                if (toRecycle != null && toRecycle !== activePdfBitmap) {
                    pendingRecycleBitmap = null
                    safeRecycle(toRecycle)
                }
            }
        }
        activePdfBitmap = newBitmap
    }

    private fun safeRecycle(bitmap: Bitmap) {
        try {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        } catch (_: RuntimeException) {
            // Ignore unmocked android.graphics.Bitmap calls in JVM unit tests.
        }
    }

    /**
     * Phase 6B-2 (S2-B): true when the file resolves to the unsupported preview
     * route, i.e. the repository can only ever fail with "cannot be previewed".
     */
    private fun isUnsupportedPreviewTarget(): Boolean {
        val current = _currentFile.value
        return FilePreviewRouter.route(current.name, current.mimeType) ==
            PreviewKind.UNSUPPORTED
    }

    /**
     * Phase 7B: deterministic preview failures cannot be fixed by tapping Retry. PDF page
     * rendering keeps its own retry path, and transient I/O or permission failures remain
     * retryable.
     */
    private fun isRetryableLoadError(error: Throwable): Boolean {
        if (isUnsupportedPreviewTarget()) return false
        if (error !is IOException) return true
        val message = error.message ?: return true
        return NON_RETRYABLE_PREVIEW_ERROR_MARKERS.none { marker ->
            message.contains(marker, ignoreCase = true)
        }
    }

    private fun mapLoadError(error: Throwable): String = when (error) {
        is SecurityException -> "Access to this file was denied. Select it again to restore access."
        is IOException -> error.message ?: "This file could not be previewed."
        is IllegalArgumentException -> "This file is corrupted or uses an unsupported format."
        is IllegalStateException -> "This file could not be rendered."
        is UnsupportedOperationException -> "This file provider does not support previewing this file."
        is OutOfMemoryError -> "This file is too large to display on this device."
        else -> "An unexpected error occurred while previewing this file."
    }

    private fun mapPdfError(error: Throwable): String = when (error) {
        is SecurityException -> "Access to this PDF was denied."
        is IOException -> error.message ?: "This PDF page could not be rendered."
        is IllegalArgumentException -> "This PDF page is corrupted or unavailable."
        is IllegalStateException -> "This PDF page could not be rendered."
        is UnsupportedOperationException -> "This provider does not support rendering this PDF."
        is OutOfMemoryError -> "This PDF page is too large to render on this device."
        else -> "An unexpected error occurred while rendering this PDF page."
    }

    override fun onCleared() {
        loadJob?.cancel()
        recycleJob?.cancel()
        pendingRecycleBitmap?.let(::safeRecycle)
        pendingRecycleBitmap = null
        activePdfBitmap?.let(::safeRecycle)
        activePdfBitmap = null
        closeResources()
    }

    private companion object {
        const val BITMAP_RECYCLE_DELAY_MS = 300L

        /**
         * Phase 7B: substrings of deterministic preview failures. "safe preview size limit"
         * also matches the sized variants ("exceeds the 25 MB safe preview size limit").
         */
        private val NON_RETRYABLE_PREVIEW_ERROR_MARKERS = listOf(
            "safe preview size limit",
            "too complex to preview",
            "invalid or unsupported",
            "not valid UTF-8",
            "This file is empty.",
            "has no readable text",
            "cannot be previewed"
        )
    }
}

class FilePreviewViewModelFactory(
    private val file: FileItem,
    private val repository: FilePreviewRepository,
    private val refreshMetadata: (suspend (FileItem) -> FileItem?)? = null
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (!modelClass.isAssignableFrom(FilePreviewViewModel::class.java)) {
            throw IllegalArgumentException("Unsupported preview ViewModel type: ${modelClass.name}")
        }
        return modelClass.cast(FilePreviewViewModel(file, repository, refreshMetadata))
    }
}
