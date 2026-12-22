package com.filevista.app.data.editor

import com.filevista.app.data.model.FileType

data class EditorTextState(
    val originalText: String,
    val text: String = originalText,
    val saveError: String? = null
) {
    val isDirty: Boolean
        get() = text != originalText

    val characterCount: Int by lazy(LazyThreadSafetyMode.NONE) {
        text.codePointCount(0, text.length)
    }

    val lineCount: Int by lazy(LazyThreadSafetyMode.NONE) {
        if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith('\n')) 0 else 1
    }

    val utf8ByteCount: Int by lazy(LazyThreadSafetyMode.NONE) {
        TextEditorValidation.utf8ByteLength(text)
    }

    fun edit(value: String) = copy(text = value, saveError = null)

    fun markSaved() = copy(originalText = text, saveError = null)

    fun saveFailed(message: String) = copy(saveError = message)
}

enum class EditorSaveValidation {
    VALID,
    TOO_LARGE,
    UNSUPPORTED_TYPE
}

object TextEditorValidation {
    const val MAX_EDITABLE_BYTES = 2 * 1024 * 1024

    fun validate(fileName: String, text: String): EditorSaveValidation {
        return validate(fileName, text, mimeType = null)
    }

    fun validate(fileName: String, text: String, mimeType: String?): EditorSaveValidation {
        if (!FileType.isEditable(fileName, mimeType)) {
            return EditorSaveValidation.UNSUPPORTED_TYPE
        }
        return if (utf8ByteLength(text) > MAX_EDITABLE_BYTES) {
            EditorSaveValidation.TOO_LARGE
        } else {
            EditorSaveValidation.VALID
        }
    }

    fun validateSaveAsName(
        fileName: String,
        mimeType: String? = null
    ): EditorSaveValidation {
        return if (FileType.isEditable(fileName, mimeType)) {
            EditorSaveValidation.VALID
        } else {
            EditorSaveValidation.UNSUPPORTED_TYPE
        }
    }

    /**
     * Computes exact UTF-8 byte length without allocating a ByteArray.
     */
    fun utf8ByteLength(text: String): Int {
        var bytes = 0
        var i = 0
        val len = text.length
        while (i < len) {
            val ch = text[i]
            when {
                ch.code <= 0x7F -> bytes += 1
                ch.code <= 0x7FF -> bytes += 2
                Character.isHighSurrogate(ch) && i + 1 < len && Character.isLowSurrogate(text[i + 1]) -> {
                    bytes += 4
                    i++
                }
                else -> bytes += 3
            }
            i++
        }
        return bytes
    }
}
