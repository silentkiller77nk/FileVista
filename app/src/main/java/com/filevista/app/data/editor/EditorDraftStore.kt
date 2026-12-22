package com.filevista.app.data.editor

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

/**
 * Disk-backed draft store for unsaved editor changes.
 *
 * Replaces storing full document strings in Android `SavedStateHandle` (which can throw
 * `TransactionTooLargeException` on large files). Modeled on [EditorRecoveryStore]:
 * - Directory: `filesDir/editor_drafts/`
 * - File naming: `<sha256(uriString)>.draft` and transient `<sha256(uriString)>.draft.tmp`
 * - Raw URIs and filenames never appear in filenames or logs.
 * - Atomic write-temp + fsync + rename; all I/O failures degrade gracefully without
 *   crashing active editing.
 */
class EditorDraftStore(
    private val draftsDir: File,
    private val maxDraftBytes: Int = TextEditorValidation.MAX_EDITABLE_BYTES
) {
    companion object {
        const val DEFAULT_MAX_AGE_MS = 24L * 60L * 60L * 1000L
        private const val DRAFT_SUFFIX = ".draft"
        private const val TMP_SUFFIX = ".draft.tmp"
        private const val HEX_DIGITS = "0123456789abcdef"

        fun forAppFilesDir(filesDir: File): EditorDraftStore =
            EditorDraftStore(File(filesDir, "editor_drafts"))

        internal fun keyFor(uriString: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(uriString.toByteArray(StandardCharsets.UTF_8))
            return buildString(digest.size * 2) {
                for (byte in digest) {
                    val value = byte.toInt() and 0xFF
                    append(HEX_DIGITS[value ushr 4])
                    append(HEX_DIGITS[value and 0x0F])
                }
            }
        }
    }

    /**
     * Atomically writes [text] as UTF-8 bytes to disk if within [maxDraftBytes].
     * Fails gracefully on I/O or encoding errors so editing is never interrupted.
     */
    @Synchronized
    fun saveDraft(uriString: String, text: String) {
        val bytes = try {
            TextEditorCodec.encodeUtf8(text)
        } catch (_: Exception) {
            return
        }
        if (bytes.size > maxDraftBytes) {
            return
        }
        if (!ensureDir()) {
            return
        }
        val key = keyFor(uriString)
        val tempFile = File(draftsDir, key + TMP_SUFFIX)
        val targetFile = File(draftsDir, key + DRAFT_SUFFIX)
        try {
            FileOutputStream(tempFile).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            if (!moveReplace(tempFile, targetFile)) {
                return
            }
            syncDirQuietly()
        } catch (_: Exception) {
            deleteQuietly(tempFile)
        }
    }

    private fun moveReplace(source: File, target: File): Boolean {
        return try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
            true
        } catch (_: AtomicMoveNotSupportedException) {
            try {
                Files.move(
                    source.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            } catch (_: Exception) {
                runCatching { source.delete() }
                false
            }
        } catch (_: UnsupportedOperationException) {
            try {
                Files.move(
                    source.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            } catch (_: Exception) {
                runCatching { source.delete() }
                false
            }
        } catch (_: Exception) {
            runCatching { source.delete() }
            false
        }
    }

    /**
     * Reads the persisted UTF-8 draft for [uriString], or returns `null` if absent,
     * oversized, corrupt, or unreadable.
     */
    @Synchronized
    fun readDraft(uriString: String): String? {
        val targetFile = File(draftsDir, keyFor(uriString) + DRAFT_SUFFIX)
        if (!targetFile.isFile) return null
        return try {
            if (targetFile.length() > maxDraftBytes.toLong()) {
                null
            } else {
                TextEditorCodec.decodeUtf8(targetFile.readBytes())
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Deletes any stored draft and leftover temp file for [uriString].
     */
    @Synchronized
    fun clearDraft(uriString: String) {
        val key = keyFor(uriString)
        deleteQuietly(File(draftsDir, key + DRAFT_SUFFIX))
        deleteQuietly(File(draftsDir, key + TMP_SUFFIX))
    }

    /**
     * Deletes draft and orphan temp files older than [maxAgeMs] (default 24 hours).
     */
    @Synchronized
    fun pruneStaleDrafts(maxAgeMs: Long = DEFAULT_MAX_AGE_MS) {
        if (!ensureDir()) return
        val cutoff = System.currentTimeMillis() - maxAgeMs.coerceAtLeast(0L)
        draftsDir.listFiles { file ->
            file.isFile && (file.name.endsWith(DRAFT_SUFFIX) || file.name.endsWith(TMP_SUFFIX))
        }?.forEach { file ->
            if (file.lastModified() < cutoff) {
                deleteQuietly(file)
            }
        }
    }

    private fun ensureDir(): Boolean {
        if (draftsDir.isDirectory) return true
        return try {
            draftsDir.mkdirs() && draftsDir.isDirectory
        } catch (_: Exception) {
            false
        }
    }

    private fun syncDirQuietly() {
        try {
            FileChannel.open(draftsDir.toPath(), StandardOpenOption.READ).use { channel ->
                channel.force(true)
            }
        } catch (_: IOException) {
            // Directory fsync is unsupported on some filesystems (e.g. Windows).
        } catch (_: UnsupportedOperationException) {
            // Ignore unsupported directory channels.
        }
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {
            // Best-effort cleanup only.
        }
    }
}
