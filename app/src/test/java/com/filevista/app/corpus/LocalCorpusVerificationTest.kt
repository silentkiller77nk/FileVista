package com.filevista.app.corpus

import com.filevista.app.core.format.MagicBytesSniffer
import com.filevista.app.core.format.SniffedFormat
import com.filevista.app.data.model.FileType
import com.filevista.app.data.preview.BoundedInputReader
import com.filevista.app.data.preview.CsvParser
import com.filevista.app.data.preview.DocxParser
import com.filevista.app.data.preview.FilePreviewRepository
import com.filevista.app.data.preview.FilePreviewRouter
import com.filevista.app.data.preview.PptxParser
import com.filevista.app.data.preview.PreviewContent
import com.filevista.app.data.preview.XlsxParser
import com.filevista.app.engine.code.StructuredParseResult
import com.filevista.app.engine.code.StructuredTreeParser
import com.filevista.app.engine.document.LegacyDocParser
import com.filevista.app.engine.document.OdtParser
import com.filevista.app.engine.document.RtfParser
import com.filevista.app.engine.image.VectorSvgSandbox
import com.filevista.app.engine.markup.OfflineHtmlSandbox
import com.filevista.app.engine.markup.XmlTreeParser
import com.filevista.app.engine.presentation.LegacyPptParser
import com.filevista.app.engine.presentation.OdpParser
import com.filevista.app.engine.spreadsheet.LegacyXlsParser
import com.filevista.app.engine.spreadsheet.OdsParser
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Env-gated corpus verification suite that runs FileVista's real compiled Kotlin parsers
 * against every non-ZIP file under `FILEVISTA_CORPUS_ROOT` (read-only).
 * Exits cleanly without error when `FILEVISTA_CORPUS_ROOT` is unset.
 */
class LocalCorpusVerificationTest {

    private companion object {
        const val ENV_CORPUS_ROOT = "FILEVISTA_CORPUS_ROOT"
        const val MAX_OFFICE_BYTES = 25 * 1024 * 1024
        const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    }

