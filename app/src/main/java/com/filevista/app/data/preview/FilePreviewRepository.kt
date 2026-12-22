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
import com.filevista.app.data.SafFileRepository
import com.filevista.app.data.editor.TextEditorCodec
import com.filevista.app.data.model.FileItem
import com.filevista.app.data.model.FileType
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class FilePreviewRepository(
    private val contentResolver: ContentResolver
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
        return renderPdfPage(parseContentUri(file.uriString), pageIndex)
    }

    @Synchronized
    private fun renderPdfPage(uri: Uri, pageIndex: Int): PreviewContent.Pdf {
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
            val scale = min(
                MAX_RENDER_DIMENSION.toFloat() / page.width,
                MAX_RENDER_DIMENSION.toFloat() / page.height
            ).coerceAtMost(1f)
            val created = Bitmap.createBitmap(
                max(1, (page.width * scale).toInt()),
                max(1, (page.height * scale).toInt()),
                Bitmap.Config.ARGB_8888
            )
            bitmap = created
            created.eraseColor(android.graphics.Color.WHITE)
            page.render(created, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return PreviewContent.Pdf(created, pageIndex, renderer.pageCount)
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
        val descriptor = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IOException("Unable to open this PDF.")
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
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this DOCX document.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { DocxParser.parse(it) }
    }

    private fun readXlsx(uri: Uri, sizeBytes: Long): PreviewContent.Xlsx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this XLSX workbook.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { XlsxParser.parse(it) }
    }

    private fun readPptx(uri: Uri, sizeBytes: Long): PreviewContent.Pptx {
        ensureOoxmlSizeLimit(sizeBytes)
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this PPTX presentation.")
        return SizeLimitedInputStream(
            input = input,
            maxBytes = MAX_OOXML_FILE_BYTES,
            errorMessage = OOXML_SIZE_LIMIT_MESSAGE
        ).use { PptxParser.parse(it) }
    }

    private fun ensureOoxmlSizeLimit(sizeBytes: Long) {
        if (sizeBytes > MAX_OOXML_FILE_BYTES) {
            throw IOException(OOXML_SIZE_LIMIT_MESSAGE)
        }
    }

    private fun readText(uri: Uri, language: String): PreviewContent.Text {
        val bounded = readBounded(uri, MAX_TEXT_BYTES)
        val text = decodeText(bounded.bytes, bounded.truncated)
        if (text.isBlank()) throw IOException("This file is empty.")
        return PreviewContent.Text(text, language, truncated = bounded.truncated)
    }

    private fun readJson(uri: Uri): PreviewContent.Text {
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

    private fun readCsv(uri: Uri): PreviewContent.Csv {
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
        val animated = extension == "gif" || normalizedMime == "image/gif"
        val checkExif = extension in EXIF_EXTENSIONS || normalizedMime in EXIF_MIME_TYPES
        val orientation = if (checkExif) {
            try {
                openSizeLimitedImageStream(uri).use { input ->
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

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openSizeLimitedImageStream(uri).use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: throw IOException("Unable to decode this image.")

        if (orientation.first == 0 && !orientation.second) {
            return PreviewContent.Image(decoded, animated)
        }

        val matrix = Matrix().apply {
            if (orientation.second) postScale(-1f, 1f)
            if (orientation.first != 0) postRotate(orientation.first.toFloat())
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
        return PreviewContent.Image(corrected, animated)
    }

    private fun openSizeLimitedImageStream(uri: Uri): InputStream {
        val raw = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this file.")
        return SizeLimitedInputStream(
            input = raw,
            maxBytes = MAX_IMAGE_BYTES.toLong(),
            errorMessage = IMAGE_SIZE_LIMIT_MESSAGE
        )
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
     * Phase 6B-1 (S0-C): androidsvg is a single-threaded, pure-CPU rasterizer with no
     * complexity or time guard, so a 3 MB SVG could block for 48s+ on a 4 GB device.
     *
     * Three bounds are now applied before any rasterization work starts:
     *  1. a 768 KB input ceiling ([MAX_SVG_PREVIEW_BYTES]);
     *  2. a vector-primitive census ([MAX_SVG_PRIMITIVE_TAGS]) that rejects dense artwork
     *     with a clear, actionable message instead of hanging;
     *  3. a 1536 px render cap plus the global [MAX_BITMAP_PIXELS] budget on the bitmap.
     */
    private fun readSvg(uri: Uri): PreviewContent.Image {
        val bounded = readBounded(uri, MAX_SVG_PREVIEW_BYTES)
        if (bounded.truncated) throw IOException("This SVG exceeds the safe preview size limit.")
        if (countSvgPrimitiveTags(bounded.bytes) > MAX_SVG_PRIMITIVE_TAGS) {
            throw IOException("This SVG is too complex to preview smoothly on this device.")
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
            ?: 512f
        val height = svg.documentHeight.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.height()?.takeIf { it.isFinite() && it > 0f }
            ?: 512f
        val scale = min(
            MAX_SVG_RENDER_DIMENSION / width,
            MAX_SVG_RENDER_DIMENSION / height
        ).coerceAtMost(1f)
        var renderWidth = max(1, (width * scale).toInt())
        var renderHeight = max(1, (height * scale).toInt())
        // The dimension cap alone keeps a square SVG at 1536*1536 (2.36 MP), but an extreme
        // aspect ratio could still exceed the shared bitmap pixel budget; clamp it explicitly.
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
        return PreviewContent.Image(bitmap)
    }

    private fun readBounded(uri: Uri, limit: Int): BoundedInputReader.Result {
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open this file.")
        return input.use { stream -> BoundedInputReader.read(stream, limit) }
    }

    private fun decodeText(bytes: ByteArray, truncated: Boolean = false): String {
        return decodeUtf8Bytes(bytes, truncated)
    }

    companion object {
        private val EXIF_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val EXIF_MIME_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/x-png", "image/webp")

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

        /**
         * Phase 6B-1 (S0-B): pretty-printing is opt-in only for JSON up to this size, because
         * `JSONObject.toString(2)` can emit several times the input length.
         */
        private const val MAX_JSON_PRETTY_PRINT_BYTES = 64 * 1024

        /** Phase 6B-1 (S0-C): SVG input ceiling. Was 3 MB, which rasterized for 48s+ on 4 GB devices. */
        private const val MAX_SVG_PREVIEW_BYTES = 768 * 1024

        /** Phase 6B-1 (S0-C): maximum vector primitives accepted before refusing to render. */
        private const val MAX_SVG_PRIMITIVE_TAGS = 3_500

        /** Phase 6B-1 (S0-C): SVG rasterization is capped tighter than raster images. */
        private const val MAX_SVG_RENDER_DIMENSION = 1536

        private const val MAX_IMAGE_BYTES = 32 * 1024 * 1024
        private const val MAX_OOXML_FILE_BYTES = 25L * 1024 * 1024
        private const val MAX_RENDER_DIMENSION = 2048
        private const val MAX_BITMAP_PIXELS = 4_194_304L
        private const val MAX_CSV_ROWS = 200
        private const val MAX_CSV_COLUMNS = 24
        private const val MAX_JSON_DEPTH = 64
        private const val OOXML_SIZE_LIMIT_MESSAGE = "This document exceeds the 25 MB safe preview size limit."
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
