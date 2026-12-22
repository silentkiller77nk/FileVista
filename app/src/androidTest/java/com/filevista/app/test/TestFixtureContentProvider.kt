package com.filevista.app.test

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Read-path behavior used to simulate documents that cannot be read at all. */
enum class FixtureReadMode {
    NORMAL,
    NULL,
    THROW
}

/**
 * Test-only ContentProvider serving deterministic fixtures (valid, corrupt, wrong-MIME,
 * read-only, failing-write, transient-write-failure, corrupt-readback, non-seekable
 * descriptors and Save As targets) for instrumented tests.
 */
class TestFixtureContentProvider : ContentProvider() {

    private data class FixtureEntry(
        val id: String,
        val displayName: String,
        val mimeType: String,
        val initialBytes: ByteArray,
        val readOnly: Boolean = false,
        val failOnWrite: Boolean = false,
        val transientFailOnce: Boolean = false,
        val corruptReadback: Boolean = false,
        val oversizedStreamBytes: Long = 0L,
        val streamFillByte: Byte = 0x50,
        val streamPrefix: ByteArray = byteArrayOf(0x50, 0x4B),
        val lastModified: Long = 1_700_000_000_000L,
        val supportsDelete: Boolean = true,
        val nonSeekableWrite: Boolean = false,
        val seekableWriteFails: Boolean = false,
        val nullWriteStream: Boolean = false,
        val fakeStatSizePipeWrite: Boolean = false,
        val readMode: FixtureReadMode = FixtureReadMode.NORMAL,
        var fakeStatSizePipeServed: Boolean = false,
        var fakeStatSizeProbeCount: Int = 0,
        var writeOpenCount: Int = 0,
        var failedOnce: Boolean = false,
        var deleted: Boolean = false,
        var initializedOnDisk: Boolean = false
    )

