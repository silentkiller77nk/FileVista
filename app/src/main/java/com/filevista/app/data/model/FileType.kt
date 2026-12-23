package com.filevista.app.data.model

import com.filevista.app.core.format.AccessTier
import com.filevista.app.core.format.FormatCategory
import com.filevista.app.data.preview.PreviewKind

/**
 * File category grouping for filtering and dashboard statistics.
 */
enum class FileCategory(
    val displayName: String,
    val iconName: String
) {
    ALL("All", "folder"),
    DOCUMENTS("Documents", "document"),
    CODE("Code", "code"),
    IMAGES("Images", "image"),
    NOTES("Notes", "notes"),
    SHEETS("Sheets", "table")
}

/**
 * Single source of truth for supported file types in FileVista.
 * Audio and video formats are excluded. All text, markup, data, and code formats
 * support editing; documents (PDF, DOCX, ODT, RTF, DOC), spreadsheets (XLSX),
 * presentations, images, and SVGs are read-only.
 */
enum class FileType(
    val extension: String,
    val displayName: String,
    val category: FileCategory,
    val canEdit: Boolean,
    val mimeType: String,
    val badgeColor: Long,
    val previewKind: PreviewKind,
    val aliasExtensions: Set<String> = emptySet(),
    val aliasMimeTypes: Set<String> = emptySet(),
    val studioCategory: FormatCategory,
    val accessTier: AccessTier
) {
    // Documents
    PDF(
        extension = "pdf",
        displayName = "PDF",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/pdf",
        badgeColor = 0xFFEF4444,
        previewKind = PreviewKind.PDF,
        studioCategory = FormatCategory.DOCUMENT,
        accessTier = AccessTier.FREE
    ),
    DOCX(
        extension = "docx",
        displayName = "DOCX",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        badgeColor = 0xFF2563EB,
        previewKind = PreviewKind.DOCX,
        studioCategory = FormatCategory.DOCUMENT,
        accessTier = AccessTier.PREMIUM
    ),
    ODT(
        extension = "odt",
        displayName = "ODT",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/vnd.oasis.opendocument.text",
        badgeColor = 0xFF2563EB,
        previewKind = PreviewKind.ODT,
        studioCategory = FormatCategory.DOCUMENT,
        accessTier = AccessTier.PREMIUM
    ),
    RTF(
        extension = "rtf",
        displayName = "RTF",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/rtf",
        badgeColor = 0xFF2563EB,
        previewKind = PreviewKind.RTF,
        aliasMimeTypes = setOf("text/rtf"),
        studioCategory = FormatCategory.DOCUMENT,
        accessTier = AccessTier.PREMIUM
    ),
    DOC(
        extension = "doc",
        displayName = "DOC",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/msword",
        badgeColor = 0xFF2563EB,
        previewKind = PreviewKind.DOC,
        studioCategory = FormatCategory.DOCUMENT,
        accessTier = AccessTier.PREMIUM
    ),
    PPTX(
        extension = "pptx",
        displayName = "PPTX",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        badgeColor = 0xFFEA580C,
        previewKind = PreviewKind.PPTX,
        studioCategory = FormatCategory.PRESENTATION,
        accessTier = AccessTier.PREMIUM
    ),
    ODP(
        extension = "odp",
        displayName = "ODP",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/vnd.oasis.opendocument.presentation",
        badgeColor = 0xFFF97316,
        previewKind = PreviewKind.ODP,
        studioCategory = FormatCategory.PRESENTATION,
        accessTier = AccessTier.PREMIUM
    ),
    PPT(
        extension = "ppt",
        displayName = "PPT",
        category = FileCategory.DOCUMENTS,
        canEdit = false,
        mimeType = "application/vnd.ms-powerpoint",
        badgeColor = 0xFFF97316,
        previewKind = PreviewKind.PPT,
        studioCategory = FormatCategory.PRESENTATION,
        accessTier = AccessTier.PREMIUM
    ),

    // Notes & Editable text
    TXT(
        extension = "txt",
        displayName = "TXT",
        category = FileCategory.NOTES,
        canEdit = true,
        mimeType = "text/plain",
        badgeColor = 0xFF8B5CF6,
        previewKind = PreviewKind.TEXT,
        aliasExtensions = setOf("text"),
        studioCategory = FormatCategory.DOCUMENT,
        accessTier = AccessTier.FREE
    ),
    MD(
        extension = "md",
        displayName = "Markdown",
        category = FileCategory.NOTES,
        canEdit = true,
        mimeType = "text/markdown",
        badgeColor = 0xFF7C3AED,
        previewKind = PreviewKind.MARKDOWN,
        aliasExtensions = setOf("markdown"),
        aliasMimeTypes = setOf("text/x-markdown"),
        studioCategory = FormatCategory.MARKUP,
        accessTier = AccessTier.FREE
    ),

    // Data / Sheets
    CSV(
        extension = "csv",
        displayName = "CSV",
        category = FileCategory.SHEETS,
        canEdit = true,
        mimeType = "text/csv",
        badgeColor = 0xFF10B981,
        previewKind = PreviewKind.CSV,
        aliasMimeTypes = setOf("text/comma-separated-values", "application/csv"),
        studioCategory = FormatCategory.SPREADSHEET,
        accessTier = AccessTier.PREMIUM
    ),
    XLSX(
        extension = "xlsx",
        displayName = "Excel",
        category = FileCategory.SHEETS,
        canEdit = false,
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        badgeColor = 0xFF059669,
        previewKind = PreviewKind.XLSX,
        studioCategory = FormatCategory.SPREADSHEET,
        accessTier = AccessTier.PREMIUM
    ),
    ODS(
        extension = "ods",
        displayName = "ODS",
        category = FileCategory.SHEETS,
        canEdit = false,
        mimeType = "application/vnd.oasis.opendocument.spreadsheet",
        badgeColor = 0xFF10B981,
        previewKind = PreviewKind.ODS,
        studioCategory = FormatCategory.SPREADSHEET,
        accessTier = AccessTier.PREMIUM
    ),
    XLS(
        extension = "xls",
        displayName = "XLS",
        category = FileCategory.SHEETS,
        canEdit = false,
        mimeType = "application/vnd.ms-excel",
        badgeColor = 0xFF10B981,
        previewKind = PreviewKind.XLS,
        studioCategory = FormatCategory.SPREADSHEET,
        accessTier = AccessTier.PREMIUM
    ),

    // Code & Structured Data
    JSON(
        extension = "json",
        displayName = "JSON",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "application/json",
        badgeColor = 0xFFF59E0B,
        previewKind = PreviewKind.JSON,
        aliasMimeTypes = setOf("text/json"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    XML(
        extension = "xml",
        displayName = "XML",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "application/xml",
        badgeColor = 0xFFD97706,
        previewKind = PreviewKind.XML,
        aliasMimeTypes = setOf("text/xml"),
        studioCategory = FormatCategory.MARKUP,
        accessTier = AccessTier.PREMIUM
    ),
    YAML(
        extension = "yaml",
        displayName = "YAML",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "application/x-yaml",
        badgeColor = 0xFF6366F1,
        previewKind = PreviewKind.CODE,
        aliasExtensions = setOf("yml"),
        aliasMimeTypes = setOf("application/yaml", "text/yaml", "text/x-yaml"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    HTML(
        extension = "html",
        displayName = "HTML",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/html",
        badgeColor = 0xFFF97316,
        previewKind = PreviewKind.HTML,
        aliasExtensions = setOf("htm"),
        studioCategory = FormatCategory.MARKUP,
        accessTier = AccessTier.PREMIUM
    ),
    CSS(
        extension = "css",
        displayName = "CSS",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/css",
        badgeColor = 0xFF2563EB,
        previewKind = PreviewKind.CODE,
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    LOG(
        extension = "log",
        displayName = "Log",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/plain",
        badgeColor = 0xFF64748B,
        previewKind = PreviewKind.CODE,
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    SQL(
        extension = "sql",
        displayName = "SQL",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "application/sql",
        badgeColor = 0xFF0D9488,
        previewKind = PreviewKind.CODE,
        aliasMimeTypes = setOf("text/x-sql"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    KOTLIN(
        extension = "kt",
        displayName = "Kotlin",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/x-kotlin",
        badgeColor = 0xFF9333EA,
        previewKind = PreviewKind.CODE,
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    JAVA(
        extension = "java",
        displayName = "Java",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/x-java-source",
        badgeColor = 0xFFDC2626,
        previewKind = PreviewKind.CODE,
        aliasMimeTypes = setOf("text/x-java"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    PYTHON(
        extension = "py",
        displayName = "Python",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/x-python",
        badgeColor = 0xFF3B82F6,
        previewKind = PreviewKind.CODE,
        aliasExtensions = setOf("pyw"),
        aliasMimeTypes = setOf("application/x-python-code"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.FREE
    ),
    JAVASCRIPT(
        extension = "js",
        displayName = "JS",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "application/javascript",
        badgeColor = 0xFFEAB308,
        previewKind = PreviewKind.CODE,
        aliasMimeTypes = setOf("text/javascript", "application/x-javascript"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    TYPESCRIPT(
        extension = "ts",
        displayName = "TS",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "application/typescript",
        badgeColor = 0xFF3B82F6,
        previewKind = PreviewKind.CODE,
        aliasMimeTypes = setOf("text/typescript"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    CPP(
        extension = "cpp",
        displayName = "C++",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/x-c++src",
        badgeColor = 0xFF0284C7,
        previewKind = PreviewKind.CODE,
        aliasExtensions = setOf("c", "h", "hpp"),
        aliasMimeTypes = setOf("text/x-csrc", "text/x-c++hdr", "text/x-chdr"),
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),
    CSHARP(
        extension = "cs",
        displayName = "C#",
        category = FileCategory.CODE,
        canEdit = true,
        mimeType = "text/x-csharp",
        badgeColor = 0xFF0D9488,
        previewKind = PreviewKind.CODE,
        studioCategory = FormatCategory.CODE,
        accessTier = AccessTier.PREMIUM
    ),

    // Images
    PNG(
        extension = "png",
        displayName = "PNG",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/png",
        badgeColor = 0xFF06B6D4,
        previewKind = PreviewKind.IMAGE,
        aliasMimeTypes = setOf("image/x-png"),
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.FREE
    ),
    JPG(
        extension = "jpg",
        displayName = "JPG",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/jpeg",
        badgeColor = 0xFF0EA5E9,
        previewKind = PreviewKind.IMAGE,
        aliasMimeTypes = setOf("image/jpg"),
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.FREE
    ),
    JPEG(
        extension = "jpeg",
        displayName = "JPEG",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/jpeg",
        badgeColor = 0xFF0EA5E9,
        previewKind = PreviewKind.IMAGE,
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.FREE
    ),
    WEBP(
        extension = "webp",
        displayName = "WEBP",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/webp",
        badgeColor = 0xFF14B8A6,
        previewKind = PreviewKind.IMAGE,
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.FREE
    ),
    GIF(
        extension = "gif",
        displayName = "GIF",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/gif",
        badgeColor = 0xFF6366F1,
        previewKind = PreviewKind.IMAGE,
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.FREE
    ),
    BMP(
        extension = "bmp",
        displayName = "BMP",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/bmp",
        badgeColor = 0xFF0891B2,
        previewKind = PreviewKind.IMAGE,
        aliasMimeTypes = setOf("image/x-ms-bmp"),
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.FREE
    ),
    SVG(
        extension = "svg",
        displayName = "SVG",
        category = FileCategory.IMAGES,
        canEdit = false,
        mimeType = "image/svg+xml",
        badgeColor = 0xFFA855F7,
        previewKind = PreviewKind.SVG,
        studioCategory = FormatCategory.IMAGE,
        accessTier = AccessTier.PREMIUM
    ),

    // Fallback
    UNKNOWN(
        extension = "",
        displayName = "File",
        category = FileCategory.ALL,
        canEdit = false,
        mimeType = "application/octet-stream",
        badgeColor = 0xFF64748B,
        previewKind = PreviewKind.UNSUPPORTED,
        studioCategory = FormatCategory.UNSUPPORTED,
        accessTier = AccessTier.FREE
    );

    val allExtensions: Set<String>
        get() = if (extension.isEmpty()) emptySet() else setOf(extension) + aliasExtensions

    companion object {
        private val byExtension: Map<String, FileType> = buildMap {
            FileType.entries.forEach { type ->
                if (type != UNKNOWN && type.extension.isNotEmpty()) {
                    put(type.extension.lowercase(), type)
                    type.aliasExtensions.forEach { alias -> put(alias.lowercase(), type) }
                }
            }
        }

        private val byMimeType: Map<String, FileType> = buildMap {
            FileType.entries.forEach { type ->
                if (type != UNKNOWN) {
                    putIfAbsent(type.mimeType.lowercase(), type)
                    type.aliasMimeTypes.forEach { alias -> putIfAbsent(alias.lowercase(), type) }
                }
            }
        }

        fun fromFileName(fileName: String): FileType {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return if (ext.isEmpty()) UNKNOWN else fromExtension(ext)
        }

        fun fromExtension(ext: String): FileType {
            if (ext.isBlank()) return UNKNOWN
            return byExtension[ext.trim().lowercase()] ?: UNKNOWN
        }

        fun fromMimeType(mimeType: String?): FileType {
            val normalized = normalizeMimeType(mimeType) ?: return UNKNOWN
            return byMimeType[normalized] ?: UNKNOWN
        }

        fun resolve(fileName: String, mimeType: String? = null): FileType {
            val byName = fromFileName(fileName)
            return if (byName != UNKNOWN) byName else fromMimeType(mimeType)
        }

        fun normalizeMimeType(mimeType: String?): String? {
            return mimeType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }
        }

        fun supportedMimeTypes(): Array<String> {
            return entries
                .asSequence()
                .filter { it != UNKNOWN }
                .flatMap { sequenceOf(it.mimeType) + it.aliasMimeTypes.asSequence() }
                .distinct()
                .toList()
                .toTypedArray()
        }

        fun supportedExtensions(): Set<String> = byExtension.keys

        fun editableExtensions(): Set<String> {
            return byExtension
                .filterValues { it.canEdit }
                .keys
        }

        fun isEditable(fileName: String, mimeType: String? = null): Boolean {
            return resolve(fileName, mimeType).canEdit
        }
    }
}
