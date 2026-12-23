package com.filevista.app.engine.spreadsheet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpreadsheetHelperTest {

    @Test
    fun columnIndexToLettersMatchesExcelBase26Sequence() {
        assertEquals("A", SpreadsheetHelper.columnIndexToLetters(0))
        assertEquals("Z", SpreadsheetHelper.columnIndexToLetters(25))
        assertEquals("AA", SpreadsheetHelper.columnIndexToLetters(26))
        assertEquals("AZ", SpreadsheetHelper.columnIndexToLetters(51))
        assertEquals("BA", SpreadsheetHelper.columnIndexToLetters(52))
        assertEquals("ZZ", SpreadsheetHelper.columnIndexToLetters(701))
        assertEquals("AAA", SpreadsheetHelper.columnIndexToLetters(702))
    }

    @Test
    fun cellAddressFormatsOneBasedRowWithColumnLetters() {
        assertEquals("A1", SpreadsheetHelper.cellAddress(0, 0))
        assertEquals("C12", SpreadsheetHelper.cellAddress(11, 2))
        assertEquals("AA100", SpreadsheetHelper.cellAddress(99, 26))
    }

    @Test
    fun isNumericCellDetectsNumbersCurrenciesPercentsAndAccounting() {
        val numeric = listOf(
            "0",
            "42",
            "-19.75",
            "1,250.50",
            "$1,250.50",
            "₹99.00",
            "€45",
            "£1,000",
            "¥500",
            "14.5%",
            "(120.00)",
            "($1,000.00)",
            "-$12.50",
            "1.5e3"
        )
        numeric.forEach { sample ->
            assertTrue("Expected numeric for '$sample'", SpreadsheetHelper.isNumericCell(sample))
        }

        val nonNumeric = listOf(
            "",
            "   ",
            "Total",
            "2026-12-23",
            "Q4 Summary",
            "--12",
            "()",
            "$"
        )
        nonNumeric.forEach { sample ->
            assertFalse("Expected non-numeric for '$sample'", SpreadsheetHelper.isNumericCell(sample))
        }
    }

    @Test
    fun searchRowsFindsCaseInsensitiveMatchesWithCellRefsAndCap() {
        val rows = listOf(
            listOf("Region", "Status", "Revenue"),
            listOf("Chennai", "PAID", "₹10,000"),
            listOf("Madurai", "paid", "₹8,500"),
            listOf("Coimbatore", "Pending", "₹4,200")
        )

        val allMatches = SpreadsheetHelper.searchRows(rows, "paid")
        assertEquals(2, allMatches.size)
        assertEquals(SpreadsheetSearchMatch(1, 1, "B2", "PAID"), allMatches[0])
        assertEquals(SpreadsheetSearchMatch(2, 1, "B3", "paid"), allMatches[1])

        val capped = SpreadsheetHelper.searchRows(rows, "paid", maxMatches = 1)
        assertEquals(1, capped.size)
        assertEquals("B2", capped[0].cellRef)
    }

    @Test
    fun searchRowsReturnsEmptyForBlankQueryOrNonPositiveCap() {
        val rows = listOf(listOf("Alpha", "Beta"))
        assertTrue(SpreadsheetHelper.searchRows(rows, "").isEmpty())
        assertTrue(SpreadsheetHelper.searchRows(rows, "   ").isEmpty())
        assertTrue(SpreadsheetHelper.searchRows(rows, "alpha", maxMatches = 0).isEmpty())
    }
}
