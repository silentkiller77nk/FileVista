package com.filevista.app.data.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

@Immutable
sealed interface DownloadState {
    @Immutable
    data object Idle : DownloadState

    @Immutable
    data class InProgress(
        val fileName: String,
        val bytesCopied: Long,
        val totalBytes: Long
    ) : DownloadState

    @Immutable
    data class Success(
        val savedName: String,
        val destinationLabel: String
    ) : DownloadState

    @Immutable
    data object Cancelled : DownloadState

    @Immutable
    data class Error(val message: String) : DownloadState
}

/**
 * Pure-Kotlin helper that sanitizes user-visible filenames and resolves duplicate collisions
 * deterministically (`report.pdf` -> `report (1).pdf` -> `report (2).pdf`).
 */
object FilenameResolver {
    private const val MAX_NAME_LENGTH = 180
    private val INVALID_CHARS = charArrayOf('/', '\\', '<', '>', ':', '"', '|', '?', '*')

    fun sanitize(rawName: String, fallbackName: String = "document"): String {
        val stripped = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        val cleaned = buildString(stripped.length) {
            for (ch in stripped) {
                when {
                    ch.code < 0x20 || ch == '\u007F' -> append('_')
                    ch in INVALID_CHARS -> append('_')
                    else -> append(ch)
                }
            }
        }
            .replace("..", "_")
            .trim()
            .trimEnd('.')
        val safe = cleaned.ifBlank { fallbackName }
        if (safe.length <= MAX_NAME_LENGTH) return safe

        val dotIndex = safe.lastIndexOf('.')
        return if (dotIndex > 0 && safe.length - dotIndex <= 16) {
            val ext = safe.substring(dotIndex)
            val baseMax = (MAX_NAME_LENGTH - ext.length).coerceAtLeast(1)
            safe.substring(0, baseMax) + ext
        } else {
            safe.substring(0, MAX_NAME_LENGTH)
        }
    }

    fun resolveUniqueName(desiredName: String, existingNames: Set<String>): String {
        val safeDesired = sanitize(desiredName)
        if (existingNames.isEmpty()) return safeDesired
        val existingLower = existingNames.mapTo(HashSet(existingNames.size)) {
            it.lowercase(Locale.ROOT)
        }
        if (safeDesired.lowercase(Locale.ROOT) !in existingLower) {
            return safeDesired
        }

        val (stem, extension) = splitStemAndExtension(safeDesired)
        var counter = 1
        while (counter <= 10_000) {
            val candidate = "$stem ($counter)$extension"
            if (candidate.lowercase(Locale.ROOT) !in existingLower) {
                return candidate
            }
            counter++
        }
        return "$stem (${System.currentTimeMillis()})$extension"
    }

    internal fun splitStemAndExtension(fileName: String): Pair<String, String> {
        val dotIndex = fileName.lastIndexOf('.')
        // Preserve dotfiles such as `.gitignore` as extensionless stems.
        return if (dotIndex > 0) {
            fileName.substring(0, dotIndex) to fileName.substring(dotIndex)
        } else {
            fileName to ""
        }
    }
}

/**
 * Zero-permission streaming copy manager supporting:
 * 1. Quick Save to Downloads via `MediaStore.Downloads` (`IS_PENDING`) on API 29+.
 * 2. SAF destination copy via `ACTION_CREATE_DOCUMENT` on all supported API levels (26–36).
 */
