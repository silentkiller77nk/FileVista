package com.filevista.app.data.editor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorRecoveryStoreInstrumentedTest {

    private lateinit var storeDir: File
    private lateinit var store: EditorRecoveryStore

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        storeDir = File(context.cacheDir, "editor_recovery_store_tests/${System.nanoTime()}")
        store = EditorRecoveryStore(storeDir)
    }

    @After
    fun tearDown() {
        storeDir.deleteRecursively()
    }

    @Test
    fun stageFindAndReadRoundTripPreservesUnicodeBytes() {
        val uri = "content://com.filevista.app.debug.testfixtures/unicode.txt"
        val bytes = "தமிழ் ஒரு செம்மொழி 🙂\r\nLine 2\n".toByteArray(StandardCharsets.UTF_8)

        store.stageBackup(uri, "unicode.txt", bytes)

        val pending = store.findPendingBackup(uri)
        assertNotNull(pending)
        assertEquals(uri, pending!!.uriString)
        assertEquals("unicode.txt", pending.fileName)
        assertEquals(bytes.size, pending.originalSize)
        assertEquals(sha256Hex(bytes), pending.originalSha256)
        assertArrayEquals(bytes, store.readBackupBytes(uri))
        assertEquals(listOf(uri), store.listPendingBackups().map { it.uriString })
    }

    @Test
    fun tamperedPayloadFailsVerification() {
        val uri = "content://com.filevista.app.debug.testfixtures/tampered.txt"
        val bytes = "Verified original payload\n".toByteArray(StandardCharsets.UTF_8)
        store.stageBackup(uri, "tampered.txt", bytes)

        val tampered = bytes.copyOf().also { it[0] = (it[0].toInt() xor 0xff).toByte() }
        origFile(uri).writeBytes(tampered)

        assertNull(store.findPendingBackup(uri))
        assertNull(store.readBackupBytes(uri))
        assertTrue(store.listPendingBackups().isEmpty())
    }

    @Test
    fun metadataForDifferentUriIsRejected() {
        val uri = "content://com.filevista.app.debug.testfixtures/expected.txt"
        store.stageBackup(uri, "expected.txt", "Expected content\n".toByteArray(StandardCharsets.UTF_8))

        val json = JSONObject(metaFile(uri).readText(StandardCharsets.UTF_8))
        json.put("uriString", "content://com.filevista.app.debug.testfixtures/renamed.txt")
        metaFile(uri).writeText(json.toString(), StandardCharsets.UTF_8)

        assertNull(store.findPendingBackup(uri))
        assertNull(store.readBackupBytes(uri))
    }

    @Test
    fun listsNewestFirstAndPrunesOnlyStaleTemporaryFiles() {
        val olderUri = "content://com.filevista.app.debug.testfixtures/older.txt"
        val newerUri = "content://com.filevista.app.debug.testfixtures/newer.txt"
        store.stageBackup(olderUri, "older.txt", "older".toByteArray(StandardCharsets.UTF_8))
        store.stageBackup(newerUri, "newer.txt", "newer".toByteArray(StandardCharsets.UTF_8))
        setCreatedAt(olderUri, 1_000L)
        setCreatedAt(newerUri, 5_000L)

        val now = System.currentTimeMillis()
        val staleTemp = File(storeDir, keyFor(olderUri) + ".orig.tmp").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(now - 2L * 60L * 60L * 1000L)
        }
        val freshTemp = File(storeDir, keyFor(olderUri) + ".meta.tmp").apply {
            writeBytes(byteArrayOf(4))
            setLastModified(now)
        }

        val listed = store.listPendingBackups()

        assertEquals(listOf(newerUri, olderUri), listed.map { it.uriString })
        assertFalse(staleTemp.exists())
        assertTrue(freshTemp.exists())
        assertNotNull(store.findPendingBackup(olderUri))
        assertNotNull(store.findPendingBackup(newerUri))
    }

    @Test
    fun clearBackupDeletesPayloadAndMetadata() {
        val uri = "content://com.filevista.app.debug.testfixtures/clear.txt"
        store.stageBackup(uri, "clear.txt", "Clear me\n".toByteArray(StandardCharsets.UTF_8))
        assertTrue(origFile(uri).isFile)
        assertTrue(metaFile(uri).isFile)

        store.clearBackup(uri)

        assertFalse(origFile(uri).exists())
        assertFalse(metaFile(uri).exists())
        assertNull(store.findPendingBackup(uri))
        assertNull(store.readBackupBytes(uri))
        assertTrue(store.listPendingBackups().isEmpty())
    }

    @Test
    fun rejectsPayloadsAboveEditorLimit() {
        val uri = "content://com.filevista.app.debug.testfixtures/too_large.txt"
        val oversized = ByteArray(TextEditorValidation.MAX_EDITABLE_BYTES + 1)

        assertThrows(IOException::class.java) {
            store.stageBackup(uri, "too_large.txt", oversized)
        }

        assertNull(store.findPendingBackup(uri))
        assertTrue(store.listPendingBackups().isEmpty())
        assertFalse(origFile(uri).exists())
        assertFalse(metaFile(uri).exists())
    }

    private fun setCreatedAt(uri: String, createdAtMillis: Long) {
        val file = metaFile(uri)
        val json = JSONObject(file.readText(StandardCharsets.UTF_8))
        json.put("createdAtMillis", createdAtMillis)
        file.writeText(json.toString(), StandardCharsets.UTF_8)
    }

    private fun metaFile(uri: String): File = File(storeDir, keyFor(uri) + ".meta")

    private fun origFile(uri: String): File = File(storeDir, keyFor(uri) + ".orig.bin")

    private fun keyFor(uriString: String): String = sha256Hex(uriString.toByteArray(StandardCharsets.UTF_8))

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

    private companion object {
        private const val HEX_DIGITS = "0123456789abcdef"
    }
}
