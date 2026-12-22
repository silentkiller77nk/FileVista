package com.filevista.app.data

import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FileLibraryStoreSecurityAndConcurrencyTest {

    private class ThreadSafeInMemoryStorage : KeyValueStorage {
        private val map = ConcurrentHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private fun sampleFile(id: Int, name: String = "doc$id.txt"): FileItem {
        val uri = "content://com.filevista.test/doc/$id"
        return FileItem(
            id = uri,
            name = name,
            uriString = uri,
            fileType = FileType.fromFileName(name),
            sizeBytes = 128L + id,
            lastModified = 1000L * id
        )
    }

    @Test
    fun recoversValidEntriesWhenArrayContainsCorruptMiddleElements() {
        val storage = ThreadSafeInMemoryStorage()
        storage.putString(
            FileLibraryStore.RECENT_FILES_KEY,
            """
            [
              {"uri":"content://ok/1","name":"first.txt","size":10,"modified":100,"opened":200},
              12345,
              "stray-string",
              {"uri":"content://ok/2","name":"second.md","extra":{"nested":[1,2,3]},"size":20},
              {"uri":"","name":"missing-uri.txt"},
              {"uri":"content://ok/3","name":"third.kt","size":30}
            ]
            """.trimIndent()
        )

        val store = FileLibraryStore(storage)
        val recents = store.loadRecentFiles()
        assertEquals(listOf("first.txt", "second.md", "third.kt"), recents.map { it.name })
    }

    @Test
    fun recoversPrecedingEntriesOnTruncatedJsonTail() {
        val storage = ThreadSafeInMemoryStorage()
        storage.putString(
            FileLibraryStore.FAVORITE_FILES_KEY,
            """[{"uri":"content://ok/1","name":"saved.txt"},{"uri":"content://broken","name":"unterminated"""
        )

        val store = FileLibraryStore(storage)
        val favorites = store.loadFavorites()
        assertEquals(1, favorites.size)
        assertEquals("saved.txt", favorites[0].name)
    }

    @Test
    fun handlesDeeplyNestedAndNegativeDepthJsonWithoutCrashOrStackOverflow() {
        val storage = ThreadSafeInMemoryStorage()
        val deepOpen = "{".repeat(256)
        val deepClose = "}".repeat(256)
        storage.putString(
            FileLibraryStore.RECENT_FILES_KEY,
            """[{"uri":"content://ok/1","name":"before.txt"},$deepOpen"a":1$deepClose]"""
        )
        storage.putString(
            FileLibraryStore.FAVORITE_FILES_KEY,
            """[}}]}]]{"uri":"content://ok/2","name":"after_negative.md"}]"""
        )

        val store = FileLibraryStore(storage)
        val recents = store.loadRecentFiles()
        assertEquals(1, recents.size)
        assertEquals("before.txt", recents[0].name)

        // Negative-depth tokens skipped cleanly without throwing
        val favorites = store.loadFavorites()
        assertTrue(favorites.size <= 1)
    }

    @Test
    fun enforcesFavoriteCapAndClearOperations() {
        val storage = ThreadSafeInMemoryStorage()
        val store = FileLibraryStore(storage, maxRecentFiles = 5, maxFavoriteFiles = 3)

        (1..5).forEach { idx ->
            store.recordOpenedFile(sampleFile(idx))
            store.addFavorite(sampleFile(idx))
        }

        assertEquals(5, store.loadRecentFiles().size)
        assertEquals(3, store.loadFavorites().size)

        assertTrue(store.clearFavorites().isEmpty())
        assertTrue(store.loadFavorites().isEmpty())
        assertEquals(5, store.loadRecentFiles().size)

        store.clearAll()
        assertTrue(store.loadRecentFiles().isEmpty())
        assertTrue(store.loadFavorites().isEmpty())
    }

    @Test
    fun serializesConcurrentMutationsWithoutLostDataOrExceptions() {
        val storage = ThreadSafeInMemoryStorage()
        val store = FileLibraryStore(storage, maxRecentFiles = 50, maxFavoriteFiles = 50)
        val threadCount = 8
        val opsPerThread = 25
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threadCount)
        val errors = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(threadCount)

        try {
            for (t in 0 until threadCount) {
                pool.submit {
                    try {
                        startGate.await(5, TimeUnit.SECONDS)
                        for (i in 0 until opsPerThread) {
                            val id = t * 100 + i
                            val item = sampleFile(id, "file_$id.txt")
                            store.recordOpenedFile(item)
                            if (i % 2 == 0) {
                                store.addFavorite(item)
                            }
                            if (i % 5 == 0) {
                                store.loadRecentFiles()
                                store.loadFavorites()
                            }
                        }
                    } catch (_: Throwable) {
                        errors.incrementAndGet()
                    } finally {
                        doneGate.countDown()
                    }
                }
            }

            startGate.countDown()
            assertTrue("Concurrent workers timed out", doneGate.await(15, TimeUnit.SECONDS))
            assertEquals("Expected zero concurrency exceptions", 0, errors.get())

            val recents = store.loadRecentFiles()
            val favorites = store.loadFavorites()
            assertEquals(50, recents.size)
            assertEquals(50, favorites.size)
            assertFalse(recents.any { it.uriString.isBlank() })
            assertEquals(recents.map { it.uriString }.distinct().size, recents.size)
            assertEquals(favorites.map { it.uriString }.distinct().size, favorites.size)
        } finally {
            pool.shutdownNow()
        }
    }
}
