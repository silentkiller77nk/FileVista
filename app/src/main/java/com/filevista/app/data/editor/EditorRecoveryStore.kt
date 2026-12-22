package com.filevista.app.data.editor

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Metadata record for a staged recovery backup. The heavy payload (the original,
 * pre-write document bytes) lives next to it as a separate file inside the store
 * directory; this record is what the JSON sidecar describes.
  */
data class PendingEditorBackup(
    val uriString: String,
    val fileName: String,
    val originalSize: Int,
    val originalSha256: String,
    val createdAtMillis: Long
)

/**
 * Crash-safe store for the ORIGINAL (pre-write) bytes of documents the editor is
 * about to overwrite. If the process is killed mid-save, the original bytes can
 * be restored from here on the next launch (FV-001, Option A).
 *
 * Layout inside [recoveryDir] (e.g. `filesDir/editor_recovery`):
 *  - `<sha256(uriString)>.orig.bin` — fsynced original document bytes
 *  - `<sha256(uriString)>.meta`     — fsynced JSON sidecar describing the payload
 *  - `*.tmp`                        — transient temp files, never read back
 *
 * Raw URIs and file names never appear in file names (keys are lowercase SHA-256
 * hex digests of the URI string) and are never logged. Every read verifies the
 * metadata version, the recorded URI, the payload size and its SHA-256 digest,
 * so corrupt or truncated files are simply reported as absent. Only Kotlin
 * stdlib and `org.json` are used; no new dependencies or permissions.
  */
class EditorRecoveryStore(private val recoveryDir: File) {

    companion object {
        private const val META_VERSION = 1
        private const val ORIG_SUFFIX = ".orig.bin"
        private const val META_SUFFIX = ".meta"
        private const val ORIG_TMP_SUFFIX = ".orig.tmp"
        private const val META_TMP_SUFFIX = ".meta.tmp"
        private const val ORPHAN_TMP_MAX_AGE_MS = 60L * 60L * 1000L
        private const val SHA256_HEX_LENGTH = 64
        private const val HEX_DIGITS = "0123456789abcdef"

        fun forAppFilesDir(filesDir: File): EditorRecoveryStore =
            EditorRecoveryStore(File(filesDir, "editor_recovery"))

        /**
         * Stable, file-name-safe key for a document URI: lowercase SHA-256 hex
         * of the UTF-8 encoded URI string, built by hand so the output can never
         * be affected by the device locale.
         */
        internal fun keyFor(uriString: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(uriString.toByteArray(StandardCharsets.UTF_8))
            return buildString(digest.size * 2) {
                for (byte in digest) {
                    val value = byte.toInt() and 0xff
                    append(HEX_DIGITS[value ushr 4])
                    append(HEX_DIGITS[value and 0x0f])
                }
            }
        }
    }

    /**
     * Durably stages the original bytes of [uriString] before the editor writes
     * to the document. Writes the payload and the JSON sidecar to temp files,
     * fsyncs them, then atomically replaces the durable files. On any failure
     * the temp files are removed and an [IOException] is thrown; readers only
     * ever see a complete, verified `.orig.bin` + `.meta` pair.
     */
    @Synchronized
    fun stageBackup(uriString: String, fileName: String, originalBytes: ByteArray) {
        if (originalBytes.size > TextEditorValidation.MAX_EDITABLE_BYTES) {
            throw IOException("Original document is too large for a recovery backup.")
        }
        if (!ensureDir()) {
            throw IOException("Unable to create the editor recovery directory.")
        }
        val key = keyFor(uriString)
        val origTemp = File(recoveryDir, key + ORIG_TMP_SUFFIX)
        val origTarget = File(recoveryDir, key + ORIG_SUFFIX)
        val metaTemp = File(recoveryDir, key + META_TMP_SUFFIX)
        val metaTarget = File(recoveryDir, key + META_SUFFIX)
        try {
            writeSyncedAtomically(origTemp, origTarget, originalBytes)
            syncRecoveryDir()
            val metaJson = JSONObject()
                .put("version", META_VERSION)
                .put("uriString", uriString)
                .put("fileName", fileName)
                .put("originalSize", originalBytes.size)
                .put("originalSha256", sha256Hex(originalBytes))
                .put("createdAtMillis", System.currentTimeMillis())
            writeSyncedAtomically(
                metaTemp,
                metaTarget,
                metaJson.toString().toByteArray(StandardCharsets.UTF_8)
            )
            syncRecoveryDir()
        } catch (error: Exception) {
            // Never leave temp files behind. The durable pair is only complete
            // once both replaces succeeded; a leftover .orig.bin without a meta
            // file is inert because every read requires a verified sidecar.
            deleteQuietly(origTemp)
            deleteQuietly(metaTemp)
            if (error is IOException) throw error
            throw IOException("Unable to stage the pre-write recovery backup.", error)
        }
    }

    /** Returns the verified pending backup for [uriString], or null. */
    @Synchronized
    fun findPendingBackup(uriString: String): PendingEditorBackup? =
        readVerifiedMeta(keyFor(uriString), expectedUri = uriString)

    /**
     * Returns the verified original bytes for [uriString], or null when no
     * complete backup exists or verification fails.
     */
    @Synchronized
    fun readBackupBytes(uriString: String): ByteArray? {
        val key = keyFor(uriString)
        val meta = readVerifiedMeta(key, expectedUri = uriString) ?: return null
        val payload = try {
            File(recoveryDir, key + ORIG_SUFFIX).readBytes()
        } catch (error: Exception) {
            return null
        }
        if (payload.size != meta.originalSize || sha256Hex(payload) != meta.originalSha256) {
            return null
        }
        return payload
    }

