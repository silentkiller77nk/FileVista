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
    private val resolver: ContentResolver = context.contentResolver
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val store = FileLibraryStore(
        storage = object : KeyValueStorage {
            override fun getString(key: String): String? = preferences.getString(key, null)
            override fun putString(key: String, value: String?) {
                val editor = preferences.edit()
                if (value == null) editor.remove(key) else editor.putString(key, value)
                editor.apply()
            }
        }
    )

    fun importDocuments(uris: List<Uri>): ImportResult {
        var inaccessibleCount = 0
        val imported = uris.mapNotNull { uri ->
            persistUriPermissions(uri)

            val item = queryMetadata(uri)
            if (item == null) {
                inaccessibleCount++
            }
            item
        }

        if (imported.isNotEmpty()) {
            store.recordOpenedFiles(imported)
        }
        return ImportResult(imported, inaccessibleCount)
    }

    /**
     * Resolves metadata for a temporary external VIEW content URI without calling
     * takePersistableUriPermission.
     */
    fun resolveTemporaryDocument(uri: Uri): FileItem? {
        if (!uri.scheme.equals("content", ignoreCase = true)) return null
        return queryMetadata(uri)
    }

    fun loadRecentFiles(): List<FileItem> = store.loadRecentFiles()

    fun recordOpenedFile(file: FileItem): List<FileItem> = store.recordOpenedFile(file)

    fun removeRecentFile(uriString: String): List<FileItem> = store.removeRecentFile(uriString)

    fun clearRecentFiles(): List<FileItem> = store.clearRecentFiles()

    fun loadFavorites(): List<FileItem> = store.loadFavorites()

    fun toggleFavorite(file: FileItem): Boolean = store.toggleFavorite(file)

    fun addFavorite(file: FileItem): List<FileItem> = store.addFavorite(file)

    fun removeFavorite(uriString: String): List<FileItem> = store.removeFavorite(uriString)

    fun isFavorite(uriString: String): Boolean = store.isFavorite(uriString)

    fun refreshFile(file: FileItem): FileItem? {
        val uri = try {
            Uri.parse(file.uriString)
        } catch (_: Exception) {
            return null
        }
        if (uri.scheme.isNullOrBlank()) return null
        val fresh = queryMetadata(uri) ?: return null
        return fresh.copy(
            isFavorite = store.isFavorite(fresh.uriString),
            lastOpened = file.lastOpened
        )
    }

    private fun persistUriPermissions(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Some document providers grant only temporary access.
            } catch (_: UnsupportedOperationException) {
                // Persistable grants are optional for SAF providers.
            } catch (_: IllegalArgumentException) {
                // Some document providers grant access without persistable flags.
            }
        } catch (_: UnsupportedOperationException) {
            // Persistable grants are optional for SAF providers.
        } catch (_: IllegalArgumentException) {
            // Some document providers grant access without persistable flags.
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
            Log.w(TAG, "No access to selected document: $uri", error)
            null
        } catch (error: IllegalArgumentException) {
            if (includeExtendedColumns) return queryMetadata(uri, includeExtendedColumns = false)
            Log.w(TAG, "Document provider rejected selected URI: $uri", error)
            null
        } catch (error: UnsupportedOperationException) {
            if (includeExtendedColumns) return queryMetadata(uri, includeExtendedColumns = false)
            Log.w(TAG, "Document provider does not support metadata queries: $uri", error)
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

    private companion object {
        const val TAG = "SafFileRepository"
        const val PREFERENCES_NAME = "filevista_recent_files"
    }
}
