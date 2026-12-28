package com.filevista.app.data.billing

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Atomic, pure-Kotlin JSON store for last-verified [EntitlementState] and optional debug override.
 * Zero `org.json` dependency so JVM unit tests run cleanly against JUnit `TemporaryFolder`.
 */
class EntitlementStore(private val storeDir: File) {
    private val lock = Any()
    private val dataFile = File(storeDir, STORE_FILE_NAME)
    private val tempFile = File(storeDir, STORE_TMP_NAME)

    fun load(allowDebugOverride: Boolean = false): EntitlementState = synchronized(lock) {
        if (!dataFile.isFile) return EntitlementState()
        val parsed = try {
            decode(dataFile.readText(StandardCharsets.UTF_8))
        } catch (_: Exception) {
            EntitlementState()
        }
        return if (parsed.isDebugOverride && !allowDebugOverride) {
            EntitlementState()
        } else {
            parsed
        }
    }

    fun save(state: EntitlementState) = synchronized(lock) {
        if (!ensureDir()) {
            throw IOException("Unable to create entitlement storage directory.")
        }
        val bytes = encode(state).toByteArray(StandardCharsets.UTF_8)
        FileOutputStream(tempFile).use { stream ->
            stream.write(bytes)
            stream.flush()
            try {
                stream.fd.sync()
            } catch (_: IOException) {
                // Best-effort fsync.
            }
        }
        try {
            Files.move(
                tempFile.toPath(),
                dataFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tempFile.toPath(),
                dataFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: IOException) {
            if (!tempFile.renameTo(dataFile)) {
                tempFile.copyTo(dataFile, overwrite = true)
                tempFile.delete()
            }
        }
        syncDirQuietly()
    }

    fun clear() = synchronized(lock) {
        runCatching { if (dataFile.exists()) dataFile.delete() }
        runCatching { if (tempFile.exists()) tempFile.delete() }
    }

    private fun ensureDir(): Boolean {
        if (storeDir.isDirectory) return true
        return try {
            storeDir.mkdirs() && storeDir.isDirectory
        } catch (_: Exception) {
            false
        }
    }

    private fun syncDirQuietly() {
        try {
            FileChannel.open(storeDir.toPath(), StandardOpenOption.READ).use { channel ->
                channel.force(true)
            }
        } catch (_: Exception) {
            // Directory fsync unsupported on some filesystems (e.g. Windows).
        }
    }

    private fun encode(state: EntitlementState): String {
        val period = state.billingPeriod?.name?.let { "\"$it\"" } ?: "null"
        return buildString {
            append('{')
            append("\"tier\":\"").append(state.tier.name).append("\",")
            append("\"billingPeriod\":").append(period).append(',')
            append("\"lifecycleState\":\"").append(state.lifecycleState.name).append("\",")
            append("\"verifiedByServer\":").append(state.verifiedByServer).append(',')
            append("\"expiryEpochMillis\":").append(state.expiryEpochMillis).append(',')
            append("\"lastVerifiedEpochMillis\":").append(state.lastVerifiedEpochMillis).append(',')
            append("\"autoRenewing\":").append(state.autoRenewing).append(',')
            append("\"isDebugOverride\":").append(state.isDebugOverride)
            append('}')
        }
    }

    private fun decode(raw: String): EntitlementState {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return EntitlementState()
        val fields = parseFlatJson(trimmed.substring(1, trimmed.length - 1)) ?: return EntitlementState()
        val tier = SubscriptionTier.entries.firstOrNull { it.name == fields["tier"] }
            ?: SubscriptionTier.FREE
        val period = fields["billingPeriod"]?.takeIf { it != "null" }?.let { name ->
            BillingPeriod.entries.firstOrNull { it.name == name }
        }
        val lifecycle = SubscriptionLifecycleState.entries.firstOrNull { it.name == fields["lifecycleState"] }
            ?: SubscriptionLifecycleState.NONE
        return EntitlementState(
            tier = tier,
            billingPeriod = period,
            lifecycleState = lifecycle,
            verifiedByServer = fields["verifiedByServer"] == "true",
            expiryEpochMillis = fields["expiryEpochMillis"]?.toLongOrNull() ?: 0L,
            lastVerifiedEpochMillis = fields["lastVerifiedEpochMillis"]?.toLongOrNull() ?: 0L,
            autoRenewing = fields["autoRenewing"] == "true",
            isDebugOverride = fields["isDebugOverride"] == "true"
        )
    }

    private fun parseFlatJson(body: String): Map<String, String>? {
        val map = mutableMapOf<String, String>()
        var i = 0
        while (i < body.length) {
            while (i < body.length && (body[i].isWhitespace() || body[i] == ',')) i++
            if (i >= body.length) break
            if (body[i] != '"') return null
            val keyEnd = body.indexOf('"', i + 1)
            if (keyEnd < 0) return null
            val key = body.substring(i + 1, keyEnd)
            i = keyEnd + 1
            while (i < body.length && body[i].isWhitespace()) i++
            if (i >= body.length || body[i] != ':') return null
            i++
            while (i < body.length && body[i].isWhitespace()) i++
            if (i >= body.length) return null
            if (body[i] == '"') {
                val valEnd = body.indexOf('"', i + 1)
                if (valEnd < 0) return null
                map[key] = body.substring(i + 1, valEnd)
                i = valEnd + 1
            } else {
                val start = i
                while (i < body.length && body[i] != ',' && !body[i].isWhitespace()) i++
                map[key] = body.substring(start, i)
            }
        }
        return map
    }

    companion object {
        const val STORE_FILE_NAME = "entitlement_v1.json"
        private const val STORE_TMP_NAME = "entitlement_v1.json.tmp"

        fun forAppFilesDir(filesDir: File): EntitlementStore =
            EntitlementStore(File(filesDir, "billing"))
    }
}
