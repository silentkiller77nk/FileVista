package com.filevista.app.data.business

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.filevista.app.data.storage.FilenameResolver
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedInvoicePdf(
    val uri: Uri,
    val fileName: String,
    val destinationLabel: String
)

/**
 * Native offline vector PDF generator for invoices using Android's built-in [PdfDocument].
 * Zero third-party dependencies, 0 KB APK bloat, A4 layout (595 x 842 pt) with multi-page
 * line-item continuation.
 */
object InvoicePdfGenerator {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_H = 40f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_H * 2
    private const val FOOTER_RESERVED = 64f
    private const val ROW_LINE_HEIGHT = 14f

    private const val COLOR_SLATE_DARK = 0xFF0F172A.toInt()
    private const val COLOR_SLATE_MUTED = 0xFF475569.toInt()
    private const val COLOR_TEXT_PRIMARY = 0xFF0F172A.toInt()
    private const val COLOR_BORDER = 0xFFCBD5E1.toInt()
    private const val COLOR_ROW_ALT = 0xFFF8FAFC.toInt()
    private const val COLOR_ACCENT_BLUE = 0xFF2563EB.toInt()
    private const val COLOR_TOTAL_BG = 0xFF0F172A.toInt()

    fun buildSuggestedFileName(invoice: InvoiceRecord): String {
        val clientPart = invoice.clientName.trim().ifBlank { "client" }
        return FilenameResolver.sanitize("${invoice.invoiceNumber}_$clientPart.pdf")
    }

