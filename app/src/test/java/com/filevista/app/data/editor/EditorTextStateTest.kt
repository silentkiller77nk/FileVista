package com.filevista.app.data.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTextStateTest {
    @Test
    fun tracksDirtyStateAndMarksOnlySuccessfulSavesAsClean() {
        val original = EditorTextState(originalText = "before")
        val changed = original.edit("after")
        val failed = changed.saveFailed("Provider is read-only")

        assertFalse(original.isDirty)
        assertTrue(changed.isDirty)
        assertEquals("after", failed.text)
        assertTrue(failed.isDirty)
        assertEquals("Provider is read-only", failed.saveError)
        assertFalse(changed.markSaved().isDirty)
    }

    @Test
    fun countsUnicodeCharactersAndPreservesLineBreaks() {
        val text = "தமிழ்🙂\r\nsecond\n"
        val state = EditorTextState(originalText = text)

        assertEquals(text.codePointCount(0, text.length), state.characterCount)
        assertEquals(2, state.lineCount)
        assertEquals(text, state.text)
    }

    @Test
    fun validatesEmptyAndOversizedContentAndRejectsOtherFileTypes() {
        assertEquals(
            EditorSaveValidation.VALID,
            TextEditorValidation.validate("empty.txt", "")
        )
        assertEquals(
            EditorSaveValidation.VALID,
            TextEditorValidation.validate("small.md", "தமிழ்")
        )
        assertEquals(
            EditorSaveValidation.TOO_LARGE,
            TextEditorValidation.validate(
                "large.txt",
                "x".repeat(TextEditorValidation.MAX_EDITABLE_BYTES + 1)
            )
        )
        assertEquals(
            EditorSaveValidation.UNSUPPORTED_TYPE,
            TextEditorValidation.validate("report.pdf", "not editable")
        )
        assertEquals(
            EditorSaveValidation.UNSUPPORTED_TYPE,
            TextEditorValidation.validate("notes.markdown", "read only")
        )
        assertEquals(
            EditorSaveValidation.UNSUPPORTED_TYPE,
            TextEditorValidation.validate("notes.text", "read only")
        )
        assertEquals(
            EditorSaveValidation.UNSUPPORTED_TYPE,
            TextEditorValidation.validateSaveAsName("copy.pdf")
        )
        assertEquals(
            EditorSaveValidation.VALID,
            TextEditorValidation.validateSaveAsName("copy.MD")
        )
        assertEquals(
            EditorSaveValidation.VALID,
            TextEditorValidation.validateSaveAsName("notes.txt")
        )
    }
}
