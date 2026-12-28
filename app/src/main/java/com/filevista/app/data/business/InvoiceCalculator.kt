package com.filevista.app.data.business

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Pure-Kotlin, `BigDecimal`-backed invoice calculation and numbering engine.
 * Zero Android dependencies so every edge case runs directly in JVM unit tests.
 */
object InvoiceCalculator {
    private val HUNDRED = BigDecimal("100")
    private val ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    fun calculateTotals(
        items: List<InvoiceLineItem>,
        taxPercent: Double,
        discountPercent: Double
    ): InvoiceTotals {
        var rawSubtotal = BigDecimal.ZERO
        for (item in items) {
            val qty = safeNonNegativeDecimal(item.quantity)
            val price = safeNonNegativeDecimal(item.unitPrice)
            rawSubtotal = rawSubtotal.add(qty.multiply(price))
        }
        val subtotal = rawSubtotal.setScale(2, RoundingMode.HALF_UP)

        val safeDiscount = clampPercent(discountPercent)
        val discountRate = safeDiscount.divide(HUNDRED, 8, RoundingMode.HALF_UP)
        val discountAmount = subtotal.multiply(discountRate)
            .setScale(2, RoundingMode.HALF_UP)
            .min(subtotal)

        val taxableAmount = subtotal.subtract(discountAmount)
            .max(ZERO)
            .setScale(2, RoundingMode.HALF_UP)

        val safeTax = clampPercent(taxPercent)
        val taxRate = safeTax.divide(HUNDRED, 8, RoundingMode.HALF_UP)
        val taxAmount = taxableAmount.multiply(taxRate)
            .setScale(2, RoundingMode.HALF_UP)

        val grandTotal = taxableAmount.add(taxAmount)
            .setScale(2, RoundingMode.HALF_UP)

        return InvoiceTotals(
            subtotal = subtotal.toDouble(),
            discountAmount = discountAmount.toDouble(),
            taxableAmount = taxableAmount.toDouble(),
            taxAmount = taxAmount.toDouble(),
            grandTotal = grandTotal.toDouble()
        )
    }

    fun calculateLineTotal(item: InvoiceLineItem): Double {
        val qty = safeNonNegativeDecimal(item.quantity)
        val price = safeNonNegativeDecimal(item.unitPrice)
        return qty.multiply(price).setScale(2, RoundingMode.HALF_UP).toDouble()
    }

    fun nextInvoiceNumber(
        prefix: String,
        year: Int,
        existingNumbers: Collection<String>
    ): String {
        val cleanPrefix = prefix
            .trim()
            .uppercase(Locale.ROOT)
            .filter { it in 'A'..'Z' || it in '0'..'9' }
            .ifBlank { "INV" }
        val pattern = Regex("^${Regex.escape(cleanPrefix)}-$year-(\\d+)$", RegexOption.IGNORE_CASE)
        var maxSeq = 0
        for (raw in existingNumbers) {
            val match = pattern.matchEntire(raw.trim()) ?: continue
            val parsed = match.groupValues[1].toIntOrNull() ?: continue
            if (parsed > maxSeq) maxSeq = parsed
        }
        val nextSeq = maxSeq + 1
        return "$cleanPrefix-$year-${nextSeq.toString().padStart(4, '0')}"
    }

    fun formatCurrency(amount: Double, currencySymbol: String): String {
        val safeValue = if (amount.isFinite()) {
            BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP)
        } else {
            ZERO
        }
        val negative = safeValue < BigDecimal.ZERO
        val absValue = safeValue.abs()
        val symbols = DecimalFormatSymbols(Locale.US)
        val formatted = DecimalFormat("#,##0.00", symbols).format(absValue)
        val symbol = currencySymbol.trim().ifBlank { "₹" }
        return if (negative) "-$symbol$formatted" else "$symbol$formatted"
    }

    private fun safeNonNegativeDecimal(value: Double): BigDecimal {
        if (!value.isFinite() || value <= 0.0) return BigDecimal.ZERO
        return BigDecimal.valueOf(value)
    }

    private fun clampPercent(value: Double): BigDecimal {
        if (!value.isFinite() || value <= 0.0) return BigDecimal.ZERO
        if (value >= 100.0) return HUNDRED
        return BigDecimal.valueOf(value)
    }
}
