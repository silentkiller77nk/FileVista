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
data class StoredDraft(
    val text: String,
    val sourceSize: Long = -1L,
    val sourceLastModified: Long = 0L,
    val hasSourceMetadata: Boolean = false
)

class EditorDraftStore(
    private val draftsDir: File,
    private val maxDraftBytes: Int = TextEditorValidation.MAX_EDITABLE_BYTES
) {
    companion object {
        const val DEFAULT_MAX_AGE_MS = 24L * 60L * 60L * 1000L
        const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
        private const val DRAFT_SUFFIX = ".draft"
        private const val TMP_SUFFIX = ".draft.tmp"
        private const val HEX_DIGITS = "0123456789abcdef"
        private const val HEADER_MAGIC = "FVDRFT1\n"
        private val HEADER_MAGIC_BYTES = HEADER_MAGIC.toByteArray(StandardCharsets.UTF_8)
        private const val MAX_HEADER_BYTES = 128

        fun forAppFilesDir(filesDir: File): EditorDraftStore =
            EditorDraftStore(File(filesDir, "editor_drafts"))

        /**
         * Returns `true` when [draft] carries source metadata that no longer matches the
         * underlying file's [currentSize] or [currentLastModified].
         */
        fun hasExternalModification(
            draft: StoredDraft,
            currentSize: Long,
            currentLastModified: Long
        ): Boolean {
            if (!draft.hasSourceMetadata) return false
            val sizeChanged = draft.sourceSize >= 0L && currentSize >= 0L && draft.sourceSize != currentSize
            val modifiedChanged = draft.sourceLastModified > 0L &&
                currentLastModified > 0L &&
                draft.sourceLastModified != currentLastModified
            return sizeChanged || modifiedChanged
        }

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
        saveDraft(uriString, text, sourceSize = -1L, sourceLastModified = 0L)
    }

    /**
     * Atomically writes [text] plus optional source file metadata (`sourceSize`,
     * `sourceLastModified`) inside the single SHA-256 `.draft` file so reopening can detect
     * external edits without exposing URIs or adding sidecar files.
     */
    @Synchronized
    fun saveDraft(
        uriString: String,
        text: String,
        sourceSize: Long,
        sourceLastModified: Long
    ) {
        val textBytes = try {
            TextEditorCodec.encodeUtf8(text)
        } catch (_: Exception) {
            return
        }
        if (textBytes.size > maxDraftBytes) {
            return
        }
        val includeHeader = sourceSize >= 0L || sourceLastModified > 0L
        val headerBytes = if (includeHeader) {
            "$HEADER_MAGIC$sourceSize\n$sourceLastModified\n".toByteArray(StandardCharsets.UTF_8)
        } else {
            null
        }
        if (!ensureDir()) {
            return
        }
        val key = keyFor(uriString)
        val tempFile = File(draftsDir, key + TMP_SUFFIX)
        val targetFile = File(draftsDir, key + DRAFT_SUFFIX)
        try {
            FileOutputStream(tempFile).use { output ->
                if (headerBytes != null) {
                    output.write(headerBytes)
                }
                output.write(textBytes)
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
    fun readDraft(uriString: String): String? = readDraftWithMetadata(uriString)?.text

    /**
     * Reads the persisted draft and optional source metadata for [uriString].
     * Backward-compatible with legacy raw UTF-8 `.draft` files (returns `hasSourceMetadata = false`).
     */
    @Synchronized
    fun readDraftWithMetadata(uriString: String): StoredDraft? {
        val targetFile = File(draftsDir, keyFor(uriString) + DRAFT_SUFFIX)
        if (!targetFile.isFile) return null
        return try {
            if (targetFile.length() > maxDraftBytes.toLong() + MAX_HEADER_BYTES.toLong()) {
                return null
            }
            val raw = targetFile.readBytes()
            val parsedHeader = parseDraftHeader(raw)
            if (parsedHeader != null) {
                val (sourceSize, sourceLastModified, bodyOffset) = parsedHeader
                val bodyLen = raw.size - bodyOffset
                if (bodyLen > maxDraftBytes) return null
                val bodyBytes = if (bodyOffset == 0) raw else raw.copyOfRange(bodyOffset, raw.size)
                StoredDraft(
                    text = TextEditorCodec.decodeUtf8(bodyBytes),
                    sourceSize = sourceSize,
                    sourceLastModified = sourceLastModified,
                    hasSourceMetadata = true
                )
            } else {
                if (raw.size > maxDraftBytes) return null
                StoredDraft(
                    text = TextEditorCodec.decodeUtf8(raw),
                    hasSourceMetadata = false
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseDraftHeader(raw: ByteArray): Triple<Long, Long, Int>? {
        if (raw.size < HEADER_MAGIC_BYTES.size) return null
        for (i in HEADER_MAGIC_BYTES.indices) {
            if (raw[i] != HEADER_MAGIC_BYTES[i]) return null
        }
        val limit = minOf(raw.size, MAX_HEADER_BYTES)
        var sizeEnd = -1
        for (i in HEADER_MAGIC_BYTES.size until limit) {
            if (raw[i] == '\n'.code.toByte()) {
                sizeEnd = i
                break
            }
        }
        if (sizeEnd < 0) return null
        var mtimeEnd = -1
        for (i in (sizeEnd + 1) until limit) {
            if (raw[i] == '\n'.code.toByte()) {
                mtimeEnd = i
                break
            }
        }
        if (mtimeEnd < 0) return null
        val sizeStr = String(raw, HEADER_MAGIC_BYTES.size, sizeEnd - HEADER_MAGIC_BYTES.size, StandardCharsets.UTF_8)
        val mtimeStr = String(raw, sizeEnd + 1, mtimeEnd - (sizeEnd + 1), StandardCharsets.UTF_8)
        val sourceSize = sizeStr.toLongOrNull() ?: return null
        val sourceLastModified = mtimeStr.toLongOrNull() ?: return null
        return Triple(sourceSize, sourceLastModified, mtimeEnd + 1)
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
     * Deletes draft and orphan temp files older than [maxAgeMs] relative to [nowMs]
     * (default 14 days), returning the number of deleted files.
     */
    @Synchronized
    fun sweepExpiredDrafts(
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = FOURTEEN_DAYS_MS
    ): Int {
        if (!ensureDir()) return 0
        val cutoff = nowMs - maxAgeMs.coerceAtLeast(0L)
        var deleted = 0
        draftsDir.listFiles { file ->
            file.isFile && (file.name.endsWith(DRAFT_SUFFIX) || file.name.endsWith(TMP_SUFFIX))
        }?.forEach { file ->
            if (file.lastModified() < cutoff && deleteQuietly(file)) {
                deleted++
            }
        }
        return deleted
    }

    /**
     * Deletes draft and orphan temp files older than [maxAgeMs] (default 24 hours).
     */
    @Synchronized
    fun pruneStaleDrafts(maxAgeMs: Long = DEFAULT_MAX_AGE_MS) {
        sweepExpiredDrafts(nowMs = System.currentTimeMillis(), maxAgeMs = maxAgeMs)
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

    private fun deleteQuietly(file: File): Boolean {
        return try {
            if (file.exists()) file.delete() else false
        } catch (_: Exception) {
            // Best-effort cleanup only.
            false
        }
    }
}
