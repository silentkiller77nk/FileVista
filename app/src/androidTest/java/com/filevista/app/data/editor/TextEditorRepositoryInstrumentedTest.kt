package com.filevista.app.data.editor

import android.content.ContentResolver
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.filevista.app.test.FixtureReadMode
import com.filevista.app.test.TestFixtureContentProvider
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.SyncFailedException
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
class TextEditorRepositoryInstrumentedTest {

    private lateinit var resolver: ContentResolver
    private lateinit var repo: TextEditorRepository
    private lateinit var recoveryDir: File
    private lateinit var recoveryStore: EditorRecoveryStore

    @Before
    fun setUp() {
        TestFixtureContentProvider.resetFixtures()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        resolver = context.contentResolver
        recoveryDir = File(context.cacheDir, "editor_repository_recovery_tests")
        recoveryDir.deleteRecursively()
        recoveryStore = EditorRecoveryStore(recoveryDir)
        repo = TextEditorRepository(
            contentResolver = resolver,
            deleteDocument = { uri -> resolver.delete(uri, null, null) > 0 }
        )
    }

    @After
    fun tearDown() {
        TestFixtureContentProvider.beforeWriteProbe = null
        recoveryDir.deleteRecursively()
    }

    @Test
    fun saveWriteFlushAndReadBackSucceedsIncludingShorteningAndUnicode() {
        val uri = TestFixtureContentProvider.uriFor("valid_txt").toString()
        val updated = "\uFEFFதமிழ் 🙂\r\nShortened\r\n"

        repo.save(uri, "sample.txt", updated)

        assertEquals(updated, repo.load(uri, "sample.txt"))
        assertEquals(
            updated,
            String(TestFixtureContentProvider.readCurrentBytes("valid_txt")!!, StandardCharsets.UTF_8)
        )
    }

    @Test
    fun saveSupportsAllEditableCodeExtensionsLikeKotlin() {
        val uri = TestFixtureContentProvider.uriFor("valid_kt").toString()
        val edited = "package demo\nfun greet() = \"Updated\"\n"

        repo.save(uri, "sample.kt", edited)

        assertEquals(edited, repo.load(uri, "sample.kt"))
    }

    @Test
    fun savePreservesOriginalContentWhenWriteStreamFails() {
        val uri = TestFixtureContentProvider.uriFor("failing_write_txt").toString()
        val original = repo.load(uri, "failing_write.txt")

        assertThrows(IOException::class.java) {
            repo.save(uri, "failing_write.txt", "Corrupted partial update")
        }

        assertEquals(original, repo.load(uri, "failing_write.txt"))
    }

    @Test
    fun saveRollsBackOriginalContentWhenTransientWriteFailureOccursAfterTruncate() {
        val uri = TestFixtureContentProvider.uriFor("transient_fail_write_txt").toString()
        val original = repo.load(uri, "transient.txt")

        assertThrows(IOException::class.java) {
            repo.save(uri, "transient.txt", "Should roll back")
        }

        assertEquals(original, repo.load(uri, "transient.txt"))
    }

    @Test
    fun saveRejectsReadBackMismatchAndPreservesOriginalContent() {
        val uri = TestFixtureContentProvider.uriFor("corrupt_readback_txt").toString()
        val original = repo.load(uri, "readback_fail.txt")

        assertThrows(IOException::class.java) {
            repo.save(uri, "readback_fail.txt", "New content that was dropped")
        }

        assertEquals(original, repo.load(uri, "readback_fail.txt"))
    }

    @Test
    fun saveAsDeletesZeroByteOrphanOnUnsupportedNameOrWriteFailure() {
        val badExtTarget = TestFixtureContentProvider.registerWritableTarget(
            id = "saveas_bad_ext",
            displayName = "wrong.pdf",
            mimeType = "application/pdf",
            initialBytes = ByteArray(0)
        )

        assertThrows(IOException::class.java) {
            repo.saveAs(badExtTarget.toString(), "wrong.pdf", "text")
        }
        assertTrue(TestFixtureContentProvider.wasDeleted("saveas_bad_ext"))

        val failTarget = TestFixtureContentProvider.registerWritableTarget(
            id = "saveas_fail_write",
            displayName = "orphan.txt",
            mimeType = "text/plain",
            initialBytes = ByteArray(0),
            failOnWrite = true
        )

        assertThrows(IOException::class.java) {
            repo.saveAs(failTarget.toString(), "orphan.txt", "text")
        }
        assertTrue(TestFixtureContentProvider.wasDeleted("saveas_fail_write"))
    }

