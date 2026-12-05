package com.filevista.app.data.editor

import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TextEditorCodecTest {
    @Test
    fun roundTripsTamilUnicodeAndLineEndings() {
        val source = "தமிழ் text\r\nsecond line\n"

        assertEquals(source, TextEditorCodec.decodeUtf8(source.toByteArray(StandardCharsets.UTF_8)))
    }

    @Test
    fun acceptsEmptyFilesAndRejectsMalformedUtf8() {
        assertEquals("", TextEditorCodec.decodeUtf8(byteArrayOf()))
        assertThrows(CharacterCodingException::class.java) {
            TextEditorCodec.decodeUtf8(byteArrayOf(0xC3.toByte(), 0x28))
        }
    }

    @Test
    fun preservesUtf8BomAndUnicodeContent() {
        val source = "\uFEFFதமிழ்\n"

        assertEquals(source, TextEditorCodec.decodeUtf8(source.toByteArray(StandardCharsets.UTF_8)))
    }
}
