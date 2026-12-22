package com.filevista.app.data

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.filevista.app.data.model.FileType
import com.filevista.app.test.TestFixtureContentProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SafFileRepositoryInstrumentedTest {

    private lateinit var repo: SafFileRepository

    @Before
    fun setUp() {
        TestFixtureContentProvider.resetFixtures()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        repo = SafFileRepository(context)
        repo.clearAll()
    }

    @Test
    fun redactUriStripsPathAndQueryKeepingOnlySchemeAndAuthority() {
        val sensitive = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ASecretFolder%2Ftaxes.pdf?token=abc")
        assertEquals("content://com.android.externalstorage.documents/<redacted>", SafFileRepository.redactUri(sensitive))
        assertEquals("null", SafFileRepository.redactUri(null))
        assertFalse(SafFileRepository.redactUri(sensitive).contains("SecretFolder"))
        assertFalse(SafFileRepository.redactUri(sensitive).contains("taxes.pdf"))
        assertFalse(SafFileRepository.redactUri(sensitive).contains("token=abc"))
    }

    @Test
    fun enforcesContentSchemeAcrossResolveImportAndRefresh() {
        val fileUri = Uri.parse("file:///sdcard/sample.txt")
        val httpUri = Uri.parse("https://example.com/sample.txt")

        assertFalse(SafFileRepository.isContentUri(fileUri))
        assertFalse(SafFileRepository.isContentUri(httpUri))
        assertNull(repo.resolveTemporaryDocument(fileUri))
        assertNull(repo.resolveTemporaryDocument(httpUri))

        val importResult = repo.importDocuments(listOf(fileUri, httpUri, TestFixtureContentProvider.uriFor("valid_txt")))
        assertEquals(2, importResult.inaccessibleCount)
        assertEquals(1, importResult.files.size)
        assertEquals("sample.txt", importResult.files[0].name)

        val nonContentItem = importResult.files[0].copy(uriString = "file:///sdcard/sample.txt")
        assertNull(repo.refreshFile(nonContentItem))
    }

    @Test
    fun resolvesTemporaryMetadataAndSupportsFavoritesAndClearOperations() {
        val pdfUri = TestFixtureContentProvider.uriFor("valid_pdf")
        val tempItem = repo.resolveTemporaryDocument(pdfUri)
        assertNotNull(tempItem)
        assertEquals(FileType.PDF, tempItem!!.fileType)
        assertTrue(repo.loadRecentFiles().isEmpty())

        // Unimported temporary URI without persisted grant must not be pinned to favorites
        assertFalse(repo.toggleFavorite(tempItem))
        assertTrue(repo.loadFavorites().isEmpty())

        val wrongMime = repo.resolveTemporaryDocument(TestFixtureContentProvider.uriFor("wrong_mime_txt"))
        assertNotNull(wrongMime)
        assertEquals(FileType.TXT, wrongMime!!.fileType)

        repo.importDocuments(listOf(pdfUri))
        assertEquals(1, repo.loadRecentFiles().size)
        assertTrue(repo.toggleFavorite(tempItem))
        assertEquals(1, repo.loadFavorites().size)

        repo.clearFavorites()
        assertTrue(repo.loadFavorites().isEmpty())
        assertEquals(1, repo.loadRecentFiles().size)

        repo.clearAll()
        assertTrue(repo.loadRecentFiles().isEmpty())
        assertTrue(repo.loadFavorites().isEmpty())
    }
}
