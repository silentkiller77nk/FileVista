package com.filevista.app.data.model

enum class FileSortOrder {
    NAME,
    TYPE,
    MODIFIED
}

object FileBrowserQuery {
    fun apply(
        files: List<FileItem>,
        category: FileCategory,
        search: String,
        sortOrder: FileSortOrder
    ): List<FileItem> {
        val matching = files.asSequence()
            .filter { category == FileCategory.ALL || it.fileType.category == category }
            .filter { search.isBlank() || it.name.contains(search.trim(), ignoreCase = true) }

        return when (sortOrder) {
            FileSortOrder.NAME -> matching.sortedBy { it.name.lowercase() }
            FileSortOrder.TYPE -> matching.sortedWith(
                compareBy<FileItem> { it.fileType.displayName.lowercase() }
                    .thenBy { it.name.lowercase() }
            )
            FileSortOrder.MODIFIED -> matching.sortedByDescending { maxOf(it.lastModified, it.lastOpened) }
        }.toList()
    }
}
