package com.filevista.app.data.editor

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import com.filevista.app.data.SafFileRepository
import com.filevista.app.data.preview.BoundedInputReader
import java.io.FileDescriptor
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.SyncFailedException
import java.nio.charset.CharacterCodingException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class SaveRollbackFailedException(
    message: String,
    cause: Throwable,
    val rollbackCause: Throwable? = null
) : IOException(message, cause)

interface TextEditorStorage {
    fun load(uriString: String, fileName: String): String
    fun save(uriString: String, fileName: String, text: String)
    fun saveAs(uriString: String, suggestedName: String, text: String): String

    /**
     * Recovery API (FV-001). The default no-op implementations keep every
     * existing storage implementation and test double compiling unchanged.
     */
    fun findPendingBackup(uriString: String): PendingEditorBackup? = null
    fun readPendingBackupText(uriString: String): String? = null
    fun restorePendingBackup(uriString: String): String {
        throw UnsupportedOperationException("Recovery is not supported by this storage.")
    }
    fun discardPendingBackup(uriString: String) = Unit
}

class TextEditorRepository(
    private val contentResolver: ContentResolver,
    private val deleteDocument: (Uri) -> Boolean = { uri ->
        DocumentsContract.deleteDocument(contentResolver, uri)
    },
    private val recoveryStore: EditorRecoveryStore? = null,
    private val syncFd: (FileDescriptor) -> Unit = { it.sync() }
) : TextEditorStorage {
    override fun load(uriString: String, fileName: String): String {
        val uri = parseContentUri(uriString)
        requireEditable(uri, fileName)
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this text document.")
        val bounded = input.use { BoundedInputReader.read(it, TextEditorValidation.MAX_EDITABLE_BYTES) }
        if (bounded.truncated) {
            throw IOException("This file is larger than the 512 KB editor limit.")
        }
        return try {
            TextEditorCodec.decodeUtf8(bounded.bytes)
        } catch (error: CharacterCodingException) {
            throw IOException("This file is not valid UTF-8 and cannot be safely edited.", error)
        }
    }

    override fun save(uriString: String, fileName: String, text: String) {
        val uri = parseContentUri(uriString)
        saveInternal(uri, fileName, text, allowMissingOriginal = false)
    }

    private fun saveInternal(
        uri: Uri,
        fileName: String,
        text: String,
        allowMissingOriginal: Boolean
    ) {
        validate(uri, fileName, text)
        val payload = try {
            TextEditorCodec.encodeUtf8(text)
        } catch (error: CharacterCodingException) {
            throw IOException("This text contains invalid Unicode characters and cannot be saved.", error)
        }
        if (payload.size > TextEditorValidation.MAX_EDITABLE_BYTES) {
            throw IOException("Text exceeds the 512 KB editor limit.")
        }

        withUriLock(uri) {
            // FV-001 fix: never restage over a verified backup. A pending backup
            // is the last known-good original and must survive save retries.
            val hadExistingBackup = recoveryStore?.findPendingBackup(uri.toString()) != null
            val originalBytes = readOriginalBytesForRollback(uri)
            if (originalBytes == null && !allowMissingOriginal) {
                throw IOException("Unable to read the original document for safe backup before saving.")
            }
            if (!hadExistingBackup && originalBytes != null && recoveryStore != null) {
                // FV-001: durably stage the ORIGINAL bytes before the first write
                // reaches the document provider. Failure aborts the save without
                // ever touching the file on SAF. An existing verified backup is
                // always preserved so a retry cannot overwrite the good original.
                try {
                    recoveryStore.stageBackup(uri.toString(), fileName, originalBytes)
                } catch (stagingError: IOException) {
                    throw IOException(
                        "Unable to create a local safety backup before saving. Original file was not modified.",
                        stagingError
                    )
                }
            }
            try {
                writeBytesWithRollback(uri, payload, originalBytes)
                verifyWrittenBytes(uri, payload, originalBytes)
            } catch (rollbackError: SaveRollbackFailedException) {
                // The document may now be damaged: keep the staged backup so the
                // original bytes can be restored after a restart.
                throw rollbackError
            } catch (writeError: Throwable) {
                // Clean failure with a verified rollback: the live document
                // matches the original again, so a freshly staged backup is
                // redundant. A pre-existing backup is always kept.
                if (!hadExistingBackup) {
                    recoveryStore?.clearBackup(uri.toString())
                }
                throw writeError
            }
            // Verified success: the document matches the payload we just wrote,
            // so the staged pre-write backup can be cleared.
            recoveryStore?.clearBackup(uri.toString())
        }
    }

    private inline fun <T> withUriLock(uri: Uri, block: () -> T): T {
        val lock = uriLocks[(uri.toString().hashCode() and 0x7fffffff) % LOCK_STRIPES]
        return lock.withLock(block)
    }

    override fun saveAs(uriString: String, suggestedName: String, text: String): String {
        val uri = parseContentUri(uriString)
        withUriLock(uri) {
            val wasEmpty = isZeroByteDocument(uri)
            val documentName = queryDisplayName(uri) ?: suggestedName
            val documentMimeType = safeGetType(uri)
            if (
                TextEditorValidation.validateSaveAsName(documentName) != EditorSaveValidation.VALID &&
                TextEditorValidation.validateSaveAsName(documentName, documentMimeType) !=
                EditorSaveValidation.VALID
            ) {
                if (wasEmpty) deleteOrphanDocument(uri)
                throw IOException("Choose a destination with a supported text or code extension.")
            }
            try {
                saveInternal(uri, documentName, text, allowMissingOriginal = wasEmpty)
            } catch (error: Throwable) {
                if (wasEmpty) {
                    try {
                        deleteOrphanDocument(uri)
                    } catch (cleanupError: Throwable) {
                        error.addSuppressed(cleanupError)
                    }
                }
                throw error
            }
            persistReadWritePermission(uri)
            return documentName
        }
    }

    override fun findPendingBackup(uriString: String): PendingEditorBackup? {
        val uri = parseContentUri(uriString)
        return recoveryStore?.findPendingBackup(uri.toString())
    }

    override fun readPendingBackupText(uriString: String): String? {
        val uri = parseContentUri(uriString)
        val store = recoveryStore ?: return null
        val bytes = store.readBackupBytes(uri.toString()) ?: return null
        return try {
            TextEditorCodec.decodeUtf8(bytes)
        } catch (error: CharacterCodingException) {
            null
        }
    }

    override fun restorePendingBackup(uriString: String): String {
        val uri = parseContentUri(uriString)
        val store = recoveryStore
            ?: throw IOException("No recovery store is available for this document.")
        return withUriLock(uri) {
            val bytes = store.readBackupBytes(uri.toString())
                ?: throw IOException("No verified recovery backup exists for this document.")
            val restoredText = try {
                TextEditorCodec.decodeUtf8(bytes)
            } catch (error: CharacterCodingException) {
                throw IOException("The recovery backup is not valid UTF-8 and cannot be restored.", error)
            }
            // The verified bytes ARE the original document content. Write them
            // back with the same cascading strategy as a normal save (seekable
            // "rw" descriptor first, stream fallback allowed even when the
            // content shortens the document).
            try {
                writeBytesWithRollback(uri, bytes, originalBytes = bytes)
                verifyWrittenBytes(uri, bytes, originalBytes = bytes)
            } catch (restoreError: Throwable) {
                // The backup is kept so recovery can be retried.
                throw IOException(
                    "Unable to restore the original document from the recovery backup. The backup was kept.",
                    restoreError
                )
            }
            store.clearBackup(uri.toString())
            restoredText
        }
    }

    override fun discardPendingBackup(uriString: String) {
        val uri = parseContentUri(uriString)
        recoveryStore?.clearBackup(uri.toString())
    }

    private fun writeBytesWithRollback(
        uri: Uri,
        payload: ByteArray,
        originalBytes: ByteArray?
    ) {
        var openedForWrite = false
        try {
            if (tryWriteViaSeekableDescriptor(uri, payload, onOpened = { openedForWrite = true })) {
                return
            }
            writeViaOutputStream(
                uri = uri,
                payload = payload,
                canUseUnTruncatedMode = originalBytes != null && payload.size >= originalBytes.size,
                onOpened = { openedForWrite = true }
            )
        } catch (error: Throwable) {
            if (openedForWrite && originalBytes != null) {
                attemptRollback(uri, originalBytes, error)
            }
            throw error
        }
    }

    private fun tryWriteViaSeekableDescriptor(
        uri: Uri,
        payload: ByteArray,
        onOpened: () -> Unit
    ): Boolean {
        val pfd = try {
            contentResolver.openFileDescriptor(uri, "rw")
        } catch (_: FileNotFoundException) {
            return false
        } catch (_: SecurityException) {
            return false
        } catch (_: UnsupportedOperationException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        } ?: return false

        return pfd.use { descriptor ->
            if (descriptor.statSize < 0L) {
                return@use false
            }
            val fos = FileOutputStream(descriptor.fileDescriptor)
            var seekable = true
            try {
                fos.channel.position(0L)
            } catch (_: IOException) {
                // The provider returned a non-seekable descriptor. Nothing has
                // been written yet, so fall back to the stream path without
                // reporting the document as opened for write.
                seekable = false
            }
            if (!seekable) {
                try {
                    fos.close()
                } catch (_: IOException) {
                    // Ignore close errors; nothing was written on this path.
                }
                return@use false
            }
            onOpened()
            try {
                fos.write(payload)
                fos.flush()
                fos.channel.truncate(payload.size.toLong())
                syncFileDescriptor(descriptor.fileDescriptor)
            } catch (writeError: Throwable) {
                // Fail the descriptor explicitly so proxy/cloud SAF providers do
                // not commit partial data, then rethrow for the rollback path.
                abortSeekableWrite(descriptor, fos, writeError)
                throw writeError
            }
            try {
                fos.close()
            } catch (closeError: IOException) {
                throw IOException("Unable to finish writing this document.", closeError)
            }
            true
        }
    }

    private fun abortSeekableWrite(
        descriptor: ParcelFileDescriptor,
        fos: FileOutputStream,
        writeError: Throwable
    ) {
        try {
            descriptor.closeWithError("Write failed before completion")
        } catch (closeError: Throwable) {
            writeError.addSuppressed(closeError)
            try {
                descriptor.close()
            } catch (secondCloseError: Throwable) {
                writeError.addSuppressed(secondCloseError)
            }
        } finally {
            try {
                fos.close()
            } catch (closeError: IOException) {
                writeError.addSuppressed(closeError)
            }
        }
    }

    private fun writeViaOutputStream(
        uri: Uri,
        payload: ByteArray,
        canUseUnTruncatedMode: Boolean,
        onOpened: () -> Unit
    ) {
        val stream = try {
            contentResolver.openOutputStream(uri, "wt")
        } catch (error: UnsupportedOperationException) {
            if (canUseUnTruncatedMode) contentResolver.openOutputStream(uri, "w") else throw error
        } catch (error: IllegalArgumentException) {
            if (canUseUnTruncatedMode) contentResolver.openOutputStream(uri, "w") else throw error
        } ?: throw IOException("The document provider did not open the file for writing.")

        onOpened()
        stream.use { output ->
            output.write(payload)
            output.flush()
            if (output is FileOutputStream) {
                syncFileDescriptor(output.fd)
            }
        }
    }

    private fun verifyWrittenBytes(
        uri: Uri,
        expectedPayload: ByteArray,
        originalBytes: ByteArray?
    ) {
        val readBack = try {
            contentResolver.openInputStream(uri)?.use { input ->
                BoundedInputReader.read(input, TextEditorValidation.MAX_EDITABLE_BYTES)
            }
        } catch (error: Throwable) {
            if (originalBytes != null) {
                attemptRollback(uri, originalBytes, error)
            }
            throw IOException("Unable to verify the saved file.", error)
        }

        if (readBack == null || readBack.truncated || !readBack.bytes.contentEquals(expectedPayload)) {
            val mismatch = IOException("Saved file verification failed.")
            if (originalBytes != null) {
                attemptRollback(uri, originalBytes, mismatch)
            }
            throw mismatch
        }
    }

    private fun readOriginalBytesForRollback(uri: Uri): ByteArray? {
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                val bounded = BoundedInputReader.read(input, TextEditorValidation.MAX_EDITABLE_BYTES)
                if (bounded.truncated) {
                    throw IOException("This file exceeds the 512 KB editor limit and cannot be overwritten safely.")
                }
                bounded.bytes
            }
        } catch (_: FileNotFoundException) {
            null
        }
    }

    private fun attemptRollback(uri: Uri, originalBytes: ByteArray, originalError: Throwable) {
        var rollbackCause: Throwable? = null
        val restoredViaSeekable = try {
            tryWriteViaSeekableDescriptor(uri, originalBytes, onOpened = {})
        } catch (seekableError: Throwable) {
            rollbackCause = seekableError
            false
        }
        if (!restoredViaSeekable) {
            try {
                writeViaOutputStream(
                    uri = uri,
                    payload = originalBytes,
                    canUseUnTruncatedMode = true,
                    onOpened = {}
                )
            } catch (streamError: Throwable) {
                rollbackCause?.let { streamError.addSuppressed(it) }
                rollbackCause = streamError
            }
        }
        verifyRestoredOriginalBytes(uri, originalBytes, originalError, rollbackCause)
    }

    private fun verifyRestoredOriginalBytes(
        uri: Uri,
        originalBytes: ByteArray,
        originalError: Throwable,
        rollbackCause: Throwable?
    ) {
        val restored = try {
            contentResolver.openInputStream(uri)?.use { input ->
                BoundedInputReader.read(input, TextEditorValidation.MAX_EDITABLE_BYTES)
            }
        } catch (readError: Throwable) {
            throw SaveRollbackFailedException(
                "The document could not be restored after a failed save. It may be damaged.",
                originalError,
                rollbackCause ?: readError
            )
        }
        if (restored == null || restored.truncated || !restored.bytes.contentEquals(originalBytes)) {
            throw SaveRollbackFailedException(
                "The document could not be restored after a failed save. It may be damaged.",
                originalError,
                rollbackCause
            )
        }
    }

    private fun syncFileDescriptor(fd: FileDescriptor) {
        try {
            syncFd(fd)
        } catch (syncError: SyncFailedException) {
            if (!isFsyncUnsupported(syncError)) throw syncError
        } catch (syncError: ErrnoException) {
            if (!isBenignFsyncErrno(syncError.errno)) throw syncError
        }
    }

    private fun isFsyncUnsupported(error: SyncFailedException): Boolean {
        var cause: Throwable? = error.cause
        while (cause != null) {
            if (cause is ErrnoException && isBenignFsyncErrno(cause.errno)) {
                return true
            }
            cause = cause.cause
        }
        return false
    }

    private fun isBenignFsyncErrno(errno: Int): Boolean {
        return errno == OsConstants.EINVAL ||
            errno == OsConstants.EOPNOTSUPP ||
            errno == OsConstants.ENOSYS ||
            errno == OsConstants.EROFS
    }

    private fun isZeroByteDocument(uri: Uri): Boolean {
        val sizeColumn = try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                val col = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (col >= 0 && cursor.moveToFirst() && !cursor.isNull(col)) {
                    cursor.getLong(col)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
        if (sizeColumn != null) {
            return sizeColumn == 0L
        }
        return try {
            contentResolver.openInputStream(uri)?.use { input ->
                input.read() < 0
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun deleteOrphanDocument(uri: Uri) {
        val supportsDelete = try {
            contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_FLAGS),
                null,
                null,
                null
            )?.use { cursor ->
                val flagsCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                if (flagsCol >= 0 && cursor.moveToFirst() && !cursor.isNull(flagsCol)) {
                    (cursor.getInt(flagsCol) and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
        if (supportsDelete != true) return
        try {
            deleteDocument(uri)
        } catch (_: Exception) {
            // Provider may not support deletion; ignore cleanup failure.
        }
    }

    private fun parseContentUri(uriString: String): Uri {
        val uri = try {
            Uri.parse(uriString)
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid document URI.", error)
        }
        if (!SafFileRepository.isContentUri(uri)) {
            throw SecurityException("Only content:// document URIs are supported.")
        }
        return uri
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor: Cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) {
                    cursor.getString(column)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun safeGetType(uri: Uri): String? {
        return try {
            contentResolver.getType(uri)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun persistReadWritePermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // The provider may grant access only for the current editor session.
            } catch (_: UnsupportedOperationException) {
                // Persisted grants are optional for SAF providers.
            } catch (_: IllegalArgumentException) {
                // Some document providers do not expose persistable grants for created documents.
            }
        } catch (_: UnsupportedOperationException) {
            // Persisted grants are optional for SAF providers.
        } catch (_: IllegalArgumentException) {
            // Some document providers do not expose persistable grants for created documents.
        }
    }

    private fun requireEditable(uri: Uri, fileName: String) {
        val mime = if (fileName.substringAfterLast('.', "").isEmpty()) safeGetType(uri) else null
        if (TextEditorValidation.validate(fileName, "", mime) == EditorSaveValidation.UNSUPPORTED_TYPE) {
            throw IOException("This file type cannot be edited.")
        }
    }

    private fun validate(uri: Uri, fileName: String, text: String) {
        val mime = if (fileName.substringAfterLast('.', "").isEmpty()) safeGetType(uri) else null
        when (TextEditorValidation.validate(fileName, text, mime)) {
            EditorSaveValidation.VALID -> Unit
            EditorSaveValidation.TOO_LARGE ->
                throw IOException("Text exceeds the 512 KB editor limit.")
            EditorSaveValidation.UNSUPPORTED_TYPE ->
                throw IOException("This file type cannot be edited.")
        }
    }

    private companion object {
        private const val LOCK_STRIPES = 32
        private val uriLocks = Array(LOCK_STRIPES) { ReentrantLock() }
    }
}
