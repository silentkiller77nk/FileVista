package com.filevista.app.engine.nativecore

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streams SAF `content://` inputs into private `cacheDir/rust_stage/` files using a fixed
 * 64 KB buffer so Rust `memmap2` / `calamine` / `zip` run at native zero-copy speed without
 * requesting any storage permissions or blowing JVM heap.
 */
object NativeFileStaging {
    const val STAGE_DIR_NAME = "rust_stage"
    private const val BUFFER_BYTES = 64 * 1024
    private const val STALE_MAX_AGE_MS = 60L * 60 * 1000 // 1 hour

    private val initialSweepDone = AtomicBoolean(false)

    fun stageDirectory(cacheDir: File): File = File(cacheDir, STAGE_DIR_NAME)

    fun sweepStaleFiles(
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = STALE_MAX_AGE_MS
    ): Int {
        val dir = stageDirectory(cacheDir)
        if (!dir.exists() || !dir.isDirectory) return 0
        val children = dir.listFiles() ?: return 0
        var deleted = 0
        for (file in children) {
            if (file.isFile && nowMs - file.lastModified() >= maxAgeMs) {
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        return deleted
    }

    fun <T> withStagedStream(
        cacheDir: File,
        extension: String,
        maxBytes: Long,
        openStream: () -> InputStream,
        block: (File) -> T?
    ): T? {
        if (initialSweepDone.compareAndSet(false, true)) {
            runCatching { sweepStaleFiles(cacheDir) }
        }
        val dir = stageDirectory(cacheDir)
        if (!dir.exists() && !dir.mkdirs()) {
            return null
        }
        val safeExt = extension.lowercase().filter { it.isLetterOrDigit() }.take(8)
        val suffix = if (safeExt.isNotEmpty()) ".$safeExt" else ".tmp"
        val tempFile = File(dir, "fv_stage_${UUID.randomUUID()}$suffix")
        return try {
            var total = 0L
            val exceeded = openStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var tooLarge = false
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read.toLong()
                        if (total > maxBytes) {
                            tooLarge = true
                            break
                        }
                        output.write(buffer, 0, read)
                    }
                    tooLarge
                }
            }
            if (exceeded || total == 0L) {
                null
            } else {
                block(tempFile)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }
}
