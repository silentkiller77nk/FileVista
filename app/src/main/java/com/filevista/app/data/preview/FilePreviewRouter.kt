package com.filevista.app.data.preview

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
    fun route(fileName: String): PreviewKind {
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
            "log", "js", "css", "py", "java", "kt", "sql" -> PreviewKind.CODE
            "jpg", "jpeg", "png", "webp", "gif", "bmp" -> PreviewKind.IMAGE
            "svg" -> PreviewKind.SVG
            else -> PreviewKind.UNSUPPORTED
        }
    }
}
