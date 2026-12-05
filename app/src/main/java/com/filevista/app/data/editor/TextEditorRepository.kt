package com.filevista.app.data.editor

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import com.filevista.app.data.preview.BoundedInputReader
import java.io.IOException
import java.io.OutputStreamWriter

interface TextEditorStorage {
    fun load(uriString: String, fileName: String): String
    fun save(uriString: String, fileName: String, text: String)
    fun saveAs(uriString: String, suggestedName: String, text: String): String
}

class TextEditorRepository(
    private val contentResolver: ContentResolver
) : TextEditorStorage {
    override fun load(uriString: String, fileName: String): String {
        requireEditable(fileName)
        val input = contentResolver.openInputStream(Uri.parse(uriString))
            ?: throw IOException("Unable to open this text document.")
        val bounded = input.use { BoundedInputReader.read(it, TextEditorValidation.MAX_EDITABLE_BYTES) }
        if (bounded.truncated) {
            throw IOException("This file is larger than the 512 KB editor limit.")
        }
        return try {
            TextEditorCodec.decodeUtf8(bounded.bytes)
        } catch (error: java.nio.charset.CharacterCodingException) {
            throw IOException("This file is not valid UTF-8 and cannot be safely edited.", error)
        }
    }

    override fun save(uriString: String, fileName: String, text: String) {
        validate(fileName, text)
        val output = contentResolver.openOutputStream(Uri.parse(uriString), "wt")
            ?: throw IOException("The document provider did not open the file for writing.")
        OutputStreamWriter(output, java.nio.charset.StandardCharsets.UTF_8).use { writer ->
            writer.write(text)
            writer.flush()
        }
    }

    override fun saveAs(uriString: String, suggestedName: String, text: String): String {
        val uri = Uri.parse(uriString)
        val documentName = queryDisplayName(uri) ?: suggestedName
        if (TextEditorValidation.validateSaveAsName(documentName) != EditorSaveValidation.VALID) {
            throw IOException("Choose a destination ending in .txt or .md.")
        }
        save(uriString, documentName, text)
        persistReadWritePermission(uri)
        return documentName
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor: Cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) {
                    cursor.getString(column)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    private fun persistReadWritePermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // The provider may grant access only for the current editor session.
            } catch (_: UnsupportedOperationException) {
                // Persisted grants are optional for SAF providers.
            } catch (_: IllegalArgumentException) {
                // Some providers do not expose persistable grants for created documents.
            }
        } catch (_: UnsupportedOperationException) {
            // Persisted grants are optional for SAF providers.
        } catch (_: IllegalArgumentException) {
            // Some providers do not expose persistable grants for created documents.
        }
    }

    private fun requireEditable(fileName: String) {
        if (TextEditorValidation.validate(fileName, "") == EditorSaveValidation.UNSUPPORTED_TYPE) {
            throw IOException("Only TXT and Markdown files can be edited.")
        }
    }

    private fun validate(fileName: String, text: String) {
        when (TextEditorValidation.validate(fileName, text)) {
            EditorSaveValidation.VALID -> Unit
            EditorSaveValidation.TOO_LARGE ->
                throw IOException("Text exceeds the 512 KB editor limit.")
            EditorSaveValidation.UNSUPPORTED_TYPE ->
                throw IOException("Only TXT and Markdown files can be edited.")
        }
    }
}
