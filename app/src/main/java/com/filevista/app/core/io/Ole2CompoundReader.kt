package com.filevista.app.core.io

import com.filevista.app.data.preview.BoundedInputReader
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin, cycle-safe OLE2 / MS-CFB (Compound Binary Format) container reader.
 * Shared across legacy Office parsers (DOC, XLS, PPT).
 */
class Ole2Container private constructor(
    private val data: ByteArray,
    private val sectorSize: Int,
    private val miniSectorSize: Int,
    private val miniStreamCutoff: Int,
    private val fat: IntArray,
    private val firstMiniFatSector: Int,
    private val numMiniFatSectors: Int,
    private val directoryEntries: List<DirectoryEntry>
) {
    private data class DirectoryEntry(
        val name: String,
        val objectType: Int,
        val startSector: Int,
        val streamSize: Long
    )

    private val miniFat: IntArray by lazy {
        if (firstMiniFatSector < 0 || numMiniFatSectors <= 0) {
            IntArray(0)
        } else {
            try {
                val miniFatBytes = readRegularChain(
                    data = data,
                    fat = fat,
                    sectorSize = sectorSize,
                    startSector = firstMiniFatSector,
                    expectedSize = null,
                    maxBytes = MAX_STREAM_BYTES,
                    zeroPadPartialFinal = false
                )
                IntArray(miniFatBytes.size / 4) { idx -> readInt32LE(miniFatBytes, idx * 4) }
            } catch (_: IOException) {
                IntArray(0)
            }
        }
    }

    private val miniStream: ByteArray by lazy {
        val rootEntry = directoryEntries.firstOrNull { it.objectType == OBJECT_TYPE_ROOT }
        if (
            rootEntry == null ||
            rootEntry.startSector < 0 ||
            rootEntry.streamSize <= 0L ||
            rootEntry.streamSize > MAX_STREAM_BYTES.toLong()
        ) {
            ByteArray(0)
        } else {
            try {
                // Bound safely by available chain bytes so a minor MiniStream length quirk never
                // blocks reading regular FAT streams such as "Workbook" or "PowerPoint Document".
                readRegularChain(
                    data = data,
                    fat = fat,
                    sectorSize = sectorSize,
                    startSector = rootEntry.startSector,
                    expectedSize = null,
                    maxBytes = rootEntry.streamSize.toInt().coerceAtMost(MAX_STREAM_BYTES),
                    zeroPadPartialFinal = false
                )
            } catch (_: IOException) {
                ByteArray(0)
            }
        }
    }

    private val streamsByLowerName: Map<String, DirectoryEntry> = buildMap {
        for (entry in directoryEntries) {
            if (entry.objectType == OBJECT_TYPE_STREAM && entry.name.isNotEmpty()) {
                putIfAbsent(entry.name.lowercase(), entry)
                val trimmed = entry.name.trim().lowercase()
                if (trimmed.isNotEmpty()) {
                    putIfAbsent(trimmed, entry)
                }
            }
        }
    }

    fun hasStream(name: String): Boolean {
        val key = name.lowercase()
        return key in streamsByLowerName || key.trim() in streamsByLowerName
    }

    fun listStreamNames(): List<String> = directoryEntries
        .asSequence()
        .filter { it.objectType == OBJECT_TYPE_STREAM && it.name.isNotEmpty() }
        .map { it.name }
        .toList()

    fun isEncryptedOoxmlPackage(): Boolean =
        hasStream("EncryptedPackage") && hasStream("EncryptionInfo")

    fun readStream(name: String, maxBytes: Int = MAX_STREAM_BYTES): ByteArray? {
        val lower = name.lowercase()
        val entry = streamsByLowerName[lower]
            ?: streamsByLowerName[lower.trim()]
            ?: return null
        if (entry.streamSize < 0L || entry.streamSize > maxBytes.toLong()) {
            throw IOException(CORRUPT_MESSAGE)
        }
        val size = entry.streamSize.toInt()
        if (size == 0 || entry.startSector == ENDOFCHAIN || entry.startSector == FREESECT) {
            return ByteArray(0)
        }
        return if (size < miniStreamCutoff && miniStream.isNotEmpty() && miniFat.isNotEmpty()) {
            readMiniChain(miniStream, miniFat, miniSectorSize, entry.startSector, size)
        } else {
            readRegularChain(data, fat, sectorSize, entry.startSector, size)
        }
    }

    companion object {
        const val MAX_CONTAINER_BYTES = 25 * 1024 * 1024
        const val MAX_STREAM_BYTES = 16 * 1024 * 1024
        const val MAX_DIRECTORY_ENTRIES = 4_096

        private const val CORRUPT_MESSAGE = "Invalid or corrupted Office binary file."
        private const val HEADER_SIZE = 512
        private const val DIR_ENTRY_SIZE = 128
        private const val HEADER_DIFAT_COUNT = 109
        private const val HEADER_DIFAT_OFFSET = 76

        private const val OBJECT_TYPE_STREAM = 2
        private const val OBJECT_TYPE_ROOT = 5

        private const val DIFSECT = -4    // 0xFFFFFFFC
        private const val FATSECT = -3    // 0xFFFFFFFD
        private const val ENDOFCHAIN = -2 // 0xFFFFFFFE
        private const val FREESECT = -1   // 0xFFFFFFFF

        private val OLE2_SIGNATURE = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
        )

        fun hasOle2Signature(bytes: ByteArray, length: Int = bytes.size): Boolean {
            if (length < OLE2_SIGNATURE.size || bytes.size < OLE2_SIGNATURE.size) return false
            for (i in OLE2_SIGNATURE.indices) {
                if (bytes[i] != OLE2_SIGNATURE[i]) return false
            }
            return true
        }

        fun open(
            input: InputStream,
            maxBytes: Int = MAX_CONTAINER_BYTES
        ): Ole2Container {
            val bounded = BoundedInputReader.read(input, maxBytes)
            if (bounded.truncated) {
                throw IOException("This Office binary file exceeds the safe size limit.")
            }
            return open(bounded.bytes)
        }

        fun open(bytes: ByteArray): Ole2Container {
            if (bytes.size < HEADER_SIZE || bytes.size > MAX_CONTAINER_BYTES) {
                throw IOException(CORRUPT_MESSAGE)
            }
            if (!hasOle2Signature(bytes)) {
                throw IOException(CORRUPT_MESSAGE)
            }

            val majorVersion = readUInt16LE(bytes, 26)
            val sectorShift = readUInt16LE(bytes, 30)
            val miniSectorShift = readUInt16LE(bytes, 32)
            val sectorSize = when {
                sectorShift == 9 && (majorVersion == 3 || majorVersion == 0) -> 512
                sectorShift == 12 && majorVersion >= 4 -> 4096
                sectorShift == 9 -> 512
                sectorShift == 12 -> 4096
                else -> throw IOException(CORRUPT_MESSAGE)
            }
            val miniSectorSize = if (miniSectorShift == 6) 64 else throw IOException(CORRUPT_MESSAGE)
            val bodyBytes = bytes.size.toLong() - sectorSize.toLong()
            val numSectors = if (bodyBytes > 0L) {
                // Include a partial final sector (common in real-world .xls/.ppt files).
                ((bodyBytes + sectorSize.toLong() - 1L) / sectorSize.toLong()).toInt()
            } else {
                0
            }
            if (numSectors <= 0) {
                throw IOException(CORRUPT_MESSAGE)
            }

            val numFatSectors = readInt32LE(bytes, 44)
            val firstDirSector = readInt32LE(bytes, 48)
            val miniStreamCutoff = readInt32LE(bytes, 56).let { if (it <= 0) 4096 else it }
            val firstMiniFatSector = readInt32LE(bytes, 60)
            val numMiniFatSectors = readInt32LE(bytes, 64)
            val firstDifatSector = readInt32LE(bytes, 68)
            val numDifatSectors = readInt32LE(bytes, 72)

            if (numFatSectors <= 0 || numFatSectors > numSectors || numDifatSectors < 0) {
                throw IOException(CORRUPT_MESSAGE)
            }

            val fatSectorIds = collectDifatSectors(
                data = bytes,
                sectorSize = sectorSize,
                numSectors = numSectors,
                numFatSectors = numFatSectors,
                firstDifatSector = firstDifatSector,
                numDifatSectors = numDifatSectors
            )
            if (fatSectorIds.isEmpty()) {
                throw IOException(CORRUPT_MESSAGE)
            }

            val entriesPerSector = sectorSize / 4
            val fatLengthLong = fatSectorIds.size.toLong() * entriesPerSector.toLong()
            if (fatLengthLong <= 0L || fatLengthLong > Int.MAX_VALUE.toLong()) {
                throw IOException(CORRUPT_MESSAGE)
            }
            val fat = IntArray(fatLengthLong.toInt()) { FREESECT }
            for ((idx, fatSid) in fatSectorIds.withIndex()) {
                val baseOffset = sectorOffset(fatSid, sectorSize, bytes.size)
                val destBase = idx * entriesPerSector
                for (j in 0 until entriesPerSector) {
                    val entryOffsetLong = baseOffset.toLong() + j.toLong() * 4L
                    fat[destBase + j] = if (entryOffsetLong >= 0L && entryOffsetLong + 4L <= bytes.size.toLong()) {
                        readInt32LE(bytes, entryOffsetLong.toInt())
                    } else {
                        FREESECT
                    }
                }
            }

            val dirBytes = readRegularChain(
                data = bytes,
                fat = fat,
                sectorSize = sectorSize,
                startSector = firstDirSector,
                expectedSize = null,
                maxBytes = MAX_DIRECTORY_ENTRIES * DIR_ENTRY_SIZE,
                zeroPadPartialFinal = true
            )
            val directoryEntries = parseDirectoryEntries(dirBytes, majorVersion)
            if (directoryEntries.isEmpty()) {
                throw IOException(CORRUPT_MESSAGE)
            }

            return Ole2Container(
                data = bytes,
                sectorSize = sectorSize,
                miniSectorSize = miniSectorSize,
                miniStreamCutoff = miniStreamCutoff,
                fat = fat,
                firstMiniFatSector = firstMiniFatSector,
                numMiniFatSectors = numMiniFatSectors,
                directoryEntries = directoryEntries
            )
        }

        private fun collectDifatSectors(
            data: ByteArray,
            sectorSize: Int,
            numSectors: Int,
            numFatSectors: Int,
            firstDifatSector: Int,
            numDifatSectors: Int
        ): List<Int> {
            val result = ArrayList<Int>(numFatSectors)
            for (i in 0 until HEADER_DIFAT_COUNT) {
                if (result.size >= numFatSectors) break
                val sid = readInt32LE(data, HEADER_DIFAT_OFFSET + i * 4)
                if (sid == FREESECT || sid == ENDOFCHAIN || sid == FATSECT || sid == DIFSECT) continue
                if (sid < 0 || sid >= numSectors) continue
                result.add(sid)
            }

            if (numDifatSectors == 0) {
                return result
            }

            val entriesPerDifatSector = (sectorSize / 4) - 1
            val visited = HashSet<Int>()
            var currentDifat = firstDifatSector
            var remainingDifatSectors = numDifatSectors
            while (result.size < numFatSectors &&
                currentDifat != ENDOFCHAIN &&
                currentDifat != FREESECT &&
                remainingDifatSectors > 0
            ) {
                if (currentDifat < 0 || currentDifat >= numSectors || !visited.add(currentDifat)) {
                    throw IOException(CORRUPT_MESSAGE)
                }
                val baseOffset = sectorOffset(currentDifat, sectorSize, data.size)
                for (j in 0 until entriesPerDifatSector) {
                    if (result.size >= numFatSectors) break
                    val slotOffsetLong = baseOffset.toLong() + j.toLong() * 4L
                    if (slotOffsetLong < 0L || slotOffsetLong + 4L > data.size.toLong()) break
                    val sid = readInt32LE(data, slotOffsetLong.toInt())
                    if (sid == FREESECT || sid == ENDOFCHAIN || sid == FATSECT || sid == DIFSECT) continue
                    if (sid < 0 || sid >= numSectors) continue
                    result.add(sid)
                }
                val nextOffsetLong = baseOffset.toLong() + entriesPerDifatSector.toLong() * 4L
                currentDifat = if (nextOffsetLong >= 0L && nextOffsetLong + 4L <= data.size.toLong()) {
                    readInt32LE(data, nextOffsetLong.toInt())
                } else {
                    ENDOFCHAIN
                }
                remainingDifatSectors--
            }
            return result
        }

        private fun parseDirectoryEntries(dirBytes: ByteArray, majorVersion: Int): List<DirectoryEntry> {
            val count = (dirBytes.size / DIR_ENTRY_SIZE).coerceAtMost(MAX_DIRECTORY_ENTRIES)
            val entries = ArrayList<DirectoryEntry>(count)
            for (i in 0 until count) {
                val base = i * DIR_ENTRY_SIZE
                val objectType = dirBytes[base + 66].toInt() and 0xFF
                if (objectType == 0) continue

                val rawNameByteLen = readUInt16LE(dirBytes, base + 64)
                val name = if (rawNameByteLen > 64 && objectType != OBJECT_TYPE_STREAM && objectType != OBJECT_TYPE_ROOT) {
                    ""
                } else {
                    val clampedLen = rawNameByteLen.coerceIn(0, 64)
                    val alignedLen = clampedLen - (clampedLen % 2)
                    if (alignedLen > 0) {
                        String(dirBytes, base, alignedLen, StandardCharsets.UTF_16LE)
                            .trimEnd { it == '\u0000' || it.code < 0x20 }
                            .trimStart { it == '\u0000' }
                    } else {
                        ""
                    }
                }
                val startSector = readInt32LE(dirBytes, base + 116)
                // Per MS-CFB §2.6.1, v3 (512-byte sector) stream sizes MUST mask to uint32 because
                // Excel/PowerPoint 97–2003 frequently leave non-zero garbage in the high 32 bits.
                val rawSize = if (majorVersion >= 4) {
                    readInt64LE(dirBytes, base + 120)
                } else {
                    readUInt32LE(dirBytes, base + 120)
                }
                val safeSize = when {
                    objectType != OBJECT_TYPE_STREAM && objectType != OBJECT_TYPE_ROOT -> 0L
                    rawSize < 0L -> throw IOException(CORRUPT_MESSAGE)
                    else -> rawSize
                }
                entries.add(
                    DirectoryEntry(
                        name = name,
                        objectType = objectType,
                        startSector = startSector,
                        streamSize = safeSize
                    )
                )
            }
            return entries
        }

        private fun readRegularChain(
            data: ByteArray,
            fat: IntArray,
            sectorSize: Int,
            startSector: Int,
            expectedSize: Int?,
            maxBytes: Int = MAX_STREAM_BYTES,
            zeroPadPartialFinal: Boolean = false
        ): ByteArray {
            if (startSector == ENDOFCHAIN || startSector == FREESECT) {
                return ByteArray(0)
            }
            val limit = (expectedSize ?: maxBytes).coerceAtMost(maxBytes)
            val output = java.io.ByteArrayOutputStream(minOf(limit, 8 * 1024))
            val visited = HashSet<Int>()
            var current = startSector
            var remaining = limit

            while (current != ENDOFCHAIN && current != FREESECT) {
                if (current < 0 || current >= fat.size || !visited.add(current)) {
                    throw IOException(CORRUPT_MESSAGE)
                }
                val offset = sectorOffset(current, sectorSize, data.size)
                val available = data.size - offset
                val toCopy = minOf(minOf(sectorSize, available), remaining)
                if (toCopy > 0) {
                    output.write(data, offset, toCopy)
                    remaining -= toCopy
                }
                if (zeroPadPartialFinal && available < sectorSize && remaining > 0) {
                    val padLen = minOf(sectorSize - available, remaining)
                    output.write(ByteArray(padLen))
                    remaining -= padLen
                }
                if (expectedSize != null && remaining == 0) break
                if (expectedSize == null && output.size() >= maxBytes) break
                current = fat[current]
            }

            if (expectedSize != null && output.size() < expectedSize) {
                throw IOException(CORRUPT_MESSAGE)
            }
            return output.toByteArray()
        }

        private fun readMiniChain(
            miniStream: ByteArray,
            miniFat: IntArray,
            miniSectorSize: Int,
            startSector: Int,
            expectedSize: Int
        ): ByteArray {
            if (startSector == ENDOFCHAIN || startSector == FREESECT) {
                return ByteArray(0)
            }
            val output = ByteArray(expectedSize)
            val visited = HashSet<Int>()
            var current = startSector
            var written = 0

            while (current != ENDOFCHAIN && current != FREESECT && written < expectedSize) {
                if (current < 0 || current >= miniFat.size || !visited.add(current)) {
                    throw IOException(CORRUPT_MESSAGE)
                }
                val srcOffsetLong = current.toLong() * miniSectorSize.toLong()
                if (srcOffsetLong < 0L || srcOffsetLong >= miniStream.size.toLong()) {
                    throw IOException(CORRUPT_MESSAGE)
                }
                val srcOffset = srcOffsetLong.toInt()
                val available = miniStream.size - srcOffset
                val toCopy = minOf(miniSectorSize, minOf(available, expectedSize - written))
                System.arraycopy(miniStream, srcOffset, output, written, toCopy)
                written += toCopy
                current = miniFat[current]
            }

            if (written < expectedSize) {
                throw IOException(CORRUPT_MESSAGE)
            }
            return output
        }

        private fun sectorOffset(sectorId: Int, sectorSize: Int, totalLength: Int): Int {
            val offsetLong = (sectorId.toLong() + 1L) * sectorSize.toLong()
            if (offsetLong < 0L || offsetLong >= totalLength.toLong()) {
                throw IOException(CORRUPT_MESSAGE)
            }
            return offsetLong.toInt()
        }

        internal fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
            if (offset < 0 || offset.toLong() + 2L > bytes.size.toLong()) throw IOException(CORRUPT_MESSAGE)
            return (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        }

        internal fun readInt32LE(bytes: ByteArray, offset: Int): Int {
            if (offset < 0 || offset.toLong() + 4L > bytes.size.toLong()) throw IOException(CORRUPT_MESSAGE)
            return (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        }

        internal fun readUInt32LE(bytes: ByteArray, offset: Int): Long =
            readInt32LE(bytes, offset).toLong() and 0xFFFFFFFFL

        internal fun readInt64LE(bytes: ByteArray, offset: Int): Long {
            if (offset < 0 || offset.toLong() + 8L > bytes.size.toLong()) throw IOException(CORRUPT_MESSAGE)
            val low = readUInt32LE(bytes, offset)
            val high = readUInt32LE(bytes, offset + 4)
            return low or (high shl 32)
        }
    }
}