class FileDownloadManager(
    private val contentResolver: ContentResolver
) {
    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun resetState() {
        if (_state.value !is DownloadState.InProgress) {
            _state.value = DownloadState.Idle
        }
    }

    fun cancel() {
        activeJob?.cancel()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun saveToDownloads(
        sourceUri: Uri,
        fileName: String,
        mimeType: String?,
        expectedSizeBytes: Long
    ): DownloadState = withContext(Dispatchers.IO) {
        activeJob = currentCoroutineContext()[Job]
        val safeDesired = FilenameResolver.sanitize(fileName)
        val existingNames = queryExistingDownloadNames(safeDesired)
        val resolvedName = FilenameResolver.resolveUniqueName(safeDesired, existingNames)
        val effectiveMime = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "application/octet-stream"

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, resolvedName)
            put(MediaStore.Downloads.MIME_TYPE, effectiveMime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        var insertedUri: Uri? = null
        try {
            val targetUri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to create a file in Downloads.")
            insertedUri = targetUri

            _state.value = DownloadState.InProgress(resolvedName, 0L, expectedSizeBytes)
            val input = openSourceStream(sourceUri)
            input.use { src ->
                val output = contentResolver.openOutputStream(targetUri)
                    ?: throw IOException("Unable to write to Downloads.")
                output.use { dst ->
                    streamCopy(src, dst, resolvedName, expectedSizeBytes)
                }
            }

            val finalizeValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            contentResolver.update(targetUri, finalizeValues, null, null)
            insertedUri = null
            DownloadState.Success(resolvedName, "Downloads").also { _state.value = it }
        } catch (cancelled: CancellationException) {
            deleteQuietly(insertedUri)
            _state.value = DownloadState.Cancelled
            throw cancelled
        } catch (_: SecurityException) {
            deleteQuietly(insertedUri)
            DownloadState.Error(ACCESS_EXPIRED_MESSAGE).also { _state.value = it }
        } catch (error: IOException) {
            deleteQuietly(insertedUri)
            DownloadState.Error(
                error.message?.takeIf { it.isNotBlank() } ?: "Unable to save this file to Downloads."
            ).also { _state.value = it }
        } catch (_: RuntimeException) {
            deleteQuietly(insertedUri)
            DownloadState.Error("Unable to save this file to Downloads.").also { _state.value = it }
        } finally {
            activeJob = null
        }
    }

    suspend fun saveToUri(
        sourceUri: Uri,
        destinationUri: Uri,
        fileName: String,
        expectedSizeBytes: Long
    ): DownloadState = withContext(Dispatchers.IO) {
        activeJob = currentCoroutineContext()[Job]
        val safeName = FilenameResolver.sanitize(fileName)
        try {
            _state.value = DownloadState.InProgress(safeName, 0L, expectedSizeBytes)
            val input = openSourceStream(sourceUri)
            input.use { src ->
                val output = openDestinationStream(destinationUri)
                output.use { dst ->
                    streamCopy(src, dst, safeName, expectedSizeBytes)
                }
            }
            DownloadState.Success(safeName, "selected folder").also { _state.value = it }
        } catch (cancelled: CancellationException) {
            deleteDocumentQuietly(destinationUri)
            _state.value = DownloadState.Cancelled
            throw cancelled
        } catch (_: SecurityException) {
            deleteDocumentQuietly(destinationUri)
            DownloadState.Error(ACCESS_EXPIRED_MESSAGE).also { _state.value = it }
        } catch (error: IOException) {
            deleteDocumentQuietly(destinationUri)
            DownloadState.Error(
                error.message?.takeIf { it.isNotBlank() } ?: "Unable to save this file."
            ).also { _state.value = it }
        } catch (_: RuntimeException) {
            deleteDocumentQuietly(destinationUri)
            DownloadState.Error("Unable to save this file.").also { _state.value = it }
        } finally {
            activeJob = null
        }
    }

    private suspend fun streamCopy(
        input: InputStream,
        output: OutputStream,
        fileName: String,
        expectedSizeBytes: Long
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        var totalCopied = 0L
        var lastEmitNs = System.nanoTime()
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            totalCopied += read
            val nowNs = System.nanoTime()
            if (nowNs - lastEmitNs >= PROGRESS_THROTTLE_NS) {
                lastEmitNs = nowNs
                _state.value = DownloadState.InProgress(fileName, totalCopied, expectedSizeBytes)
            }
        }
        output.flush()
        _state.value = DownloadState.InProgress(fileName, totalCopied, maxOf(expectedSizeBytes, totalCopied))
    }

    private fun openSourceStream(sourceUri: Uri): InputStream {
        return contentResolver.openInputStream(sourceUri)
            ?: throw IOException("Unable to read the selected file.")
    }

    private fun openDestinationStream(destinationUri: Uri): OutputStream {
        return try {
            contentResolver.openOutputStream(destinationUri, "wt")
                ?: contentResolver.openOutputStream(destinationUri)
                ?: throw IOException("Unable to open the destination file.")
        } catch (_: IllegalArgumentException) {
            contentResolver.openOutputStream(destinationUri)
                ?: throw IOException("Unable to open the destination file.")
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryExistingDownloadNames(desiredName: String): Set<String> {
        val (stem, _) = FilenameResolver.splitStemAndExtension(desiredName)
        val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("$stem%")
        val names = mutableSetOf<String>()
        return try {
            contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                if (nameCol >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(nameCol)?.takeIf { it.isNotBlank() }?.let(names::add)
                    }
                }
            }
            names
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun deleteQuietly(uri: Uri?) {
        if (uri == null) return
        runCatching { contentResolver.delete(uri, null, null) }
    }

    private fun deleteDocumentQuietly(uri: Uri) {
        val deleted = runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.isSuccess
        if (!deleted) {
            runCatching { contentResolver.delete(uri, null, null) }
        }
    }

    companion object {
        const val BUFFER_SIZE = 65_536
        private const val PROGRESS_THROTTLE_NS = 100_000_000L
        const val ACCESS_EXPIRED_MESSAGE =
            "File access expired — please reopen or re-share the file."
    }
}
