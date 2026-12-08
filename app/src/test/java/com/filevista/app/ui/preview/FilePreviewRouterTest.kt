package com.filevista.app.ui.preview

import com.filevista.app.data.preview.FilePreviewRouter
import com.filevista.app.data.preview.PreviewKind
import com.filevista.app.data.model.FileType
import org.junit.Assert.assertEquals
import org.junit.Test

class FilePreviewRouterTest {
    @Test
    fun routesSupportedExtensionsToTheirPreviewComponents() {
        assertEquals(PreviewKind.PDF, FilePreviewRouter.route("report.PDF"))
        assertEquals(PreviewKind.TEXT, FilePreviewRouter.route("readme.txt"))
        assertEquals(PreviewKind.MARKDOWN, FilePreviewRouter.route("notes.md"))
        assertEquals(PreviewKind.JSON, FilePreviewRouter.route("data.json"))
        assertEquals(PreviewKind.CSV, FilePreviewRouter.route("table.csv"))
        assertEquals(PreviewKind.HTML, FilePreviewRouter.route("page.htm"))
        assertEquals(PreviewKind.XML, FilePreviewRouter.route("feed.xml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("app.sql"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("photo.jpeg"))
        assertEquals(PreviewKind.SVG, FilePreviewRouter.route("vector.svg"))
    }

    @Test
    fun treatsUnknownAndNonPreviewableTypesAsUnsupported() {
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("archive.zip"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("legacy.doc"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("legacy.xls"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("legacy.ppt"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("no-extension"))
    }

    @Test
    fun routesEveryRequestedExtensionAndDetectsNewFileTypes() {
        val expected = mapOf(
            "pdf" to PreviewKind.PDF,
            "docx" to PreviewKind.DOCX,
            "xlsx" to PreviewKind.XLSX,
            "pptx" to PreviewKind.PPTX,
            "txt" to PreviewKind.TEXT,
            "md" to PreviewKind.MARKDOWN,
            "json" to PreviewKind.JSON,
            "csv" to PreviewKind.CSV,
            "html" to PreviewKind.HTML,
            "htm" to PreviewKind.HTML,
            "xml" to PreviewKind.XML,
            "log" to PreviewKind.CODE,
            "js" to PreviewKind.CODE,
            "css" to PreviewKind.CODE,
            "py" to PreviewKind.CODE,
            "java" to PreviewKind.CODE,
            "kt" to PreviewKind.CODE,
            "sql" to PreviewKind.CODE,
            "jpg" to PreviewKind.IMAGE,
            "jpeg" to PreviewKind.IMAGE,
            "png" to PreviewKind.IMAGE,
            "webp" to PreviewKind.IMAGE,
            "gif" to PreviewKind.IMAGE,
            "bmp" to PreviewKind.IMAGE,
            "svg" to PreviewKind.SVG
        )

        expected.forEach { (extension, kind) ->
            assertEquals(kind, FilePreviewRouter.route("sample.$extension"))
        }
        assertEquals(FileType.CSS, FileType.fromFileName("sample.CSS"))
        assertEquals(FileType.SQL, FileType.fromFileName("sample.sql"))
        assertEquals(FileType.LOG, FileType.fromFileName("sample.log"))
        assertEquals(FileType.BMP, FileType.fromFileName("sample.bmp"))
        assertEquals(FileType.HTML, FileType.fromFileName("sample.htm"))
        assertEquals(FileType.DOCX, FileType.fromFileName("sample.docx"))
        assertEquals(FileType.XLSX, FileType.fromFileName("sample.xlsx"))
        assertEquals(FileType.PPTX, FileType.fromFileName("sample.pptx"))
    }

    @Test
    fun routesFilesWithMissingOrUnusualNamesUsingMimeType() {
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("image:12345", "image/jpeg"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("photo", "image/png"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("download.bin", "image/webp"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("anim", "image/gif"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("bitmap", "image/bmp"))
        assertEquals(PreviewKind.SVG, FilePreviewRouter.route("vector_item", "image/svg+xml"))
        assertEquals(PreviewKind.PDF, FilePreviewRouter.route("document", "application/pdf"))
        assertEquals(PreviewKind.TEXT, FilePreviewRouter.route("notes", "text/plain; charset=utf-8"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("IMG_001", "IMAGE/JPG"))
    }

    @Test
    fun keepsUnsupportedMimeTypesAndInvalidFilesAsUnsupported() {
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("clip", "video/mp4"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("song", "audio/mpeg"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("bundle", "application/zip"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("unknown", null))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("unknown", ""))
    }

    @Test
    fun resolvesFileTypeFromExtensionOrMimeFallback() {
        assertEquals(FileType.JPG, FileType.resolve("photo", "image/jpeg"))
        assertEquals(FileType.PNG, FileType.resolve("image:99", "image/png"))
        assertEquals(FileType.SVG, FileType.resolve("icon", "image/svg+xml"))
        assertEquals(FileType.PNG, FileType.resolve("image.png", "application/octet-stream"))
        assertEquals(FileType.UNKNOWN, FileType.resolve("no-extension", "application/octet-stream"))
    }
}
