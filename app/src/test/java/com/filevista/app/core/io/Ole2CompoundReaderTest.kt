package com.filevista.app.core.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

class Ole2CompoundReaderTest {

    @Test
    fun readsRegularFatStreamAndCaseInsensitiveLookups() {
        val bigPayload = ByteArray(5_000) { idx -> (idx % 251).toByte() }
        val containerBytes = buildOle2V3(
            streams = listOf("WordDocument" to bigPayload)
        )

        val container = Ole2Container.open(ByteArrayInputStream(containerBytes))
        assertTrue(container.hasStream("WordDocument"))
        assertTrue(container.hasStream("worddocument"))
        assertFalse(container.hasStream("MissingStream"))
        assertEquals(listOf("WordDocument"), container.listStreamNames())
        assertFalse(container.isEncryptedOoxmlPackage())
        assertArrayEquals(bigPayload, container.readStream("WORDDOCUMENT"))
        assertNull(container.readStream("DoesNotExist"))
    }

    @Test
    fun readsMiniStreamEntriesUnderCutoffAndMixedRegularStream() {
        val miniPayload = "Hello MiniFAT!".toByteArray(StandardCharsets.UTF_8)
        val regularPayload = ByteArray(4_500) { idx -> ((idx * 7) % 256).toByte() }
        val containerBytes = buildOle2V3(
            streams = listOf(
                "SmallInfo" to miniPayload,
                "LargeBody" to regularPayload
            )
        )

        val container = Ole2Container.open(containerBytes)
        assertArrayEquals(miniPayload, container.readStream("smallinfo"))
        assertArrayEquals(regularPayload, container.readStream("largebody"))
        assertEquals(listOf("SmallInfo", "LargeBody"), container.listStreamNames())
    }

    @Test
    fun detectsEncryptedOoxmlWrapperStreams() {
        val containerBytes = buildOle2V3(
            streams = listOf(
                "EncryptionInfo" to byteArrayOf(4, 0, 4, 0),
                "EncryptedPackage" to byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
            )
        )

        val container = Ole2Container.open(containerBytes)
        assertTrue(container.isEncryptedOoxmlPackage())
    }

    @Test
    fun rejectsInvalidSignatureAndTruncatedHeader() {
        try {
            Ole2Container.open("not an ole2 file".toByteArray(StandardCharsets.US_ASCII))
            fail("Expected IOException for invalid OLE2 signature")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        val tooShort = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
        )
        try {
            Ole2Container.open(tooShort)
            fail("Expected IOException for truncated OLE2 header")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    @Test
    fun terminatesDeterministicallyOnFatSectorCycle() {
        val payload = ByteArray(5_000) { 0x41 }
        val bytes = buildOle2V3(
            streams = listOf("LoopStream" to payload),
            corruptFatLoop = true
        )

        val container = Ole2Container.open(bytes)
        try {
            container.readStream("LoopStream")
            fail("Expected IOException on cyclic FAT chain")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }
    }

    @Test
    fun enforcesMaxStreamAndContainerGuards() {
        val payload = ByteArray(5_000) { 0x5A }
        val bytes = buildOle2V3(streams = listOf("StreamA" to payload))

        val container = Ole2Container.open(bytes)
        try {
            container.readStream("StreamA", maxBytes = 1024)
            fail("Expected IOException when stream exceeds maxBytes")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("Invalid or corrupted"))
        }

        try {
            Ole2Container.open(ByteArrayInputStream(bytes), maxBytes = 256)
            fail("Expected IOException when container exceeds maxBytes")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("size limit"))
        }
    }

    @Test
    fun readsRegularStreamWhenFinalSectorIsPartiallyTruncated() {
        val payload = ByteArray(4_500) { idx -> ((idx * 13 + 7) % 251).toByte() }
        val fullBytes = buildOle2V3(streams = listOf("WordDocument" to payload))
        // Drop 100 bytes from the final sector (trailing FREESECT slots in the FAT sector)
        // so the total length is no longer a multiple of 512 bytes.
        val truncatedBytes = fullBytes.copyOf(fullBytes.size - 100)
        assertTrue(truncatedBytes.size % 512 != 0)

        val container = Ole2Container.open(truncatedBytes)
        assertArrayEquals(payload, container.readStream("WordDocument"))
    }