    fun generateToOutputStream(
        invoice: InvoiceRecord,
        profile: BusinessProfile,
        outputStream: OutputStream
    ) {
        val totals = InvoiceCalculator.calculateTotals(
            items = invoice.items,
            taxPercent = invoice.taxPercent,
            discountPercent = invoice.discountPercent
        )
        val currency = invoice.currencySymbol.ifBlank { profile.currencySymbol }.ifBlank { "₹" }
        val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
        val issueLabel = if (invoice.issueDateMillis > 0L) dateFmt.format(Date(invoice.issueDateMillis)) else "—"
        val dueLabel = if (invoice.dueDateMillis > 0L) dateFmt.format(Date(invoice.dueDateMillis)) else "—"

        val pdf = PdfDocument()
        try {
            var pageNumber = 1
            var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            var canvas = page.canvas
            var y = drawFirstPageHeader(canvas, invoice, profile, issueLabel, dueLabel)
            y = drawBillToBlock(canvas, invoice, y)
            y = drawTableHeader(canvas, y)

            val items = invoice.items.ifEmpty {
                listOf(InvoiceLineItem("empty", "No line items added", 0.0, 0.0))
            }

            items.forEachIndexed { index, item ->
                val descLines = wrapText(item.description.ifBlank { "Item" }, 260f, textPaint(9.5f, COLOR_TEXT_PRIMARY))
                val rowHeight = maxOf(26f, descLines.size * ROW_LINE_HEIGHT + 12f)
                if (y + rowHeight > PAGE_HEIGHT - FOOTER_RESERVED - 90f) {
                    drawFooter(canvas, profile, pageNumber)
                    pdf.finishPage(page)
                    pageNumber++
                    page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                    canvas = page.canvas
                    y = drawContinuationHeader(canvas, invoice, pageNumber)
                    y = drawTableHeader(canvas, y)
                }

                if (index % 2 == 1) {
                    val rowBg = Paint().apply { color = COLOR_ROW_ALT }
                    canvas.drawRect(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y + rowHeight, rowBg)
                }

                val descPaint = textPaint(9.5f, COLOR_TEXT_PRIMARY)
                var textY = y + 15f
                for (line in descLines) {
                    canvas.drawText(line, MARGIN_H + 8f, textY, descPaint)
                    textY += ROW_LINE_HEIGHT
                }

                val numPaint = textPaint(9.5f, COLOR_TEXT_PRIMARY, align = Paint.Align.RIGHT)
                val qtyStr = formatQuantity(item.quantity)
                val unitStr = InvoiceCalculator.formatCurrency(item.unitPrice, currency)
                val amtStr = InvoiceCalculator.formatCurrency(InvoiceCalculator.calculateLineTotal(item), currency)
                canvas.drawText(qtyStr, MARGIN_H + 340f, y + 15f, numPaint)
                canvas.drawText(unitStr, MARGIN_H + 425f, y + 15f, numPaint)
                canvas.drawText(amtStr, PAGE_WIDTH - MARGIN_H - 8f, y + 15f, numPaint)

                val linePaint = Paint().apply {
                    color = COLOR_BORDER
                    strokeWidth = 0.6f
                }
                y += rowHeight
                canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, linePaint)
            }

            if (y + 135f > PAGE_HEIGHT - FOOTER_RESERVED) {
                drawFooter(canvas, profile, pageNumber)
                pdf.finishPage(page)
                pageNumber++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = drawContinuationHeader(canvas, invoice, pageNumber)
            }

            y = drawTotalsBlock(canvas, invoice, totals, currency, y + 16f)
            drawNotesBlock(canvas, invoice, y + 16f)
            drawFooter(canvas, profile, pageNumber)
            pdf.finishPage(page)

            pdf.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdf.close()
        }
    }

    fun saveInvoicePdfToDownloads(
        context: Context,
        invoice: InvoiceRecord,
        profile: BusinessProfile
    ): Result<SavedInvoicePdf> = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw UnsupportedOperationException(
                "Use Choose Folder to save invoice PDFs on Android 8–9."
            )
        }
        saveToMediaStoreDownloads(context.contentResolver, invoice, profile)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStoreDownloads(
        contentResolver: ContentResolver,
        invoice: InvoiceRecord,
        profile: BusinessProfile
    ): SavedInvoicePdf {
        val suggested = buildSuggestedFileName(invoice)
        val existing = queryExistingDownloadNames(contentResolver, suggested)
        val resolvedName = FilenameResolver.resolveUniqueName(suggested, existing)

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, resolvedName)
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        var insertedUri: Uri? = null
        try {
            val targetUri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Unable to create invoice PDF in Downloads.")
            insertedUri = targetUri
            val out = contentResolver.openOutputStream(targetUri)
                ?: throw IOException("Unable to write invoice PDF to Downloads.")
            out.use { stream ->
                generateToOutputStream(invoice, profile, stream)
            }
            contentResolver.update(
                targetUri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
            insertedUri = null
            return SavedInvoicePdf(targetUri, resolvedName, "Downloads")
        } catch (error: Throwable) {
            insertedUri?.let { uri -> runCatching { contentResolver.delete(uri, null, null) } }
            throw error
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryExistingDownloadNames(
        contentResolver: ContentResolver,
        desiredName: String
    ): Set<String> {
        val (stem, _) = FilenameResolver.splitStemAndExtension(desiredName)
        val names = mutableSetOf<String>()
        return try {
            contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
                arrayOf("$stem%"),
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                if (idx >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let(names::add)
                    }
                }
            }
            names
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun drawFirstPageHeader(
        canvas: Canvas,
        invoice: InvoiceRecord,
        profile: BusinessProfile,
        issueLabel: String,
        dueLabel: String
    ): Float {
        val headerHeight = 128f
        val bgPaint = Paint().apply { color = COLOR_SLATE_DARK }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), headerHeight, bgPaint)

        val accentPaint = Paint().apply { color = COLOR_ACCENT_BLUE }
        canvas.drawRect(0f, headerHeight, PAGE_WIDTH.toFloat(), headerHeight + 3f, accentPaint)

        val businessTitle = textPaint(16f, Color.WHITE, bold = true)
        canvas.drawText(
            profile.businessName.ifBlank { "My Business" }.take(44),
            MARGIN_H,
            40f,
            businessTitle
        )

        val infoPaint = textPaint(8.5f, 0xFFCBD5E1.toInt())
        var leftY = 56f
        profile.address.takeIf { it.isNotBlank() }?.let { addr ->
            for (line in wrapText(addr, 280f, infoPaint).take(2)) {
                canvas.drawText(line, MARGIN_H, leftY, infoPaint)
                leftY += 12f
            }
        }
        val contactLine = listOf(profile.contactEmail, profile.contactPhone)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (contactLine.isNotBlank()) {
            canvas.drawText(contactLine.take(58), MARGIN_H, leftY, infoPaint)
            leftY += 12f
        }
        if (profile.taxId.isNotBlank()) {
            canvas.drawText("Tax ID: ${profile.taxId.take(36)}", MARGIN_H, leftY, infoPaint)
        }

        val invTitlePaint = textPaint(22f, Color.WHITE, bold = true, align = Paint.Align.RIGHT)
        canvas.drawText("INVOICE", PAGE_WIDTH - MARGIN_H, 42f, invTitlePaint)

        val metaRight = textPaint(9.5f, 0xFFE2E8F0.toInt(), align = Paint.Align.RIGHT)
        canvas.drawText("# ${invoice.invoiceNumber}", PAGE_WIDTH - MARGIN_H, 60f, metaRight)
        canvas.drawText("Issued: $issueLabel", PAGE_WIDTH - MARGIN_H, 74f, metaRight)
        canvas.drawText("Due: $dueLabel", PAGE_WIDTH - MARGIN_H, 88f, metaRight)

        val (pillBg, pillFg) = statusColors(invoice.status)
        val statusText = invoice.status.label.uppercase(Locale.ROOT)
        val statusPaint = textPaint(8f, pillFg, bold = true, align = Paint.Align.CENTER)
        val pillWidth = statusPaint.measureText(statusText) + 20f
        val pillRect = RectF(
            PAGE_WIDTH - MARGIN_H - pillWidth,
            96f,
            PAGE_WIDTH - MARGIN_H,
            114f
        )
        canvas.drawRoundRect(pillRect, 9f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pillBg })
        canvas.drawText(statusText, pillRect.centerX(), 108f, statusPaint)

        return headerHeight + 28f
    }

    private fun drawContinuationHeader(canvas: Canvas, invoice: InvoiceRecord, pageNumber: Int): Float {
        val bar = Paint().apply { color = COLOR_SLATE_DARK }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 44f, bar)
        canvas.drawText(
            "INVOICE #${invoice.invoiceNumber} — Page $pageNumber",
            MARGIN_H,
            27f,
            textPaint(10.5f, Color.WHITE, bold = true)
        )
        return 62f
    }

    private fun drawBillToBlock(canvas: Canvas, invoice: InvoiceRecord, startY: Float): Float {
        var y = startY
        canvas.drawText("BILL TO", MARGIN_H, y, textPaint(8f, COLOR_SLATE_MUTED, bold = true))
        y += 14f
        canvas.drawText(
            invoice.clientName.ifBlank { "Client" },
            MARGIN_H,
            y,
            textPaint(12f, COLOR_TEXT_PRIMARY, bold = true)
        )
        y += 14f
        val detailPaint = textPaint(9f, COLOR_SLATE_MUTED)
        if (invoice.clientEmail.isNotBlank()) {
            canvas.drawText(invoice.clientEmail, MARGIN_H, y, detailPaint)
            y += 12f
        }
        if (invoice.clientAddress.isNotBlank()) {
            for (line in wrapText(invoice.clientAddress, 300f, detailPaint).take(3)) {
                canvas.drawText(line, MARGIN_H, y, detailPaint)
                y += 12f
            }
        }
        return y + 14f
    }

    private fun drawTableHeader(canvas: Canvas, startY: Float): Float {
        val headerBg = Paint().apply { color = 0xFFE2E8F0.toInt() }
        canvas.drawRect(MARGIN_H, startY, PAGE_WIDTH - MARGIN_H, startY + 24f, headerBg)
        val labelPaint = textPaint(8.5f, COLOR_SLATE_DARK, bold = true)
        val rightLabel = textPaint(8.5f, COLOR_SLATE_DARK, bold = true, align = Paint.Align.RIGHT)
        canvas.drawText("DESCRIPTION", MARGIN_H + 8f, startY + 15.5f, labelPaint)
        canvas.drawText("QTY", MARGIN_H + 340f, startY + 15.5f, rightLabel)
        canvas.drawText("UNIT PRICE", MARGIN_H + 425f, startY + 15.5f, rightLabel)
        canvas.drawText("AMOUNT", PAGE_WIDTH - MARGIN_H - 8f, startY + 15.5f, rightLabel)
        return startY + 24f
    }

    private fun drawTotalsBlock(
        canvas: Canvas,
        invoice: InvoiceRecord,
        totals: InvoiceTotals,
        currency: String,
        startY: Float
    ): Float {
        var y = startY
        val leftX = PAGE_WIDTH - MARGIN_H - 210f
        val rightX = PAGE_WIDTH - MARGIN_H - 8f
        val labelPaint = textPaint(9.5f, COLOR_SLATE_MUTED)
        val valuePaint = textPaint(9.5f, COLOR_TEXT_PRIMARY, align = Paint.Align.RIGHT)

        canvas.drawText("Subtotal", leftX, y, labelPaint)
        canvas.drawText(InvoiceCalculator.formatCurrency(totals.subtotal, currency), rightX, y, valuePaint)
        y += 16f

        if (totals.discountAmount > 0.0) {
            val pct = formatQuantity(invoice.discountPercent)
            canvas.drawText("Discount ($pct%)", leftX, y, labelPaint)
            canvas.drawText(
                "-${InvoiceCalculator.formatCurrency(totals.discountAmount, currency)}",
                rightX,
                y,
                valuePaint
            )
            y += 16f
        }

        if (totals.taxAmount > 0.0) {
            val pct = formatQuantity(invoice.taxPercent)
            canvas.drawText("Tax ($pct%)", leftX, y, labelPaint)
            canvas.drawText(
                InvoiceCalculator.formatCurrency(totals.taxAmount, currency),
                rightX,
                y,
                valuePaint
            )
            y += 16f
        }

        val barRect = RectF(leftX - 8f, y - 4f, PAGE_WIDTH - MARGIN_H, y + 26f)
        canvas.drawRoundRect(barRect, 6f, 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_TOTAL_BG })
        canvas.drawText("TOTAL DUE", leftX + 2f, y + 15f, textPaint(10f, Color.WHITE, bold = true))
        canvas.drawText(
            InvoiceCalculator.formatCurrency(totals.grandTotal, currency),
            rightX,
            y + 15f,
            textPaint(11.5f, Color.WHITE, bold = true, align = Paint.Align.RIGHT)
        )
        return y + 30f
    }

    private fun drawNotesBlock(canvas: Canvas, invoice: InvoiceRecord, startY: Float) {
        if (invoice.notes.isBlank()) return
        var y = startY
        canvas.drawText("NOTES", MARGIN_H, y, textPaint(8f, COLOR_SLATE_MUTED, bold = true))
        y += 13f
        val notePaint = textPaint(8.8f, COLOR_SLATE_MUTED)
        for (line in wrapText(invoice.notes, CONTENT_WIDTH, notePaint).take(6)) {
            if (y > PAGE_HEIGHT - FOOTER_RESERVED) break
            canvas.drawText(line, MARGIN_H, y, notePaint)
            y += 12f
        }
    }

    private fun drawFooter(canvas: Canvas, profile: BusinessProfile, pageNumber: Int) {
        val lineY = PAGE_HEIGHT - 44f
        canvas.drawLine(
            MARGIN_H,
            lineY,
            PAGE_WIDTH - MARGIN_H,
            lineY,
            Paint().apply { color = COLOR_BORDER; strokeWidth = 0.8f }
        )
        val footerPaint = textPaint(8f, COLOR_SLATE_MUTED)
        canvas.drawText(
            profile.footerNote.ifBlank { "Generated offline with FileVista Business Studio" }.take(80),
            MARGIN_H,
            lineY + 16f,
            footerPaint
        )
        canvas.drawText(
            "Page $pageNumber",
            PAGE_WIDTH - MARGIN_H,
            lineY + 16f,
            textPaint(8f, COLOR_SLATE_MUTED, align = Paint.Align.RIGHT)
        )
    }

    private fun statusColors(status: InvoiceStatus): Pair<Int, Int> = when (status) {
        InvoiceStatus.DRAFT -> 0xFF334155.toInt() to 0xFFE2E8F0.toInt()
        InvoiceStatus.SENT -> 0xFF1D4ED8.toInt() to 0xFFDBEAFE.toInt()
        InvoiceStatus.PAID -> 0xFF047857.toInt() to 0xFFD1FAE5.toInt()
        InvoiceStatus.OVERDUE -> 0xFFB91C1C.toInt() to 0xFFFEE2E2.toInt()
    }

    private fun textPaint(
        size: Float,
        color: Int,
        bold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.textAlign = align
        this.typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    private fun wrapText(text: String, maxWidth: Float, paint: Paint): List<String> {
        val result = mutableListOf<String>()
        for (paragraph in text.split('\n')) {
            val words = paragraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    if (current.isNotEmpty()) result.add(current.toString())
                    current = StringBuilder(word)
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }
        return result.ifEmpty { listOf("") }
    }

    private fun formatQuantity(qty: Double): String {
        val rounded = qty.toLong()
        return if (qty == rounded.toDouble()) rounded.toString() else String.format(Locale.US, "%.2f", qty)
    }
}
