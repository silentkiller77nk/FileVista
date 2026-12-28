package com.filevista.app.data

import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileLibraryStoreTest {
    private class InMemoryStorage : KeyValueStorage {
        private val map = mutableMapOf<String, String?>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private fun sampleFile(id: Int, name: String = "doc$id.pdf", size: Long = 1024L): FileItem {
        val uri = "content://com.android.providers.downloads/document/$id"
        return FileItem(
            id = uri,
            name = name,
            uriString = uri,
            fileType = FileType.fromFileName(name),
            sizeBytes = size,
            lastModified = 1000L * id
        )
    }

    @Test
    fun recordsOpenedFilesWithoutDuplicatesAndUpdatesOrder() {
        var now = 1000L
        val store = FileLibraryStore(InMemoryStorage(), clock = { now })

        val file1 = sampleFile(1)
        val file2 = sampleFile(2)
        store.recordOpenedFiles(listOf(file1, file2))

        now = 2000L
        val updatedFile1 = file1.copy(sizeBytes = 2048L)
        val recent = store.recordOpenedFile(updatedFile1)

        assertEquals(2, recent.size)
        assertEquals(file1.uriString, recent[0].uriString)
        assertEquals(2048L, recent[0].sizeBytes)
        assertEquals(2000L, recent[0].lastOpened)
        assertEquals(file2.uriString, recent[1].uriString)
    }

    @Test
    fun enforcesRecentFilesHistoryLimit() {
        var now = 100L
        val store = FileLibraryStore(InMemoryStorage(), maxRecentFiles = 3, clock = { ++now })

        (1..5).forEach { idx ->
            store.recordOpenedFile(sampleFile(idx))
        }

        val recent = store.loadRecentFiles()
        assertEquals(3, recent.size)
        assertEquals("doc5.pdf", recent[0].name)
        assertEquals("doc4.pdf", recent[1].name)
        assertEquals("doc3.pdf", recent[2].name)
    }

    @Test
    fun removesAndClearsRecentFiles() {
        val store = FileLibraryStore(InMemoryStorage())
        val f1 = sampleFile(1)
        val f2 = sampleFile(2)
        store.recordOpenedFiles(listOf(f1, f2))

        val afterRemove = store.removeRecentFile(f1.uriString)
        assertEquals(1, afterRemove.size)
        assertEquals(f2.uriString, afterRemove[0].uriString)

        val afterClear = store.clearRecentFiles()
        assertTrue(afterClear.isEmpty())
        assertTrue(store.loadRecentFiles().isEmpty())
    }

    @Test
    fun addsRemovesAndPersistsFavoritesAcrossReloads() {
        val storage = InMemoryStorage()
        val store1 = FileLibraryStore(storage)
        val f1 = sampleFile(1, "notes.md")
        val f2 = sampleFile(2, "sheet.xlsx")

        store1.recordOpenedFile(f1)
        assertTrue(store1.toggleFavorite(f1))
        assertTrue(store1.toggleFavorite(f2))

        // Reload from same storage to simulate app restart
        val store2 = FileLibraryStore(storage)
        val favorites = store2.loadFavorites()
        assertEquals(2, favorites.size)
        assertTrue(favorites.all { it.isFavorite })
        assertTrue(store2.loadRecentFiles().first { it.uriString == f1.uriString }.isFavorite)

        assertFalse(store2.toggleFavorite(f1))
        assertEquals(1, store2.loadFavorites().size)
        assertFalse(store2.loadRecentFiles().first { it.uriString == f1.uriString }.isFavorite)
    }

    @Test
    fun handlesCorruptStoredJsonAndInvalidEntriesGracefully() {
        val storage = InMemoryStorage()
        storage.putString(FileLibraryStore.RECENT_FILES_KEY, "{not-valid-json")
        storage.putString(
            FileLibraryStore.FAVORITE_FILES_KEY,
            """[{"uri":"","name":"missing-uri.txt"},{"uri":"content://ok/1","name":"valid.txt"}]"""
        )

        val store = FileLibraryStore(storage)
        assertTrue(store.loadRecentFiles().isEmpty())
        val favorites = store.loadFavorites()
        assertEquals(1, favorites.size)
        assertEquals("valid.txt", favorites[0].name)
    }

    @Test
    fun preservesUnicodeAndSpecialCharactersAcrossReloadsAndUpdatesFavoriteMetadata() {
        val storage = InMemoryStorage()
        var now = 500L
        val store1 = FileLibraryStore(storage, clock = { now })
        val tamilFile = sampleFile(10, """தமிழ் "குறிப்பு" \ v1.md""", size = 512L)

        store1.recordOpenedFile(tamilFile)
        store1.addFavorite(tamilFile)

        now = 900L
        store1.recordOpenedFile(tamilFile.copy(sizeBytes = 1024L))

        val store2 = FileLibraryStore(storage)
        val reloadedFav = store2.loadFavorites().single()
        assertEquals(tamilFile.name, reloadedFav.name)
        assertEquals(1024L, reloadedFav.sizeBytes)
        assertEquals(900L, reloadedFav.lastOpened)
        assertTrue(store2.isFavorite(tamilFile.uriString))
    }

    @Test
    fun preservesMimeTypeAcrossReloadsForExtensionlessFiles() {
        val storage = InMemoryStorage()
        val store1 = FileLibraryStore(storage)
        val extensionlessImage = FileItem(
            id = "content://media/external/images/media/42",
            name = "IMG_42",
            uriString = "content://media/external/images/media/42",
            fileType = FileType.resolve("IMG_42", "image/jpeg"),
            sizeBytes = 2048L,
            lastModified = 12345L,
            mimeType = "image/jpeg"
        )

        store1.recordOpenedFile(extensionlessImage)

        val store2 = FileLibraryStore(storage)
        val reloaded = store2.loadRecentFiles().single()
        assertEquals("image/jpeg", reloaded.mimeType)
        assertEquals(FileType.JPG, reloaded.fileType)
    }

    @Test
    fun enforces100UriNonFavoriteCapWhilePreservingPinnedFavorites() {
        val storage = InMemoryStorage()
        var now = 1_000L
        val store = FileLibraryStore(
            storage = storage,
            maxRecentFiles = 150,
            clock = { ++now },
            maxFavoriteFiles = 100
        )

        val favorites = (1..5).map { idx ->
            sampleFile(1_000 + idx, "pinned$idx.pdf")
        }
        favorites.forEach { fav ->
            store.recordOpenedFile(fav)
            store.addFavorite(fav)
        }

        // Open 120 newer non-favorite files so the 5 favorites are the oldest entries in recents.
        (1..120).forEach { idx ->
            store.recordOpenedFile(sampleFile(idx, "recent$idx.txt"))
        }

        val reloadedFavorites = store.loadFavorites()
        assertEquals(5, reloadedFavorites.size)
        assertTrue(favorites.all { fav -> reloadedFavorites.any { it.uriString == fav.uriString } })

        val recent = store.loadRecentFiles()
        val recentUris = recent.map { it.uriString }.toSet()
        val nonFavoritesInRecent = recent.filterNot { it.isFavorite }

        assertEquals(FileLibraryStore.MAX_PERSISTED_URIS, nonFavoritesInRecent.size)
        assertEquals(FileLibraryStore.MAX_PERSISTED_URIS + favorites.size, recent.size)
        assertTrue(favorites.all { fav -> fav.uriString in recentUris })

        // Newest 100 non-favorites (21..120) stay; oldest 20 (1..20) are evicted.
        assertTrue((21..120).all { idx -> sampleFile(idx, "recent$idx.txt").uriString in recentUris })
        assertTrue((1..20).none { idx -> sampleFile(idx, "recent$idx.txt").uriString in recentUris })
    }

    @Test
    fun reResolvesLegacyUnknownEntriesToConcreteV2FileTypesOnLoad() {
        val storage = InMemoryStorage()
        storage.putString(
            FileLibraryStore.RECENT_FILES_KEY,
            """[
                {"uri":"content://legacy/1","name":"notes.odt","fileType":"UNKNOWN","size":100,"modified":10,"opened":20},
                {"uri":"content://legacy/2","name":"budget.xls","fileType":"UNKNOWN","size":200,"modified":11,"opened":21},
                {"uri":"content://legacy/3","name":"deck.ppt","fileType":"UNKNOWN","size":300,"modified":12,"opened":22},
                {"uri":"content://legacy/4","name":"logo.svg","fileType":"UNKNOWN","size":400,"modified":13,"opened":23},
                {"uri":"content://legacy/5","name":"config.yaml","fileType":"UNKNOWN","size":500,"modified":14,"opened":24}
            ]"""
        )
        storage.putString(
            FileLibraryStore.FAVORITE_FILES_KEY,
            """[
                {"uri":"content://legacy/4","name":"logo.svg","fileType":"UNKNOWN","size":400,"modified":13,"opened":23},
                {"uri":"content://legacy/5","name":"config.yaml","fileType":"UNKNOWN","size":500,"modified":14,"opened":24}
            ]"""
        )

        val store = FileLibraryStore(storage)
        val recents = store.loadRecentFiles()
        assertEquals(5, recents.size)
        assertEquals(FileType.ODT, recents[0].fileType)
        assertEquals(FileType.XLS, recents[1].fileType)
        assertEquals(FileType.PPT, recents[2].fileType)
        assertEquals(FileType.SVG, recents[3].fileType)
        assertEquals(FileType.YAML, recents[4].fileType)

        val favs = store.loadFavorites()
        assertEquals(2, favs.size)
        assertEquals(FileType.SVG, favs[0].fileType)
        assertEquals(FileType.YAML, favs[1].fileType)
    }

    @Test
    fun fallsBackSafelyToUnknownForCorruptOrRemovedEnumStrings() {
        val storage = InMemoryStorage()
        storage.putString(
            FileLibraryStore.RECENT_FILES_KEY,
            """[{"uri":"content://legacy/99","name":"archive.xyz","fileType":"LEGACY_DELETED_TYPE_V0","type":"BOGUS","mime":"application/octet-stream","size":64,"modified":1,"opened":2}]"""
        )

        val store = FileLibraryStore(storage)
        val recents = store.loadRecentFiles()
        assertEquals(1, recents.size)
        assertEquals(FileType.UNKNOWN, recents[0].fileType)
        assertEquals("archive.xyz", recents[0].name)
    }
}
