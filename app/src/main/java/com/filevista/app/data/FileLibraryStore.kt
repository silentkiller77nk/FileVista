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
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxFavoriteFiles: Int = DEFAULT_MAX_FAVORITE_FILES
) {
    private val lock = Any()
    private var cachedRecentRaw: String? = null
    private var cachedRecentList: List<FileItem>? = null
    private var cachedFavoritesRaw: String? = null
    private var cachedFavoritesList: List<FileItem>? = null

    fun loadRecentFiles(): List<FileItem> = synchronized(lock) {
        val favoriteUris = readFavoritesLocked().map { it.uriString }.toSet()
        return readRecentsLocked().map { item ->
            val resolvedType = if (item.fileType == FileType.UNKNOWN) {
                FileType.resolve(item.name, item.mimeType)
            } else {
                item.fileType
            }
            item.copy(
                fileType = resolvedType,
                isFavorite = item.uriString in favoriteUris
            )
        }
    }

    fun recordOpenedFiles(files: List<FileItem>): List<FileItem> = synchronized(lock) {
        if (files.isEmpty()) return@synchronized loadRecentFiles()
        val now = clock()
        val favoriteUris = readFavoritesLocked().map { it.uriString }.toSet()
        val stamped = files.map { file ->
            file.copy(lastOpened = if (file.lastOpened > 0L) file.lastOpened else now)
        }
        val merged = LinkedHashMap<String, FileItem>()
        (stamped + readRecentsLocked()).forEach { file ->
            merged.putIfAbsent(file.uriString, file)
        }
        val trimmed = trimNonFavoriteRecentsLocked(merged.values.toList(), favoriteUris)
        writeRecentsLocked(trimmed)
        updateFavoriteMetadataLocked(stamped)
        return@synchronized loadRecentFiles()
    }

    fun recordOpenedFile(file: FileItem): List<FileItem> = synchronized(lock) {
        val updated = file.copy(lastOpened = clock())
        return@synchronized recordOpenedFiles(listOf(updated))
    }

    fun removeRecentFile(uriString: String): List<FileItem> = synchronized(lock) {
        val remaining = readRecentsLocked()
            .filterNot { it.uriString == uriString }
        writeRecentsLocked(remaining)
        return@synchronized loadRecentFiles()
    }

    fun clearRecentFiles(): List<FileItem> = synchronized(lock) {
        storage.putString(RECENT_FILES_KEY, null)
        cachedRecentRaw = null
        cachedRecentList = emptyList()
        return@synchronized emptyList()
    }

    fun loadFavorites(): List<FileItem> = synchronized(lock) {
        return readFavoritesLocked().map { item ->
            val resolvedType = if (item.fileType == FileType.UNKNOWN) {
                FileType.resolve(item.name, item.mimeType)
            } else {
                item.fileType
            }
            item.copy(fileType = resolvedType, isFavorite = true)
        }
    }

    fun isFavorite(uriString: String): Boolean = synchronized(lock) {
        return readFavoritesLocked().any { it.uriString == uriString }
    }

    fun addFavorite(file: FileItem): List<FileItem> = synchronized(lock) {
        val existing = readFavoritesLocked()
        val merged = LinkedHashMap<String, FileItem>()
        val target = file.copy(isFavorite = true)
        merged[target.uriString] = target
        existing.forEach { merged.putIfAbsent(it.uriString, it.copy(isFavorite = true)) }
        val trimmed = merged.values.take(maxFavoriteFiles.coerceAtLeast(0))
        writeFavoritesLocked(trimmed)
        return@synchronized loadFavorites()
    }

    fun removeFavorite(uriString: String): List<FileItem> = synchronized(lock) {
        val remaining = readFavoritesLocked()
            .filterNot { it.uriString == uriString }
        writeFavoritesLocked(remaining)
        return@synchronized loadFavorites()
    }

    fun toggleFavorite(file: FileItem): Boolean = synchronized(lock) {
        return@synchronized if (isFavorite(file.uriString)) {
            removeFavorite(file.uriString)
            false
        } else {
            addFavorite(file)
            true
        }
    }

    fun clearFavorites(): List<FileItem> = synchronized(lock) {
        storage.putString(FAVORITE_FILES_KEY, null)
        cachedFavoritesRaw = null
        cachedFavoritesList = emptyList()
        return@synchronized emptyList()
    }

    fun clearAll() = synchronized(lock) {
        storage.putString(RECENT_FILES_KEY, null)
        storage.putString(FAVORITE_FILES_KEY, null)
        cachedRecentRaw = null
        cachedRecentList = emptyList()
        cachedFavoritesRaw = null
        cachedFavoritesList = emptyList()
    }

    private fun trimNonFavoriteRecentsLocked(
        recents: List<FileItem>,
        favoriteUris: Set<String>
    ): List<FileItem> {
        val recentCap = maxRecentFiles.coerceAtLeast(0)
        var nonFavoriteCount = 0
        val kept = ArrayList<FileItem>(minOf(recents.size, recentCap))
        for (item in recents) {
            if (kept.size >= recentCap) break
            if (item.uriString !in favoriteUris) {
                if (nonFavoriteCount >= MAX_PERSISTED_URIS) continue
                nonFavoriteCount++
            }
            kept.add(item)
        }
        return kept
    }

    private fun readRecentsLocked(): List<FileItem> {
        val raw = storage.getString(RECENT_FILES_KEY)
        if (cachedRecentList != null && raw == cachedRecentRaw) {
            return cachedRecentList!!
        }
        val decoded = decodeFileList(raw)
        cachedRecentRaw = raw
        cachedRecentList = decoded
        return decoded
    }

    private fun readFavoritesLocked(): List<FileItem> {
        val raw = storage.getString(FAVORITE_FILES_KEY)
        if (cachedFavoritesList != null && raw == cachedFavoritesRaw) {
            return cachedFavoritesList!!
        }
        val decoded = decodeFileList(raw)
        cachedFavoritesRaw = raw
        cachedFavoritesList = decoded
        return decoded
    }

    private fun writeRecentsLocked(files: List<FileItem>) {
        val encoded = encodeFileList(files)
        storage.putString(RECENT_FILES_KEY, encoded)
        cachedRecentRaw = encoded
        cachedRecentList = files
    }

    private fun writeFavoritesLocked(files: List<FileItem>) {
        val encoded = encodeFileList(files)
        storage.putString(FAVORITE_FILES_KEY, encoded)
        cachedFavoritesRaw = encoded
        cachedFavoritesList = files
    }

    private fun updateFavoriteMetadataLocked(updatedFiles: List<FileItem>) {
        val existing = readFavoritesLocked()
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
            writeFavoritesLocked(refreshed)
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
        if (!trimmed.startsWith("[")) return emptyList()
        val items = mutableListOf<FileItem>()
        var index = 1
        while (index < trimmed.length) {
            while (index < trimmed.length && (trimmed[index].isWhitespace() || trimmed[index] == ',')) {
                index++
            }
            if (index >= trimmed.length || trimmed[index] == ']') break
            if (trimmed[index] == '{') {
                val objEnd = findBalancedEnd(trimmed, index, '{', '}') ?: break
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
            } else {
                index = skipCorruptElement(trimmed, index) ?: break
            }
        }
        return items
    }

    private fun skipCorruptElement(source: String, start: Int): Int? {
        return when (source[start]) {
            '"' -> readJsonString(source, start)?.second
            '[' -> findBalancedEnd(source, start, '[', ']')?.plus(1)
            else -> {
                var i = start
                while (i < source.length && source[i] != ',' && source[i] != ']') {
                    if (source[i] == '{') {
                        val end = findBalancedEnd(source, i, '{', '}') ?: return null
                        i = end + 1
                    } else if (source[i] == '[') {
                        val end = findBalancedEnd(source, i, '[', ']') ?: return null
                        i = end + 1
                    } else if (source[i] == '"') {
                        i = readJsonString(source, i)?.second ?: return null
                    } else {
                        i++
                    }
                }
                i
            }
        }
    }

    private fun findBalancedEnd(
        source: String,
        start: Int,
        openChar: Char,
        closeChar: Char
    ): Int? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until source.length) {
            val ch = source[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    openChar -> {
                        depth++
                        if (depth > MAX_JSON_DEPTH) return null
                    }
                    closeChar -> {
                        depth--
                        if (depth < 0) return null
                        if (depth == 0) return i
                    }
                    '{', '[' -> {
                        depth++
                        if (depth > MAX_JSON_DEPTH) return null
                    }
                    '}', ']' -> {
                        depth--
                        if (depth < 0) return null
                    }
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
            when (body[i]) {
                '"' -> {
                    val (value, afterVal) = readJsonString(body, i) ?: break
                    result[key] = value
                    i = afterVal
                }
                '{' -> {
                    val nestedEnd = findBalancedEnd(body, i, '{', '}') ?: break
                    i = nestedEnd + 1
                }
                '[' -> {
                    val nestedEnd = findBalancedEnd(body, i, '[', ']') ?: break
                    i = nestedEnd + 1
                }
                else -> {
                    val startNum = i
                    while (i < body.length && body[i] != ',' && !body[i].isWhitespace()) i++
                    result[key] = body.substring(startNum, i)
                }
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
            if (ch == '\\') {
                if (i + 1 >= source.length) return null
                when (val next = source[i + 1]) {
                    '"', '\\', '/' -> {
                        sb.append(next)
                        i += 2
                    }
                    'b' -> {
                        sb.append('\b')
                        i += 2
                    }
                    'f' -> {
                        sb.append('\u000C')
                        i += 2
                    }
                    'n' -> {
                        sb.append('\n')
                        i += 2
                    }
                    'r' -> {
                        sb.append('\r')
                        i += 2
                    }
                    't' -> {
                        sb.append('\t')
                        i += 2
                    }
                    'u' -> {
                        if (i + 5 < source.length) {
                            val code = source.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                            } else {
                                sb.append("\\u")
                                i += 2
                            }
                        } else {
                            return null
                        }
                    }
                    else -> {
                        sb.append(next)
                        i += 2
                    }
                }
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
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    companion object {
        const val RECENT_FILES_KEY = "recent_files"
        const val FAVORITE_FILES_KEY = "favorite_files"
        const val DEFAULT_MAX_RECENT_FILES = 50
        const val DEFAULT_MAX_FAVORITE_FILES = 100
        const val MAX_PERSISTED_URIS = 100
        private const val MAX_JSON_DEPTH = 64
    }
}
