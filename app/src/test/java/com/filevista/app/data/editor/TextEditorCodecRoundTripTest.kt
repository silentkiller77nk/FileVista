package com.filevista.app.data.editor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.charset.CharacterCodingException
import java.nio.charset.StandardCharsets

class TextEditorCodecRoundTripTest {

    @Test
    fun roundTripsUtf8BomCrlfTamilAndEmojiSurrogatePairs() {
        val original = "\uFEFFLine 1\r\nதமிழ் ஒரு செம்மொழி\r\nEmoji 🙂🚀📄 🇮🇳\nEnd"
        val encoded = TextEditorCodec.encodeUtf8(original)
        assertArrayEquals(original.toByteArray(StandardCharsets.UTF_8), encoded)

        val decoded = TextEditorCodec.decodeUtf8(encoded)
        assertEquals(original, decoded)
        assertTrueStartsWithBom(decoded)
    }

    @Test
    fun roundTripsEmptyStringAndPureCrlf() {
        assertArrayEquals(byteArrayOf(), TextEditorCodec.encodeUtf8(""))
        assertEquals("", TextEditorCodec.decodeUtf8(byteArrayOf()))

        val crlfOnly = "\r\n\r\n"
        assertEquals(crlfOnly, TextEditorCodec.decodeUtf8(TextEditorCodec.encodeUtf8(crlfOnly)))
    }

    @Test
    fun rejectsUnpairedSurrogatesOnEncodeAndInvalidBytesOnDecode() {
        val unpairedHigh = "bad\uD83Dtext"
        val unpairedLow = "bad\uDE00text"

        assertThrows(CharacterCodingException::class.java) {
            TextEditorCodec.encodeUtf8(unpairedHigh)
        }
        assertThrows(CharacterCodingException::class.java) {
            TextEditorCodec.encodeUtf8(unpairedLow)
        }
        assertThrows(CharacterCodingException::class.java) {
            TextEditorCodec.decodeUtf8(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x80.toByte()))
        }
    }

    private fun assertTrueStartsWithBom(value: String) {
        assertEquals('\uFEFF', value.first())
    }
}