    @Test
    fun masksHigh32BitsGarbageOnV3DirectoryStreamSize() {
        val payload = ByteArray(4_200) { idx -> ((idx * 5) % 256).toByte() }
        val bytes = buildOle2V3(streams = listOf("Workbook" to payload))

        val firstDirSector = Ole2Container.readInt32LE(bytes, 48)
        val workbookEntryBase = (firstDirSector + 1) * 512 + 128 // entry 0 is Root Entry, entry 1 is Workbook
        // Write non-zero garbage (with sign bit set) into upper 32 bits of streamSize (offset 124..127).
        writeInt32LE(bytes, workbookEntryBase + 124, 0xDEADBEEF.toInt())

        val container = Ole2Container.open(bytes)
        assertArrayEquals(payload, container.readStream("Workbook"))
    }

    @Test
    fun opensAndReadsRegularStreamWhenMiniFatIsCorruptWhileKeepingFatCycleRejection() {
        val payload = ByteArray(4_500) { idx -> (idx % 199).toByte() }
        val bytes = buildOle2V3(streams = listOf("PowerPoint Document" to payload))
        // Corrupt header MiniFAT pointer (offset 60) and count (offset 64).
        writeInt32LE(bytes, 60, 999_999)
        writeInt32LE(bytes, 64, 2)

        val container = Ole2Container.open(bytes)
        assertArrayEquals(payload, container.readStream("PowerPoint Document"))

        val cyclic = buildOle2V3(
            streams = listOf("LoopStream" to ByteArray(5_000) { 0x41 }),
            corruptFatLoop = true
        )
        val cyclicContainer = Ole2Container.open(cyclic)
        try {
            cyclicContainer.readStream("LoopStream")
            fail("Expected IOException on cyclic FAT chain")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted Office binary file.", expected.message)
        }
    }

    @Test
    fun rejectsCraftedOverflowHeaderDirectoryAndOffsetBoundsDeterministically() {
        val base = buildOle2V3(streams = listOf("Workbook" to ByteArray(4_200) { 0x11 }))

        val badFatCount = base.copyOf()
        writeInt32LE(badFatCount, 44, Int.MAX_VALUE)
        try {
            Ole2Container.open(badFatCount)
            fail("Expected IOException for Int.MAX_VALUE numFatSectors")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted Office binary file.", expected.message)
        }

        val badDifatCount = base.copyOf()
        writeInt32LE(badDifatCount, 72, 0xFFFFFFFF.toInt())
        try {
            Ole2Container.open(badDifatCount)
            fail("Expected IOException for 0xFFFFFFFF numDifatSectors")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted Office binary file.", expected.message)
        }

        val badStreamSize = base.copyOf()
        val firstDirSector = Ole2Container.readInt32LE(badStreamSize, 48)
        val workbookEntryBase = (firstDirSector + 1) * 512 + 128
        writeInt32LE(badStreamSize, workbookEntryBase + 120, 0xFFFFFFFF.toInt())
        val container = Ole2Container.open(badStreamSize)
        try {
            container.readStream("Workbook")
            fail("Expected IOException for 0xFFFFFFFF streamSize")
        } catch (expected: IOException) {
            assertEquals("Invalid or corrupted Office binary file.", expected.message)
        }

        val sample = ByteArray(16)
        for (attempt in listOf<() -> Any>(
            { Ole2Container.readUInt16LE(sample, Int.MAX_VALUE) },
            { Ole2Container.readInt32LE(sample, Int.MAX_VALUE - 2) },
            { Ole2Container.readInt64LE(sample, Int.MAX_VALUE - 4) }
        )) {
            try {
                attempt()
                fail("Expected IOException for Int.MAX_VALUE-scale read offset")
            } catch (expected: IOException) {
                assertEquals("Invalid or corrupted Office binary file.", expected.message)
            }
        }
    }

