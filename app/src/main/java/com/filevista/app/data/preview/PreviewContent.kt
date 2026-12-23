package com.filevista.app.data.preview

import android.graphics.Bitmap
import com.filevista.app.engine.image.ImageTechMetadata

sealed interface PreviewContent {
    data class Text(
        val value: String,
        val language: String?,
        val truncated: Boolean = false,
        val warning: String? = null,
        val isHtml: Boolean = false,
        val rawHtmlSource: String? = null
    ) : PreviewContent

    data class Csv(
        val rows: List<List<String>>,
        val truncated: Boolean
    ) : PreviewContent

    data class Image(
        val bitmap: Bitmap,
        val animated: Boolean = false,
        val sourceUri: String? = null,
        val metadata: ImageTechMetadata? = null,
        val isFlipped: Boolean = false,
        val sanitizedSvgHtml: String? = null
    ) : PreviewContent

    data class Svg(
        val sanitizedHtml: String,
        val metadata: ImageTechMetadata,
        val sourceUri: String? = null
    ) : PreviewContent

    data class Pdf(
        val bitmap: Bitmap,
        val pageIndex: Int,
        val pageCount: Int
    ) : PreviewContent

    data class DocxBlock(
        val text: String,
        val headingLevel: Int? = null
    )

    data class Docx(
        val blocks: List<DocxBlock>,
        val truncated: Boolean = false
    ) : PreviewContent

    data class XlsxSheet(
        val name: String,
        val rows: List<List<String>>,
        val truncated: Boolean = false
    )

    data class Xlsx(
        val sheets: List<XlsxSheet>,
        val sheetsTruncated: Boolean = false
    ) : PreviewContent

    data class PptxSlideGroup(
        val text: String,
        val isTitle: Boolean = false
    )

    data class PptxSlide(
        val slideNumber: Int,
        val groups: List<PptxSlideGroup>,
        val notes: String? = null
    )

    data class Pptx(
        val slides: List<PptxSlide>,
        val truncated: Boolean = false
    ) : PreviewContent
}
