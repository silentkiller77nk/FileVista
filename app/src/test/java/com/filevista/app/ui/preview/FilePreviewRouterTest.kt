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
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("config.yaml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("compose.yml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("app.sql"))
        assertEquals(PreviewKind.IMAGE, FilePreviewRouter.route("photo.jpeg"))
        assertEquals(PreviewKind.SVG, FilePreviewRouter.route("vector.svg"))
    }

    @Test
    fun routesYamlExtensionsAndMimeTypesToCodePreview() {
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("settings.yaml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("ci.yml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("config", "application/x-yaml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("config", "application/yaml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("config", "text/yaml"))
        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("config", "text/x-yaml"))
        assertEquals(FileType.YAML, FileType.resolve("config.yaml", "application/octet-stream"))
        assertEquals(FileType.YAML, FileType.resolve("config.yml", null))
    }

    @Test
    fun routesOdtRtfAndDocExtensionsAndMimeTypes() {
        assertEquals(PreviewKind.ODT, FilePreviewRouter.route("notes.odt"))
        assertEquals(PreviewKind.ODT, FilePreviewRouter.route("doc", "application/vnd.oasis.opendocument.text"))
        assertEquals(PreviewKind.RTF, FilePreviewRouter.route("memo.rtf"))
        assertEquals(PreviewKind.RTF, FilePreviewRouter.route("memo", "application/rtf"))
        assertEquals(PreviewKind.RTF, FilePreviewRouter.route("memo", "text/rtf"))
        assertEquals(PreviewKind.DOC, FilePreviewRouter.route("legacy.doc"))
        assertEquals(PreviewKind.DOC, FilePreviewRouter.route("legacy", "application/msword"))
    }

    @Test
    fun routesOdsXlsOdpAndPptExtensionsAndMimeTypes() {
        assertEquals(PreviewKind.ODS, FilePreviewRouter.route("sheet.ods"))
        assertEquals(PreviewKind.ODS, FilePreviewRouter.route("sheet", "application/vnd.oasis.opendocument.spreadsheet"))
        assertEquals(PreviewKind.XLS, FilePreviewRouter.route("legacy.xls"))
        assertEquals(PreviewKind.XLS, FilePreviewRouter.route("legacy", "application/vnd.ms-excel"))
        assertEquals(PreviewKind.ODP, FilePreviewRouter.route("deck.odp"))
        assertEquals(PreviewKind.ODP, FilePreviewRouter.route("deck", "application/vnd.oasis.opendocument.presentation"))
        assertEquals(PreviewKind.PPT, FilePreviewRouter.route("slides.ppt"))
        assertEquals(PreviewKind.PPT, FilePreviewRouter.route("slides", "application/vnd.ms-powerpoint"))
    }

    @Test
    fun treatsUnknownAndNonPreviewableTypesAsUnsupported() {
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("archive.zip"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("archive.7z"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("installer.exe"))
        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("binary.bin"))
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

    @Test
    fun resolvesDisplayNameExtensionWhenMimeIsOctetStreamNullOrUnrelated() {
        val octetStream = "application/octet-stream"

        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("script.py", octetStream))
        assertEquals(FileType.PYTHON, FileType.resolve("script.py", octetStream))

        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("Main.kt", octetStream))
        assertEquals(FileType.KOTLIN, FileType.resolve("Main.kt", octetStream))

        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("index.ts", octetStream))
        assertEquals(FileType.TYPESCRIPT, FileType.resolve("index.ts", octetStream))

        assertEquals(PreviewKind.CODE, FilePreviewRouter.route("Program.cs", octetStream))
        assertEquals(FileType.CSHARP, FileType.resolve("Program.cs", octetStream))

        assertEquals(PreviewKind.MARKDOWN, FilePreviewRouter.route("README.md", octetStream))
        assertEquals(FileType.MD, FileType.resolve("README.md", octetStream))

        assertEquals(PreviewKind.JSON, FilePreviewRouter.route("config.json", octetStream))
        assertEquals(FileType.JSON, FileType.resolve("config.json", octetStream))

        assertEquals(PreviewKind.PDF, FilePreviewRouter.route("SAMPLE.PDF", null))
        assertEquals(FileType.PDF, FileType.resolve("SAMPLE.PDF", "text/plain"))

        assertEquals(PreviewKind.DOCX, FilePreviewRouter.route("my.report.final.docx", octetStream))
        assertEquals(FileType.DOCX, FileType.resolve("my.report.final.docx", "image/png"))

        assertEquals(PreviewKind.UNSUPPORTED, FilePreviewRouter.route("README", octetStream))
        assertEquals(FileType.UNKNOWN, FileType.resolve("README", octetStream))

        assertEquals(PreviewKind.TEXT, FilePreviewRouter.route("ஆவணம்.txt", octetStream))
        assertEquals(FileType.TXT, FileType.resolve("ஆவணம்.txt", null))
    }
}
