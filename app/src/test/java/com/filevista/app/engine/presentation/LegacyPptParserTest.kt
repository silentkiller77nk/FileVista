package com.filevista.app.engine.presentation

import com.filevista.app.core.io.Ole2CompoundReaderTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class LegacyPptParserTest {

    @Test
    fun parsesSlideContainersTextAtomsAndSpeakerNotes() {
        val slide1 = container(
            0x03EE,
            atom(0x0FA0, "Title வணக்கம்".toByteArray(StandardCharsets.UTF_16LE)) +
                atom(0x0FA8, "Point \u0093A\u0094\rPoint B".toByteArray(StandardCharsets.ISO_8859_1))
        )
        val slide2 = container(
            0x03EE,
            atom(0x0FA8, "Second Slide".toByteArray(StandardCharsets.ISO_8859_1))
        )
        val note1 = container(
            0x03F0,
            atom(0x03F1, int32LE(256)) +
                atom(0x0FA8, "Speaker note for slide 1".toByteArray(StandardCharsets.ISO_8859_1))
        )
        val docContainer = container(0x03E8, slide1 + slide2 + note1)
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("PowerPoint Document" to padRegular(docContainer))
        )

        val result = LegacyPptParser.parse(ByteArrayInputStream(ole2))
        assertFalse(result.truncated)
        assertEquals(2, result.slides.size)

        assertEquals(1, result.slides[0].slideNumber)
        assertEquals("Title வணக்கம்", result.slides[0].groups[0].text)
        assertTrue(result.slides[0].groups[0].isTitle)
        assertEquals("Point “A”\nPoint B", result.slides[0].groups[1].text)
        assertEquals("Speaker note for slide 1", result.slides[0].notes)

        assertEquals(2, result.slides[1].slideNumber)
        assertEquals("Second Slide", result.slides[1].groups[0].text)
    }

    @Test
    fun matchesNotesBySlideIdRefWhenSlideListWithTextIsPresent() {
        val slideListWithText = container(
            0x0FF0,
            atom(0x03F3, ByteArray(12) + int32LE(101)) +
                atom(0x03F3, ByteArray(12) + int32LE(202))
        )
        val slide1 = container(0x03EE, atom(0x0FA8, "Slide One".toByteArray(StandardCharsets.ISO_8859_1)))
        val slide2 = container(0x03EE, atom(0x0FA8, "Slide Two".toByteArray(StandardCharsets.ISO_8859_1)))
        val noteForSlide2 = container(
            0x03F0,
            atom(0x03F1, int32LE(202)) +
                atom(0x0FA8, "Note attached to 202".toByteArray(StandardCharsets.ISO_8859_1))
        )
        val docBytes = container(0x03E8, slideListWithText + slide1 + slide2 + noteForSlide2)
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("PowerPoint Document" to padRegular(docBytes))
        )

        val result = LegacyPptParser.parse(ole2)
        assertEquals(2, result.slides.size)
        assertEquals(null, result.slides[0].notes)
        assertEquals("Note attached to 202", result.slides[1].notes)
    }

    @Test
    fun rejectsEncryptedCurrentUserAndEncryptedSummaryAndCryptRecord() {
        // 1. Encrypted Current User token 0xF3D1C4DF at offset 12
        val encryptedCurrentUser = ByteArray(4_200).also {
            System.arraycopy(int32LE(0xF3D1C4DF.toInt()), 0, it, 12, 4)
        }
        val ole1 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf(
                "Current User" to encryptedCurrentUser,
                "PowerPoint Document" to padRegular(atom(0x0FA8, "x".toByteArray()))
            )
        )
        assertPasswordProtected(ole1, "encrypted Current User")

        // 2. EncryptedSummary stream
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf(
                "EncryptedSummary" to ByteArray(4_200),
                "PowerPoint Document" to padRegular(atom(0x0FA8, "x".toByteArray()))
            )
        )
        assertPasswordProtected(ole2, "EncryptedSummary")

        // 3. 0x2F14 crypt session record inside PowerPoint Document
        val cryptDoc = container(0x03E8, atom(0x2F14, ByteArray(8)))
        val ole3 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("PowerPoint Document" to padRegular(cryptDoc))
        )
        assertPasswordProtected(ole3, "0x2F14 record")

        // 4. Agile-encrypted OOXML wrapper
        val ole4 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf(
                "EncryptionInfo" to ByteArray(4_200),
                "EncryptedPackage" to ByteArray(4_200)
            )
        )
        assertPasswordProtected(ole4, "Agile OOXML wrapper")
    }

    @Test
    fun rejectsMissingPowerPointDocumentStream() {
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("Other" to ByteArray(4_200))
        )
        try {
            LegacyPptParser.parse(ole2)
            fail("Expected IOException for missing PowerPoint Document stream")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    @Test
    fun handlesTruncatedRecordLengthWithoutCrashing() {
        val truncated = ByteArrayOutputStream().apply {
            write(uint16LE(0x0000)) // atom
            write(uint16LE(0x0FA8)) // TextBytesAtom
            write(int32LE(999_999)) // absurd truncated length
        }.toByteArray()
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("PowerPoint Document" to padRegular(truncated))
        )
        try {
            LegacyPptParser.parse(ole2)
            fail("Expected clean IOException for truncated PPT record")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("no readable slides"))
        }
    }

    @Test
    fun guardsAgainstExcessiveContainerNestingDepth() {
        var nested = atom(0x0FA8, "Too deep".toByteArray(StandardCharsets.ISO_8859_1))
        repeat(45) {
            nested = container(0x03E8, nested)
        }
        val ole2 = Ole2CompoundReaderTest.buildOle2V3(
            streams = listOf("PowerPoint Document" to padRegular(nested))
        )
        try {
            LegacyPptParser.parse(ole2)
            fail("Expected safe termination without StackOverflowError")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("no readable slides"))
        }
    }

    private fun assertPasswordProtected(bytes: ByteArray, label: String) {
        try {
            LegacyPptParser.parse(bytes)
            fail("Expected password-protected IOException for $label")
        } catch (expected: IOException) {
            assertEquals("This PPT file is password-protected.", expected.message)
        }
    }

    private fun padRegular(data: ByteArray): ByteArray =
        if (data.size >= 4_200) data else data.copyOf(4_200)

    private fun container(recType: Int, body: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write(uint16LE(0x000F)) // recVer = 0xF (container)
            write(uint16LE(recType))
            write(int32LE(body.size))
            write(body)
        }.toByteArray()

    private fun atom(recType: Int, body: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write(uint16LE(0x0000)) // recVer = 0 (atom)
            write(uint16LE(recType))
            write(int32LE(body.size))
            write(body)
        }.toByteArray()

    private fun uint16LE(value: Int): ByteArray =
        byteArrayOf((value and 0xFF).toByte(), ((value ushr 8) and 0xFF).toByte())

    private fun int32LE(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
}
