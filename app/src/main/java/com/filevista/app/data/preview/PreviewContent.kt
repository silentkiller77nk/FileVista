package com.filevista.app.data.preview

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import com.filevista.app.engine.image.ImageTechMetadata

@Immutable
sealed interface PreviewContent {
    @Immutable
    data class Text(
        val value: String,
        val language: String?,
        val truncated: Boolean = false,
        val warning: String? = null,
        val isHtml: Boolean = false,
        val rawHtmlSource: String? = null
    ) : PreviewContent

    @Immutable
    data class Csv(
        val rows: List<List<String>>,
        val truncated: Boolean
    ) : PreviewContent

    @Immutable
    data class Image(
        val bitmap: Bitmap,
        val animated: Boolean = false,
        val sourceUri: String? = null,
        val metadata: ImageTechMetadata? = null,
        val isFlipped: Boolean = false,
        val sanitizedSvgHtml: String? = null
    ) : PreviewContent

    @Immutable
    data class Svg(
        val sanitizedHtml: String,
        val metadata: ImageTechMetadata,
        val sourceUri: String? = null
    ) : PreviewContent

    @Immutable
    data class Pdf(
        val bitmap: Bitmap,
        val pageIndex: Int,
        val pageCount: Int
    ) : PreviewContent

    @Immutable
    data class DocxBlock(
        val text: String,
        val headingLevel: Int? = null
    )

    @Immutable
    data class Docx(
        val blocks: List<DocxBlock>,
        val truncated: Boolean = false
    ) : PreviewContent

    @Immutable
    data class XlsxSheet(
        val name: String,
        val rows: List<List<String>>,
        val truncated: Boolean = false
    )

    @Immutable
    data class Xlsx(
        val sheets: List<XlsxSheet>,
        val sheetsTruncated: Boolean = false
    ) : PreviewContent

    @Immutable
    data class PptxSlideGroup(
        val text: String,
        val isTitle: Boolean = false
    )

    @Immutable
    data class PptxSlide(
        val slideNumber: Int,
        val groups: List<PptxSlideGroup>,
        val notes: String? = null
    )

    @Immutable
    data class Pptx(
        val slides: List<PptxSlide>,
        val truncated: Boolean = false
    ) : PreviewContent
}
