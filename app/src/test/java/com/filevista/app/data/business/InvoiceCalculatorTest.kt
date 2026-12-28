package com.filevista.app.data.business

import org.junit.Assert.assertEquals
import org.junit.Test

class InvoiceCalculatorTest {

    @Test
    fun calculatesExactHalfUpTotalsWithoutFloatingPointDrift() {
        val items = listOf(
            InvoiceLineItem("1", "Widget A", 3.0, 19.99), // 59.97
            InvoiceLineItem("2", "Tiny Fee", 1.0, 0.10), // 0.10
            InvoiceLineItem("3", "Micro Fee", 1.0, 0.20) // 0.20
        )
        // Subtotal = 60.27; discount 10% = 6.027 -> 6.03; taxable = 54.24; tax 18% = 9.7632 -> 9.76; total = 64.00
        val totals = InvoiceCalculator.calculateTotals(
            items = items,
            taxPercent = 18.0,
            discountPercent = 10.0
        )

        assertEquals(60.27, totals.subtotal, 0.0)
        assertEquals(6.03, totals.discountAmount, 0.0)
        assertEquals(54.24, totals.taxableAmount, 0.0)
        assertEquals(9.76, totals.taxAmount, 0.0)
        assertEquals(64.00, totals.grandTotal, 0.0)
    }

    @Test
    fun calculatesLineTotalWithHalfUpRounding() {
        assertEquals(
            0.30,
            InvoiceCalculator.calculateLineTotal(InvoiceLineItem("a", "Unit", 1.5, 0.20)),
            0.0
        )
        assertEquals(
            1.01,
            InvoiceCalculator.calculateLineTotal(InvoiceLineItem("b", "RoundUp", 1.0, 1.005)),
            0.0
        )
    }

    @Test
    fun clampsNegativeNaNAndInfiniteValuesSafely() {
        val items = listOf(
            InvoiceLineItem("neg_qty", "Bad qty", -5.0, 100.0),
            InvoiceLineItem("neg_price", "Bad price", 2.0, -50.0),
            InvoiceLineItem("nan_qty", "NaN qty", Double.NaN, 100.0),
            InvoiceLineItem("inf_price", "Inf price", 2.0, Double.POSITIVE_INFINITY),
            InvoiceLineItem("valid", "Valid", 2.0, 50.0)
        )
        val totals = InvoiceCalculator.calculateTotals(
            items = items,
            taxPercent = 250.0, // clamped to 100%
            discountPercent = -15.0 // clamped to 0%
        )
        assertEquals(100.00, totals.subtotal, 0.0)
        assertEquals(0.00, totals.discountAmount, 0.0)
        assertEquals(100.00, totals.taxableAmount, 0.0)
        assertEquals(100.00, totals.taxAmount, 0.0)
        assertEquals(200.00, totals.grandTotal, 0.0)
    }

    @Test
    fun clampsDiscountOver100AndNonFinitePercentagesSafely() {
        val items = listOf(InvoiceLineItem("1", "Service", 1.0, 200.0))

        val fullDiscount = InvoiceCalculator.calculateTotals(items, taxPercent = 18.0, discountPercent = 150.0)
        assertEquals(200.00, fullDiscount.discountAmount, 0.0)
        assertEquals(0.00, fullDiscount.taxableAmount, 0.0)
        assertEquals(0.00, fullDiscount.taxAmount, 0.0)
        assertEquals(0.00, fullDiscount.grandTotal, 0.0)

        val nonFinitePct = InvoiceCalculator.calculateTotals(
            items,
            taxPercent = Double.NaN,
            discountPercent = Double.NEGATIVE_INFINITY
        )
        assertEquals(200.00, nonFinitePct.subtotal, 0.0)
        assertEquals(0.00, nonFinitePct.discountAmount, 0.0)
        assertEquals(0.00, nonFinitePct.taxAmount, 0.0)
        assertEquals(200.00, nonFinitePct.grandTotal, 0.0)
    }

    @Test
    fun emptyLineItemsReturnZeroTotals() {
        val totals = InvoiceCalculator.calculateTotals(emptyList(), taxPercent = 18.0, discountPercent = 5.0)
        assertEquals(0.0, totals.subtotal, 0.0)
        assertEquals(0.0, totals.discountAmount, 0.0)
        assertEquals(0.0, totals.taxableAmount, 0.0)
        assertEquals(0.0, totals.taxAmount, 0.0)
        assertEquals(0.0, totals.grandTotal, 0.0)
    }

    @Test
    fun nextInvoiceNumberGeneratesSequentialNumbersAndIgnoresMalformedEntries() {
        assertEquals("INV-2026-0001", InvoiceCalculator.nextInvoiceNumber("INV", 2026, emptyList()))
        assertEquals(
            "INV-2026-0010",
            InvoiceCalculator.nextInvoiceNumber(
                prefix = "inv",
                year = 2026,
                existingNumbers = listOf("INV-2026-0001", "INV-2026-0009", "INV-2025-0999", "LEGACY-ABC")
            )
        )
        assertEquals(
            "RET-2026-0004",
            InvoiceCalculator.nextInvoiceNumber(
                prefix = "RET-",
                year = 2026,
                existingNumbers = listOf("RET-2026-0003", "INV-2026-0042", "RET-2026-xyz")
            )
        )
        assertEquals(
            "QT-2026-0001",
            InvoiceCalculator.nextInvoiceNumber("qt", 2026, listOf("INV-2026-0005"))
        )
    }

    @Test
    fun nextInvoiceNumberFallsBackToInvForBlankPrefix() {
        assertEquals("INV-2026-0001", InvoiceCalculator.nextInvoiceNumber("   ", 2026, emptyList()))
        assertEquals("INV-2026-0001", InvoiceCalculator.nextInvoiceNumber("---", 2026, emptyList()))
    }

    @Test
    fun formatCurrencyFormatsZeroGroupedAndCustomSymbols() {
        assertEquals("₹0.00", InvoiceCalculator.formatCurrency(0.0, "₹"))
        assertEquals("$1,250.50", InvoiceCalculator.formatCurrency(1250.5, "$"))
        assertEquals("€1,234,567.89", InvoiceCalculator.formatCurrency(1_234_567.894, "€"))
        assertEquals("-₹10.00", InvoiceCalculator.formatCurrency(-10.0, "₹"))
        assertEquals("₹0.00", InvoiceCalculator.formatCurrency(Double.NaN, ""))
    }
}