    @Test
    fun saveAsDoesNotDeleteNonEmptyExistingFileWhenWriteFails() {
        val existingTarget = TestFixtureContentProvider.registerWritableTarget(
            id = "saveas_existing",
            displayName = "existing.txt",
            mimeType = "text/plain",
            initialBytes = "Existing data".toByteArray(StandardCharsets.UTF_8),
            failOnWrite = true
        )

        assertThrows(IOException::class.java) {
            repo.saveAs(existingTarget.toString(), "existing.txt", "Replacement")
        }
        assertFalse(TestFixtureContentProvider.wasDeleted("saveas_existing"))
    }

    @Test
    fun saveThrowsSecurityExceptionForReadOnlyAndNonContentUris() {
        val readOnlyUri = TestFixtureContentProvider.uriFor("readonly_txt").toString()
        assertThrows(SecurityException::class.java) {
            repo.save(readOnlyUri, "readonly.txt", "Attempt")
        }
        assertEquals("Read-only fixture content\n", repo.load(readOnlyUri, "readonly.txt"))

        assertThrows(SecurityException::class.java) {
            repo.load("file:///sdcard/secret.txt", "secret.txt")
        }
        assertThrows(SecurityException::class.java) {
            repo.save("https://example.com/note.txt", "note.txt", "hi")
        }
    }

    // ---------------------------------------------------------------------
    // FV-001: crash-safe recovery backup lifecycle
    // ---------------------------------------------------------------------

    @Test
    fun fv001StagesBackupBeforeSafWriteAndClearsItOnVerifiedSave() {
        val uri = TestFixtureContentProvider.uriFor("valid_txt").toString()
        val stagedObservations = AtomicBoolean(false)
        TestFixtureContentProvider.beforeWriteProbe = {
            if (recoveryStore.findPendingBackup(uri) != null) {
                stagedObservations.set(true)
            }
        }

        val storeRepo = repositoryWithRecovery()
        storeRepo.save(uri, "sample.txt", "Verified update\r\n")

        assertTrue(stagedObservations.get())
        assertNull(recoveryStore.findPendingBackup(uri))
        assertTrue(recoveryStore.listPendingBackups().isEmpty())
        assertEquals("Verified update\r\n", storeRepo.load(uri, "sample.txt"))
    }

    @Test
    fun fv001KeepsStagedBackupWhenRollbackFails() {
        val pristine = "Pristine rollback original\n".toByteArray(StandardCharsets.UTF_8)
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = "fv001_rollback_fail",
            displayName = "rollback_fail.txt",
            initialBytes = pristine,
            failOnWrite = true,
            transientFailOnce = true,
            seekableWriteFails = true
        ).toString()

        assertThrows(SaveRollbackFailedException::class.java) {
            repositoryWithRecovery().save(uri, "rollback_fail.txt", "Replacement")
        }

