package com.filevista.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FileBrowserQueryFallbackTest {

    @Test
    fun modifiedSortFallsBackToLastOpenedWhenLastModifiedIsZero() {
        val olderOpened = FileItem(
            id = "1",
            name = "older.txt",
            uriString = "content://test/1",
            fileType = FileType.TXT,
            sizeBytes = 10L,
            lastModified = 0L,
            lastOpened = 100L
        )
        val newerOpened = FileItem(
            id = "2",
            name = "newer.txt",
            uriString = "content://test/2",
            fileType = FileType.TXT,
            sizeBytes = 10L,
            lastModified = 0L,
            lastOpened = 500L
        )
        val modifiedNewer = FileItem(
            id = "3",
            name = "modified.txt",
            uriString = "content://test/3",
            fileType = FileType.TXT,
            sizeBytes = 10L,
            lastModified = 900L,
            lastOpened = 50L
        )

        val sorted = FileBrowserQuery.apply(
            files = listOf(olderOpened, newerOpened, modifiedNewer),
            category = FileCategory.ALL,
            search = "",
            sortOrder = FileSortOrder.MODIFIED
        )

        assertEquals(listOf("modified.txt", "newer.txt", "older.txt"), sorted.map { it.name })
    }
}