    /**
     * Lists every verified pending backup, newest first. Orphan `*.tmp` files
     * older than one hour are pruned opportunistically.
     */
    @Synchronized
    fun listPendingBackups(): List<PendingEditorBackup> {
        if (!ensureDir()) return emptyList()
        pruneOrphanTemps()
        val metaFiles = recoveryDir.listFiles { file ->
            file.isFile && file.name.endsWith(META_SUFFIX)
        } ?: return emptyList()
        val backups = metaFiles.mapNotNull { metaFile ->
            val key = metaFile.name.removeSuffix(META_SUFFIX)
            if (!isStoreKey(key)) return@mapNotNull null
            readMetaForListing(key)
        }
        return backups.sortedByDescending { it.createdAtMillis }
    }

    /** Deletes the staged backup (payload, sidecar and temp files) for [uriString]. */
    @Synchronized
    fun clearBackup(uriString: String) {
        val key = keyFor(uriString)
        // Meta first: a dangling .orig.bin without sidecar is invisible to readers.
        deleteQuietly(File(recoveryDir, key + META_SUFFIX))
        deleteQuietly(File(recoveryDir, key + META_TMP_SUFFIX))
        deleteQuietly(File(recoveryDir, key + ORIG_SUFFIX))
        deleteQuietly(File(recoveryDir, key + ORIG_TMP_SUFFIX))
    }

    private fun readVerifiedMeta(key: String, expectedUri: String): PendingEditorBackup? {
        val metaFile = File(recoveryDir, key + META_SUFFIX)
        val origFile = File(recoveryDir, key + ORIG_SUFFIX)
        if (!metaFile.isFile || !origFile.isFile) return null
        return parseMeta(metaFile, origFile, requireUri = expectedUri)
    }

    private fun readMetaForListing(key: String): PendingEditorBackup? {
        val metaFile = File(recoveryDir, key + META_SUFFIX)
        val origFile = File(recoveryDir, key + ORIG_SUFFIX)
        if (!metaFile.isFile || !origFile.isFile) return null
        return parseMeta(metaFile, origFile, requireUri = null)
    }

    /**
     * Parses and fully verifies a meta sidecar. When [requireUri] is non-null
     * the recorded URI must match it exactly; otherwise the recorded URI is
     * taken at face value (listing path, where the URI is unknown upfront).
     */
    private fun parseMeta(
        metaFile: File,
        origFile: File,
        requireUri: String?
    ): PendingEditorBackup? {
        val raw = try {
            metaFile.readBytes()
        } catch (error: Exception) {
            return null
        }
        val json = try {
            JSONObject(String(raw, StandardCharsets.UTF_8))
        } catch (error: Exception) {
            return null
        }
        return try {
            if (json.optInt("version", -1) != META_VERSION) return null
            val recordedUri = json.optString("uriString")
            if (recordedUri.isBlank()) return null
            if (requireUri != null && recordedUri != requireUri) return null
            val recordedSize = json.optInt("originalSize", -1)
            val recordedSha256 = json.optString("originalSha256")
            if (recordedSize < 0 || !isSha256Hex(recordedSha256)) return null
            val payload = origFile.readBytes()
            if (payload.size != recordedSize) return null
            if (sha256Hex(payload) != recordedSha256) return null
            PendingEditorBackup(
                uriString = recordedUri,
                fileName = json.optString("fileName"),
                originalSize = recordedSize,
                originalSha256 = recordedSha256,
                createdAtMillis = json.optLong("createdAtMillis", 0L)
            )
        } catch (error: Exception) {
            null
        }
    }

    private fun writeSyncedAtomically(tempFile: File, targetFile: File, bytes: ByteArray) {
        try {
            FileOutputStream(tempFile).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            if (!tempFile.renameTo(targetFile)) {
                throw IOException("Atomic replace failed for recovery file ${targetFile.name}.")
            }
        } finally {
            // No-op when the rename succeeded; cleans the temp file otherwise.
            deleteQuietly(tempFile)
        }
    }

    /**
     * Best-effort fsync of the recovery directory itself so the `.orig.bin` /
     * `.meta` rename survives a crash. Directory channels and `force` are not
     * supported on every filesystem (notably Windows), so failures are ignored.
     */
    private fun syncRecoveryDir() {
        try {
            FileChannel.open(recoveryDir.toPath(), StandardOpenOption.READ).use { channel ->
                channel.force(true)
            }
        } catch (_: IOException) {
            // Directory fsync is unsupported or denied on this filesystem.
        } catch (_: UnsupportedOperationException) {
            // Provider does not expose directory channels.
        }
    }

    private fun pruneOrphanTemps() {
        val cutoff = System.currentTimeMillis() - ORPHAN_TMP_MAX_AGE_MS
        recoveryDir.listFiles { file -> file.isFile && file.name.endsWith(".tmp") }
            ?.forEach { temp ->
                if (temp.lastModified() < cutoff) {
                    deleteQuietly(temp)
                }
            }
    }

    private fun ensureDir(): Boolean {
        if (recoveryDir.isDirectory) return true
        return recoveryDir.mkdirs() && recoveryDir.isDirectory
    }

    private fun isStoreKey(key: String): Boolean = isSha256Hex(key)

    private fun isSha256Hex(value: String): Boolean =
        value.length == SHA256_HEX_LENGTH && value.all { it in HEX_DIGITS }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xff
                append(HEX_DIGITS[value ushr 4])
                append(HEX_DIGITS[value and 0x0f])
            }
        }
    }

    private fun deleteQuietly(file: File) {
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (error: Exception) {
            // Best effort: leftover files are inert because every read is verified.
        }
    }
}
