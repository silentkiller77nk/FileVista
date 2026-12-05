package com.filevista.app.data.editor

import com.filevista.app.data.preview.FilePreviewRouter
import java.nio.charset.StandardCharsets

data class EditorTextState(
    val originalText: String,
    val text: String = originalText,
    val saveError: String? = null
) {
    val isDirty: Boolean
        get() = text != originalText

    val characterCount: Int
        get() = text.codePointCount(0, text.length)

    val lineCount: Int
        get() = if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith('\n')) 0 else 1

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
    const val MAX_EDITABLE_BYTES = 512 * 1024

    fun validate(fileName: String, text: String): EditorSaveValidation {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (extension != "txt" && extension != "md") {
            return EditorSaveValidation.UNSUPPORTED_TYPE
        }
        return if (text.toByteArray(StandardCharsets.UTF_8).size > MAX_EDITABLE_BYTES) {
            EditorSaveValidation.TOO_LARGE
        } else {
            EditorSaveValidation.VALID
        }
    }

    fun validateSaveAsName(fileName: String): EditorSaveValidation {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return if (extension == "txt" || extension == "md") {
            EditorSaveValidation.VALID
        } else {
            EditorSaveValidation.UNSUPPORTED_TYPE
        }
    }
}
