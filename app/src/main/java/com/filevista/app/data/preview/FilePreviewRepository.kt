package com.filevista.app.data.preview

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGParseException
import com.filevista.app.core.format.MagicBytesSniffer
import com.filevista.app.core.format.SniffedFormat
import com.filevista.app.core.io.Ole2Container
import com.filevista.app.data.SafFileRepository
import com.filevista.app.data.editor.TextEditorCodec
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import com.filevista.app.engine.document.LegacyDocParser
import com.filevista.app.engine.document.OdtParser
import com.filevista.app.engine.document.RtfParser
import com.filevista.app.engine.image.ImageTechMetadata
import com.filevista.app.engine.image.VectorSvgSandbox
import com.filevista.app.engine.image.formatExposureTime
import com.filevista.app.engine.image.formatMegapixels
import com.filevista.app.engine.nativecore.NativeCoreBridge
import com.filevista.app.engine.nativecore.NativeFileStaging
import com.filevista.app.engine.nativecore.NativeTextWindow
import com.filevista.app.engine.presentation.LegacyPptParser
import com.filevista.app.engine.presentation.OdpParser
import com.filevista.app.engine.spreadsheet.LegacyXlsParser
import com.filevista.app.engine.spreadsheet.OdsParser
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class FilePreviewRepository @JvmOverloads constructor(
    private val contentResolver: ContentResolver,
    private val cacheDir: File? = null
) {
    private var pdfUri: Uri? = null
    private var pdfDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null

    private class SizeLimitedInputStream(
        input: InputStream,
        private val maxBytes: Long,
        private val errorMessage: String
    ) : FilterInputStream(input) {
        private var bytesRead: Long = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) {
                bytesRead++
                if (bytesRead > maxBytes) throw IOException(errorMessage)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) {
                bytesRead += count
                if (bytesRead > maxBytes) throw IOException(errorMessage)
            }
            return count
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0) {
                bytesRead += skipped
                if (bytesRead > maxBytes) throw IOException(errorMessage)
            }
            return skipped
        }
    }

    fun load(file: FileItem): PreviewContent {
        val uri = parseContentUri(file.uriString)
        val effectiveMime = file.mimeType ?: safeGetType(uri)
        return when (FilePreviewRouter.route(file.name, effectiveMime)) {
            PreviewKind.PDF -> renderPdfPage(uri, 0)
            PreviewKind.DOCX -> readDocx(uri, file.sizeBytes)
            PreviewKind.ODT -> readOdt(uri, file.sizeBytes)
            PreviewKind.RTF -> readRtf(uri, file.sizeBytes)
            PreviewKind.DOC -> readDoc(uri, file.sizeBytes)
            PreviewKind.XLSX -> readXlsx(uri, file.sizeBytes)
            PreviewKind.ODS -> readOds(uri, file.sizeBytes)
            PreviewKind.XLS -> readXls(uri, file.sizeBytes)
            PreviewKind.PPTX -> readPptx(uri, file.sizeBytes)
            PreviewKind.ODP -> readOdp(uri, file.sizeBytes)
            PreviewKind.PPT -> readPpt(uri, file.sizeBytes)
            PreviewKind.TEXT -> readText(uri, "TEXT", file.sizeBytes)
            PreviewKind.MARKDOWN -> readText(uri, "Markdown", file.sizeBytes)
            PreviewKind.JSON -> readJson(uri, file.sizeBytes)
            PreviewKind.CSV -> readCsv(uri, file.sizeBytes)
            PreviewKind.HTML -> readHtml(uri)
            PreviewKind.XML -> readText(uri, "XML", file.sizeBytes)
            PreviewKind.CODE -> readText(uri, file.fileType.displayName, file.sizeBytes)
            PreviewKind.IMAGE -> readImage(uri, file.name, effectiveMime, file.sizeBytes)
            PreviewKind.SVG -> readSvg(uri, file.sizeBytes)
            PreviewKind.UNSUPPORTED -> loadWithMagicByteSniff(uri, file)
        }
    }

    private fun loadWithMagicByteSniff(uri: Uri, file: FileItem): PreviewContent {
        val header = openInputStreamSafely(uri, "Unable to open this file.").use { stream ->
            readHeaderBytes(stream, MagicBytesSniffer.MAX_SNIFF_BYTES)
        }
        val sniff = MagicBytesSniffer.sniff(header)
        return when (sniff.format) {
            SniffedFormat.PDF -> renderPdfPage(uri, 0)
            SniffedFormat.RTF -> readRtf(uri, file.sizeBytes)
            SniffedFormat.PNG -> readImage(uri, file.name, "image/png", file.sizeBytes)
            SniffedFormat.JPEG -> readImage(uri, file.name, "image/jpeg", file.sizeBytes)
            SniffedFormat.WEBP -> readImage(uri, file.name, "image/webp", file.sizeBytes)
            SniffedFormat.GIF -> readImage(uri, file.name, "image/gif", file.sizeBytes)
            SniffedFormat.BMP -> readImage(uri, file.name, "image/bmp", file.sizeBytes)
            SniffedFormat.SVG -> readSvg(uri, file.sizeBytes)
            SniffedFormat.HTML -> readHtml(uri)
            SniffedFormat.XML -> readText(uri, "XML")
            SniffedFormat.ZIP_CONTAINER -> {
                val detected = sniffZipPreviewKind(uri, file.sizeBytes)
                    ?: throw IOException("This file type cannot be previewed.")
                if (sniff.isPasswordProtected) {
                    throw IOException("This document is password-protected and cannot be previewed.")
                }
                when (detected) {
                    PreviewKind.DOCX -> readDocx(uri, file.sizeBytes)
                    PreviewKind.XLSX -> readXlsx(uri, file.sizeBytes)
                    PreviewKind.PPTX -> readPptx(uri, file.sizeBytes)
                    PreviewKind.ODT -> readOdt(uri, file.sizeBytes)
                    PreviewKind.ODS -> readOds(uri, file.sizeBytes)
                    PreviewKind.ODP -> readOdp(uri, file.sizeBytes)
                    else -> throw IOException("This file type cannot be previewed.")
                }
            }
            SniffedFormat.OLE2_LEGACY_OFFICE -> loadSniffedOle2(uri, file.sizeBytes)
            SniffedFormat.TEXT_OR_UNKNOWN,
            SniffedFormat.EMPTY -> throw IOException("This file type cannot be previewed.")
        }
    }

    private fun loadSniffedOle2(uri: Uri, sizeBytes: Long): PreviewContent {
        ensureOoxmlSizeLimit(sizeBytes)
        val bounded = readOfficeBytes(uri, "Unable to open this Office document.")
        val container = Ole2Container.open(bounded)
        if (container.isEncryptedOoxmlPackage()) {
            throw IOException("This document is password-protected and cannot be previewed.")
        }
        return when {
            container.hasStream("WordDocument") -> LegacyDocParser.parse(bounded)
            container.hasStream("Workbook") || container.hasStream("Book") -> LegacyXlsParser.parse(bounded)
            container.hasStream("PowerPoint Document") || container.listStreamNames().any { name ->
                name.replace("\u0000", "").trim().equals("PowerPoint Document", ignoreCase = true)
            } -> LegacyPptParser.parse(bounded)
            else -> throw IOException("This file type cannot be previewed.")
        }
    }

    private fun sniffZipPreviewKind(uri: Uri, sizeBytes: Long): PreviewKind? {
        ensureOoxmlSizeLimit(sizeBytes)
        return try {
            val raw = openInputStreamSafely(uri, "Unable to open this file.")
            SizeLimitedInputStream(
                input = raw,
                maxBytes = MAX_OOXML_FILE_BYTES,
                errorMessage = OOXML_SIZE_LIMIT_MESSAGE
            ).use { limited ->
                ZipInputStream(limited).use { zip ->
                    var seen = 0
                    var hasWordDir = false
                    var hasXlDir = false
                    var hasPptDir = false
                    var contentXmlHead: String? = null
                    while (seen < MAX_SNIFF_ZIP_ENTRIES) {
                        val entry = zip.nextEntry ?: break
                        seen++
                        if (entry.compressedSize > 0L &&
                            entry.size > 128L * 1024L &&
                            entry.size / entry.compressedSize > OoxmlSupport.DEFAULT_MAX_COMPRESSION_RATIO
                        ) {
                            return null
                        }
                        val name = entry.name.trimStart('/')
                        when {
                            name == "word/document.xml" -> return PreviewKind.DOCX
                            name == "xl/workbook.xml" -> return PreviewKind.XLSX
                            name == "ppt/presentation.xml" -> return PreviewKind.PPTX
                            name == "mimetype" -> {
                                val mimeBytes = readHeaderBytes(zip, 128)
                                val mime = String(mimeBytes, Charsets.US_ASCII).trim().lowercase(Locale.ROOT)
                                when {
                                    mime.contains("vnd.oasis.opendocument.text") -> return PreviewKind.ODT
                                    mime.contains("vnd.oasis.opendocument.spreadsheet") -> return PreviewKind.ODS
                                    mime.contains("vnd.oasis.opendocument.presentation") -> return PreviewKind.ODP
                                }
                            }
                            name == "content.xml" -> {
                                val xmlBytes = readHeaderBytes(zip, 4_096)
                                contentXmlHead = String(xmlBytes, Charsets.UTF_8).lowercase(Locale.ROOT)
                            }
                            name.startsWith("word/") -> hasWordDir = true
                            name.startsWith("xl/") -> hasXlDir = true
                            name.startsWith("ppt/") -> hasPptDir = true
                        }
                        zip.closeEntry()
                    }
                    when {
                        contentXmlHead?.contains("<office:text") == true -> PreviewKind.ODT
                        contentXmlHead?.contains("<office:spreadsheet") == true -> PreviewKind.ODS
                        contentXmlHead?.contains("<office:presentation") == true -> PreviewKind.ODP
                        hasWordDir -> PreviewKind.DOCX
                        hasXlDir -> PreviewKind.XLSX
                        hasPptDir -> PreviewKind.PPTX
                        else -> null
                    }
                }
            }
        } catch (_: ZipException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    private fun readHeaderBytes(input: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == buffer.size) buffer else buffer.copyOf(total)
    }

    @JvmOverloads
    @Synchronized
    fun renderPdfPage(
        file: FileItem,
        pageIndex: Int,
        scaleMultiplier: Float = 1f
    ): PreviewContent.Pdf {
        return renderPdfPage(parseContentUri(file.uriString), pageIndex, scaleMultiplier)
    }

    @Synchronized
    private fun renderPdfPage(
        uri: Uri,
        pageIndex: Int,
        scaleMultiplier: Float = 1f
    ): PreviewContent.Pdf {
        val renderer = getPdfRenderer(uri)
        if (renderer.pageCount == 0) throw IOException("This PDF has no pages.")
        if (pageIndex !in 0 until renderer.pageCount) {
            throw IllegalArgumentException("The selected PDF page does not exist.")
        }
        val page = renderer.openPage(pageIndex)
        var bitmap: Bitmap? = null
        try {
            if (page.width <= 0 || page.height <= 0) {
                throw IOException("This PDF page has invalid dimensions.")
            }
            val targetScale = PDF_TARGET_RENDER_SCALE * scaleMultiplier.coerceIn(1f, 2.5f)
            val scale = min(
                targetScale,
                min(
                    MAX_PDF_RENDER_DIMENSION.toFloat() / page.width,
                    MAX_PDF_RENDER_DIMENSION.toFloat() / page.height
                )
            )
            var renderWidth = max(1, (page.width * scale).toInt())
            var renderHeight = max(1, (page.height * scale).toInt())
            val pixels = renderWidth.toLong() * renderHeight.toLong()
            if (pixels > MAX_PDF_BITMAP_PIXELS) {
                val factor = sqrt(MAX_PDF_BITMAP_PIXELS.toDouble() / pixels.toDouble())
                renderWidth = max(1, (renderWidth * factor).toInt())
                renderHeight = max(1, (renderHeight * factor).toInt())
            }
            val renderBuffer = Bitmap.createBitmap(
                renderWidth,
                renderHeight,
                Bitmap.Config.ARGB_8888
            )
            bitmap = renderBuffer
            renderBuffer.eraseColor(android.graphics.Color.WHITE)
            page.render(renderBuffer, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            // WHY: PdfRenderer requires ARGB_8888 as its native render target (passing RGB_565
            // throws IllegalArgumentException: Unsupported pixel format). Converting the opaque
            // white-backed page to RGB_565 halves retained RAM (~16.8 MB -> ~8.4 MB at the
            // 4.19 MP cap; ~4.5 MB -> ~2.3 MB for A4 at 1.5x) so the 28 MB ByteBudgetLruCache
            // holds 3 full pages smoothly without thrashing on every page turn.
            val stored = try {
                renderBuffer.copy(Bitmap.Config.RGB_565, false)
            } catch (_: OutOfMemoryError) {
                null
            }
            if (stored != null) {
                bitmap = stored
                recycleBitmap(renderBuffer)
                return PreviewContent.Pdf(stored, pageIndex, renderer.pageCount)
            }
            return PreviewContent.Pdf(renderBuffer, pageIndex, renderer.pageCount)
        } catch (error: Throwable) {
            recycleBitmap(bitmap)
            throw error
        } finally {
            page.close()
        }
    }

    @Synchronized
    private fun getPdfRenderer(uri: Uri): PdfRenderer {
        if (uri == pdfUri && pdfRenderer != null) {
            return pdfRenderer!!
        }
        closePdf()
        val descriptor = openFileDescriptorSafely(uri, "Unable to open this PDF.")
        try {
            val renderer = PdfRenderer(descriptor)
            pdfUri = uri
            pdfDescriptor = descriptor
            pdfRenderer = renderer
            return renderer
        } catch (error: Throwable) {
            try {
                descriptor.close()
            } catch (closeError: Throwable) {
                error.addSuppressed(closeError)
            }
            throw error
        }
    }

    @Synchronized
    fun resetPdf() {
        closePdf()
    }

    @Synchronized
    fun close() {
        closePdf()
    }

    @Synchronized
    fun closeAsync() {
        val renderer = pdfRenderer
        val descriptor = pdfDescriptor
        pdfRenderer = null
        pdfDescriptor = null
        pdfUri = null
        if (renderer == null && descriptor == null) return
        cleanupExecutor.execute {
            closeResourcesQuietly(renderer, descriptor)
        }
    }

    fun recycleBitmap(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    @Synchronized
    private fun closePdf() {
        val renderer = pdfRenderer
        val descriptor = pdfDescriptor
        pdfRenderer = null
        pdfDescriptor = null
        pdfUri = null
        closeResourcesQuietly(renderer, descriptor)
    }

    private fun readDocx(uri: Uri, sizeBytes: Long): PreviewContent.Docx {
        ensureOoxmlSizeLimit(sizeBytes)
        tryNativeDocx(uri, sizeBytes)?.let { return it }
        val input = openInputStreamSafely(uri, "Unable to open this DOCX document.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { DocxParser.parse(it) }
    }

    private fun readOdt(uri: Uri, sizeBytes: Long): PreviewContent.Docx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = openInputStreamSafely(uri, "Unable to open this ODT document.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { OdtParser.parse(it) }
    }

    private fun readRtf(uri: Uri, sizeBytes: Long): PreviewContent.Docx {
        if (sizeBytes > MAX_RTF_FILE_BYTES) {
            throw IOException(RTF_SIZE_LIMIT_MESSAGE)
        }
        val input = openInputStreamSafely(uri, "Unable to open this RTF document.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_RTF_FILE_BYTES,
            errorMessage = RTF_SIZE_LIMIT_MESSAGE
        ).use { RtfParser.parse(it) }
    }

    private fun readDoc(uri: Uri, sizeBytes: Long): PreviewContent.Docx {
        ensureOoxmlSizeLimit(sizeBytes)
        val bounded = readOfficeBytes(uri, "Unable to open this DOC document.")
        val sniff = MagicBytesSniffer.sniff(bounded)
        return when (sniff.format) {
            SniffedFormat.ZIP_CONTAINER -> {
                if (hasZipEntry(bounded, "content.xml")) {
                    OdtParser.parse(ByteArrayInputStream(bounded))
                } else {
                    DocxParser.parse(ByteArrayInputStream(bounded))
                }
            }
            SniffedFormat.RTF -> {
                if (bounded.size.toLong() > MAX_RTF_FILE_BYTES) {
                    throw IOException(RTF_SIZE_LIMIT_MESSAGE)
                }
                RtfParser.parse(ByteArrayInputStream(bounded))
            }
            else -> LegacyDocParser.parse(bounded)
        }
    }

    private fun readXlsx(uri: Uri, sizeBytes: Long): PreviewContent.Xlsx {
        ensureOoxmlSizeLimit(sizeBytes)
        tryNativeSpreadsheet(uri, "xlsx", sizeBytes)?.let { return it }
        val input = openInputStreamSafely(uri, "Unable to open this XLSX workbook.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { XlsxParser.parse(it) }
    }

    private fun readOds(uri: Uri, sizeBytes: Long): PreviewContent.Xlsx {
        ensureOoxmlSizeLimit(sizeBytes)
        tryNativeSpreadsheet(uri, "ods", sizeBytes)?.let { return it }
        val input = openInputStreamSafely(uri, "Unable to open this ODS spreadsheet.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { OdsParser.parse(it) }
    }

    private fun readXls(uri: Uri, sizeBytes: Long): PreviewContent.Xlsx {
        ensureOoxmlSizeLimit(sizeBytes)
        tryNativeSpreadsheet(uri, "xls", sizeBytes)?.let { return it }
        val bounded = readOfficeBytes(uri, "Unable to open this XLS workbook.")
        val sniff = MagicBytesSniffer.sniff(bounded)
        return if (sniff.format == SniffedFormat.ZIP_CONTAINER) {
            if (hasZipEntry(bounded, "content.xml")) {
                OdsParser.parse(ByteArrayInputStream(bounded))
            } else {
                XlsxParser.parse(ByteArrayInputStream(bounded))
            }
        } else {
            // Handles genuine OLE2 BIFF files plus SpreadsheetML XML, HTML table .xls, and delimited text.
            LegacyXlsParser.parse(bounded)
        }
    }

    private fun readPptx(uri: Uri, sizeBytes: Long): PreviewContent.Pptx {
        ensureOoxmlSizeLimit(sizeBytes)
        tryNativePptx(uri, sizeBytes)?.let { return it }
        val input = openInputStreamSafely(uri, "Unable to open this PPTX presentation.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { PptxParser.parse(it) }
    }

    private fun readOdp(uri: Uri, sizeBytes: Long): PreviewContent.Pptx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = openInputStreamSafely(uri, "Unable to open this ODP presentation.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { OdpParser.parse(it) }
    }

    private fun readPpt(uri: Uri, sizeBytes: Long): PreviewContent.Pptx {
        ensureOoxmlSizeLimit(sizeBytes)
        val bounded = readOfficeBytes(uri, "Unable to open this PPT presentation.")
        val sniff = MagicBytesSniffer.sniff(bounded)
        return if (sniff.format == SniffedFormat.ZIP_CONTAINER) {
            if (hasZipEntry(bounded, "content.xml")) {
                OdpParser.parse(ByteArrayInputStream(bounded))
            } else {
                PptxParser.parse(ByteArrayInputStream(bounded))
            }
        } else {
            LegacyPptParser.parse(bounded)
        }
    }

    private fun readOfficeBytes(uri: Uri, openErrorMessage: String): ByteArray {
        val input = openInputStreamSafely(uri, openErrorMessage)
        val bounded = SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { BoundedInputReader.read(it, MAX_OOXML_FILE_BYTES.toInt()) }
        if (bounded.truncated) {
            throw IOException(OOXML_SIZE_LIMIT_MESSAGE)
        }
        return bounded.bytes
    }

    private fun hasZipEntry(bytes: ByteArray, entryName: String): Boolean {
        return try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var seen = 0
                while (seen < 200) {
                    val entry = zip.nextEntry ?: break
                    seen++
                    if (entry.name.trimStart('/') == entryName) return true
                    zip.closeEntry()
                }
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun ensureOoxmlSizeLimit(sizeBytes: Long) {
        if (sizeBytes > MAX_OOXML_FILE_BYTES) {
            throw IOException(OOXML_SIZE_LIMIT_MESSAGE)
        }
    }

    private fun tryNativeSpreadsheet(
        uri: Uri,
        extension: String,
        sizeBytes: Long
    ): PreviewContent.Xlsx? {
        val dir = cacheDir ?: return null
        if (!NativeCoreBridge.isAvailable || sizeBytes > MAX_OOXML_FILE_BYTES) return null
        return NativeFileStaging.withStagedStream(
            cacheDir = dir,
            extension = extension,
            maxBytes = MAX_OOXML_FILE_BYTES,
            openStream = { openInputStreamSafely(uri, "Unable to open this spreadsheet.") },
            block = { staged -> NativeCoreBridge.parseSpreadsheet(staged.absolutePath) }
        )
    }

    private fun tryNativeDocx(uri: Uri, sizeBytes: Long): PreviewContent.Docx? {
        val dir = cacheDir ?: return null
        if (!NativeCoreBridge.isAvailable || sizeBytes > MAX_OOXML_FILE_BYTES) return null
        return NativeFileStaging.withStagedStream(
            cacheDir = dir,
            extension = "docx",
            maxBytes = MAX_OOXML_FILE_BYTES,
            openStream = { openInputStreamSafely(uri, "Unable to open this DOCX document.") },
            block = { staged -> NativeCoreBridge.parseDocx(staged.absolutePath) }
        )
    }

    private fun tryNativePptx(uri: Uri, sizeBytes: Long): PreviewContent.Pptx? {
        val dir = cacheDir ?: return null
        if (!NativeCoreBridge.isAvailable || sizeBytes > MAX_OOXML_FILE_BYTES) return null
        return NativeFileStaging.withStagedStream(
            cacheDir = dir,
            extension = "pptx",
            maxBytes = MAX_OOXML_FILE_BYTES,
            openStream = { openInputStreamSafely(uri, "Unable to open this PPTX presentation.") },
            block = { staged -> NativeCoreBridge.parsePptx(staged.absolutePath) }
        )
    }

    private fun tryNativeTextWindow(uri: Uri, sizeBytes: Long): NativeTextWindow? {
        val dir = cacheDir ?: return null
        if (!NativeCoreBridge.isAvailable || sizeBytes <= NATIVE_TEXT_THRESHOLD_BYTES) return null
        if (sizeBytes > MAX_NATIVE_TEXT_STAGE_BYTES) return null
        return NativeFileStaging.withStagedStream(
            cacheDir = dir,
            extension = "txt",
            maxBytes = MAX_NATIVE_TEXT_STAGE_BYTES,
            openStream = { openInputStreamSafely(uri, "Unable to open this file.") },
            block = { staged ->
                NativeCoreBridge.readTextWindow(
                    path = staged.absolutePath,
                    startLine = 0,
                    lineCount = NativeCoreBridge.DEFAULT_TEXT_LINES,
                    maxBytes = MAX_TEXT_BYTES
                )
            }
        )
    }

    private fun readText(uri: Uri, language: String, sizeBytes: Long = -1L): PreviewContent.Text {
        tryNativeTextWindow(uri, sizeBytes)?.let { window ->
            if (window.text.isNotBlank()) {
                val warning = if (window.truncated) {
                    "Large file (${window.totalLines} lines) · Showing first ${window.returnedLines} lines via native engine."
                } else {
                    null
                }
                return PreviewContent.Text(
                    value = window.text,
                    language = language,
                    truncated = window.truncated,
                    warning = warning
                )
            }
        }
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val text = decodeText(bounded.bytes, bounded.truncated)
        if (text.isBlank()) throw IOException("This file is empty.")
        return PreviewContent.Text(text, language, truncated = bounded.truncated)
    }

    private fun readJson(uri: Uri, sizeBytes: Long = -1L): PreviewContent.Text {
        tryNativeTextWindow(uri, sizeBytes)?.let { window ->
            if (window.text.isNotBlank()) {
                return PreviewContent.Text(
                    value = window.text,
                    language = "JSON",
                    truncated = window.truncated,
                    warning = if (window.truncated) {
                        "Large JSON file (${window.totalLines} lines) · Showing the beginning via native engine."
                    } else {
                        null
                    }
                )
            }
        }
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val source = decodeText(bounded.bytes, bounded.truncated)
        if (source.isBlank()) throw IOException("This file is empty.")
        if (bounded.truncated) {
            return PreviewContent.Text(
                source,
                "JSON",
                truncated = true,
                warning = "Large JSON file: showing the beginning only."
            )
        }

        // Phase 6B-1 (S0-B): JSONObject/JSONArray.toString(2) re-indents the document and can
        // emit an output string several times larger than the input, which then had to be laid
        // out in a single Text(). Only pretty-print small payloads; larger JSON is shown as its
        // bounded raw text so peak memory stays flat.
        if (bounded.bytes.size > MAX_JSON_PRETTY_PRINT_BYTES) {
            return PreviewContent.Text(source, "JSON")
        }

        return try {
            PreviewContent.Text(formatJson(source), "JSON")
        } catch (_: JSONException) {
            PreviewContent.Text(
                source,
                "JSON",
                warning = "This JSON is invalid; showing its original text."
            )
        }
    }

    private fun formatJson(source: String): String {
        var depth = 0
        var inString = false
        var escaped = false
        for (character in source) {
            if (inString) {
                if (escaped) escaped = false
                else if (character == '\\') escaped = true
                else if (character == '"') inString = false
            } else {
                when (character) {
                    '"' -> inString = true
                    '{', '[' -> {
                        depth++
                        if (depth > MAX_JSON_DEPTH) return source
                    }
                    '}', ']' -> {
                        depth--
                        if (depth < 0) return source
                    }
                }
            }
        }
        return when (source.trimStart().firstOrNull()) {
            '{' -> JSONObject(source).toString(2)
            '[' -> JSONArray(source).toString(2)
            else -> source
        }
    }

    private fun readCsv(uri: Uri, sizeBytes: Long = -1L): PreviewContent.Csv {
        tryNativeTextWindow(uri, sizeBytes)?.let { window ->
            if (window.text.isNotBlank()) {
                val result = CsvParser.parse(window.text, MAX_CSV_ROWS, MAX_CSV_COLUMNS)
                return PreviewContent.Csv(
                    rows = result.rows,
                    truncated = window.truncated || result.truncated
                )
            }
        }
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val source = decodeText(bounded.bytes, bounded.truncated)
        if (source.isBlank()) throw IOException("This file is empty.")
        val result = CsvParser.parse(source, MAX_CSV_ROWS, MAX_CSV_COLUMNS)
        return PreviewContent.Csv(
            rows = result.rows,
            truncated = bounded.truncated || result.truncated
        )
    }

    /**
     * Phase 6B-1 (S0-B): HTML is read through the same bounded 2 MB reader as every other
     * text kind ([MAX_TEXT_BYTES]), so a multi-megabyte document can never be processed in
     * full. Phase 7B: [extractHtmlText] replaces `Html.fromHtml` with a single-pass,
     * regex-free scanner, avoiding SpannableStringBuilder allocation and keeping the output
     * plain static text.
     */
    private fun readHtml(uri: Uri): PreviewContent.Text {
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val source = decodeText(bounded.bytes, bounded.truncated)
        if (source.isBlank()) throw IOException("This file is empty.")
        val text = extractHtmlText(source)
        return PreviewContent.Text(
            value = text.ifBlank { "This HTML document has no readable text." },
            language = null,
            truncated = bounded.truncated,
            warning = "HTML is shown as static text. Scripts and remote content are not run.",
            isHtml = true,
            rawHtmlSource = source
        )
    }

    private fun readImage(
        uri: Uri,
        fileName: String,
        mimeType: String?,
        sizeBytes: Long
    ): PreviewContent.Image {
        if (sizeBytes > MAX_IMAGE_BYTES) {
            throw IOException(IMAGE_SIZE_LIMIT_MESSAGE)
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openSizeLimitedImageStream(uri).use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("This image is corrupted or unsupported.")
        }

        val extension = fileName.substringAfterLast('.', "").lowercase()
        val normalizedMime = FileType.normalizeMimeType(mimeType)
        val isGif = extension == "gif" || normalizedMime == "image/gif"
        val isWebp = extension == "webp" || normalizedMime == "image/webp"
        val animated = isGif || (isWebp && detectAnimatedWebp(uri))
        val checkExif = extension in EXIF_EXTENSIONS || normalizedMime in EXIF_MIME_TYPES
        val supportsRegionDecode = !animated &&
            (extension in REGION_DECODE_EXTENSIONS || normalizedMime in REGION_DECODE_MIME_TYPES)
        val colorSpaceLabel = bounds.outColorSpace?.name?.replace("_", " ")
        val formatLabel = extension.uppercase(Locale.ROOT)
            .ifBlank { FileType.fromMimeType(normalizedMime).displayName }

        var orientationDegrees = 0
        var isFlipped = false
        var cameraMakeModel: String? = null
        var dateTaken: String? = null
        var iso: String? = null
        var aperture: String? = null
        var exposureTime: String? = null

        if (checkExif) {
            // Single SAF stream pass extracts orientation and camera EXIF fields together.
            runCatching {
                openSizeLimitedImageStream(uri).use { input ->
                    val exif = ExifInterface(input)
                    orientationDegrees = exif.rotationDegrees
                    isFlipped = exif.isFlipped
                    val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                    cameraMakeModel = when {
                        model.isNotEmpty() && make.isNotEmpty() &&
                            model.startsWith(make, ignoreCase = true) -> model
                        make.isNotEmpty() && model.isNotEmpty() -> "$make $model"
                        model.isNotEmpty() -> model
                        make.isNotEmpty() -> make
                        else -> null
                    }
                    dateTaken = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                        ?.takeIf { it.isNotBlank() }
                        ?: exif.getAttribute(ExifInterface.TAG_DATETIME)?.takeIf { it.isNotBlank() }
                    iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { "ISO $it" }
                    aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { raw ->
                            val f = raw.toDoubleOrNull()
                            if (f != null) String.format(Locale.US, "f/%.1f", f) else "f/$raw"
                        }
                    exposureTime = formatExposureTime(exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                }
            }.getOrElse { error ->
                if (error !is IOException && error !is RuntimeException) throw error
            }
        }

        val techMetadata = ImageTechMetadata(
            originalWidth = bounds.outWidth.coerceAtLeast(0),
            originalHeight = bounds.outHeight.coerceAtLeast(0),
            megapixels = formatMegapixels(bounds.outWidth, bounds.outHeight),
            formatLabel = formatLabel,
            colorSpaceLabel = colorSpaceLabel,
            fileSizeBytes = sizeBytes,
            orientationDegrees = orientationDegrees,
            cameraMakeModel = cameraMakeModel,
            dateTaken = dateTaken,
            iso = iso,
            aperture = aperture,
            exposureTime = exposureTime,
            isAnimated = animated,
            supportsLosslessRegionDecode = supportsRegionDecode
        )

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openSizeLimitedImageStream(uri).use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: throw IOException("Unable to decode this image.")

        if (orientationDegrees == 0 && !isFlipped) {
            return PreviewContent.Image(
                bitmap = decoded,
                animated = animated,
                sourceUri = uri.toString(),
                metadata = techMetadata,
                isFlipped = false
            )
        }

        val matrix = Matrix().apply {
            if (isFlipped) postScale(-1f, 1f)
            if (orientationDegrees != 0) postRotate(orientationDegrees.toFloat())
        }
        val corrected = try {
            Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                matrix,
                true
            )
        } catch (error: Throwable) {
            recycleBitmap(decoded)
            throw error
        }
        if (corrected !== decoded) {
            recycleBitmap(decoded)
        }
        return PreviewContent.Image(
            bitmap = corrected,
            animated = animated,
            sourceUri = uri.toString(),
            metadata = techMetadata,
            isFlipped = isFlipped
        )
    }

    private fun detectAnimatedWebp(uri: Uri): Boolean {
        return try {
            openSizeLimitedImageStream(uri).use { stream ->
                val header = ByteArray(32)
                val read = stream.read(header)
                if (read < 21) return false
                // RIFF....WEBP followed by VP8X chunk with animation bit (0x02) at offset 20.
                val isRiffWebp = header[0] == 'R'.code.toByte() &&
                    header[1] == 'I'.code.toByte() &&
                    header[2] == 'F'.code.toByte() &&
                    header[3] == 'F'.code.toByte() &&
                    header[8] == 'W'.code.toByte() &&
                    header[9] == 'E'.code.toByte() &&
                    header[10] == 'B'.code.toByte() &&
                    header[11] == 'P'.code.toByte()
                val isVp8x = header[12] == 'V'.code.toByte() &&
                    header[13] == 'P'.code.toByte() &&
                    header[14] == '8'.code.toByte() &&
                    header[15] == 'X'.code.toByte()
                isRiffWebp && isVp8x && ((header[20].toInt() and 0x02) != 0)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun openSizeLimitedImageStream(uri: Uri): InputStream {
        val raw = openInputStreamSafely(uri, "Unable to open this file.")
        return SizeLimitedInputStream(
            input = raw,
            maxBytes = MAX_IMAGE_BYTES.toLong(),
            errorMessage = IMAGE_SIZE_LIMIT_MESSAGE
        )
    }

    private fun openInputStreamSafely(uri: Uri, nullErrorMessage: String): InputStream {
        val stream = try {
            contentResolver.openInputStream(uri)
        } catch (error: SecurityException) {
            throw SecurityException(SAF_EXPIRED_MESSAGE, error)
        }
        return stream ?: throw IOException(nullErrorMessage)
    }

    private fun openFileDescriptorSafely(uri: Uri, nullErrorMessage: String): ParcelFileDescriptor {
        val descriptor = try {
            contentResolver.openFileDescriptor(uri, "r")
        } catch (error: SecurityException) {
            throw SecurityException(SAF_EXPIRED_MESSAGE, error)
        }
        return descriptor ?: throw IOException(nullErrorMessage)
    }

    private fun parseContentUri(uriString: String): Uri {
        val uri = try {
            Uri.parse(uriString)
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid document URI.", error)
        }
        if (!SafFileRepository.isContentUri(uri)) {
            throw SecurityException("Only content:// document URIs are supported.")
        }
        return uri
    }

    private fun safeGetType(uri: Uri): String? {
        return try {
            contentResolver.getType(uri)?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
    }

    /**
     * Studio 4 SVG loader: supports SVGs up to 10 MB via [VectorSvgSandbox].
     * Small/simple SVGs (`<= 256 KB` and `<= 1,500` primitives) also render a crisp
     * androidsvg bitmap for legacy PreviewContent.Image compatibility, while attaching
     * sanitized offline HTML for infinite vector zoom. Complex or large SVGs
     * (`256 KB..10 MB` or `> 1,500` tags) return [PreviewContent.Svg] directly with
     * zero software rasterization stall.
     */
    private fun readSvg(uri: Uri, sizeBytes: Long): PreviewContent {
        if (sizeBytes > VectorSvgSandbox.MAX_SVG_SANDBOX_BYTES) {
            throw IOException("This SVG exceeds the 10 MB safe preview size limit.")
        }
        val bounded = readBounded(uri, VectorSvgSandbox.MAX_SVG_SANDBOX_BYTES)
        if (bounded.truncated) {
            throw IOException("This SVG exceeds the 10 MB safe preview size limit.")
        }
        val rawSvg = decodeUtf8Bytes(bounded.bytes, truncated = false)
        if (!rawSvg.contains("<svg", ignoreCase = true)) {
            throw IOException("This SVG is invalid or unsupported.")
        }

        val sanitizedSvg = VectorSvgSandbox.sanitizeSvg(rawSvg)
        val offlineHtml = VectorSvgSandbox.wrapInOfflineHtml(sanitizedSvg)
        val canRasterizeSimple = bounded.bytes.size <= VectorSvgSandbox.MAX_SVG_SIMPLE_RASTER_BYTES &&
            countSvgPrimitiveTags(bounded.bytes) <= VectorSvgSandbox.MAX_SVG_SIMPLE_PRIMITIVE_TAGS

        val (parsedW, parsedH) = VectorSvgSandbox.parseDimensions(sanitizedSvg)
        if (!canRasterizeSimple) {
            val metadata = ImageTechMetadata(
                originalWidth = parsedW,
                originalHeight = parsedH,
                megapixels = formatMegapixels(parsedW, parsedH),
                formatLabel = "SVG",
                colorSpaceLabel = "Vector",
                fileSizeBytes = if (sizeBytes > 0L) sizeBytes else bounded.bytes.size.toLong(),
                orientationDegrees = 0,
                isAnimated = false,
                supportsLosslessRegionDecode = false
            )
            return PreviewContent.Svg(
                sanitizedHtml = offlineHtml,
                metadata = metadata,
                sourceUri = uri.toString()
            )
        }

        val svg = try {
            SVG.setInternalEntitiesEnabled(false)
            SVG.getFromInputStream(ByteArrayInputStream(bounded.bytes))
        } catch (error: SVGParseException) {
            throw IOException("This SVG is invalid or unsupported.", error)
        }
        val viewBox = svg.documentViewBox
        val width = svg.documentWidth.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.width()?.takeIf { it.isFinite() && it > 0f }
            ?: parsedW.takeIf { it > 0 }?.toFloat()
            ?: 512f
        val height = svg.documentHeight.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.height()?.takeIf { it.isFinite() && it > 0f }
            ?: parsedH.takeIf { it > 0 }?.toFloat()
            ?: 512f
        val scale = min(
            MAX_SVG_RENDER_DIMENSION / width,
            MAX_SVG_RENDER_DIMENSION / height
        ).coerceAtMost(1f)
        var renderWidth = max(1, (width * scale).toInt())
        var renderHeight = max(1, (height * scale).toInt())
        val pixels = renderWidth.toLong() * renderHeight
        if (pixels > MAX_BITMAP_PIXELS) {
            val factor = sqrt(MAX_BITMAP_PIXELS.toDouble() / pixels)
            renderWidth = max(1, (renderWidth * factor).toInt())
            renderHeight = max(1, (renderHeight * factor).toInt())
        }
        val bitmap = Bitmap.createBitmap(
            renderWidth,
            renderHeight,
            Bitmap.Config.ARGB_8888
        )
        try {
            svg.renderToCanvas(Canvas(bitmap), RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()))
        } catch (error: Throwable) {
            recycleBitmap(bitmap)
            throw error
        }
        val metadata = ImageTechMetadata(
            originalWidth = width.toInt(),
            originalHeight = height.toInt(),
            megapixels = formatMegapixels(width.toInt(), height.toInt()),
            formatLabel = "SVG",
            colorSpaceLabel = "Vector",
            fileSizeBytes = if (sizeBytes > 0L) sizeBytes else bounded.bytes.size.toLong(),
            orientationDegrees = 0,
            isAnimated = false,
            supportsLosslessRegionDecode = false
        )
        return PreviewContent.Image(
            bitmap = bitmap,
            animated = false,
            sourceUri = uri.toString(),
            metadata = metadata,
            sanitizedSvgHtml = offlineHtml
        )
    }

    private fun readBounded(uri: Uri, limit: Int): BoundedInputReader.Result {
        val input = openInputStreamSafely(uri, "Unable to open this file.")
        return input.use { stream -> BoundedInputReader.read(stream, limit) }
    }

    private fun decodeText(bytes: ByteArray, truncated: Boolean = false): String {
        return decodeUtf8Bytes(bytes, truncated)
    }

    companion object {
        private val EXIF_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val EXIF_MIME_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/x-png", "image/webp")
        private val REGION_DECODE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val REGION_DECODE_MIME_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/x-png", "image/webp")

        /** Phase 7B: HTML sections whose contents are never rendered as preview text. */
        private val HTML_SKIP_CONTENT_TAGS = setOf("script", "style", "head")

        /** Phase 7B: tags that create a visual line/paragraph break in extracted text. */
        private val HTML_BREAK_TAGS = setOf(
            "p", "br", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "li", "tr", "blockquote", "pre", "hr"
        )
        private const val MAX_HTML_NEWLINES = 2
        private const val MAX_UNICODE_CODE_POINT = 0x10FFFFL
        private const val NON_BREAKING_SPACE_CODE_POINT = 0xA0

        /**
         * Vector-primitive opening tags counted by [countSvgPrimitiveTags] before an SVG is
         * handed to androidsvg. `<line>` is matched with a name-boundary check so it can never
         * accidentally match `<linearGradient>`.
         */
        private val SVG_PRIMITIVE_TAGS: List<ByteArray> = listOf(
            "path".toByteArray(Charsets.US_ASCII),
            "rect".toByteArray(Charsets.US_ASCII),
            "circle".toByteArray(Charsets.US_ASCII),
            "polygon".toByteArray(Charsets.US_ASCII),
            "polyline".toByteArray(Charsets.US_ASCII),
            "ellipse".toByteArray(Charsets.US_ASCII),
            "line".toByteArray(Charsets.US_ASCII)
        )
        private const val SVG_TAG_OPEN_BYTE = 0x3C // '<'

        private const val MAX_TEXT_BYTES = 2 * 1024 * 1024
        private const val NATIVE_TEXT_THRESHOLD_BYTES = 512L * 1024L
        private const val MAX_NATIVE_TEXT_STAGE_BYTES = 100L * 1024L * 1024L

        /** Phase 6B-1 (S0-B): pretty-printing is opt-in only for JSON up to this size, because
         * `JSONObject.toString(2)` can emit several times the input length.
         */
        private const val MAX_JSON_PRETTY_PRINT_BYTES = 64 * 1024

        /** Studio 4: software SVG rasterization cap (bigger SVGs use hardened offline WebView). */
        private const val MAX_SVG_RENDER_DIMENSION = 1536

        private const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
        private const val MAX_OOXML_FILE_BYTES = 25L * 1024 * 1024
        private const val MAX_RTF_FILE_BYTES = 10L * 1024 * 1024
        private const val PDF_TARGET_RENDER_SCALE = 1.5f
        private const val MAX_PDF_RENDER_DIMENSION = 2048
        private const val MAX_PDF_BITMAP_PIXELS = 4_194_304L
        private const val MAX_RENDER_DIMENSION = 2048
        private const val MAX_BITMAP_PIXELS = 4_194_304L
        private const val MAX_CSV_ROWS = 200
        private const val MAX_CSV_COLUMNS = 24
        private const val MAX_JSON_DEPTH = 64
        private const val MAX_SNIFF_ZIP_ENTRIES = 200
        internal const val SAF_EXPIRED_MESSAGE = "File access expired — please reopen the file."
        private const val OOXML_SIZE_LIMIT_MESSAGE = "This document exceeds the 25 MB safe preview size limit."
        private const val RTF_SIZE_LIMIT_MESSAGE = "This RTF document exceeds the 10 MB safe preview size limit."
        private const val IMAGE_SIZE_LIMIT_MESSAGE = "This image exceeds the 32 MB safe preview size limit."

        private val cleanupExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "FilePreviewCleanup").apply { isDaemon = true }
        }

        private fun closeResourcesQuietly(
            renderer: PdfRenderer?,
            descriptor: ParcelFileDescriptor?
        ) {
            try {
                renderer?.close()
            } catch (_: Exception) {
                // Ignore close failures on cleanup.
            } finally {
                try {
                    descriptor?.close()
                } catch (_: Exception) {
                    // Ignore descriptor close failures on cleanup.
                }
            }
        }

        internal fun trimIncompleteTrailingUtf8(bytes: ByteArray): ByteArray {
            if (bytes.isEmpty()) return bytes
            var end = bytes.size
            var contCount = 0
            while (end > 0 && contCount < 3 && (bytes[end - 1].toInt() and 0xC0) == 0x80) {
                end--
                contCount++
            }
            if (end == 0) return bytes
            val leadIndex = end - 1
            val lead = bytes[leadIndex].toInt() and 0xFF
            val expectedLength = when {
                lead and 0x80 == 0 -> 1
                lead and 0xE0 == 0xC0 -> 2
                lead and 0xF0 == 0xE0 -> 3
                lead and 0xF8 == 0xF0 -> 4
                else -> return bytes
            }
            val available = bytes.size - leadIndex
            return if (available < expectedLength) bytes.copyOf(leadIndex) else bytes
        }

        internal fun decodeUtf8Bytes(bytes: ByteArray, truncated: Boolean = false): String {
            val effectiveBytes = if (truncated) trimIncompleteTrailingUtf8(bytes) else bytes
            val value = try {
                TextEditorCodec.decodeUtf8(effectiveBytes)
            } catch (error: CharacterCodingException) {
                throw IOException("This file is not valid UTF-8 and cannot be previewed.", error)
            }
            return value.removePrefix("\uFEFF")
        }

        /**
         * Phase 7B: single-pass, regex-free HTML-to-text extraction.
         *
         * Content inside `script`, `style`, `head` and comments is discarded. Block and break
         * tags emit a newline, all other tags are dropped, and common named/numeric entities
         * are decoded. The scan never revisits source characters, so it stays O(n) over the
         * already-bounded 2 MB preview payload.
         */
        internal fun extractHtmlText(source: String): String {
            if (source.isEmpty()) return ""
            val output = StringBuilder(source.length.coerceAtMost(MAX_TEXT_BYTES))
            var index = 0
            val length = source.length
            while (index < length) {
                val character = source[index]
                when {
                    character == '<' -> {
                        if (source.startsWith("<!--", index)) {
                            val commentEnd = source.indexOf("-->", index + 4)
                            if (commentEnd < 0) break
                            index = commentEnd + 3
                            continue
                        }
                        val tag = parseHtmlTag(source, index)
                        if (tag == null) {
                            output.append('<')
                            index++
                            continue
                        }
                        index = tag.endExclusive
                        if (!tag.closing && !tag.selfClosing && tag.name in HTML_SKIP_CONTENT_TAGS) {
                            index = skipHtmlRawText(source, index, tag.name)
                            continue
                        }
                        if (tag.name in HTML_BREAK_TAGS) {
                            appendHtmlNewline(output)
                        }
                    }
                    character == '&' -> {
                        val entityEnd = findHtmlEntityEnd(source, index + 1)
                        val decoded = if (entityEnd >= 0) {
                            decodeHtmlEntity(source.substring(index + 1, entityEnd))
                        } else {
                            null
                        }
                        if (decoded != null) {
                            output.append(decoded)
                            index = entityEnd + 1
                        } else {
                            output.append('&')
                            index++
                        }
                    }
                    character == '\r' -> {
                        appendHtmlNewline(output)
                        index += if (index + 1 < length && source[index + 1] == '\n') 2 else 1
                    }
                    character == '\n' -> {
                        appendHtmlNewline(output)
                        index++
                    }
                    else -> {
                        output.append(character)
                        index++
                    }
                }
            }
            return output.toString().trim()
        }

        private data class HtmlTag(
            val name: String,
            val closing: Boolean,
            val selfClosing: Boolean,
            val endExclusive: Int
        )

        /**
         * Parses one tag starting at [start] (`<`). Returns `null` when the character run is
         * not a tag (for example `1 < 2`), so the caller can keep the literal `<`.
         */
        private fun parseHtmlTag(source: String, start: Int): HtmlTag? {
            var cursor = start + 1
            if (cursor >= source.length) return null
            var closing = false
            if (source[cursor] == '/') {
                closing = true
                cursor++
            }
            if (cursor >= source.length) return null
            val first = source[cursor]
            if (!isHtmlAsciiLetter(first)) {
                if (!closing && (first == '!' || first == '?')) {
                    val end = findHtmlTagEnd(source, cursor + 1)
                    return if (end < 0) {
                        HtmlTag("", closing = false, selfClosing = true, endExclusive = source.length)
                    } else {
                        HtmlTag("", closing = false, selfClosing = true, endExclusive = end + 1)
                    }
                }
                return null
            }
            val nameStart = cursor
            while (cursor < source.length && isHtmlTagNameChar(source[cursor])) {
                cursor++
            }
            val name = source.substring(nameStart, cursor).lowercase(Locale.ROOT)
            val end = findHtmlTagEnd(source, cursor)
            if (end < 0) {
                // Unclosed tag: consume the remainder safely instead of looping forever.
                return HtmlTag(name, closing, selfClosing = false, endExclusive = source.length)
            }
            var lastContentIndex = end - 1
            while (lastContentIndex > start && source[lastContentIndex].isWhitespace()) {
                lastContentIndex--
            }
            val selfClosing = lastContentIndex > start && source[lastContentIndex] == '/'
            return HtmlTag(name, closing, selfClosing, end + 1)
        }

        /** Finds a tag's closing `>`, ignoring `>` characters inside quoted attributes. */
        private fun findHtmlTagEnd(source: String, from: Int): Int {
            var quote = '\u0000'
            var index = from
            while (index < source.length) {
                val character = source[index]
                if (quote != '\u0000') {
                    if (character == quote) quote = '\u0000'
                } else {
                    when (character) {
                        '"', '\'' -> quote = character
                        '>' -> return index
                    }
                }
                index++
            }
            return -1
        }

        /**
         * Skips raw text content up to the matching closing tag. If the document never closes
         * it, the remainder is discarded rather than leaking script/style/head text.
         */
        private fun skipHtmlRawText(source: String, from: Int, tagName: String): Int {
            var index = from
            while (index < source.length) {
                val open = source.indexOf('<', index)
                if (open < 0 || open + 1 >= source.length) return source.length
                if (source[open + 1] == '/') {
                    var nameStart = open + 2
                    while (nameStart < source.length && source[nameStart].isWhitespace()) {
                        nameStart++
                    }
                    if (source.regionMatches(nameStart, tagName, 0, tagName.length, ignoreCase = true)) {
                        val afterName = nameStart + tagName.length
                        if (afterName >= source.length || !isHtmlTagNameChar(source[afterName])) {
                            val end = findHtmlTagEnd(source, afterName)
                            return if (end < 0) source.length else end + 1
                        }
                    }
                }
                index = open + 1
            }
            return source.length
        }

        private fun findHtmlEntityEnd(source: String, from: Int): Int {
            val limit = minOf(source.length, from + 32)
            var index = from
            while (index < limit) {
                val character = source[index]
                if (character == ';') return index
                if (!isHtmlEntityChar(character)) return -1
                index++
            }
            return -1
        }

        private fun decodeHtmlEntity(entity: String): String? {
            if (entity.isEmpty()) return null
            if (entity[0] == '#') {
                val hexadecimal = entity.length > 1 && (entity[1] == 'x' || entity[1] == 'X')
                val radix = if (hexadecimal) 16 else 10
                val digitsStart = if (hexadecimal) 2 else 1
                if (digitsStart >= entity.length) return null
                var codePoint = 0L
                for (index in digitsStart until entity.length) {
                    val digit = Character.digit(entity[index], radix)
                    if (digit < 0) return null
                    codePoint = codePoint * radix + digit
                    if (codePoint > MAX_UNICODE_CODE_POINT) return null
                }
                val value = codePoint.toInt()
                if (value in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) return null
                return if (value == NON_BREAKING_SPACE_CODE_POINT) " " else String(Character.toChars(value))
            }
            return when (entity.lowercase(Locale.ROOT)) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> null
            }
        }

        /**
         * Appends a newline while keeping runs at two newlines maximum, so adjacent block
         * tags and blank source lines cannot create runaway vertical whitespace.
         */
        private fun appendHtmlNewline(output: StringBuilder) {
            if (output.isEmpty()) return
            var trailingNewlines = 0
            var index = output.length - 1
            while (index >= 0 && output[index] == '\n' && trailingNewlines < MAX_HTML_NEWLINES) {
                trailingNewlines++
                index--
            }
            if (trailingNewlines < MAX_HTML_NEWLINES) output.append('\n')
        }

        private fun isHtmlAsciiLetter(character: Char): Boolean =
            character in 'a'..'z' || character in 'A'..'Z'

        private fun isHtmlTagNameChar(character: Char): Boolean =
            isHtmlAsciiLetter(character) ||
                character in '0'..'9' ||
                character == '-' ||
                character == ':' ||
                character == '_' ||
                character == '.'

        private fun isHtmlEntityChar(character: Char): Boolean =
            character == '#' ||
                character in '0'..'9' ||
                character in 'a'..'z' ||
                character in 'A'..'Z'

        internal fun calculateInSampleSize(
            width: Int,
            height: Int,
            maxDim: Int = MAX_RENDER_DIMENSION,
            maxPixels: Long = MAX_BITMAP_PIXELS
        ): Int {
            if (width <= 0 || height <= 0 || maxDim <= 0 || maxPixels <= 0L) return 1
            var sample = 1
            while (
                (width + sample - 1) / sample > maxDim ||
                (height + sample - 1) / sample > maxDim ||
                ((width.toLong() + sample - 1) / sample) * ((height.toLong() + sample - 1) / sample) > maxPixels
            ) {
                if (sample >= (1 shl 30)) break
                sample *= 2
            }
            return sample
        }

        internal fun sampleSize(width: Int, height: Int): Int {
            return calculateInSampleSize(width, height, MAX_RENDER_DIMENSION, MAX_BITMAP_PIXELS)
        }

        /**
         * Counts SVG vector-primitive opening tags in an already-bounded source buffer.
         *
         * Phase 6B-1 (S0-C): a cheap linear pre-parse census that runs before androidsvg builds
         * a DOM, so dense artwork is rejected in milliseconds instead of rasterizing for tens of
         * seconds. Matching is case-insensitive (SVG element names are lowercase, but being
         * lenient only makes the guard stricter) and requires a name boundary after the tag so
         * `<line` can never match `<linearGradient`.
         */
        internal fun countSvgPrimitiveTags(bytes: ByteArray): Int {
            var count = 0
            var index = 0
            val limit = bytes.size - 1
            while (index < limit) {
                if ((bytes[index].toInt() and 0xFF) == SVG_TAG_OPEN_BYTE) {
                    for (tag in SVG_PRIMITIVE_TAGS) {
                        if (matchesSvgTagName(bytes, index + 1, bytes.size, tag)) {
                            count++
                            break
                        }
                    }
                }
                index++
            }
            return count
        }

        private fun matchesSvgTagName(
            bytes: ByteArray,
            offset: Int,
            end: Int,
            tag: ByteArray
        ): Boolean {
            if (offset + tag.size > end) return false
            for (position in tag.indices) {
                val actual = bytes[offset + position].toInt() and 0xFF
                val expected = tag[position].toInt() and 0xFF
                if (actual != expected &&
                    !(actual in 'A'.code..'Z'.code && expected == actual + 32) &&
                    !(actual in 'a'.code..'z'.code && expected == actual - 32)
                ) {
                    return false
                }
            }
            val boundary = offset + tag.size
            if (boundary >= end) return true
            return !isSvgNameByte(bytes[boundary].toInt() and 0xFF)
        }

        private fun isSvgNameByte(value: Int): Boolean =
            value in 'A'.code..'Z'.code ||
                value in 'a'.code..'z'.code ||
                value in '0'.code..'9'.code ||
                value == '_'.code ||
                value == '-'.code ||
                value == '.'.code ||
                value == ':'.code
    }
}
