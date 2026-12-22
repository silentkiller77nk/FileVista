package com.filevista.app.data.model

import com.filevista.app.data.editor.EditorSaveValidation
import com.filevista.app.data.editor.EditorTextState
import com.filevista.app.data.editor.TextEditorValidation
import com.filevista.app.data.preview.FilePreviewRouter
import com.filevista.app.data.preview.PreviewKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class TypeRegistryConsistencyTest {

    @Test
    fun fileTypeIsSingleSourceOfTruthAcrossRouterEditorAndPickerMimes() {
        val supportedMimes = FileType.supportedMimeTypes().toSet()

        FileType.entries.filter { it != FileType.UNKNOWN }.forEach { type ->
            assertNotEquals("${type.name} must not map to UNSUPPORTED", PreviewKind.UNSUPPORTED, type.previewKind)
            assertTrue("${type.name} primary mime must be in supportedMimeTypes()", type.mimeType in supportedMimes)
            type.aliasMimeTypes.forEach { aliasMime ->
                assertTrue("${type.name} alias mime $aliasMime must be in supportedMimeTypes()", aliasMime in supportedMimes)
            }

            type.allExtensions.forEach { ext ->
                val sampleName = "sample.$ext"
                assertEquals(type, FileType.fromFileName(sampleName))
                assertEquals(type.previewKind, FilePreviewRouter.route(sampleName))
                assertEquals(type.canEdit, FileType.isEditable(sampleName))

                val expectedValidation = if (type.canEdit) {
                    EditorSaveValidation.VALID
                } else {
                    EditorSaveValidation.UNSUPPORTED_TYPE
                }
                assertEquals(
                    "Validation mismatch for $sampleName",
                    expectedValidation,
                    TextEditorValidation.validate(sampleName, "hello")
                )
                assertEquals(
                    "SaveAs validation mismatch for $sampleName",
                    expectedValidation,
                    TextEditorValidation.validateSaveAsName(sampleName)
                )
            }
        }
    }

    @Test
    fun legacyUnsupportedOfficeFormatsAreExcludedFromRegistryAndPicker() {
        val names = FileType.entries.map { it.name }.toSet()
        assertFalse("DOC" in names)
        assertFalse("RTF" in names)
        assertFalse("XLS" in names)

        val supportedExts = FileType.supportedExtensions()
        assertFalse("doc" in supportedExts)
        assertFalse("rtf" in supportedExts)
        assertFalse("xls" in supportedExts)
        assertFalse("zip" in supportedExts)

        val supportedMimes = FileType.supportedMimeTypes().toSet()
        assertFalse("application/msword" in supportedMimes)
        assertFalse("application/rtf" in supportedMimes)
        assertFalse("application/vnd.ms-excel" in supportedMimes)
        assertFalse("video/mp2t" in supportedMimes)
        assertTrue(supportedMimes.none { it.startsWith("video/") || it.startsWith("audio/") })

        listOf("legacy.doc", "notes.rtf", "sheet.xls", "archive.zip").forEach { name ->
            assertEquals(FileType.UNKNOWN, FileType.fromFileName(name))
            assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route(name))
            assertEquals(EditorSaveValidation.UNSUPPORTED_TYPE, TextEditorValidation.validate(name, "x"))
        }
    }

    @Test
    fun editableExtensionsIncludeAllRoadmapTextDataAndCodeTypesAndExcludeBinaries() {
        val expectedEditable = setOf(
            "txt", "text", "md", "markdown",
            "csv", "json", "xml", "yaml", "yml", "html", "htm",
            "css", "log", "sql", "kt", "java",
            "py", "pyw", "js", "ts", "cpp", "c", "h", "hpp", "cs"
        )
        assertEquals(expectedEditable, FileType.editableExtensions())

        val expectedReadOnly = setOf(
            "pdf", "docx", "xlsx", "pptx",
            "png", "jpg", "jpeg", "webp", "gif", "bmp", "svg"
        )
        expectedReadOnly.forEach { ext ->
            assertFalse(".$ext must be read-only", FileType.isEditable("sample.$ext"))
            assertEquals(EditorSaveValidation.UNSUPPORTED_TYPE, TextEditorValidation.validate("sample.$ext", "x"))
        }
    }

    @Test
    fun utf8ByteLengthMatchesActualUtf8EncodingAcrossAsciiTamilAndSurrogates() {
        val samples = listOf(
            "",
            "ascii 123\r\n",
            "தமிழ் ஒரு செம்மொழி",
            "Emoji 🙂🚀📄 flags 🇮🇳",
            "\uFEFFMixed தமிழ் + Emoji 😀 + CRLF\r\n"
        )
        samples.forEach { text ->
            val expectedBytes = text.toByteArray(StandardCharsets.UTF_8).size
            assertEquals(expectedBytes, TextEditorValidation.utf8ByteLength(text))
            assertEquals(expectedBytes, EditorTextState(text).utf8ByteCount)
        }
    }

    @Test
    fun validateWithMimeFallbackAllowsExtensionlessTextDocuments() {
        assertEquals(
            EditorSaveValidation.VALID,
            TextEditorValidation.validate("Untitled", "hello", mimeType = "text/plain")
        )
        assertEquals(
            EditorSaveValidation.UNSUPPORTED_TYPE,
            TextEditorValidation.validate("Untitled", "hello", mimeType = "application/pdf")
        )
    }
}
