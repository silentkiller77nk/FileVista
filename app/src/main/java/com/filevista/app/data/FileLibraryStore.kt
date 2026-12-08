package com.filevista.app.data

import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType

interface KeyValueStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

class FileLibraryStore(
    private val storage: KeyValueStorage,
    private val maxRecentFiles: Int = DEFAULT_MAX_RECENT_FILES,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    fun loadRecentFiles(): List<FileItem> {
        val favoriteUris = loadFavorites().map { it.uriString }.toSet()
        return decodeFileList(storage.getString(RECENT_FILES_KEY)).map { item ->
            item.copy(isFavorite = item.uriString in favoriteUris)
        }
    }

    fun recordOpenedFiles(files: List<FileItem>): List<FileItem> {
        if (files.isEmpty()) return loadRecentFiles()
        val now = clock()
        val stamped = files.map { file ->
            file.copy(lastOpened = if (file.lastOpened > 0L) file.lastOpened else now)
        }
        val merged = LinkedHashMap<String, FileItem>()
        (stamped + decodeFileList(storage.getString(RECENT_FILES_KEY))).forEach { file ->
            merged.putIfAbsent(file.uriString, file)
        }
        val trimmed = merged.values.take(maxRecentFiles)
        storage.putString(RECENT_FILES_KEY, encodeFileList(trimmed))
        updateFavoriteMetadata(stamped)
        return loadRecentFiles()
    }

    fun recordOpenedFile(file: FileItem): List<FileItem> {
        val updated = file.copy(lastOpened = clock())
        return recordOpenedFiles(listOf(updated))
    }

    fun removeRecentFile(uriString: String): List<FileItem> {
        val remaining = decodeFileList(storage.getString(RECENT_FILES_KEY))
            .filterNot { it.uriString == uriString }
        storage.putString(RECENT_FILES_KEY, encodeFileList(remaining))
        return loadRecentFiles()
    }

    fun clearRecentFiles(): List<FileItem> {
        storage.putString(RECENT_FILES_KEY, null)
        return emptyList()
    }

    fun loadFavorites(): List<FileItem> {
        return decodeFileList(storage.getString(FAVORITE_FILES_KEY))
            .map { it.copy(isFavorite = true) }
    }

    fun isFavorite(uriString: String): Boolean {
        return decodeFileList(storage.getString(FAVORITE_FILES_KEY))
            .any { it.uriString == uriString }
    }

    fun addFavorite(file: FileItem): List<FileItem> {
        val existing = decodeFileList(storage.getString(FAVORITE_FILES_KEY))
        val merged = LinkedHashMap<String, FileItem>()
        val target = file.copy(isFavorite = true)
        merged[target.uriString] = target
        existing.forEach { merged.putIfAbsent(it.uriString, it.copy(isFavorite = true)) }
        storage.putString(FAVORITE_FILES_KEY, encodeFileList(merged.values.toList()))
        return loadFavorites()
    }

    fun removeFavorite(uriString: String): List<FileItem> {
        val remaining = decodeFileList(storage.getString(FAVORITE_FILES_KEY))
            .filterNot { it.uriString == uriString }
        storage.putString(FAVORITE_FILES_KEY, encodeFileList(remaining))
        return loadFavorites()
    }

    fun toggleFavorite(file: FileItem): Boolean {
        return if (isFavorite(file.uriString)) {
            removeFavorite(file.uriString)
            false
        } else {
            addFavorite(file)
            true
        }
    }

    private fun updateFavoriteMetadata(updatedFiles: List<FileItem>) {
        val existing = decodeFileList(storage.getString(FAVORITE_FILES_KEY))
        if (existing.isEmpty()) return
        val byUri = updatedFiles.associateBy { it.uriString }
        var changed = false
        val refreshed = existing.map { fav ->
            val fresh = byUri[fav.uriString]
            if (fresh != null) {
                changed = true
                fresh.copy(isFavorite = true)
            } else {
                fav
            }
        }
        if (changed) {
            storage.putString(FAVORITE_FILES_KEY, encodeFileList(refreshed))
        }
    }

    private fun encodeFileList(files: List<FileItem>): String {
        return files.joinToString(prefix = "[", postfix = "]", separator = ",") { file ->
            buildString {
                append('{')
                append("\"uri\":\"").append(escapeJson(file.uriString)).append("\",")
                append("\"name\":\"").append(escapeJson(file.name)).append("\",")
                append("\"size\":").append(file.sizeBytes).append(',')
                append("\"modified\":").append(file.lastModified).append(',')
                append("\"opened\":").append(file.lastOpened)
                if (!file.mimeType.isNullOrBlank()) {
                    append(",\"mime\":\"").append(escapeJson(file.mimeType)).append('"')
                }
                append('}')
            }
        }
    }

    private fun decodeFileList(encoded: String?): List<FileItem> {
        val trimmed = encoded?.trim().orEmpty()
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) return emptyList()
        val items = mutableListOf<FileItem>()
        var index = 1
        while (index < trimmed.length - 1) {
            while (index < trimmed.length - 1 && (trimmed[index].isWhitespace() || trimmed[index] == ',')) {
                index++
            }
            if (index >= trimmed.length - 1) break
            if (trimmed[index] != '{') return emptyList()
            val objEnd = findObjectEnd(trimmed, index) ?: return emptyList()
            val fields = parseFlatObject(trimmed.substring(index + 1, objEnd))
            val uri = fields["uri"].orEmpty()
            val name = fields["name"].orEmpty()
            if (uri.isNotBlank() && name.isNotBlank()) {
                val mimeType = fields["mime"]?.takeIf { it.isNotBlank() }
                items.add(
                    FileItem(
                        id = uri,
                        name = name,
                        uriString = uri,
                        fileType = FileType.resolve(name, mimeType),
                        sizeBytes = fields["size"]?.toLongOrNull() ?: -1L,
                        lastModified = fields["modified"]?.toLongOrNull() ?: 0L,
                        lastOpened = fields["opened"]?.toLongOrNull() ?: 0L,
                        mimeType = mimeType
                    )
                )
            }
            index = objEnd + 1
        }
        return items
    }

    private fun findObjectEnd(source: String, start: Int): Int? {
        var inString = false
        var escaped = false
        for (i in start + 1 until source.length) {
            val ch = source[i]
            if (inString) {
                if (escaped) escaped = false
                else if (ch == '\\') escaped = true
                else if (ch == '"') inString = false
            } else {
                when (ch) {
                    '"' -> inString = true
                    '}' -> return i
                }
            }
        }
        return null
    }

    private fun parseFlatObject(body: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var i = 0
        while (i < body.length) {
            while (i < body.length && (body[i].isWhitespace() || body[i] == ',')) i++
            if (i >= body.length || body[i] != '"') break
            val (key, afterKey) = readJsonString(body, i) ?: break
            i = afterKey
            while (i < body.length && body[i].isWhitespace()) i++
            if (i >= body.length || body[i] != ':') break
            i++
            while (i < body.length && body[i].isWhitespace()) i++
            if (i >= body.length) break
            if (body[i] == '"') {
                val (value, afterVal) = readJsonString(body, i) ?: break
                result[key] = value
                i = afterVal
            } else {
                val startNum = i
                while (i < body.length && body[i] != ',' && !body[i].isWhitespace()) i++
                result[key] = body.substring(startNum, i)
            }
        }
        return result
    }

    private fun readJsonString(source: String, startQuote: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = startQuote + 1
        while (i < source.length) {
            val ch = source[i]
            if (ch == '"') return sb.toString() to (i + 1)
            if (ch == '\\' && i + 1 < source.length) {
                when (val next = source[i + 1]) {
                    '"', '\\', '/' -> sb.append(next)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> if (i + 5 < source.length) {
                        val code = source.substring(i + 2, i + 6).toIntOrNull(16)
                        if (code != null) {
                            sb.append(code.toChar())
                            i += 4
                        }
                    }
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return null
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length)
        value.forEach { ch ->
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    companion object {
        const val RECENT_FILES_KEY = "recent_files"
        const val FAVORITE_FILES_KEY = "favorite_files"
        const val DEFAULT_MAX_RECENT_FILES = 50
    }
}
