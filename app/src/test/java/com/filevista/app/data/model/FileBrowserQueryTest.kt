package com.filevista.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FileBrowserQueryTest {
    private val files = listOf(
        file("zebra.pdf", FileType.PDF, 100),
        file("Alpha.md", FileType.MD, 300),
        file("beta.txt", FileType.TXT, 200),
        file("budget.xlsx", FileType.XLSX, 400)
    )

    @Test
    fun filtersByCategoryAndCaseInsensitiveFileName() {
        val result = FileBrowserQuery.apply(
            files = files,
            category = FileCategory.NOTES,
            search = "ALP",
            sortOrder = FileSortOrder.NAME
        )

        assertEquals(listOf("Alpha.md"), result.map { it.name })
    }

    @Test
    fun sortsByNameTypeAndNewestModifiedDate() {
        assertEquals(
            listOf("Alpha.md", "beta.txt", "budget.xlsx", "zebra.pdf"),
            FileBrowserQuery.apply(files, FileCategory.ALL, "", FileSortOrder.NAME).map { it.name }
        )
        assertEquals(
            listOf("budget.xlsx", "Alpha.md", "zebra.pdf", "beta.txt"),
            FileBrowserQuery.apply(files, FileCategory.ALL, "", FileSortOrder.TYPE).map { it.name }
        )
        assertEquals(
            listOf("budget.xlsx", "Alpha.md", "beta.txt", "zebra.pdf"),
            FileBrowserQuery.apply(files, FileCategory.ALL, "", FileSortOrder.MODIFIED).map { it.name }
        )
    }

    @Test
    fun representsUnavailableFileSizeWithoutReportingZeroBytes() {
        assertEquals("Unknown size", FileItem.formatFileSize(-1))
    }

    private fun file(name: String, type: FileType, modified: Long) = FileItem(
        id = name,
        name = name,
        uriString = "content://test/$name",
        fileType = type,
        sizeBytes = 1,
        lastModified = modified
    )
}
