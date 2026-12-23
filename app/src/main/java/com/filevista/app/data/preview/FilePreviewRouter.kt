package com.filevista.app.data.preview

import com.filevista.app.data.model.FileType

enum class PreviewKind {
    PDF,
    DOCX,
    ODT,
    RTF,
    DOC,
    XLSX,
    ODS,
    XLS,
    PPTX,
    ODP,
    PPT,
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
        return FileType.resolve(fileName, mimeType).previewKind
    }
}
