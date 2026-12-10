package com.filevista.app.data.preview

import com.filevista.app.data.model.FileType

enum class PreviewKind {
    PDF,
    DOCX,
    XLSX,
    PPTX,
    TEXT,
    MARKDOWN,
    JSON,
    CSV,
    HTML,
    XML,
    CODE,
    IMAGE,
    SVG,
    UNSUPPORTED
}

object FilePreviewRouter {
    fun route(fileName: String, mimeType: String? = null): PreviewKind {
        val byExtension = routeByExtension(fileName)
        if (byExtension != PreviewKind.UNSUPPORTED) {
            return byExtension
        }
        return routeByMimeType(mimeType)
    }

    private fun routeByExtension(fileName: String): PreviewKind {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "pdf" -> PreviewKind.PDF
            "docx" -> PreviewKind.DOCX
            "xlsx" -> PreviewKind.XLSX
            "pptx" -> PreviewKind.PPTX
            "txt", "text" -> PreviewKind.TEXT
            "md", "markdown" -> PreviewKind.MARKDOWN
            "json" -> PreviewKind.JSON
            "csv" -> PreviewKind.CSV
            "html", "htm" -> PreviewKind.HTML
            "xml" -> PreviewKind.XML
            "log", "js", "ts", "css", "py", "pyw", "java", "kt", "sql", "cpp", "c", "h", "hpp", "cs" -> PreviewKind.CODE
            "jpg", "jpeg", "png", "webp", "gif", "bmp" -> PreviewKind.IMAGE
            "svg" -> PreviewKind.SVG
            else -> PreviewKind.UNSUPPORTED
        }
    }

    private fun routeByMimeType(mimeType: String?): PreviewKind {
        val normalized = FileType.normalizeMimeType(mimeType) ?: return PreviewKind.UNSUPPORTED
        return when (normalized) {
            "application/pdf" -> PreviewKind.PDF
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> PreviewKind.DOCX
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> PreviewKind.XLSX
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> PreviewKind.PPTX
            "text/plain" -> PreviewKind.TEXT
            "text/markdown", "text/x-markdown" -> PreviewKind.MARKDOWN
            "application/json", "text/json" -> PreviewKind.JSON
            "text/csv", "text/comma-separated-values" -> PreviewKind.CSV
            "text/html" -> PreviewKind.HTML
            "application/xml", "text/xml" -> PreviewKind.XML
            "image/svg+xml" -> PreviewKind.SVG
            "image/jpeg", "image/jpg", "image/png", "image/x-png",
            "image/webp", "image/gif", "image/bmp", "image/x-ms-bmp" -> PreviewKind.IMAGE
            else -> PreviewKind.UNSUPPORTED
        }
    }
}