        val pending = recoveryStore.findPendingBackup(uri)
        assertNotNull(pending)
        assertEquals(pristine.size, pending!!.originalSize)
        assertArrayEquals(pristine, recoveryStore.readBackupBytes(uri))
    }

    @Test
    fun fv001RetrySavePreservesExistingVerifiedBackup() {
        val pristine = "Pristine original that must survive\n".toByteArray(StandardCharsets.UTF_8)
        val damaged = "DAMAGED BY INTERRUPTED SAVE".toByteArray(StandardCharsets.UTF_8)
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = "fv001_retry_preserve",
            displayName = "retry_preserve.txt",
            initialBytes = pristine,
            failOnWrite = true,
            transientFailOnce = true,
            seekableWriteFails = true
        ).toString()
        // Simulate a previously verified backup plus a document damaged by the
        // interrupted save that produced it.
        recoveryStore.stageBackup(uri, "retry_preserve.txt", pristine)
        TestFixtureContentProvider.overwriteFixtureBytes("fv001_retry_preserve", damaged)

        assertThrows(IOException::class.java) {
            repositoryWithRecovery().save(uri, "retry_preserve.txt", "Retry payload")
        }

        assertArrayEquals(pristine, recoveryStore.readBackupBytes(uri))
        // The fixture provider truncates the live document when it simulates the
        // transient write failure (see TestFixtureContentProvider.openFile), so
        // the interrupted save leaves a 0-byte live file rather than the bytes
        // that were "damaged" before the retry. The verified backup above must
        // still hold the pristine original intact.
        val liveAfterInterruptedSave = TestFixtureContentProvider.readCurrentBytes("fv001_retry_preserve")
        assertNotNull(liveAfterInterruptedSave)
        assertEquals(
            "Interrupted save must leave the provider-truncated live document empty",
            0,
            liveAfterInterruptedSave!!.size
        )
    }

    @Test
    fun fv001RestorePendingBackupWritesOriginalAndClearsBackup() {
        val uri = TestFixtureContentProvider.uriFor("valid_txt").toString()
        val originalText = "FileVista Sample TXT\nLine 2 longer line for truncate check\n"
        recoveryStore.stageBackup(uri, "sample.txt", originalText.toByteArray(StandardCharsets.UTF_8))
        resolver.openOutputStream(Uri.parse(uri), "wt")!!.use { stream ->
            stream.write("scrambled live content".toByteArray(StandardCharsets.UTF_8))
        }

        val storeRepo = repositoryWithRecovery()
        val restored = storeRepo.restorePendingBackup(uri)

        assertEquals(originalText, restored)
        assertEquals(originalText, storeRepo.load(uri, "sample.txt"))
        assertNull(recoveryStore.findPendingBackup(uri))
        assertArrayEquals(
            originalText.toByteArray(StandardCharsets.UTF_8),
            TestFixtureContentProvider.readCurrentBytes("valid_txt")
        )
    }

    @Test
    fun fv001DiscardPendingBackupRemovesStagedFilesWithoutTouchingDocument() {
        val uri = TestFixtureContentProvider.uriFor("valid_txt").toString()
        val untouched = String(
            TestFixtureContentProvider.readCurrentBytes("valid_txt")!!,
            StandardCharsets.UTF_8
        )
        recoveryStore.stageBackup(uri, "sample.txt", untouched.toByteArray(StandardCharsets.UTF_8))

        repositoryWithRecovery().discardPendingBackup(uri)

        assertNull(recoveryStore.findPendingBackup(uri))
        assertTrue(recoveryStore.listPendingBackups().isEmpty())
        assertEquals(untouched, repo.load(uri, "sample.txt"))
    }

    // ---------------------------------------------------------------------
    // FV-002: non-seekable descriptors and stream fallback
    // ---------------------------------------------------------------------

    @Test
    fun fv002NonSeekableDescriptorFallsBackToStreamWrite() {
        val fixtureId = "fv002_non_seekable"
        val original = "Non seekable original\r\n"
        val updated = "Non seekable updated content that is longer\r\n"
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "non_seekable.txt",
            initialBytes = original.toByteArray(StandardCharsets.UTF_8),
            nonSeekableWrite = true
        ).toString()

        repo.save(uri, "non_seekable.txt", updated)

        assertEquals(updated, repo.load(uri, "non_seekable.txt"))
        assertTrue(TestFixtureContentProvider.writeOpenCount(fixtureId) >= 2)
    }

    @Test
    fun fv002MidWriteFailureCascadesToStreamRollbackAndRestoresOriginal() {
        val fixtureId = "fv002_seekable_fail"
        val original = "Seekable failure original\n"
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "seekable_fail.txt",
            initialBytes = original.toByteArray(StandardCharsets.UTF_8),
            seekableWriteFails = true
        ).toString()

        assertThrows(IOException::class.java) {
            repo.save(uri, "seekable_fail.txt", "Replacement that must not stick")
        }

        assertEquals(original, repo.load(uri, "seekable_fail.txt"))
        assertTrue(TestFixtureContentProvider.writeOpenCount(fixtureId) >= 3)
    }

    @Test
    fun fv002PositionFailureOnReportedStatSizePipeFallsBackToStreamWrite() {
        val fixtureId = "fv002_position_fail"
        val original = "Position failure original\r\n"
        val updated = "Position failure updated content that is longer\r\n"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Drive a directly attached provider instance so the subclassed pipe
        // descriptor reaches the repository without binder marshalling.
        val directProvider = TestFixtureContentProvider()
        directProvider.attachInfo(
            context,
            ProviderInfo().apply { authority = TestFixtureContentProvider.AUTHORITY }
        )
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "position_fail.txt",
            initialBytes = original.toByteArray(StandardCharsets.UTF_8),
            fakeStatSizePipeWrite = true
        ).toString()
        val directRepo = TextEditorRepository(
            contentResolver = ContentResolver.wrap(directProvider)
        )

        directRepo.save(uri, "position_fail.txt", updated)

        assertEquals(updated, directRepo.load(uri, "position_fail.txt"))
        assertEquals(
            updated,
            String(TestFixtureContentProvider.readCurrentBytes(fixtureId)!!, StandardCharsets.UTF_8)
        )
        assertEquals(
            "position(0L) must be attempted on the fake seekable pipe",
            1,
            TestFixtureContentProvider.statSizeProbeCount(fixtureId)
        )
        assertTrue(TestFixtureContentProvider.writeOpenCount(fixtureId) >= 2)
    }

    // ---------------------------------------------------------------------
    // FV-003: saveAs must not delete destinations it does not own
    // ---------------------------------------------------------------------

    @Test
    fun fv003SaveAsWithNullWriteStreamKeepsExistingDestination() {
        val fixtureId = "fv003_null_stream"
        val existing = "Existing destination"
        val target = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "existing.txt",
            initialBytes = existing.toByteArray(StandardCharsets.UTF_8),
            nullWriteStream = true
        )
        var deleteCalled = false
        val deletingRepo = TextEditorRepository(
            contentResolver = resolver,
            deleteDocument = {
                deleteCalled = true
                true
            }
        )

        assertThrows(IOException::class.java) {
            deletingRepo.saveAs(target.toString(), "existing.txt", "Replacement")
        }

        assertFalse(deleteCalled)
        assertFalse(TestFixtureContentProvider.wasDeleted(fixtureId))
        assertEquals(existing, String(TestFixtureContentProvider.readCurrentBytes(fixtureId)!!, StandardCharsets.UTF_8))
    }

    @Test
    fun fv003SaveAsWithoutDeleteSupportLeavesEmptyDestinationInPlace() {
        val fixtureId = "fv003_no_delete"
        val target = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "orphan.txt",
            initialBytes = ByteArray(0),
            failOnWrite = true,
            supportsDelete = false
        )
        var deleteCalled = false
        val deletingRepo = TextEditorRepository(
            contentResolver = resolver,
            deleteDocument = {
                deleteCalled = true
                true
            }
        )

        assertThrows(IOException::class.java) {
            deletingRepo.saveAs(target.toString(), "orphan.txt", "text")
        }

        assertFalse(deleteCalled)
        assertFalse(TestFixtureContentProvider.wasDeleted(fixtureId))
    }

    // ---------------------------------------------------------------------
    // FV-004: concurrent saves on the same URI stay serialized
    // ---------------------------------------------------------------------

    @Test
    fun fv004ConcurrentSavesLeaveOneCompletePayload() {
        val uri = TestFixtureContentProvider.uriFor("valid_txt").toString()
        val payloads = (0 until 4).map { threadIndex ->
            buildString {
                repeat(48) { line -> append("Thread ").append(threadIndex).append(" line ").append(line).append('\n') }
            }
        }
        val startGate = CountDownLatch(1)
        val finished = CountDownLatch(payloads.size)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())

        payloads.forEach { payload ->
            Thread({
                try {
                    startGate.await()
                    repo.save(uri, "sample.txt", payload)
                } catch (error: Throwable) {
                    failures.add(error)
                } finally {
                    finished.countDown()
                }
            }, "fv004-concurrent-save").start()
        }

        startGate.countDown()
        assertTrue("Concurrent saves timed out", finished.await(20, TimeUnit.SECONDS))
        assertTrue("Concurrent save failures: $failures", failures.isEmpty())
        assertTrue(payloads.contains(repo.load(uri, "sample.txt")))
    }

    // ---------------------------------------------------------------------
    // FV-005: unrecoverable rollback surfaces SaveRollbackFailedException
    // ---------------------------------------------------------------------

    @Test
    fun fv005PrimaryAndRollbackFailuresSurfaceSaveRollbackFailedException() {
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = "fv005_rollback_fail",
            displayName = "rollback_fail.txt",
            initialBytes = "Original stable content\n".toByteArray(StandardCharsets.UTF_8),
            failOnWrite = true,
            transientFailOnce = true,
            seekableWriteFails = true
        ).toString()

        assertThrows(SaveRollbackFailedException::class.java) {
            repo.save(uri, "rollback_fail.txt", "Replacement")
        }
    }

    // ---------------------------------------------------------------------
    // FV-006: fsync errno policy (benign EINVAL vs fatal ENOSPC/EIO)
    // ---------------------------------------------------------------------

    @Test
    fun fv006FsyncErrnoPolicyDistinguishesBenignAndFatalErrors() {
        assertTrue(invokeBoolean(repo, "isBenignFsyncErrno", Int::class.javaPrimitiveType!!, OsConstants.EINVAL))
        assertTrue(invokeBoolean(repo, "isBenignFsyncErrno", Int::class.javaPrimitiveType!!, OsConstants.EOPNOTSUPP))
        assertTrue(invokeBoolean(repo, "isBenignFsyncErrno", Int::class.javaPrimitiveType!!, OsConstants.ENOSYS))
        assertFalse(invokeBoolean(repo, "isBenignFsyncErrno", Int::class.javaPrimitiveType!!, OsConstants.ENOSPC))
        assertFalse(invokeBoolean(repo, "isBenignFsyncErrno", Int::class.javaPrimitiveType!!, OsConstants.EIO))

        assertFalse(invokeFsyncUnsupported(OsConstants.ENOSPC))
        assertFalse(invokeFsyncUnsupported(OsConstants.EIO))
        assertTrue(invokeFsyncUnsupported(OsConstants.EINVAL))
        assertFalse(
            invokeBoolean(
                repo,
                "isFsyncUnsupported",
                SyncFailedException::class.java,
                SyncFailedException("sync failed without an errno cause")
            )
        )
    }

    @Test
    fun fv006FsyncFailurePropagatesButEinvalOnAPipeIsTolerated() {
        val pipe = ParcelFileDescriptor.createPipe()
        try {
            pipe[1].close()
            invokeSyncFileDescriptor(repo, pipe[0].fileDescriptor)
        } finally {
            pipe[0].close()
        }

        assertThrows(SyncFailedException::class.java) {
            invokeSyncFileDescriptor(repo, FileDescriptor())
        }
    }

    @Test
    fun fv006EnospcSyncFailureFailsSaveAndRollsBackOriginalBytes() {
        assertFatalFsyncFailureRollsBack(OsConstants.ENOSPC, "fv006_sync_enospc")
    }

    @Test
    fun fv006EioSyncFailureFailsSaveAndRollsBackOriginalBytes() {
        assertFatalFsyncFailureRollsBack(OsConstants.EIO, "fv006_sync_eio")
    }

    @Test
    fun fv006EinvalSyncFailureIsToleratedAndSaveSucceeds() {
        val fixtureId = "fv006_sync_einval"
        val previous = "Previous content before benign fsync\r\n"
        val updated = "Updated content that survives EINVAL fsync\r\n"
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "sync_einval.txt",
            initialBytes = previous.toByteArray(StandardCharsets.UTF_8)
        ).toString()
        var syncCalls = 0
        val tolerantRepo = TextEditorRepository(
            contentResolver = resolver,
            syncFd = {
                syncCalls += 1
                throw SyncFailedException("fsync is unsupported here").apply {
                    initCause(ErrnoException("fsync", OsConstants.EINVAL))
                }
            }
        )

        tolerantRepo.save(uri, "sync_einval.txt", updated)

        assertTrue("EINVAL fsync must be attempted", syncCalls >= 1)
        assertEquals(updated, tolerantRepo.load(uri, "sync_einval.txt"))
        assertEquals(
            updated,
            String(TestFixtureContentProvider.readCurrentBytes(fixtureId)!!, StandardCharsets.UTF_8)
        )
    }

    private fun assertFatalFsyncFailureRollsBack(errno: Int, fixtureId: String) {
        val original = "Original content that must survive fsync errno $errno\r\n"
        val replacement = "Replacement written before fsync failed with errno $errno\r\n"
        val uri = TestFixtureContentProvider.registerWritableTarget(
            id = fixtureId,
            displayName = "$fixtureId.txt",
            initialBytes = original.toByteArray(StandardCharsets.UTF_8)
        ).toString()
        var syncCalls = 0
        val failingSyncRepo = TextEditorRepository(
            contentResolver = resolver,
            syncFd = { descriptor ->
                syncCalls += 1
                if (syncCalls == 1) {
                    throw SyncFailedException("fsync failed with errno $errno").apply {
                        initCause(ErrnoException("fsync", errno))
                    }
                }
                descriptor.sync()
            }
        )

        val failure = assertThrows(SyncFailedException::class.java) {
            failingSyncRepo.save(uri, "$fixtureId.txt", replacement)
        }

        assertEquals(errno, (failure.cause as ErrnoException).errno)
        assertTrue("rollback must fsync the restored original", syncCalls >= 2)
        assertEquals(
            original,
            String(TestFixtureContentProvider.readCurrentBytes(fixtureId)!!, StandardCharsets.UTF_8)
        )
        assertEquals(original, failingSyncRepo.load(uri, "$fixtureId.txt"))
    }

    // ---------------------------------------------------------------------
    // FV-007: save aborts before any write when the original cannot be read
    // ---------------------------------------------------------------------

    @Test
    fun fv007SaveAbortsBeforeWriteWhenOriginalCannotBeRead() {
        val nullFixtureId = "fv007_read_null"
        val nullUri = TestFixtureContentProvider.registerWritableTarget(
            id = nullFixtureId,
            displayName = "read_null.txt",
            initialBytes = "Readable only in theory\n".toByteArray(StandardCharsets.UTF_8),
            readMode = FixtureReadMode.NULL
        ).toString()
        val throwFixtureId = "fv007_read_throw"
        val throwUri = TestFixtureContentProvider.registerWritableTarget(
            id = throwFixtureId,
            displayName = "read_throw.txt",
            initialBytes = "Readable only in theory\n".toByteArray(StandardCharsets.UTF_8),
            readMode = FixtureReadMode.THROW
        ).toString()

        val storeRepo = repositoryWithRecovery()
        assertThrows(IOException::class.java) {
            storeRepo.save(nullUri, "read_null.txt", "New content")
        }
        assertThrows(IOException::class.java) {
            storeRepo.save(throwUri, "read_throw.txt", "New content")
        }

        assertEquals(0, TestFixtureContentProvider.writeOpenCount(nullFixtureId))
        assertEquals(0, TestFixtureContentProvider.writeOpenCount(throwFixtureId))
        assertNull(recoveryStore.findPendingBackup(nullUri))
        assertNull(recoveryStore.findPendingBackup(throwUri))
    }

    private fun repositoryWithRecovery(): TextEditorRepository = TextEditorRepository(
        contentResolver = resolver,
        deleteDocument = { uri -> resolver.delete(uri, null, null) > 0 },
        recoveryStore = recoveryStore
    )

    private fun invokeFsyncUnsupported(errno: Int): Boolean {
        val error = SyncFailedException("sync failed").apply {
            initCause(ErrnoException("fsync", errno))
        }
        return invokeBoolean(repo, "isFsyncUnsupported", SyncFailedException::class.java, error)
    }

    private fun invokeBoolean(
        target: Any,
        methodName: String,
        parameterType: Class<*>,
        argument: Any?
    ): Boolean {
        val method = target.javaClass.getDeclaredMethod(methodName, parameterType)
        method.isAccessible = true
        return method.invoke(target, argument) as Boolean
    }

    private fun invokeSyncFileDescriptor(target: Any, descriptor: FileDescriptor) {
        val method = target.javaClass.getDeclaredMethod("syncFileDescriptor", FileDescriptor::class.java)
        method.isAccessible = true
        try {
            method.invoke(target, descriptor)
        } catch (error: java.lang.reflect.InvocationTargetException) {
            throw error.targetException
        }
    }
}
