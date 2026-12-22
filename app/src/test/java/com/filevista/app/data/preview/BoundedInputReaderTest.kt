package com.filevista.app.data.preview

import java.io.ByteArrayInputStream
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedInputReaderTest {
    @Test
    fun truncatesLargeInputAtTheConfiguredLimit() {
        val result = BoundedInputReader.read(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5)), 3)

        assertArrayEquals(byteArrayOf(1, 2, 3), result.bytes)
        assertTrue(result.truncated)
    }

    @Test
    fun preservesShortAndEmptyInputsWithoutMarkingThemTruncated() {
        val short = BoundedInputReader.read(ByteArrayInputStream(byteArrayOf(1, 2)), 3)
        val empty = BoundedInputReader.read(ByteArrayInputStream(byteArrayOf()), 3)

        assertArrayEquals(byteArrayOf(1, 2), short.bytes)
        assertFalse(short.truncated)
        assertArrayEquals(byteArrayOf(), empty.bytes)
        assertFalse(empty.truncated)
    }

    @Test
    fun acceptsExactlyFiveHundredTwelveKibWithoutTruncation() {
        val limit = 512 * 1024
        val input = ByteArray(limit) { index -> (index % 251).toByte() }

        val result = BoundedInputReader.read(ByteArrayInputStream(input), limit)

        assertEquals(limit, result.bytes.size)
        assertArrayEquals(input, result.bytes)
        assertFalse(result.truncated)
    }

    @Test
    fun truncatesAtExactlyFiveHundredTwelveKibWhenOneExtraByteExists() {
        val limit = 512 * 1024
        val input = ByteArray(limit + 1) { index -> ((index + 7) % 251).toByte() }

        val result = BoundedInputReader.read(ByteArrayInputStream(input), limit)

        assertEquals(limit, result.bytes.size)
        assertArrayEquals(input.copyOf(limit), result.bytes)
        assertTrue(result.truncated)
    }

    @Test
    fun handlesInputStreamsThatReturnZeroBytesBeforeData() {
        val stream = object : InputStream() {
            private var returnedZero = false
            private val data = ByteArrayInputStream("abc".toByteArray())

            override fun read(): Int = data.read()

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (!returnedZero) {
                    returnedZero = true
                    return 0
                }
                return data.read(buffer, offset, length)
            }
        }

        val result = BoundedInputReader.read(stream, 3)

        assertArrayEquals("abc".toByteArray(), result.bytes)
        assertFalse(result.truncated)
    }
}