    companion object {
        private const val SECTOR_SIZE = 512
        private const val MINI_SECTOR_SIZE = 64
        private const val MINI_CUTOFF = 4096
        private const val ENDOFCHAIN = -2
        private const val FREESECT = -1

        private val SIGNATURE = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
        )

        fun buildOle2V3(
            streams: List<Pair<String, ByteArray>>,
            corruptFatLoop: Boolean = false
        ): ByteArray {
            val sectors = mutableListOf<ByteArray>()
            val fatList = mutableListOf<Int>()

            fun allocSectors(data: ByteArray): Int {
                if (data.isEmpty()) return ENDOFCHAIN
                val start = sectors.size
                val count = (data.size + SECTOR_SIZE - 1) / SECTOR_SIZE
                for (i in 0 until count) {
                    val sec = ByteArray(SECTOR_SIZE)
                    val srcOff = i * SECTOR_SIZE
                    val len = minOf(SECTOR_SIZE, data.size - srcOff)
                    System.arraycopy(data, srcOff, sec, 0, len)
                    sectors.add(sec)
                    fatList.add(if (i == count - 1) ENDOFCHAIN else start + i + 1)
                }
                return start
            }

            // Build mini-stream for streams < MINI_CUTOFF
            val miniChunks = mutableListOf<ByteArray>()
            val miniFatList = mutableListOf<Int>()
            data class DirMeta(val name: String, val start: Int, val size: Int)
            val metas = mutableListOf<DirMeta>()

            for ((name, payload) in streams) {
                if (payload.isEmpty()) {
                    metas.add(DirMeta(name, ENDOFCHAIN, 0))
                } else if (payload.size < MINI_CUTOFF) {
                    val miniStart = miniChunks.size
                    val miniCount = (payload.size + MINI_SECTOR_SIZE - 1) / MINI_SECTOR_SIZE
                    for (i in 0 until miniCount) {
                        val chunk = ByteArray(MINI_SECTOR_SIZE)
                        val srcOff = i * MINI_SECTOR_SIZE
                        val len = minOf(MINI_SECTOR_SIZE, payload.size - srcOff)
                        System.arraycopy(payload, srcOff, chunk, 0, len)
                        miniChunks.add(chunk)
                        miniFatList.add(if (i == miniCount - 1) ENDOFCHAIN else miniStart + i + 1)
                    }
                    metas.add(DirMeta(name, miniStart, payload.size))
                } else {
                    val start = allocSectors(payload)
                    metas.add(DirMeta(name, start, payload.size))
                }
            }

            val miniStreamBytes = if (miniChunks.isNotEmpty()) {
                ByteArray(miniChunks.size * MINI_SECTOR_SIZE).also { out ->
                    miniChunks.forEachIndexed { idx, chunk ->
                        System.arraycopy(chunk, 0, out, idx * MINI_SECTOR_SIZE, MINI_SECTOR_SIZE)
                    }
                }
            } else {
                ByteArray(0)
            }
            val rootStartSector = allocSectors(miniStreamBytes)

            val firstMiniFatSector: Int
            val numMiniFatSectors: Int
            if (miniFatList.isNotEmpty()) {
                val miniFatBytes = ByteArray(((miniFatList.size + 127) / 128) * SECTOR_SIZE)
                for (i in 0 until miniFatBytes.size / 4) {
                    val entry = if (i < miniFatList.size) miniFatList[i] else FREESECT
                    writeInt32LE(miniFatBytes, i * 4, entry)
                }
                firstMiniFatSector = allocSectors(miniFatBytes)
                numMiniFatSectors = miniFatBytes.size / SECTOR_SIZE
            } else {
                firstMiniFatSector = ENDOFCHAIN
                numMiniFatSectors = 0
            }

            // Directory entries: Root Entry + stream entries
            val totalEntries = 1 + metas.size
            val dirSectors = (totalEntries + 3) / 4
            val dirBytes = ByteArray(dirSectors * SECTOR_SIZE)
            writeDirEntry(dirBytes, 0, "Root Entry", 5, rootStartSector, miniStreamBytes.size)
            metas.forEachIndexed { idx, meta ->
                writeDirEntry(dirBytes, idx + 1, meta.name, 2, meta.start, meta.size)
            }
            val firstDirSector = allocSectors(dirBytes)

            // Optionally inject a cycle into the first stream's FAT chain
            if (corruptFatLoop) {
                val firstLarge = metas.firstOrNull { it.size >= MINI_CUTOFF }
                if (firstLarge != null) {
                    fatList[firstLarge.start] = firstLarge.start
                }
            }

            // Allocate FAT sectors (handles single FAT sector, > 128 entries supported cleanly)
            var numFatSectors = 1
            while (fatList.size + numFatSectors > numFatSectors * 128) {
                numFatSectors++
            }
            val fatSectorIds = mutableListOf<Int>()
            repeat(numFatSectors) {
                val sid = sectors.size
                sectors.add(ByteArray(SECTOR_SIZE))
                fatSectorIds.add(sid)
                fatList.add(-3) // FATSECT
            }
            val totalFatSlots = numFatSectors * 128
            for (slot in 0 until totalFatSlots) {
                val secIdx = slot / 128
                val off = (slot % 128) * 4
                val valToWrite = if (slot < fatList.size) fatList[slot] else FREESECT
                writeInt32LE(sectors[fatSectorIds[secIdx]], off, valToWrite)
            }

            // Build header
            val header = ByteArray(SECTOR_SIZE)
            System.arraycopy(SIGNATURE, 0, header, 0, SIGNATURE.size)
            writeUInt16LE(header, 24, 0x003E)
            writeUInt16LE(header, 26, 3) // v3
            writeUInt16LE(header, 28, 0xFFFE)
            writeUInt16LE(header, 30, 9) // 512
            writeUInt16LE(header, 32, 6) // 64
            writeInt32LE(header, 44, numFatSectors)
            writeInt32LE(header, 48, firstDirSector)
            writeInt32LE(header, 56, MINI_CUTOFF)
            writeInt32LE(header, 60, firstMiniFatSector)
            writeInt32LE(header, 64, numMiniFatSectors)
            writeInt32LE(header, 68, ENDOFCHAIN)
            writeInt32LE(header, 72, 0)
            for (i in 0 until 109) {
                val sid = if (i < fatSectorIds.size) fatSectorIds[i] else FREESECT
                writeInt32LE(header, 76 + i * 4, sid)
            }

            val output = ByteArray((1 + sectors.size) * SECTOR_SIZE)
            System.arraycopy(header, 0, output, 0, SECTOR_SIZE)
            sectors.forEachIndexed { idx, sec ->
                System.arraycopy(sec, 0, output, (idx + 1) * SECTOR_SIZE, SECTOR_SIZE)
            }
            return output
        }

        private fun writeDirEntry(
            dir: ByteArray,
            index: Int,
            name: String,
            objectType: Int,
            startSector: Int,
            streamSize: Int
        ) {
            val base = index * 128
            val nameBytes = name.toByteArray(StandardCharsets.UTF_16LE)
            System.arraycopy(nameBytes, 0, dir, base, minOf(nameBytes.size, 62))
            writeUInt16LE(dir, base + 64, nameBytes.size + 2)
            dir[base + 66] = objectType.toByte()
            dir[base + 67] = 1 // black node
            writeInt32LE(dir, base + 68, -1) // left
            writeInt32LE(dir, base + 72, -1) // right
            writeInt32LE(dir, base + 76, -1) // child
            writeInt32LE(dir, base + 116, startSector)
            writeInt32LE(dir, base + 120, streamSize)
        }

        private fun writeUInt16LE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        }

        private fun writeInt32LE(buf: ByteArray, offset: Int, value: Int) {
            buf[offset] = (value and 0xFF).toByte()
            buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
            buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
            buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
        }
    }
}
