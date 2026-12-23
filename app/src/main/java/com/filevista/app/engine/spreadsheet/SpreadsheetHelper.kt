package com.filevista.app.engine.spreadsheet

data class SpreadsheetSearchMatch(
    val rowIndex: Int,
    val colIndex: Int,
    val cellRef: String,
    val value: String
)

/**
 * Pure-Kotlin helpers for Studio 2 (Spreadsheet Pro): Excel-style column headers,
 * cell addresses, numeric right-alignment detection, and fast cell search.
 */
object SpreadsheetHelper {
    private val NUMERIC_CLEAN_REGEX = Regex("""^[+-]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?(?:[eE][+-]?\d+)?$""")

    fun columnIndexToLetters(index: Int): String {
        require(index >= 0) { "Column index must be >= 0, was $index" }
        var current = index + 1
        val sb = StringBuilder()
        while (current > 0) {
            val rem = (current - 1) % 26
            sb.append(('A'.code + rem).toChar())
            current = (current - 1) / 26
        }
        return sb.reverse().toString()
    }

    fun cellAddress(rowIndex: Int, colIndex: Int): String {
        require(rowIndex >= 0) { "Row index must be >= 0, was $rowIndex" }
        require(colIndex >= 0) { "Column index must be >= 0, was $colIndex" }
        return "${columnIndexToLetters(colIndex)}${rowIndex + 1}"
    }

    fun isNumericCell(value: String): Boolean {
        var s = value.trim()
        if (s.isEmpty()) return false

        // Negative accounting format: (1,250.00) or ($120.00)
        if (s.startsWith("(") && s.endsWith(")") && s.length > 2) {
            s = s.substring(1, s.length - 1).trim()
        }

        // Optional leading sign before currency symbol: -$12.50
        var hasLeadingSign = false
        if (s.startsWith("+") || s.startsWith("-")) {
            hasLeadingSign = true
            s = s.substring(1).trim()
        }

        // Optional currency prefix ($, €, £, ₹, ¥)
        if (s.isNotEmpty() && s[0] in CURRENCY_SYMBOLS) {
            s = s.substring(1).trim()
        }

        // Optional trailing percent or currency suffix
        if (s.endsWith("%")) {
            s = s.substring(0, s.length - 1).trim()
        } else if (s.isNotEmpty() && s.last() in CURRENCY_SYMBOLS) {
            s = s.substring(0, s.length - 1).trim()
        }

        if (s.isEmpty()) return false
        if (hasLeadingSign && (s.startsWith("+") || s.startsWith("-"))) return false
        return NUMERIC_CLEAN_REGEX.matches(s)
    }

    fun searchRows(
        rows: List<List<String>>,
        query: String,
        maxMatches: Int = 500
    ): List<SpreadsheetSearchMatch> {
        val needle = query.trim()
        if (needle.isEmpty() || maxMatches <= 0) return emptyList()

        val matches = mutableListOf<SpreadsheetSearchMatch>()
        for (rowIndex in rows.indices) {
            val row = rows[rowIndex]
            for (colIndex in row.indices) {
                val cell = row[colIndex]
                if (cell.isNotEmpty() && cell.contains(needle, ignoreCase = true)) {
                    matches.add(
                        SpreadsheetSearchMatch(
                            rowIndex = rowIndex,
                            colIndex = colIndex,
                            cellRef = cellAddress(rowIndex, colIndex),
                            value = cell
                        )
                    )
                    if (matches.size >= maxMatches) return matches
                }
            }
        }
        return matches
    }

    private val CURRENCY_SYMBOLS = charArrayOf('$', '€', '£', '₹', '¥')
}
