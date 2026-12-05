package com.filevista.app.data.preview

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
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
}
