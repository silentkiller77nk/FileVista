package com.filevista.app.data.model

import androidx.compose.ui.graphics.Color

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
 * Supported file types in FileVista.
 * Audio and video formats are explicitly excluded per core requirements.
 * TXT and MD support editing; others are initially read-only.
 */
enum class FileType(
    val extension: String,
    val displayName: String,
    val category: FileCategory,
    val canEdit: Boolean,
    val mimeType: String,
    val badgeColor: Long
) {
    // Documents
    PDF("pdf", "PDF", FileCategory.DOCUMENTS, false, "application/pdf", 0xFFEF4444),
    DOCX("docx", "DOCX", FileCategory.DOCUMENTS, false, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", 0xFF2563EB),
    DOC("doc", "DOC", FileCategory.DOCUMENTS, false, "application/msword", 0xFF1D4ED8),
    PPTX("pptx", "PPTX", FileCategory.DOCUMENTS, false, "application/vnd.openxmlformats-officedocument.presentationml.presentation", 0xFFEA580C),
    RTF("rtf", "RTF", FileCategory.DOCUMENTS, false, "application/rtf", 0xFF0284C7),

    // Notes & Editable text
    TXT("txt", "TXT", FileCategory.NOTES, true, "text/plain", 0xFF8B5CF6),
    MD("md", "Markdown", FileCategory.NOTES, true, "text/markdown", 0xFF7C3AED),

    // Data / Sheets
    CSV("csv", "CSV", FileCategory.SHEETS, false, "text/csv", 0xFF10B981),
    XLSX("xlsx", "Excel", FileCategory.SHEETS, false, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", 0xFF059669),
    XLS("xls", "Excel", FileCategory.SHEETS, false, "application/vnd.ms-excel", 0xFF047857),

    // Code & Structured Data
    JSON("json", "JSON", FileCategory.CODE, false, "application/json", 0xFFF59E0B),
    XML("xml", "XML", FileCategory.CODE, false, "application/xml", 0xFFD97706),
    HTML("html", "HTML", FileCategory.CODE, false, "text/html", 0xFFF97316),
    CSS("css", "CSS", FileCategory.CODE, false, "text/css", 0xFF2563EB),
    LOG("log", "Log", FileCategory.CODE, false, "text/plain", 0xFF64748B),
    SQL("sql", "SQL", FileCategory.CODE, false, "application/sql", 0xFF0D9488),
    KOTLIN("kt", "Kotlin", FileCategory.CODE, false, "text/x-kotlin", 0xFF9333EA),
    JAVA("java", "Java", FileCategory.CODE, false, "text/x-java-source", 0xFFDC2626),
    PYTHON("py", "Python", FileCategory.CODE, false, "text/x-python", 0xFF3B82F6),
    JAVASCRIPT("js", "JS", FileCategory.CODE, false, "application/javascript", 0xFFEAB308),
    TYPESCRIPT("ts", "TS", FileCategory.CODE, false, "application/typescript", 0xFF3B82F6),
    CPP("cpp", "C++", FileCategory.CODE, false, "text/x-c++src", 0xFF0284C7),
    CSHARP("cs", "C#", FileCategory.CODE, false, "text/x-csharp", 0xFF0D9488),

    // Images
    PNG("png", "PNG", FileCategory.IMAGES, false, "image/png", 0xFF06B6D4),
    JPG("jpg", "JPG", FileCategory.IMAGES, false, "image/jpeg", 0xFF0EA5E9),
    JPEG("jpeg", "JPEG", FileCategory.IMAGES, false, "image/jpeg", 0xFF0EA5E9),
    WEBP("webp", "WEBP", FileCategory.IMAGES, false, "image/webp", 0xFF14B8A6),
    GIF("gif", "GIF", FileCategory.IMAGES, false, "image/gif", 0xFF6366F1),
    BMP("bmp", "BMP", FileCategory.IMAGES, false, "image/bmp", 0xFF0891B2),
    SVG("svg", "SVG", FileCategory.IMAGES, false, "image/svg+xml", 0xFFA855F7),

    // Fallback
    UNKNOWN("", "File", FileCategory.ALL, false, "application/octet-stream", 0xFF64748B);

    companion object {
        fun fromFileName(fileName: String): FileType {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return fromExtension(ext)
        }

        fun fromExtension(ext: String): FileType {
            return entries.firstOrNull { it.extension.equals(ext, ignoreCase = true) }
                ?: when (ext.lowercase()) {
                    "htm" -> HTML
                    "markdown" -> MD
                    "text" -> TXT
                    "pyw" -> PYTHON
                    "c", "h", "hpp" -> CPP
                    else -> UNKNOWN
                }
        }

        fun fromMimeType(mimeType: String?): FileType {
            val normalized = normalizeMimeType(mimeType) ?: return UNKNOWN
            return when (normalized) {
                "image/png", "image/x-png" -> PNG
                "image/jpeg", "image/jpg" -> JPG
                "image/webp" -> WEBP
                "image/gif" -> GIF
                "image/bmp", "image/x-ms-bmp" -> BMP
                "image/svg+xml" -> SVG
                "application/pdf" -> PDF
                "text/plain" -> TXT
                "text/markdown", "text/x-markdown" -> MD
                "text/csv", "text/comma-separated-values" -> CSV
                "application/json", "text/json" -> JSON
                "text/html" -> HTML
                "application/xml", "text/xml" -> XML
                else -> entries.firstOrNull {
                    it != UNKNOWN && it.mimeType.equals(normalized, ignoreCase = true)
                } ?: UNKNOWN
            }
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
    }
}
