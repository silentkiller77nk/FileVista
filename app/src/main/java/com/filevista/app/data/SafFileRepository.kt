package com.filevista.app.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType

class SafFileRepository(
    context: Context
) {
    private val appContext: Context = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val preferences by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }
    private val store by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FileLibraryStore(
            storage = object : KeyValueStorage {
                override fun getString(key: String): String? = preferences.getString(key, null)
                override fun putString(key: String, value: String?) {
                    val editor = preferences.edit()
                    if (value == null) editor.remove(key) else editor.putString(key, value)
                    editor.apply()
                }
            }
        )
    }

    fun importDocuments(uris: List<Uri>): ImportResult {
        val previousRecents = store.loadRecentFiles().map { it.uriString }.toSet()
        var inaccessibleCount = 0
        val persistedImports = mutableSetOf<String>()
        val imported = uris.mapNotNull { uri ->
            if (!isContentUri(uri)) {
                inaccessibleCount++
                return@mapNotNull null
            }
            val persisted = persistUriPermissions(uri)
            val item = queryMetadata(uri)
            if (item == null) {
                if (persisted) {
                    releaseUriPermissionIfUnused(uri.toString())
                }
                inaccessibleCount++
            } else if (persisted) {
                persistedImports.add(item.uriString)
            }
            item
        }

        if (imported.isNotEmpty()) {
            // Phase 7B: unsupported files still surface via the preview error + snackbar,
            // but should not occupy recent-file slots or list entries.
            val supported = imported.filter { it.fileType != FileType.UNKNOWN }
            val unsupported = imported.filter { it.fileType == FileType.UNKNOWN }
            val updatedRecents = store.recordOpenedFiles(supported).map { it.uriString }.toSet()
            val favoriteUris = store.loadFavorites().map { it.uriString }.toSet()
            (previousRecents - updatedRecents - favoriteUris).forEach { evictedUri ->
                releasePersistedPermission(evictedUri)
            }
            // Phase 7C: unsupported files are not recorded in the library, so do not leave
            // orphaned persisted URI grants behind. The unsupported preview route fails
            // deterministically without streaming the document, so no grant is needed.
            unsupported.forEach { item ->
                if (item.uriString in persistedImports) {
                    releaseUriPermissionIfUnused(item.uriString)
                }
            }
        }
        return ImportResult(imported, inaccessibleCount)
    }

    /**
     * Resolves metadata for a temporary external VIEW content URI without calling
     * takePersistableUriPermission.
     */
    fun resolveTemporaryDocument(uri: Uri): FileItem? {
        if (!isContentUri(uri)) return null
        return queryMetadata(uri)
    }

    fun loadRecentFiles(): List<FileItem> = store.loadRecentFiles()

    fun recordOpenedFile(file: FileItem): List<FileItem> {
        val previousRecents = store.loadRecentFiles().map { it.uriString }.toSet()
        val updated = store.recordOpenedFile(file)
        val remainingUris = updated.map { it.uriString }.toSet()
        val favoriteUris = store.loadFavorites().map { it.uriString }.toSet()
        (previousRecents - remainingUris - favoriteUris).forEach { evictedUri ->
            releasePersistedPermission(evictedUri)
        }
        return updated
    }

    fun removeRecentFile(uriString: String): List<FileItem> {
        val remaining = store.removeRecentFile(uriString)
        releaseUriPermissionIfUnused(uriString)
        return remaining
    }

    fun clearRecentFiles(): List<FileItem> {
        val previous = store.loadRecentFiles().map { it.uriString }.toSet()
        val favorites = store.loadFavorites().map { it.uriString }.toSet()
        val cleared = store.clearRecentFiles()
        (previous - favorites).forEach { releasePersistedPermission(it) }
        return cleared
    }

    fun loadFavorites(): List<FileItem> = store.loadFavorites()

    fun toggleFavorite(file: FileItem): Boolean {
        if (store.isFavorite(file.uriString)) {
            store.removeFavorite(file.uriString)
            releaseUriPermissionIfUnused(file.uriString)
            return false
        }
        val uri = try {
            Uri.parse(file.uriString)
        } catch (_: Exception) {
            return false
        }
        if (!isContentUri(uri)) return false
        val inRecents = store.loadRecentFiles().any { it.uriString == file.uriString }
        val persisted = hasPersistedAccess(file.uriString) || persistUriPermissions(uri)
        if (!inRecents && !persisted) {
            return false
        }
        store.addFavorite(file)
        return true
    }

    fun addFavorite(file: FileItem): List<FileItem> {
        val uri = try {
            Uri.parse(file.uriString)
        } catch (_: Exception) {
            return store.loadFavorites()
        }
        if (!isContentUri(uri)) return store.loadFavorites()
        val inRecents = store.loadRecentFiles().any { it.uriString == file.uriString }
        val persisted = hasPersistedAccess(file.uriString) || persistUriPermissions(uri)
        if (!inRecents && !persisted) {
            return store.loadFavorites()
        }
        val previousFavorites = store.loadFavorites().map { it.uriString }.toSet()
        val updated = store.addFavorite(file)
        val remainingFavorites = updated.map { it.uriString }.toSet()
        val recents = store.loadRecentFiles().map { it.uriString }.toSet()
        (previousFavorites - remainingFavorites - recents).forEach { evictedUri ->
            releasePersistedPermission(evictedUri)
        }
        return updated
    }

    fun removeFavorite(uriString: String): List<FileItem> {
        val remaining = store.removeFavorite(uriString)
        releaseUriPermissionIfUnused(uriString)
        return remaining
    }

    fun clearFavorites(): List<FileItem> {
        val previous = store.loadFavorites().map { it.uriString }.toSet()
        val recents = store.loadRecentFiles().map { it.uriString }.toSet()
        val cleared = store.clearFavorites()
        (previous - recents).forEach { releasePersistedPermission(it) }
        return cleared
    }

    fun clearAll() {
        val allUris = (store.loadRecentFiles() + store.loadFavorites()).map { it.uriString }.toSet()
        store.clearAll()
        allUris.forEach { releasePersistedPermission(it) }
    }

    fun isFavorite(uriString: String): Boolean = store.isFavorite(uriString)

    fun hasPersistedAccess(uriString: String): Boolean {
        return try {
            resolver.persistedUriPermissions.any { permission ->
                permission.uri.toString() == uriString && permission.isReadPermission
            }
        } catch (_: Exception) {
            false
        }
    }

    fun refreshFile(file: FileItem): FileItem? {
        val uri = try {
            Uri.parse(file.uriString)
        } catch (_: Exception) {
            return null
        }
        if (!isContentUri(uri)) return null
        val fresh = queryMetadata(uri) ?: return null
        return fresh.copy(
            isFavorite = store.isFavorite(fresh.uriString),
            lastOpened = file.lastOpened
        )
    }

    private fun releaseUriPermissionIfUnused(uriString: String) {
        val stillInRecents = store.loadRecentFiles().any { it.uriString == uriString }
        val stillInFavorites = store.isFavorite(uriString)
        if (!stillInRecents && !stillInFavorites) {
            releasePersistedPermission(uriString)
        }
    }

    private fun releasePersistedPermission(uriString: String) {
        val uri = try {
            Uri.parse(uriString)
        } catch (_: Exception) {
            return
        }
        if (!isContentUri(uri)) return
        try {
            resolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Permission may already be revoked or read-only.
        } catch (_: IllegalArgumentException) {
            // URI was not persisted.
        } catch (_: UnsupportedOperationException) {
            // Provider does not support persistable permissions.
        }
    }

    private fun persistUriPermissions(uri: Uri): Boolean {
        return try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            true
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                true
            } catch (_: SecurityException) {
                false
            } catch (_: UnsupportedOperationException) {
                false
            } catch (_: IllegalArgumentException) {
                false
            }
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun queryMetadata(uri: Uri): FileItem? = queryMetadata(uri, includeExtendedColumns = true)

    private fun queryMetadata(uri: Uri, includeExtendedColumns: Boolean): FileItem? {
        return try {
            resolver.query(
                uri,
                if (includeExtendedColumns) {
                    arrayOf(
                        OpenableColumns.DISPLAY_NAME,
                        OpenableColumns.SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    )
                } else {
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                },
                null,
                null,
                null
            )
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return null
                    val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameColumn >= 0) cursor.getString(nameColumn) else null
                    val modified = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val mimeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val cursorMime = if (mimeColumn >= 0 && !cursor.isNull(mimeColumn)) {
                        cursor.getString(mimeColumn)
                    } else {
                        null
                    }
                    val resolvedMime = cursorMime?.takeIf { it.isNotBlank() }
                        ?: safeGetType(uri)
                    val displayName = name?.takeIf { it.isNotBlank() }
                        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                        ?: return null
                    FileItem(
                        id = uri.toString(),
                        name = displayName,
                        uriString = uri.toString(),
                        fileType = FileType.resolve(displayName, resolvedMime),
                        sizeBytes = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                            cursor.getLong(sizeColumn)
                        } else {
                            -1L
                        },
                        lastModified = if (modified >= 0 && !cursor.isNull(modified)) {
                            cursor.getLong(modified)
                        } else {
                            0L
                        },
                        mimeType = resolvedMime
                    )
                }
        } catch (error: SecurityException) {
            Log.w(TAG, "No access to selected document: ${redactUri(uri)}", error)
            null
        } catch (error: IllegalArgumentException) {
            if (includeExtendedColumns) return queryMetadata(uri, includeExtendedColumns = false)
            Log.w(TAG, "Document provider rejected selected URI: ${redactUri(uri)}", error)
            null
        } catch (error: UnsupportedOperationException) {
            if (includeExtendedColumns) return queryMetadata(uri, includeExtendedColumns = false)
            Log.w(TAG, "Document provider does not support metadata queries: ${redactUri(uri)}", error)
            null
        }
    }

    private fun safeGetType(uri: Uri): String? {
        return try {
            resolver.getType(uri)?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    data class ImportResult(
        val files: List<FileItem>,
        val inaccessibleCount: Int
    )

    companion object {
        private const val TAG = "SafFileRepository"
        private const val PREFERENCES_NAME = "filevista_recent_files"

        fun isContentUri(uri: Uri?): Boolean {
            return uri?.scheme.equals("content", ignoreCase = true)
        }

        fun redactUri(uri: Uri?): String {
            if (uri == null) return "null"
            val scheme = uri.scheme?.takeIf { it.isNotBlank() } ?: "unknown"
            val authority = uri.authority?.takeIf { it.isNotBlank() } ?: "unknown"
            return "$scheme://$authority/<redacted>"
        }
    }
}
