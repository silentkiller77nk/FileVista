package com.filevista.app.data.preview

object CsvParser {
    data class Result(
        val rows: List<List<String>>,
        val truncated: Boolean
    )

    fun parse(
        source: String,
        maxRows: Int = 200,
        maxColumns: Int = 24
    ): Result {
        val rowLimit = maxRows.coerceAtLeast(0)
        val columnLimit = maxColumns.coerceAtLeast(0)
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var truncated = false
        var endedOnRowBreak = false
        var index = 0

        fun appendField() {
            if (row.size < columnLimit) {
                row.add(field.toString())
            } else {
                truncated = true
            }
            field.setLength(0)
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
                        field.append('"')
                        index++
                    }
                    character == '"' -> quoted = false
                    else -> field.append(character)
                }
                endedOnRowBreak = false
            } else {
                when (character) {
                    '"' -> if (field.isEmpty()) quoted = true else field.append(character)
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
                        field.append(character)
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
