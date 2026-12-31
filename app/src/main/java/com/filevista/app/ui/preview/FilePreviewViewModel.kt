package com.filevista.app.ui.preview

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.filevista.app.core.io.ByteBudgetLruCache
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.preview.FilePreviewRepository
import com.filevista.app.data.preview.FilePreviewRouter
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.data.preview.PreviewKind
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PreviewErrorKind {
    UNSUPPORTED,
    PASSWORD_PROTECTED,
    CORRUPTED,
    GENERIC
}

@Immutable
sealed interface PreviewUiState {
    @Immutable
    data object Loading : PreviewUiState

    @Immutable
    data class Ready(val content: PreviewContent) : PreviewUiState

    /**
     * Phase 6B-2 (S2-B): [isRetryable] is `true` by default for full source
     * compatibility. Phase 7B also sets it to `false` for deterministic preview
     * failures (unsupported kinds, permanent size/format limits, invalid text), where
     * retrying can never succeed.
     */
    @Immutable
    data class Error(
        val message: String,
        val isRetryable: Boolean = true,
        val kind: PreviewErrorKind = PreviewErrorKind.GENERIC
    ) : PreviewUiState
}

class FilePreviewViewModel(
    initialFile: FileItem,
    private val loadContent: suspend (FileItem) -> PreviewContent,
    private val renderPdfPageContent: suspend (FileItem, Int) -> PreviewContent.Pdf,
    private val refreshMetadata: (suspend (FileItem) -> FileItem?)? = null,
    private val closeResources: () -> Unit = {},
    private val renderPdfPageScaled: (suspend (FileItem, Int, Float) -> PreviewContent.Pdf)? = null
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
        closeResources = { repository.closeAsync() },
        renderPdfPageScaled = { item, pageIndex, scale ->
            repository.renderPdfPage(item, pageIndex, scale)
        }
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
    private var prefetchJob: Job? = null
    private var lastFailedPdfPage: Int? = null
    private var cachedPdfPageCount: Int = 0
    private var cachedPdfUri: String? = null
    private val cachedByIndex = HashMap<Int, Bitmap>()
    private val pdfPageCache = ByteBudgetLruCache<Int, Bitmap>(
        maxBytes = PDF_PAGE_CACHE_MAX_BYTES,
        sizeOf = { _, bitmap -> safeBitmapByteSize(bitmap) },
        onEvict = { key, evicted ->
            if (cachedByIndex[key] === evicted) {
                cachedByIndex.remove(key)
            }
            // WHY: Never call bitmap.recycle() synchronously on LRU eviction because Compose
            // may still draw the evicted reference during the current frame or transition.
            // On Android 8+ (minSdk = 26), GC reclaims native pixel memory once unreferenced.
        }
    )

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
        prefetchJob?.cancel()
        lastFailedPdfPage = null
        _isPaging.value = false
        clearPdfPageCache()
        loadJob = viewModelScope.launch {
            _state.value = PreviewUiState.Loading
            try {
                val targetFile = resolveTargetFile(forceMetadataRefresh)
                val content = withContext(Dispatchers.IO) { loadContent(targetFile) }
                if (content is PreviewContent.Pdf) {
                    cachedPdfUri = targetFile.uriString
                    cachedPdfPageCount = content.pageCount
                    cachePdfPage(content.pageIndex, content.bitmap)
                    schedulePdfPrefetch(targetFile, content.pageIndex + 1, content.pageCount)
                }
                _state.value = PreviewUiState.Ready(content)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val errorKind = classifyLoadError(error)
                _state.value = PreviewUiState.Error(
                    message = mapLoadError(error, errorKind),
                    isRetryable = isRetryableLoadError(error, errorKind),
                    kind = errorKind
                )
            }
        }
    }

    fun showPdfPage(pageIndex: Int) {
        val current = (_state.value as? PreviewUiState.Ready)?.content as? PreviewContent.Pdf
            ?: return
        val requestedPage = pageIndex.coerceIn(0, (current.pageCount - 1).coerceAtLeast(0))
        if (requestedPage == current.pageIndex) return

        val targetFile = _currentFile.value
        val cached = if (cachedPdfUri == targetFile.uriString) {
            pdfPageCache.get(requestedPage)?.takeIf { !safeIsRecycled(it) }
        } else {
            null
        }
        if (cached != null) {
            loadJob?.cancel()
            lastFailedPdfPage = null
            _state.value = PreviewUiState.Ready(
                PreviewContent.Pdf(cached, requestedPage, current.pageCount)
            )
            schedulePdfPrefetch(targetFile, requestedPage + 1, current.pageCount)
            return
        }

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _isPaging.value = true
            try {
                val page = withContext(Dispatchers.IO) {
                    renderPdfPageContent(targetFile, requestedPage)
                }
                lastFailedPdfPage = null
                cachedPdfUri = targetFile.uriString
                cachedPdfPageCount = page.pageCount
                cachePdfPage(page.pageIndex, page.bitmap)
                _state.value = PreviewUiState.Ready(page)
                schedulePdfPrefetch(targetFile, page.pageIndex + 1, page.pageCount)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val errorKind = classifyPdfError(error)
                val retryable = errorKind == PreviewErrorKind.GENERIC
                lastFailedPdfPage = if (retryable) requestedPage else null
                _state.value = PreviewUiState.Error(
                    message = mapPdfError(error, errorKind),
                    isRetryable = retryable,
                    kind = errorKind
                )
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
                cachedPdfUri = targetFile.uriString
                cachedPdfPageCount = page.pageCount
                cachePdfPage(page.pageIndex, page.bitmap)
                _state.value = PreviewUiState.Ready(page)
                schedulePdfPrefetch(targetFile, page.pageIndex + 1, page.pageCount)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val errorKind = classifyPdfError(error)
                val retryable = errorKind == PreviewErrorKind.GENERIC
                lastFailedPdfPage = if (retryable) pageIndex else null
                _state.value = PreviewUiState.Error(
                    message = mapPdfError(error, errorKind),
                    isRetryable = retryable,
                    kind = errorKind
                )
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
                    ?: throw SecurityException(FilePreviewRepository.SAF_EXPIRED_MESSAGE)
                _currentFile.value = refreshed
                refreshed
            } else {
                current
            }
        }
    }

    private fun cachePdfPage(pageIndex: Int, bitmap: Bitmap) {
        if (safeIsRecycled(bitmap)) return
        val previous = cachedByIndex.put(pageIndex, bitmap)
        val inserted = pdfPageCache.put(pageIndex, bitmap)
        if (!inserted) {
            if (previous != null) cachedByIndex[pageIndex] = previous else cachedByIndex.remove(pageIndex)
        }
    }

    fun getCachedPdfPage(pageIndex: Int): Bitmap? {
        val targetUri = _currentFile.value.uriString
        if (cachedPdfUri != targetUri) return null
        return pdfPageCache.get(pageIndex)?.takeIf { !safeIsRecycled(it) }
    }

    suspend fun loadPdfPageForPager(pageIndex: Int): Bitmap? {
        val targetFile = _currentFile.value
        if (pageIndex < 0) return null
        if (cachedPdfPageCount > 0 && pageIndex >= cachedPdfPageCount) return null
        getCachedPdfPage(pageIndex)?.let { return it }
        return try {
            val page = withContext(Dispatchers.IO) {
                if (cachedPdfUri == targetFile.uriString) {
                    pdfPageCache.get(pageIndex)?.takeIf { !safeIsRecycled(it) }
                        ?.let { return@withContext PreviewContent.Pdf(it, pageIndex, cachedPdfPageCount) }
                }
                renderPdfPageContent(targetFile, pageIndex)
            }
            if (cachedPdfUri == null) {
                cachedPdfUri = targetFile.uriString
                cachedPdfPageCount = page.pageCount
            }
            if (cachedPdfUri == targetFile.uriString) {
                cachePdfPage(page.pageIndex, page.bitmap)
            }
            page.bitmap.takeIf { !safeIsRecycled(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }

    fun prefetchPdfNeighbors(centerPage: Int, pageCount: Int) {
        if (pageCount <= 0) return
        val targetFile = _currentFile.value
        if (cachedPdfUri != targetFile.uriString) return
        val candidates = listOf(centerPage - 1, centerPage, centerPage + 1)
            .filter { it in 0 until pageCount && getCachedPdfPage(it) == null }
        if (candidates.isEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            for (index in candidates) {
                if (cachedPdfUri != targetFile.uriString) break
                if (getCachedPdfPage(index) != null) continue
                try {
                    val prefetched = withContext(Dispatchers.IO) {
                        renderPdfPageContent(targetFile, index)
                    }
                    if (cachedPdfUri == targetFile.uriString && prefetched.pageCount == cachedPdfPageCount) {
                        cachePdfPage(prefetched.pageIndex, prefetched.bitmap)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    // Best-effort neighbor prefetch.
                }
            }
        }
    }

    suspend fun renderSharpPdfPage(pageIndex: Int, zoomScale: Float): Bitmap? {
        val scaledRenderer = renderPdfPageScaled ?: return null
        if (zoomScale <= 1.05f || pageIndex < 0) return null
        val targetFile = _currentFile.value
        return try {
            val page = withContext(Dispatchers.IO) {
                scaledRenderer(targetFile, pageIndex, zoomScale.coerceIn(1f, 2.5f))
            }
            if (cachedPdfUri == targetFile.uriString) {
                page.bitmap.takeIf { !safeIsRecycled(it) }
            } else {
                null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }

    private fun schedulePdfPrefetch(file: FileItem, nextPageIndex: Int, pageCount: Int) {
        if (nextPageIndex !in 0 until pageCount) return
        val center = (nextPageIndex - 1).coerceIn(0, pageCount - 1)
        val candidates = listOf(center - 1, nextPageIndex)
            .filter { it in 0 until pageCount && !(cachedPdfUri == file.uriString && pdfPageCache.get(it) != null) }
            .distinct()
        if (candidates.isEmpty()) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            for (candidate in candidates) {
                try {
                    val prefetched = withContext(Dispatchers.IO) {
                        renderPdfPageContent(file, candidate)
                    }
                    if (cachedPdfUri == file.uriString && prefetched.pageCount == cachedPdfPageCount) {
                        cachePdfPage(prefetched.pageIndex, prefetched.bitmap)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    // Best-effort prefetch; foreground paging surfaces any real error.
                }
            }
        }
    }

    private fun clearPdfPageCache() {
        cachedPdfUri = null
        cachedPdfPageCount = 0
        pdfPageCache.clear()
        cachedByIndex.clear()
    }

    private fun safeBitmapByteSize(bitmap: Bitmap): Int = try {
        bitmap.allocationByteCount.coerceAtLeast(0)
    } catch (_: RuntimeException) {
        // Fallback for JVM unit tests with unmocked Bitmap.
        0
    }

    private fun safeIsRecycled(bitmap: Bitmap): Boolean = try {
        bitmap.isRecycled
    } catch (_: RuntimeException) {
        false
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

    private fun classifyLoadError(error: Throwable): PreviewErrorKind {
        val message = error.message.orEmpty()
        if (isPasswordProtectedMessage(message)) return PreviewErrorKind.PASSWORD_PROTECTED
        if (error is SecurityException) return PreviewErrorKind.GENERIC
        if (error is IOException && message.contains("cannot be previewed", ignoreCase = true)) {
            return PreviewErrorKind.UNSUPPORTED
        }
        if (error is IllegalArgumentException) return PreviewErrorKind.CORRUPTED
        if (error is IOException && isCorruptedMessage(message)) {
            return PreviewErrorKind.CORRUPTED
        }
        if (isUnsupportedPreviewTarget()) return PreviewErrorKind.UNSUPPORTED
        return PreviewErrorKind.GENERIC
    }

    private fun classifyPdfError(error: Throwable): PreviewErrorKind {
        val message = error.message.orEmpty()
        if (error is SecurityException && isPasswordProtectedMessage(message)) {
            return PreviewErrorKind.PASSWORD_PROTECTED
        }
        if (error is IOException && isPasswordProtectedMessage(message)) {
            return PreviewErrorKind.PASSWORD_PROTECTED
        }
        if (error is IllegalArgumentException) return PreviewErrorKind.CORRUPTED
        if (error is IOException && isCorruptedMessage(message)) {
            return PreviewErrorKind.CORRUPTED
        }
        return PreviewErrorKind.GENERIC
    }

    private fun isPasswordProtectedMessage(message: String): Boolean =
        PASSWORD_ERROR_MARKERS.any { marker -> message.contains(marker, ignoreCase = true) }

    private fun isCorruptedMessage(message: String): Boolean =
        CORRUPTED_ERROR_MARKERS.any { marker -> message.contains(marker, ignoreCase = true) }

    /**
     * Phase 7B: deterministic preview failures cannot be fixed by tapping Retry. PDF page
     * rendering keeps its own retry path, and transient I/O or permission failures remain
     * retryable.
     */
    private fun isRetryableLoadError(error: Throwable, kind: PreviewErrorKind): Boolean {
        if (
            kind == PreviewErrorKind.UNSUPPORTED ||
            kind == PreviewErrorKind.PASSWORD_PROTECTED ||
            kind == PreviewErrorKind.CORRUPTED
        ) {
            return false
        }
        if (error !is IOException) return true
        val message = error.message ?: return true
        return NON_RETRYABLE_PREVIEW_ERROR_MARKERS.none { marker ->
            message.contains(marker, ignoreCase = true)
        }
    }

    private fun mapLoadError(error: Throwable, kind: PreviewErrorKind): String = when {
        kind == PreviewErrorKind.PASSWORD_PROTECTED ->
            "This file is password-protected and cannot be opened."
        error is SecurityException -> error.message?.takeIf { it.isNotBlank() }
            ?: FilePreviewRepository.SAF_EXPIRED_MESSAGE
        error is IOException -> error.message ?: "This file could not be previewed."
        error is IllegalArgumentException -> "This file is corrupted or uses an unsupported format."
        error is IllegalStateException -> "This file could not be rendered."
        error is UnsupportedOperationException -> "This file provider does not support previewing this file."
        error is OutOfMemoryError -> "This file is too large to display on this device."
        else -> "An unexpected error occurred while previewing this file."
    }

    private fun mapPdfError(error: Throwable, kind: PreviewErrorKind): String = when {
        kind == PreviewErrorKind.PASSWORD_PROTECTED ->
            "This PDF is password-protected and cannot be rendered."
        error is SecurityException -> error.message?.takeIf { it.isNotBlank() }
            ?: FilePreviewRepository.SAF_EXPIRED_MESSAGE
        error is IOException -> error.message ?: "This PDF page could not be rendered."
        error is IllegalArgumentException -> "This PDF page is corrupted or unavailable."
        error is IllegalStateException -> "This PDF page could not be rendered."
        error is UnsupportedOperationException -> "This provider does not support rendering this PDF."
        error is OutOfMemoryError -> "This PDF page is too large to render on this device."
        else -> "An unexpected error occurred while rendering this PDF page."
    }

    override fun onCleared() {
        loadJob?.cancel()
        prefetchJob?.cancel()
        clearPdfPageCache()
        closeResources()
    }

    private companion object {
        const val PDF_PAGE_CACHE_MAX_BYTES = 28 * 1024 * 1024

        /**
         * Phase 7B: substrings of deterministic preview failures. "safe preview size limit"
         * also matches the sized variants ("exceeds the 25 MB safe preview size limit").
         */
        private val PASSWORD_ERROR_MARKERS = listOf(
            "password-protected",
            "password required",
            "incorrect password",
            "encrypted"
        )

        private val CORRUPTED_ERROR_MARKERS = listOf(
            "corrupted",
            "invalid",
            "damaged"
        )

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