    override fun onCreate(): Boolean {
        appCacheDir = context?.cacheDir
        resetFixtures()
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val entry = entryFor(uri) ?: return null
        if (entry.deleted) return null
        ensureInitializedOnDisk(entry)
        val file = cacheFileFor(entry.id)
        val size = if (entry.oversizedStreamBytes > 0L) entry.oversizedStreamBytes else file.length()
        val cols = projection ?: arrayOf(
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_FLAGS
        )
        val cursor = MatrixCursor(cols, 1)
        val flags = if (entry.supportsDelete) DocumentsContract.Document.FLAG_SUPPORTS_DELETE else 0
        val row = cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> entry.displayName
                OpenableColumns.SIZE -> size
                DocumentsContract.Document.COLUMN_LAST_MODIFIED -> entry.lastModified
                DocumentsContract.Document.COLUMN_MIME_TYPE -> entry.mimeType
                DocumentsContract.Document.COLUMN_FLAGS -> flags
                else -> null
            }
        }.toTypedArray()
        cursor.addRow(row)
        return cursor
    }

    override fun getType(uri: Uri): String? {
        val entry = entryFor(uri) ?: return null
        return if (entry.deleted) null else entry.mimeType
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        val id = uri.lastPathSegment ?: return 0
        val entry = entries[id] ?: return 0
        entry.deleted = true
        cacheFileFor(id).delete()
        return 1
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val entry = entryFor(uri) ?: throw FileNotFoundException("Unknown fixture: $uri")
        if (entry.deleted) throw FileNotFoundException("Deleted fixture: $uri")
        ensureInitializedOnDisk(entry)

        val isWrite = mode.contains("w")
        if (isWrite) {
            entry.writeOpenCount += 1
            beforeWriteProbe?.invoke()
            if (entry.nullWriteStream) {
                return null
            }
            if (mode == "rw") {
                if (entry.fakeStatSizePipeWrite && !entry.fakeStatSizePipeServed) {
                    // Non-seekable pipe that still reports a non-negative stat size,
                    // so callers take the seekable path and must recover from the
                    // lseek/position failure before onOpened() is reported.
                    entry.fakeStatSizePipeServed = true
                    val pipe = ParcelFileDescriptor.createPipe()
                    val readEnd = ParcelFileDescriptor.fromFd(pipe[0].detachFd())
                    pipe[1].close()
                    return object : ParcelFileDescriptor(readEnd) {
                        override fun getStatSize(): Long {
                            entry.fakeStatSizeProbeCount += 1
                            return 16L
                        }
                    }
                }
                if (entry.nonSeekableWrite) {
                    // Pipes report statSize == -1, so readers detect the
                    // descriptor as non-seekable and fall back to the stream path.
                    val pipe = ParcelFileDescriptor.createPipe()
                    pipe[1].close()
                    return pipe[0]
                }
                if (entry.seekableWriteFails) {
                    // Seekable but read-only: position(0) succeeds while the first
                    // write fails, exercising the cascade into stream rollback.
                    return ParcelFileDescriptor.open(
                        cacheFileFor(entry.id),
                        ParcelFileDescriptor.MODE_READ_ONLY
                    )
                }
            }
        }
        if (!isWrite && entry.oversizedStreamBytes > 0L) {
            val pipe = ParcelFileDescriptor.createPipe()
            val writeEnd = pipe[1]
            val total = entry.oversizedStreamBytes
            val prefix = entry.streamPrefix
            val fill = entry.streamFillByte
            Thread({
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    val chunk = ByteArray(64 * 1024) { fill }
                    var remaining = total
                    var firstChunk = true
                    try {
                        while (remaining > 0) {
                            val toWrite = minOf(chunk.size.toLong(), remaining).toInt()
                            if (firstChunk) {
                                firstChunk = false
                                val copyLen = minOf(prefix.size, toWrite)
                                System.arraycopy(prefix, 0, chunk, 0, copyLen)
                                out.write(chunk, 0, toWrite)
                                java.util.Arrays.fill(chunk, 0, copyLen, fill)
                            } else {
                                out.write(chunk, 0, toWrite)
                            }
                            remaining -= toWrite
                        }
                    } catch (_: Exception) {
                        // Reader closed early upon exceeding limit
                    }
                }
            }, "OversizedFixturePipe").apply { isDaemon = true }.start()
            return pipe[0]
        }

        if (isWrite && entry.readOnly) {
            throw SecurityException("Fixture ${entry.id} is read-only")
        }

        val file = cacheFileFor(entry.id)
        if (isWrite && entry.failOnWrite) {
            if (!entry.transientFailOnce || !entry.failedOnce) {
                entry.failedOnce = true
                if (entry.transientFailOnce && mode.contains("t")) {
                    file.writeBytes(ByteArray(0))
                }
                val pipe = ParcelFileDescriptor.createPipe()
                pipe[0].close()
                return pipe[1]
            }
        }

        if (isWrite && entry.corruptReadback) {
            val throwaway = File(file.parentFile, "${file.name}.throwaway")
            return ParcelFileDescriptor.open(
                throwaway,
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY
            )
        }

        if (!isWrite) {
            when (entry.readMode) {
                FixtureReadMode.NULL -> return null
                FixtureReadMode.THROW -> throw FileNotFoundException("Read failure fixture: $uri")
                FixtureReadMode.NORMAL -> Unit
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        val pfdMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, pfdMode)
    }

    private fun ensureInitializedOnDisk(entry: FixtureEntry) {
        if (entry.initializedOnDisk) return
        synchronized(entry) {
            if (!entry.initializedOnDisk) {
                cacheFileFor(entry.id).writeBytes(entry.initialBytes)
                entry.initializedOnDisk = true
            }
        }
    }

    private fun entryFor(uri: Uri): FixtureEntry? {
        val id = uri.lastPathSegment ?: return null
        return entries[id]
    }

    companion object {
        const val AUTHORITY = "com.filevista.app.debug.testfixtures"

        @Volatile
        private var appCacheDir: File? = null
        private val entries = ConcurrentHashMap<String, FixtureEntry>()

        /**
         * Optional probe invoked right before any write descriptor is handed to
         * the caller. Tests use it to observe recovery state at the exact moment
         * the first SAF write is opened.
         */
        @Volatile
        var beforeWriteProbe: (() -> Unit)? = null

        fun uriFor(id: String): Uri = Uri.parse("content://$AUTHORITY/$id")

        fun writeOpenCount(id: String): Int = entries[id]?.writeOpenCount ?: 0

        fun statSizeProbeCount(id: String): Int = entries[id]?.fakeStatSizeProbeCount ?: 0

        fun overwriteFixtureBytes(id: String, bytes: ByteArray): Boolean {
            val entry = entries[id] ?: return false
            entry.initializedOnDisk = true
            cacheFileFor(id).writeBytes(bytes)
            return true
        }

        fun readCurrentBytes(id: String): ByteArray? {
            val entry = entries[id] ?: return null
            if (entry.deleted) return null
            val file = cacheFileFor(id)
            return if (entry.initializedOnDisk && file.exists()) file.readBytes() else entry.initialBytes
        }

        fun wasDeleted(id: String): Boolean = entries[id]?.deleted == true

        fun registerWritableTarget(
            id: String,
            displayName: String,
            mimeType: String = "text/plain",
            initialBytes: ByteArray = ByteArray(0),
            failOnWrite: Boolean = false,
            transientFailOnce: Boolean = false,
            supportsDelete: Boolean = true,
            nonSeekableWrite: Boolean = false,
            seekableWriteFails: Boolean = false,
            nullWriteStream: Boolean = false,
            fakeStatSizePipeWrite: Boolean = false,
            readMode: FixtureReadMode = FixtureReadMode.NORMAL
        ): Uri {
            cacheFileFor(id).delete()
            entries[id] = FixtureEntry(
                id = id,
                displayName = displayName,
                mimeType = mimeType,
                initialBytes = initialBytes,
                readOnly = false,
                failOnWrite = failOnWrite,
                transientFailOnce = transientFailOnce,
                supportsDelete = supportsDelete,
                nonSeekableWrite = nonSeekableWrite,
                seekableWriteFails = seekableWriteFails,
                nullWriteStream = nullWriteStream,
                fakeStatSizePipeWrite = fakeStatSizePipeWrite,
                readMode = readMode
            )
            return uriFor(id)
        }

        fun resetFixtures() {
            beforeWriteProbe = null
            entries.clear()
            appCacheDir?.let { dir ->
                File(dir, "test_fixtures").deleteRecursively()
            }

            fun put(
                id: String,
                name: String,
                mime: String,
                bytes: ByteArray,
                readOnly: Boolean = false,
                failOnWrite: Boolean = false,
                transientFailOnce: Boolean = false,
                corruptReadback: Boolean = false,
                oversizedStreamBytes: Long = 0L,
                streamFillByte: Byte = 0x50,
                streamPrefix: ByteArray = byteArrayOf(0x50, 0x4B)
            ) {
                entries[id] = FixtureEntry(
                    id = id,
                    displayName = name,
                    mimeType = mime,
                    initialBytes = bytes,
                    readOnly = readOnly,
                    failOnWrite = failOnWrite,
                    transientFailOnce = transientFailOnce,
                    corruptReadback = corruptReadback,
                    oversizedStreamBytes = oversizedStreamBytes,
                    streamFillByte = streamFillByte,
                    streamPrefix = streamPrefix
                )
            }

            put("valid_txt", "sample.txt", "text/plain", "FileVista Sample TXT\nLine 2 longer line for truncate check\n".toByteArray(StandardCharsets.UTF_8))
            put("valid_md", "notes.md", "text/markdown", "# Sample Heading\n\nBody **bold** text.\n".toByteArray(StandardCharsets.UTF_8))
            put("valid_tamil_txt", "tamil.txt", "text/plain", "தமிழ் ஒரு செம்மொழி\r\nEmoji 🙂\n".toByteArray(StandardCharsets.UTF_8))
            put("valid_bom_crlf_txt", "bom_crlf.txt", "text/plain", "\uFEFFLine 1\r\nLine 2\r\n".toByteArray(StandardCharsets.UTF_8))
            put("valid_csv", "sample.csv", "text/csv", "Name,Role\nAda,Engineer\nBob,Reviewer\n".toByteArray(StandardCharsets.UTF_8))
            put("valid_json", "sample.json", "application/json", """{"app":"FileVista","offline":true}""".toByteArray(StandardCharsets.UTF_8))
            put("valid_xml", "sample.xml", "application/xml", """<?xml version="1.0"?><root><title>FileVista XML</title></root>""".toByteArray(StandardCharsets.UTF_8))
            put("valid_html", "sample.html", "text/html", """<html><body><h1>FileVista HTML</h1><script>alert('xss')</script><p>Safe text</p></body></html>""".toByteArray(StandardCharsets.UTF_8))
            put("valid_kt", "sample.kt", "text/x-kotlin", """package demo\nfun greet() = "FileVista Kotlin"\n""".toByteArray(StandardCharsets.UTF_8))
            put("valid_pdf", "sample.pdf", "application/pdf", buildSamplePdfBytes())
            put("valid_png", "sample.png", "image/png", buildSamplePngBytes())
            put("valid_svg", "sample.svg", "image/svg+xml", """<svg xmlns="http://www.w3.org/2000/svg" width="120" height="60"><rect width="120" height="60" fill="#6D28D9"/></svg>""".toByteArray(StandardCharsets.UTF_8))
            put("valid_docx", "sample.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", buildSampleDocxBytes())
            put("valid_xlsx", "sample.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", buildSampleXlsxBytes())
            put("valid_pptx", "sample.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", buildSamplePptxBytes())

            put("corrupt_pdf", "corrupt.pdf", "application/pdf", "not-a-valid-pdf".toByteArray(StandardCharsets.UTF_8))
            put("corrupt_docx", "corrupt.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "not-a-valid-docx".toByteArray(StandardCharsets.UTF_8))
            put("corrupt_png", "wrong_ext.png", "image/png", "not-a-valid-png".toByteArray(StandardCharsets.UTF_8))
            put("wrong_mime_txt", "notes.txt", "image/png", "Text content served with wrong MIME".toByteArray(StandardCharsets.UTF_8))
            put("deep_json", "deep.json", "application/json", "${"[".repeat(128)}1${"]".repeat(128)}".toByteArray(StandardCharsets.UTF_8))
            put("negative_depth_json", "neg.json", "application/json", "}}}][{\"a\":1}".toByteArray(StandardCharsets.UTF_8))
            put("oversized_ooxml_docx", "huge.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", ByteArray(0), oversizedStreamBytes = 26L * 1024L * 1024L)
            put("big_image_33mb", "big.png", "image/png", ByteArray(0), oversizedStreamBytes = 33L * 1024L * 1024L, streamFillByte = 0x00, streamPrefix = build1x1PngHeaderPrefix())
            put("big_text_1mb", "big.txt", "text/plain", ByteArray(0), oversizedStreamBytes = 1024L * 1024L, streamFillByte = 'A'.code.toByte(), streamPrefix = "FileVista large text stress\n".toByteArray(StandardCharsets.UTF_8))
            put("oversized_csv", "single_line.csv", "text/csv", ByteArray(0), oversizedStreamBytes = 600L * 1024L, streamFillByte = 'x'.code.toByte(), streamPrefix = "col1,".toByteArray(StandardCharsets.UTF_8))

            put("readonly_txt", "readonly.txt", "text/plain", "Read-only fixture content\n".toByteArray(StandardCharsets.UTF_8), readOnly = true)
            put("failing_write_txt", "failing_write.txt", "text/plain", "Original safe content\n".toByteArray(StandardCharsets.UTF_8), failOnWrite = true)
            put("transient_fail_write_txt", "transient.txt", "text/plain", "Original rollback content\n".toByteArray(StandardCharsets.UTF_8), failOnWrite = true, transientFailOnce = true)
            put("corrupt_readback_txt", "readback_fail.txt", "text/plain", "Original verified content\n".toByteArray(StandardCharsets.UTF_8), corruptReadback = true)
            put("unsupported_zip", "archive.zip", "application/zip", byteArrayOf(0x50, 0x4B, 0x05, 0x06) + ByteArray(18))
        }

        private fun cacheFileFor(id: String): File {
            val base = appCacheDir ?: throw IllegalStateException("TestFixtureContentProvider not initialized")
            val dir = File(base, "test_fixtures").apply { mkdirs() }
            return File(dir, id.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        }

        private fun buildSamplePdfBytes(): ByteArray {
            val doc = PdfDocument()
            val paint = Paint().apply {
                color = Color.BLACK
                textSize = 18f
            }
            for (pageNum in 1..2) {
                val info = PdfDocument.PageInfo.Builder(200, 200, pageNum).create()
                val page = doc.startPage(info)
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawText("FileVista PDF Page $pageNum", 16f, 40f, paint)
                doc.finishPage(page)
            }
            return ByteArrayOutputStream().use { out ->
                doc.writeTo(out)
                doc.close()
                out.toByteArray()
            }
        }

        private fun build1x1PngHeaderPrefix(): ByteArray {
            // PNG signature + 1x1 RGBA IHDR + start of a huge 33+ MB tEXt chunk so BitmapFactory reads past 32 MB
            return byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
                0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
                0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(), 0x89.toByte(),
                0x02, 0x10, 0x00, 0x00, 0x74, 0x45, 0x58, 0x74
            )
        }

        private fun buildSamplePngBytes(): ByteArray {
            val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.rgb(109, 40, 217))
            return ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                bmp.recycle()
                out.toByteArray()
            }
        }

        private fun buildSampleDocxBytes(): ByteArray = buildZip(
            mapOf(
                "word/document.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>FileVista Sample DOCX</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Offline paragraph content.</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                """.trimIndent()
            )
        )

        private fun buildSampleXlsxBytes(): ByteArray = buildZip(
            mapOf(
                "xl/workbook.xml" to """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                """.trimIndent(),
                "xl/_rels/workbook.xml.rels" to """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1"><c r="A1" t="inlineStr"><is><t>Item</t></is></c><c r="B1"><v>42</v></c></row>
                      </sheetData>
                    </worksheet>
                """.trimIndent()
            )
        )

        private fun buildSamplePptxBytes(): ByteArray = buildZip(
            mapOf(
                "ppt/presentation.xml" to """
                    <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:sldIdLst><p:sldId id="1" r:id="rId1"/></p:sldIdLst>
                    </p:presentation>
                """.trimIndent(),
                "ppt/_rels/presentation.xml.rels" to """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="slides/slide1.xml"/>
                    </Relationships>
                """.trimIndent(),
                "ppt/slides/slide1.xml" to """
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree>
                        <p:sp><p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                          <p:txBody><a:p><a:r><a:t>FileVista Sample PPTX</a:t></a:r></a:p></p:txBody>
                        </p:sp>
                      </p:spTree></p:cSld>
                    </p:sld>
                """.trimIndent()
            )
        )

        private fun buildZip(entries: Map<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                entries.forEach { (name, content) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(StandardCharsets.UTF_8))
                    zip.closeEntry()
                }
            }
            return out.toByteArray()
        }
    }
}
