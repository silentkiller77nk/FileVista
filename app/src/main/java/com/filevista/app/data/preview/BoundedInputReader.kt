package com.filevista.app.data.preview

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

object BoundedInputReader {
    data class Result(
        val bytes: ByteArray,
        val truncated: Boolean
    )

    @Throws(IOException::class)
    fun read(input: InputStream, maxBytes: Int): Result {
        require(maxBytes > 0) { "Maximum bytes must be positive." }
        val output = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var remaining = maxBytes
        while (remaining > 0) {
            val count = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (count < 0) break
            if (count == 0) {
                val singleByte = input.read()
                if (singleByte < 0) break
                output.write(singleByte)
                remaining--
            } else {
                output.write(buffer, 0, count)
                remaining -= count
            }
        }
        val truncated = remaining == 0 && input.read() >= 0
        return Result(output.toByteArray(), truncated)
    }
}
