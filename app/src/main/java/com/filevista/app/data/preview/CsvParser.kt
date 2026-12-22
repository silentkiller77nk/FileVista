package com.filevista.app.data.preview

object CsvParser {
    const val DEFAULT_MAX_CELL_CHARS = 1_000

    data class Result(
        val rows: List<List<String>>,
        val truncated: Boolean
    )

    fun parse(
        source: String,
        maxRows: Int = 200,
        maxColumns: Int = 24,
        maxCellChars: Int = DEFAULT_MAX_CELL_CHARS
    ): Result {
        val rowLimit = maxRows.coerceAtLeast(0)
        val columnLimit = maxColumns.coerceAtLeast(0)
        val cellLimit = maxCellChars.coerceAtLeast(1)
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var cellTruncated = false
        var quoted = false
        var truncated = false
        var endedOnRowBreak = false
        var index = 0

        fun appendChar(ch: Char) {
            if (row.size >= columnLimit || rows.size >= rowLimit) return
            if (field.length < cellLimit) {
                field.append(ch)
            } else {
                cellTruncated = true
                truncated = true
            }
        }

        fun appendField() {
            if (row.size < columnLimit) {
                if (cellTruncated) {
                    if (cellLimit > 1) {
                        field.setLength(minOf(field.length, cellLimit - 1))
                        if (field.isNotEmpty() && Character.isHighSurrogate(field[field.length - 1])) {
                            field.setLength(field.length - 1)
                        }
                        field.append('…')
                    } else {
                        field.setLength(0)
                        field.append('…')
                    }
                }
                row.add(field.toString())
            } else {
                truncated = true
            }
            field.setLength(0)
            cellTruncated = false
        }

        fun appendRow() {
            appendField()
            if (rows.size < rowLimit) {
                rows.add(row.toList())
            } else {
                truncated = true
            }
            row.clear()
        }

        while (index < source.length) {
            val character = source[index]
            if (quoted) {
                when {
                    character == '"' && index + 1 < source.length && source[index + 1] == '"' -> {
                        appendChar('"')
                        index++
                    }
                    character == '"' -> quoted = false
                    else -> appendChar(character)
                }
                endedOnRowBreak = false
            } else {
                when (character) {
                    '"' -> if (field.isEmpty() && !cellTruncated) quoted = true else appendChar(character)
                    ',' -> {
                        appendField()
                        endedOnRowBreak = false
                    }
                    '\n', '\r' -> {
                        appendRow()
                        if (character == '\r' && index + 1 < source.length && source[index + 1] == '\n') {
                            index++
                        }
                        endedOnRowBreak = true
                    }
                    else -> {
                        appendChar(character)
                        endedOnRowBreak = false
                    }
                }
            }
            if (rows.size >= rowLimit && index + 1 < source.length) {
                truncated = true
                break
            }
            index++
        }

        if (!endedOnRowBreak && source.isNotEmpty()) {
            appendRow()
        }
        return Result(rows, truncated)
    }
}
