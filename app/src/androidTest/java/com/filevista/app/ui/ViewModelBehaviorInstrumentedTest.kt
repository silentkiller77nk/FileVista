package com.filevista.app.ui

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.filevista.app.data.editor.EditorDraftStore
import com.filevista.app.data.editor.PendingEditorBackup
import com.filevista.app.data.editor.SaveRollbackFailedException
import com.filevista.app.data.editor.TextEditorStorage
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.ui.editor.TextEditorViewModel
import com.filevista.app.ui.preview.FilePreviewViewModel
import com.filevista.app.ui.preview.PreviewUiState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class ViewModelBehaviorInstrumentedTest {

    private fun sampleItem(name: String, sizeBytes: Long = 128L): FileItem {
        val uri = "content://com.filevista.app.debug.testfixtures/$name"
        return FileItem(
            id = uri,
            name = name,
            uriString = uri,
            fileType = FileType.fromFileName(name),
            sizeBytes = sizeBytes,
            lastModified = 1000L
        )
    }

    @Test
    fun filePreviewViewModelCatchesAllUnexpectedExceptionsAndSupportsPdfRetryAndCleanup() = runBlocking(Dispatchers.Main) {
        // 1. Unexpected RuntimeException (e.g. NullPointerException) must map to Error, not crash
        val npeVm = FilePreviewViewModel(
            initialFile = sampleItem("sample.txt"),
            loadContent = { throw NullPointerException("boom") },
            renderPdfPageContent = { _, _ -> error("unused") }
        )
        val npeState = withTimeout(5_000) {
            npeVm.state.first { it is PreviewUiState.Error }
        } as PreviewUiState.Error
        assertTrue(npeState.message.isNotBlank())

        // 2. PDF paging failure -> retryPdfPage retries failed page (page 1, not page 0)
        var failPage1 = true
        val closed = AtomicBoolean(false)
        val bmp0 = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val bmp1 = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val pdfVm = FilePreviewViewModel(
            initialFile = sampleItem("sample.pdf"),
            loadContent = { PreviewContent.Pdf(bmp0, pageIndex = 0, pageCount = 2) },
            renderPdfPageContent = { _, pageIndex ->
                if (pageIndex == 1 && failPage1) {
                    throw IOException("Transient render failure")
                }
                PreviewContent.Pdf(bmp1, pageIndex = pageIndex, pageCount = 2)
            },
            closeResources = { closed.set(true) }
        )

        withTimeout(5_000) { pdfVm.state.first { it is PreviewUiState.Ready } }
        pdfVm.showPdfPage(1)
        val errState = withTimeout(5_000) {
            pdfVm.state.first { it is PreviewUiState.Error }
        } as PreviewUiState.Error
        assertTrue(errState.message.contains("Transient"))

        failPage1 = false
        pdfVm.retry()
        val recovered = withTimeout(5_000) {
            pdfVm.state.first { it is PreviewUiState.Ready }
        } as PreviewUiState.Ready
        assertEquals(1, (recovered.content as PreviewContent.Pdf).pageIndex)

        // Trigger ViewModel.onCleared() via ViewModelStore
        val store = ViewModelStore()
        store.put("pdf", pdfVm)
        store.clear()
        assertTrue(closed.get())
    }

    @Test
    fun textEditorViewModelSupportsUndoRedoSaveFailureAndDiskBackedDraftRestoration() = runBlocking(Dispatchers.Main) {
        val draftDir = File(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "vm_drafts_${System.nanoTime()}"
        )
        val draftStore = EditorDraftStore(draftDir)
        try {
            var shouldFailSave = true
            val storage = object : TextEditorStorage {
                override fun load(uriString: String, fileName: String): String = "Initial"
                override fun save(uriString: String, fileName: String, text: String) {
                    if (shouldFailSave) throw IllegalStateException("Provider crashed")
                }
                override fun saveAs(uriString: String, suggestedName: String, text: String): String = "copy.md"
            }

            val item = sampleItem("notes.md")
            val handle = SavedStateHandle()
            val vm = TextEditorViewModel(item, storage, handle, draftStore)
            withTimeout(5_000) { vm.state.first { it.isLoaded } }

            vm.edit("Initial v1")
            vm.edit("Initial v2")
            assertTrue(vm.state.value.canUndo)
            assertFalse(vm.state.value.canRedo)

            vm.undo()
            assertEquals("Initial v1", vm.state.value.editorText.text)
            assertTrue(vm.state.value.canRedo)

            vm.redo()
            assertEquals("Initial v2", vm.state.value.editorText.text)

            vm.setMarkdownPreview(true)
            assertTrue(vm.state.value.markdownPreview)

            // Failed save must catch unexpected RuntimeException and keep dirty draft
            vm.save()
            withTimeout(5_000) { vm.state.first { !it.isSaving && it.errorMessage != null } }
            assertTrue(vm.state.value.editorText.isDirty)
            assertEquals("Initial v2", vm.state.value.editorText.text)

            // Confirm SavedStateHandle no longer carries raw document text blobs.
            assertFalse(handle.contains("editor_draft_text"))
            assertFalse(handle.contains("editor_original_text"))
            assertTrue(handle.get<Boolean>(TextEditorViewModel.KEY_HAS_DRAFT) == true)
            assertTrue(handle.get<Boolean>(TextEditorViewModel.KEY_MARKDOWN_PREVIEW) == true)

            // Flush pending debounced draft via ViewModelStore teardown, simulating recreation.
            val vmStore = ViewModelStore()
            vmStore.put("editor", vm)
            vmStore.clear()
            assertEquals("Initial v2", draftStore.readDraft(item.uriString))

            // Recreated ViewModel loads original from storage and restores dirty draft from disk.
            shouldFailSave = false
            val recreatedVm = TextEditorViewModel(item, storage, handle, draftStore)
            withTimeout(5_000) { recreatedVm.state.first { it.isLoaded } }
            assertTrue(recreatedVm.state.value.isLoaded)
            assertTrue(recreatedVm.state.value.editorText.isDirty)
            assertEquals("Initial v2", recreatedVm.state.value.editorText.text)
            assertTrue(recreatedVm.state.value.markdownPreview)

            // Successful Save clears dirty state and removes the disk draft.
            recreatedVm.save()
            withTimeout(5_000) { recreatedVm.state.first { it.saveCompletedCount == 1 } }
            assertFalse(recreatedVm.state.value.editorText.isDirty)
            withTimeout(5_000) {
                while (draftStore.readDraft(item.uriString) != null) {
                    kotlinx.coroutines.yield()
                }
            }
        } finally {
            draftDir.deleteRecursively()
        }
    }

    @Test
    fun textEditorViewModelMapsRollbackFailureToRecoveryGuidance() = runBlocking(Dispatchers.Main) {
        val storage = object : TextEditorStorage {
            override fun load(uriString: String, fileName: String): String = "Original"

            override fun save(uriString: String, fileName: String, text: String) {
                throw SaveRollbackFailedException(
                    "The document could not be restored after a failed save.",
                    IOException("Provider write failed")
                )
            }

            override fun saveAs(uriString: String, suggestedName: String, text: String): String = "copy.txt"
        }

        val vm = TextEditorViewModel(sampleItem("notes.txt"), storage, SavedStateHandle())
        withTimeout(5_000) { vm.state.first { it.isLoaded } }
        vm.edit("Changed but not lost")
        vm.save()

        val failed = withTimeout(5_000) {
            vm.state.first { !it.isSaving && it.errorMessage != null }
        }

        assertEquals(
            "Save failed and the original file could not be restored cleanly. " +
                "Keep this editor open and use Save a Copy immediately to protect your text.",
            failed.errorMessage
        )
        assertTrue(
            failed.errorMessage!!.contains("Keep this editor open and use Save a Copy immediately")
        )
        assertEquals("Changed but not lost", failed.editorText.text)
        assertTrue(failed.editorText.isDirty)
    }

    @Test
    fun textEditorViewModelExposesRecoveryBannerActions() = runBlocking(Dispatchers.Main) {
        fun backup() = PendingEditorBackup(
            uriString = "content://com.filevista.app.debug.testfixtures/notes.md",
            fileName = "notes.md",
            originalSize = 8,
            originalSha256 = "a".repeat(64),
            createdAtMillis = 1_000L
        )

        var pendingBackup: PendingEditorBackup? = backup()
        var restoreCalls = 0
        var discardCalls = 0

        val storage = object : TextEditorStorage {
            override fun load(uriString: String, fileName: String): String = "Loaded"

            override fun save(uriString: String, fileName: String, text: String) = Unit

            override fun saveAs(uriString: String, suggestedName: String, text: String): String = "copy.md"

            override fun findPendingBackup(uriString: String): PendingEditorBackup? = pendingBackup

            override fun readPendingBackupText(uriString: String): String? = "Backup original"

            override fun restorePendingBackup(uriString: String): String {
                restoreCalls += 1
                pendingBackup = null
                return "Restored original"
            }

            override fun discardPendingBackup(uriString: String) {
                discardCalls += 1
                pendingBackup = null
            }
        }

        val vm = TextEditorViewModel(sampleItem("notes.md"), storage, SavedStateHandle())
        withTimeout(5_000) { vm.state.first { it.isLoaded } }
        withTimeout(5_000) { vm.state.first { it.pendingBackup != null } }

        vm.loadPendingBackupIntoEditor()
        val loaded = withTimeout(5_000) {
            vm.state.first { !it.isRecoveringBackup && it.editorText.text == "Backup original" }
        }
        assertNotNull(loaded.pendingBackup)
        assertTrue(loaded.editorText.isDirty)

        vm.restorePendingBackup()
        val restored = withTimeout(5_000) {
            vm.state.first {
                !it.isRecoveringBackup && it.pendingBackup == null &&
                    it.editorText.text == "Restored original"
            }
        }
        assertEquals(1, restoreCalls)
        assertFalse(restored.editorText.isDirty)

        pendingBackup = backup()
        val discardVm = TextEditorViewModel(sampleItem("notes.md"), storage, SavedStateHandle())
        withTimeout(5_000) { discardVm.state.first { it.pendingBackup != null } }

        discardVm.discardPendingBackup()
        withTimeout(5_000) {
            discardVm.state.first { !it.isRecoveringBackup && it.pendingBackup == null }
        }
        assertEquals(1, discardCalls)
    }
}