    @Test
    fun verifyLocalCorpusWithActualParsers() {
        val rootPath = System.getenv(ENV_CORPUS_ROOT)?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val rootDir = File(rootPath)
        assertTrue("FILEVISTA_CORPUS_ROOT does not exist or is not a directory: $rootPath", rootDir.isDirectory)

        val files = rootDir.walkTopDown()
            .filter { it.isFile && !it.extension.equals("zip", ignoreCase = true) }
            .sortedBy { it.relativeTo(rootDir).path.replace('\\', '/') }
            .toList()

        var passCount = 0
        var failCount = 0

        println("CORPUS_START total=${files.size}")
        for (file in files) {
            val relParent = file.parentFile?.relativeTo(rootDir)?.path?.replace('\\', '/').orEmpty()
                .ifBlank { "." }
            val sizeKb = String.format(Locale.US, "%.1f", file.length() / 1024.0)
            val startNs = System.nanoTime()
            try {
                val details = parseFileWithRealParser(file)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                passCount++
                println("[PASS] | $relParent | ${file.name} | ${sizeKb}KB | ${elapsedMs}ms | $details")
            } catch (error: Throwable) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                failCount++
                val topFrame = error.stackTrace
                    .firstOrNull { it.className.startsWith("com.filevista.") }
                    ?: error.stackTrace.firstOrNull()
                val frameText = if (topFrame != null) {
                    "${topFrame.className.substringAfterLast('.')}.${topFrame.methodName}:${topFrame.lineNumber}"
                } else {
                    "unknown"
                }
                val msg = (error.message ?: "").replace('\n', ' ').replace('\r', ' ').trim()
                println(
                    "[FAIL] | $relParent | ${file.name} | ${sizeKb}KB | ${elapsedMs}ms | " +
                        "${error.javaClass.simpleName}: $msg @ $frameText"
                )
            }
        }
        println("CORPUS_SUMMARY total=${files.size} pass=$passCount fail=$failCount")
        assertTrue("Expected at least one file under FILEVISTA_CORPUS_ROOT", files.isNotEmpty())
    }

    private fun parseFileWithRealParser(file: File): String {
        val ext = file.extension.lowercase(Locale.ROOT)
        return when (ext) {
            "doc" -> describeDocx(readDocLikeRepository(file))
            "xls" -> describeXlsx(readXlsLikeRepository(file))
            "ppt" -> describePptx(readPptLikeRepository(file))
            "docx" -> describeDocx(file.inputStream().use { DocxParser.parse(it) })
            "xlsx" -> describeXlsx(file.inputStream().use { XlsxParser.parse(it) })
            "pptx" -> describePptx(file.inputStream().use { PptxParser.parse(it) })
            "odt" -> describeDocx(file.inputStream().use { OdtParser.parse(it) })
            "ods" -> describeXlsx(file.inputStream().use { OdsParser.parse(it) })
            "odp" -> describePptx(file.inputStream().use { OdpParser.parse(it) })
            "rtf" -> describeDocx(file.inputStream().use { RtfParser.parse(it) })
            "csv" -> {
                val (text, truncated) = readBoundedText(file)
                val parsed = CsvParser.parse(text, maxRows = 500, maxColumns = 48)
                val cols = parsed.rows.maxOfOrNull { it.size } ?: 0
                "rows=${parsed.rows.size} maxCols=$cols truncated=${truncated || parsed.truncated}"
            }
            "xml" -> {
                val (text, truncated) = readBoundedText(file)
                val parsed = XmlTreeParser.parse(text)
                if (parsed.errorMessage != null) {
                    if (truncated) {
                        "bounded-text-ok chars=${text.length} truncated=true (tree skipped: ${parsed.errorMessage})"
                    } else {
                        throw IllegalStateException("XmlTreeParser error: ${parsed.errorMessage}")
                    }
                } else {
                    "roots=${parsed.roots.size} nodes=${parsed.totalNodes} truncated=${truncated || parsed.truncated}"
                }
            }
            "json" -> {
                val (text, truncated) = readBoundedText(file)
                when (val result = StructuredTreeParser.parseJson(text)) {
                    is StructuredParseResult.Success ->
                        "roots=${result.roots.size} nodes=${result.totalNodes} truncated=${truncated || result.truncated}"
                    is StructuredParseResult.Error ->
                        if (truncated) {
                            "bounded-text-ok chars=${text.length} truncated=true (tree skipped: ${result.message})"
                        } else {
                            throw IllegalStateException("StructuredTreeParser JSON error: ${result.message}")
                        }
                }
            }
            "yaml", "yml" -> {
                val (text, truncated) = readBoundedText(file)
                when (val result = StructuredTreeParser.parseYaml(text)) {
                    is StructuredParseResult.Success ->
                        "roots=${result.roots.size} nodes=${result.totalNodes} truncated=${truncated || result.truncated}"
                    is StructuredParseResult.Error ->
                        if (truncated) {
                            "bounded-text-ok chars=${text.length} truncated=true (tree skipped: ${result.message})"
                        } else {
                            throw IllegalStateException("StructuredTreeParser YAML error: ${result.message}")
                        }
                }
            }
            "svg" -> {
                val sniff = file.inputStream().use { MagicBytesSniffer.sniff(it) }
                val raw = file.readText(Charsets.UTF_8)
                val sanitized = VectorSvgSandbox.sanitizeSvg(raw)
                val wrapped = VectorSvgSandbox.wrapInOfflineHtml(sanitized)
                val (w, h) = VectorSvgSandbox.parseDimensions(sanitized)
                "sniff=${sniff.format} dims=${w}x${h} sanitizedChars=${sanitized.length} wrappedChars=${wrapped.length}"
            }
            "html", "htm" -> {
                val (text, truncated) = readBoundedText(file)
                val wrapped = OfflineHtmlSandbox.wrapOfflineHtml(text, isDarkTheme = false)
                val extracted = FilePreviewRepository.extractHtmlText(text)
                "extractedChars=${extracted.length} wrappedChars=${wrapped.length} truncated=$truncated"
            }
            "pdf", "png", "jpg", "jpeg", "webp", "gif", "bmp" -> {
                val sniff = file.inputStream().use { MagicBytesSniffer.sniff(it) }
                val expected = FilePreviewRouter.route(file.name, FileType.fromExtension(ext).mimeType)
                val ok = MagicBytesSniffer.matchesExpected(expected, sniff)
                if (!ok) {
                    throw IllegalStateException(
                        "Magic mismatch: expected=$expected sniff=${sniff.format} detail=${sniff.detail}"
                    )
                }
                "sniff=${sniff.format} encrypted=${sniff.isPasswordProtected} bytes=${file.length()}"
            }
            else -> {
                val sniff = file.inputStream().use { MagicBytesSniffer.sniff(it) }
                val (text, truncated) = readBoundedText(file)
                val lines = text.count { it == '\n' } + 1
                "sniff=${sniff.format} chars=${text.length} lines=$lines truncated=$truncated"
            }
        }
    }

    private fun readDocLikeRepository(file: File): PreviewContent.Docx {
        val bytes = readBoundedOfficeBytes(file)
        val sniff = MagicBytesSniffer.sniff(bytes)
        return when (sniff.format) {
            SniffedFormat.ZIP_CONTAINER -> {
                if (hasZipEntry(bytes, "content.xml")) {
                    OdtParser.parse(ByteArrayInputStream(bytes))
                } else {
                    DocxParser.parse(ByteArrayInputStream(bytes))
                }
            }
            SniffedFormat.RTF -> RtfParser.parse(ByteArrayInputStream(bytes))
            else -> LegacyDocParser.parse(bytes)
        }
    }

    private fun readXlsLikeRepository(file: File): PreviewContent.Xlsx {
        val bytes = readBoundedOfficeBytes(file)
        val sniff = MagicBytesSniffer.sniff(bytes)
        return if (sniff.format == SniffedFormat.ZIP_CONTAINER) {
            if (hasZipEntry(bytes, "content.xml")) {
                OdsParser.parse(ByteArrayInputStream(bytes))
            } else {
                XlsxParser.parse(ByteArrayInputStream(bytes))
            }
        } else {
            LegacyXlsParser.parse(bytes)
        }
    }

    private fun readPptLikeRepository(file: File): PreviewContent.Pptx {
        val bytes = readBoundedOfficeBytes(file)
        val sniff = MagicBytesSniffer.sniff(bytes)
        return if (sniff.format == SniffedFormat.ZIP_CONTAINER) {
            if (hasZipEntry(bytes, "content.xml")) {
                OdpParser.parse(ByteArrayInputStream(bytes))
            } else {
                PptxParser.parse(ByteArrayInputStream(bytes))
            }
        } else {
            LegacyPptParser.parse(bytes)
        }
    }

    private fun readBoundedOfficeBytes(file: File): ByteArray {
        val bounded = file.inputStream().use { BoundedInputReader.read(it, MAX_OFFICE_BYTES) }
        if (bounded.truncated) {
            throw IllegalStateException("File exceeds ${MAX_OFFICE_BYTES} byte safe office limit")
        }
        return bounded.bytes
    }

    private fun readBoundedText(file: File): Pair<String, Boolean> {
        val bounded = file.inputStream().use { BoundedInputReader.read(it, MAX_TEXT_BYTES) }
        val text = FilePreviewRepository.decodeUtf8Bytes(bounded.bytes, bounded.truncated)
        return text to bounded.truncated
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

    private fun describeDocx(content: PreviewContent.Docx): String =
        "blocks=${content.blocks.size} truncated=${content.truncated}"

    private fun describeXlsx(content: PreviewContent.Xlsx): String {
        val totalRows = content.sheets.sumOf { it.rows.size }
        val sheetNames = content.sheets.joinToString(",") { "${it.name}:${it.rows.size}r" }
        return "sheets=${content.sheets.size} totalRows=$totalRows [$sheetNames] truncated=${content.sheetsTruncated}"
    }

    private fun describePptx(content: PreviewContent.Pptx): String {
        val nonEmpty = content.slides.count { slide ->
            slide.groups.any { group -> group.text.isNotBlank() }
        }
        val notesCount = content.slides.count { !it.notes.isNullOrBlank() }
        val groupCount = content.slides.sumOf { it.groups.size }
        return "slides=${content.slides.size} nonEmpty=$nonEmpty groups=$groupCount withNotes=$notesCount truncated=${content.truncated}"
    }
}
