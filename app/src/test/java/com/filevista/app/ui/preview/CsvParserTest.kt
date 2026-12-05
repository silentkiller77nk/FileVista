package com.filevista.app.ui.preview

import com.filevista.app.data.preview.CsvParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvParserTest {
    @Test
    fun parsesQuotedCommasAndNewlines() {
        val result = CsvParser.parse("name,notes\r\nAda,\"first, line\nsecond line\"")

        assertEquals(
            listOf(
                listOf("name", "notes"),
                listOf("Ada", "first, line\nsecond line")
            ),
            result.rows
        )
        assertFalse(result.truncated)
    }

    @Test
    fun limitsRowsAndColumnsForLargeTables() {
        val csv = (1..210).joinToString("\n") { "row$it,value,extra" }
        val result = CsvParser.parse(csv, maxRows = 100, maxColumns = 2)

        assertEquals(100, result.rows.size)
        assertEquals(2, result.rows.first().size)
        assertTrue(result.truncated)
    }

    @Test
    fun keepsQuotedEmptyCellsAndHandlesAnUnclosedQuote() {
        assertEquals(listOf(listOf("")), CsvParser.parse("\"\"").rows)
        assertEquals(
            listOf(listOf("unfinished")),
            CsvParser.parse("\"unfinished").rows
        )
    }

    @Test
    fun emptyInputProducesNoRows() {
        assertTrue(CsvParser.parse("").rows.isEmpty())
    }
}
