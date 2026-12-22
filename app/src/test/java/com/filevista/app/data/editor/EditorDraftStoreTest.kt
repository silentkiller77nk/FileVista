package com.filevista.app.data.editor

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EditorDraftStoreTest {

    private lateinit var tempDir: File
    private lateinit var store: EditorDraftStore

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("editor_draft_store_test").toFile()
        store = EditorDraftStore(tempDir, maxDraftBytes = 1024)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun saveReadAndClearDraftRoundTripsUnicodeAndTamilText() {
        val uri = "content://com.android.externalstorage.documents/document/primary%3Anotes.md"
        val text = "FileVista draft — தமிழ் உரை 🙂\nLine 2"

        assertNull(store.readDraft(uri))
        store.saveDraft(uri, text)
        assertEquals(text, store.readDraft(uri))

        // Overwriting atomically replaces previous content.
        val updated = "Updated தமிழ் draft"
        store.saveDraft(uri, updated)
        assertEquals(updated, store.readDraft(uri))

        store.clearDraft(uri)
        assertNull(store.readDraft(uri))
    }

    @Test
    fun filenamesUseSha256HexOnlyAndNeverExposeUriOrDocumentName() {
        val secretName = "ConfidentialTaxReturn2026.yaml"
        val uri = "content://com.example.secretprovider/private/$secretName"

        store.saveDraft(uri, "secret: true")
        val files = tempDir.listFiles().orEmpty()
        assertEquals(1, files.size)
        val fileName = files.single().name
        assertTrue(fileName.endsWith(".draft"))
        assertFalse(fileName.contains("Confidential"))
        assertFalse(fileName.contains("secretprovider"))
        assertFalse(fileName.contains(secretName))

        val hashPart = fileName.removeSuffix(".draft")
        assertEquals(64, hashPart.length)
        assertTrue(hashPart.all { it in "0123456789abcdef" })
        assertEquals(EditorDraftStore.keyFor(uri), hashPart)
    }

    @Test
    fun oversizedDraftIsRejectedCleanlyWithoutCorruptingExistingDraft() {
        val uri = "content://provider/doc.txt"
        store.saveDraft(uri, "valid existing draft")

        val oversized = "x".repeat(1025)
        store.saveDraft(uri, oversized)

        // Existing valid draft must remain completely untouched.
        assertEquals("valid existing draft", store.readDraft(uri))
    }

    @Test
    fun pruneStaleDraftsDeletesOldDraftsAndOrphanTempsWhileKeepingFreshDrafts() {
        val oldUri = "content://provider/old.txt"
        val freshUri = "content://provider/fresh.txt"
        store.saveDraft(oldUri, "old")
        store.saveDraft(freshUri, "fresh")

        val oldDraftFile = File(tempDir, EditorDraftStore.keyFor(oldUri) + ".draft")
        val orphanTemp = File(tempDir, EditorDraftStore.keyFor("orphan") + ".draft.tmp").apply {
            writeText("partial")
        }
        val staleTimestamp = System.currentTimeMillis() - (48L * 60L * 60L * 1000L)
        assertTrue(oldDraftFile.setLastModified(staleTimestamp))
        assertTrue(orphanTemp.setLastModified(staleTimestamp))

        store.pruneStaleDrafts(maxAgeMs = 24L * 60L * 60L * 1000L)

        assertNull(store.readDraft(oldUri))
        assertFalse(orphanTemp.exists())
        assertEquals("fresh", store.readDraft(freshUri))
    }

    @Test
    fun corruptNonUtf8DraftFileReturnsNullSafely() {
        val uri = "content://provider/corrupt.txt"
        val badFile = File(tempDir, EditorDraftStore.keyFor(uri) + ".draft")
        badFile.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x80.toByte()))

        assertNull(store.readDraft(uri))
    }
}
