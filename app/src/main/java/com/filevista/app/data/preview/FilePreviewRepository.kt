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
import android.text.Html
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGParseException
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

class FilePreviewRepository(
    private val contentResolver: ContentResolver
) {
    private var pdfUri: Uri? = null
    private var pdfDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null

    fun load(file: FileItem): PreviewContent {
        val uri = Uri.parse(file.uriString)
        val effectiveMime = file.mimeType ?: safeGetType(uri)
        return when (FilePreviewRouter.route(file.name, effectiveMime)) {
            PreviewKind.PDF -> renderPdfPage(uri, 0)
            PreviewKind.DOCX -> readDocx(uri, file.sizeBytes)
            PreviewKind.XLSX -> readXlsx(uri, file.sizeBytes)
            PreviewKind.PPTX -> readPptx(uri, file.sizeBytes)
            PreviewKind.TEXT -> readText(uri, "TEXT")
            PreviewKind.MARKDOWN -> readText(uri, "Markdown")
            PreviewKind.JSON -> readJson(uri)
            PreviewKind.CSV -> readCsv(uri)
            PreviewKind.HTML -> readHtml(uri)
            PreviewKind.XML -> readText(uri, "XML")
            PreviewKind.CODE -> readText(uri, file.fileType.displayName)
            PreviewKind.IMAGE -> readImage(uri, file.name, effectiveMime, file.sizeBytes)
            PreviewKind.SVG -> readSvg(uri)
            PreviewKind.UNSUPPORTED -> throw IOException("This file type cannot be previewed.")
        }
    }

    @Synchronized
    fun renderPdfPage(file: FileItem, pageIndex: Int): PreviewContent.Pdf {
        return renderPdfPage(Uri.parse(file.uriString), pageIndex)
    }

    @Synchronized
    private fun renderPdfPage(uri: Uri, pageIndex: Int): PreviewContent.Pdf {
        val renderer = getPdfRenderer(uri)
        if (renderer.pageCount == 0) throw IOException("This PDF has no pages.")
        if (pageIndex !in 0 until renderer.pageCount) {
            throw IllegalArgumentException("The selected PDF page does not exist.")
        }
        val page = renderer.openPage(pageIndex)
        try {
            val scale = min(
                MAX_RENDER_DIMENSION.toFloat() / page.width,
                MAX_RENDER_DIMENSION.toFloat() / page.height
            ).coerceAtMost(1f)
            val bitmap = Bitmap.createBitmap(
                max(1, (page.width * scale).toInt()),
                max(1, (page.height * scale).toInt()),
                Bitmap.Config.ARGB_8888
            )
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return PreviewContent.Pdf(bitmap, pageIndex, renderer.pageCount)
        } finally {
            page.close()
        }
    }

    @Synchronized
    private fun getPdfRenderer(uri: Uri): PdfRenderer {
        if (uri == pdfUri) return pdfRenderer
            ?: throw IOException("The PDF preview is no longer available.")
        closePdf()
        val descriptor = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Unable to open this PDF.")
        try {
            val renderer = PdfRenderer(descriptor)
            pdfUri = uri
            pdfDescriptor = descriptor
            pdfRenderer = renderer
            return renderer
        } catch (error: IOException) {
            descriptor.close()
            throw error
        } catch (error: IllegalArgumentException) {
            descriptor.close()
            throw error
        } catch (error: IllegalStateException) {
            descriptor.close()
            throw error
        } catch (error: SecurityException) {
            descriptor.close()
            throw error
        }
    }

    @Synchronized
    fun close() {
        closePdf()
    }

    @Synchronized
    private fun closePdf() {
        val renderer = pdfRenderer
        val descriptor = pdfDescriptor
        pdfRenderer = null
        pdfDescriptor = null
        pdfUri = null
        try {
            renderer?.close()
        } finally {
            descriptor?.close()
        }
    }

    private fun readDocx(uri: Uri, sizeBytes: Long): PreviewContent.Docx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this DOCX document.")
        return input.use { DocxParser.parse(it) }
    }

    private fun readXlsx(uri: Uri, sizeBytes: Long): PreviewContent.Xlsx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this XLSX workbook.")
        return input.use { XlsxParser.parse(it) }
    }

    private fun readPptx(uri: Uri, sizeBytes: Long): PreviewContent.Pptx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this PPTX presentation.")
        return input.use { PptxParser.parse(it) }
    }

    private fun ensureOoxmlSizeLimit(sizeBytes: Long) {
        if (sizeBytes > MAX_OOXML_FILE_BYTES) {
            throw IOException("This document exceeds the 25 MB safe preview size limit.")
        }
    }

    private fun readText(uri: Uri, language: String): PreviewContent.Text {
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val text = decodeText(bounded.bytes)
        if (text.isBlank()) throw IOException("This file is empty.")
        return PreviewContent.Text(text, language, truncated = bounded.truncated)
    }

    private fun readJson(uri: Uri): PreviewContent.Text {
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val source = decodeText(bounded.bytes)
        if (source.isBlank()) throw IOException("This file is empty.")
        if (bounded.truncated) {
            return PreviewContent.Text(
                source,
                "JSON",
                truncated = true,
                warning = "Large JSON file: showing the beginning only."
            )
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
        source.forEach { character ->
            if (inString) {
                if (escaped) escaped = false
                else if (character == '\\') escaped = true
                else if (character == '"') inString = false
            } else {
                when (character) {
                    '"' -> inString = true
                    '{', '[' -> depth++
                    '}', ']' -> depth--
                }
            }
            if (depth > MAX_JSON_DEPTH) return source
        }
        return when (source.trimStart().firstOrNull()) {
            '{' -> JSONObject(source).toString(2)
            '[' -> JSONArray(source).toString(2)
            else -> source
        }
    }

    private fun readCsv(uri: Uri): PreviewContent.Csv {
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val source = decodeText(bounded.bytes)
        if (source.isBlank()) throw IOException("This file is empty.")
        val result = CsvParser.parse(source, MAX_CSV_ROWS, MAX_CSV_COLUMNS)
        return PreviewContent.Csv(
            rows = result.rows,
            truncated = bounded.truncated || result.truncated
        )
    }

    private fun readHtml(uri: Uri): PreviewContent.Text {
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val source = decodeText(bounded.bytes)
        if (source.isBlank()) throw IOException("This file is empty.")
        val text = Html.fromHtml(source, Html.FROM_HTML_MODE_COMPACT).toString()
        return PreviewContent.Text(
            value = text.ifBlank { "This HTML document has no readable text." },
            language = null,
            truncated = bounded.truncated,
            warning = "HTML is shown as static text. Scripts and remote content are not run.",
            isHtml = true
        )
    }

    private fun readImage(
        uri: Uri,
        fileName: String,
        mimeType: String?,
        sizeBytes: Long
    ): PreviewContent.Image {
        if (sizeBytes > MAX_IMAGE_BYTES) {
            throw IOException("This image exceeds the 32 MB safe preview size limit.")
        }
        val bounded = readBounded(uri, MAX_IMAGE_BYTES)
        if (bounded.truncated) {
            throw IOException("This image exceeds the 32 MB safe preview size limit.")
        }
        val bytes = bounded.bytes
        if (bytes.isEmpty()) {
            throw IOException("This image file is empty.")
        }

        val extension = fileName.substringAfterLast('.', "").lowercase()
        val normalizedMime = FileType.normalizeMimeType(mimeType)
        val animated = extension == "gif" || normalizedMime == "image/gif"
        val checkExif = extension in EXIF_EXTENSIONS || normalizedMime in EXIF_MIME_TYPES
        val orientation = if (checkExif) {
            try {
                ByteArrayInputStream(bytes).use { input ->
                    val exif = ExifInterface(input)
                    exif.rotationDegrees to exif.isFlipped
                }
            } catch (_: IOException) {
                0 to false
            } catch (_: IllegalArgumentException) {
                0 to false
            }
        } else {
            0 to false
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("This image is corrupted or unsupported.")
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Unable to decode this image.")
        if (orientation.first == 0 && !orientation.second) {
            return PreviewContent.Image(decoded, animated)
        }
        val matrix = Matrix().apply {
            if (orientation.second) postScale(-1f, 1f)
            if (orientation.first != 0) postRotate(orientation.first.toFloat())
        }
        val corrected = Bitmap.createBitmap(
            decoded,
            0,
            0,
            decoded.width,
            decoded.height,
            matrix,
            true
        )
        if (corrected !== decoded) decoded.recycle()
        return PreviewContent.Image(corrected, animated)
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

    private fun readSvg(uri: Uri): PreviewContent.Image {
        val bounded = readBounded(uri, MAX_SVG_BYTES)
        if (bounded.truncated) throw IOException("This SVG exceeds the safe preview size limit.")
        val svg = try {
            SVG.setInternalEntitiesEnabled(false)
            SVG.getFromInputStream(ByteArrayInputStream(bounded.bytes))
        } catch (error: SVGParseException) {
            throw IOException("This SVG is invalid or unsupported.", error)
        }
        val viewBox = svg.documentViewBox
        val width = svg.documentWidth.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.width()?.takeIf { it.isFinite() && it > 0f }
            ?: 512f
        val height = svg.documentHeight.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.height()?.takeIf { it.isFinite() && it > 0f }
            ?: 512f
        val scale = min(
            MAX_RENDER_DIMENSION / width,
            MAX_RENDER_DIMENSION / height
        ).coerceAtMost(1f)
        val bitmap = Bitmap.createBitmap(
            max(1, (width * scale).toInt()),
            max(1, (height * scale).toInt()),
            Bitmap.Config.ARGB_8888
        )
        svg.renderToCanvas(Canvas(bitmap), RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()))
        return PreviewContent.Image(bitmap)
    }

    private fun readBounded(uri: Uri, limit: Int): BoundedInputReader.Result {
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this file.")
        return input.use { stream -> BoundedInputReader.read(stream, limit) }
    }

    private fun decodeText(bytes: ByteArray): String {
        val value = bytes.toString(Charsets.UTF_8)
        return value.removePrefix("\uFEFF")
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (
            width / sample > MAX_RENDER_DIMENSION ||
            height / sample > MAX_RENDER_DIMENSION ||
            width.toLong() / sample * (height.toLong() / sample) > MAX_BITMAP_PIXELS
        ) {
            sample = (sample * 2).coerceAtMost(1 shl 30)
        }
        return sample
    }

    private companion object {
        val EXIF_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        val EXIF_MIME_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/x-png", "image/webp")
        const val MAX_TEXT_BYTES = 512 * 1024
        const val MAX_SVG_BYTES = 3 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
        const val MAX_OOXML_FILE_BYTES = 25L * 1024 * 1024
        const val MAX_RENDER_DIMENSION = 2048
        const val MAX_BITMAP_PIXELS = 4_194_304L
        const val MAX_CSV_ROWS = 200
        const val MAX_CSV_COLUMNS = 24
        const val MAX_JSON_DEPTH = 64
    }
}
