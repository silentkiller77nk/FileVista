package com.filevista.app.data.editor

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test
    fun saveAndReadDraftWithMetadataRoundTripsTamilUnicodeAndMultilineContent() {
        val uri = "content://com.android.externalstorage.documents/document/primary%3Atamil.md"
        val text = "தலைப்பு: FileVista\nவணக்கம் தமிழ் உரை 🙂\nLine 3 with\ttabs"

        store.saveDraft(
            uriString = uri,
            text = text,
            sourceSize = 4096L,
            sourceLastModified = 1_700_000_000_000L
        )

        val stored = store.readDraftWithMetadata(uri)
        assertNotNull(stored)
        assertEquals(text, stored!!.text)
        assertTrue(stored.hasSourceMetadata)
        assertEquals(4096L, stored.sourceSize)
        assertEquals(1_700_000_000_000L, stored.sourceLastModified)
        assertEquals(1, tempDir.listFiles().orEmpty().size)
    }

    @Test
    fun readsLegacyRawUtf8DraftWithoutHeaderWithHasSourceMetadataFalse() {
        val uri = "content://provider/legacy.txt"
        val legacyText = "Legacy line 1\nதமிழ் உரை"
        val legacyFile = File(tempDir, EditorDraftStore.keyFor(uri) + ".draft")
        legacyFile.writeText(legacyText, Charsets.UTF_8)

        val stored = store.readDraftWithMetadata(uri)
        assertNotNull(stored)
        assertEquals(legacyText, stored!!.text)
        assertFalse(stored.hasSourceMetadata)
        assertEquals(-1L, stored.sourceSize)
        assertEquals(0L, stored.sourceLastModified)
    }

    @Test
    fun hasExternalModificationDetectsSizeAndTimestampChangesOnlyWhenMetadataPresent() {
        val withMetadata = StoredDraft(
            text = "body",
            sourceSize = 2048L,
            sourceLastModified = 1_700_000_000_000L,
            hasSourceMetadata = true
        )
        val withoutMetadata = StoredDraft(
            text = "body",
            sourceSize = 2048L,
            sourceLastModified = 1_700_000_000_000L,
            hasSourceMetadata = false
        )

        assertFalse(EditorDraftStore.hasExternalModification(withMetadata, 2048L, 1_700_000_000_000L))
        assertFalse(EditorDraftStore.hasExternalModification(withoutMetadata, 9999L, 1_800_000_000_000L))
        assertTrue(EditorDraftStore.hasExternalModification(withMetadata, 2049L, 1_700_000_000_000L))
        assertTrue(EditorDraftStore.hasExternalModification(withMetadata, 2048L, 1_700_000_001_000L))
        assertFalse(EditorDraftStore.hasExternalModification(withMetadata, -1L, 0L))
    }

    @Test
    fun sweepExpiredDraftsDeletesOnlyDraftsOlderThan14DaysAndReturnsExactCount() {
        val nowMs = 1_800_000_000_000L
        val oldTimestamp = nowMs - EditorDraftStore.FOURTEEN_DAYS_MS - 60_000L
        val freshTimestamp = nowMs - (13L * 24L * 60L * 60L * 1000L)

        val oldUri1 = "content://provider/old1.txt"
        val oldUri2 = "content://provider/old2.txt"
        val freshUri1 = "content://provider/fresh1.txt"
        val freshUri2 = "content://provider/fresh2.txt"

        store.saveDraft(oldUri1, "old1")
        store.saveDraft(oldUri2, "old2")
        store.saveDraft(freshUri1, "fresh1")
        store.saveDraft(freshUri2, "fresh2")

        val oldDraft1 = File(tempDir, EditorDraftStore.keyFor(oldUri1) + ".draft")
        val oldDraft2 = File(tempDir, EditorDraftStore.keyFor(oldUri2) + ".draft")
        val orphanTemp = File(tempDir, EditorDraftStore.keyFor("orphan_old") + ".draft.tmp").apply {
            writeText("partial")
        }
        val freshDraft1 = File(tempDir, EditorDraftStore.keyFor(freshUri1) + ".draft")
        val freshDraft2 = File(tempDir, EditorDraftStore.keyFor(freshUri2) + ".draft")

        assertTrue(oldDraft1.setLastModified(oldTimestamp))
        assertTrue(oldDraft2.setLastModified(oldTimestamp))
        assertTrue(orphanTemp.setLastModified(oldTimestamp))
        assertTrue(freshDraft1.setLastModified(freshTimestamp))
        assertTrue(freshDraft2.setLastModified(freshTimestamp))

        val deletedCount = store.sweepExpiredDrafts(
            nowMs = nowMs,
            maxAgeMs = EditorDraftStore.FOURTEEN_DAYS_MS
        )

        assertEquals(3, deletedCount)
        assertNull(store.readDraft(oldUri1))
        assertNull(store.readDraft(oldUri2))
        assertFalse(orphanTemp.exists())
        assertEquals("fresh1", store.readDraft(freshUri1))
        assertEquals("fresh2", store.readDraft(freshUri2))
    }
}
