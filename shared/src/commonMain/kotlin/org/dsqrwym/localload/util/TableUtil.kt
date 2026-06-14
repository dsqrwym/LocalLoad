package org.dsqrwym.localload.util

/**
 * 生成 autocannon 风格的 Unicode 表格字符串
 *
 * 输出示例：
 * ┌─────────┬───────┬───────┐
 * │ Stat    │ 2.5%  │ 50%   │
 * ├─────────┼───────┼───────┤
 * │ Latency │ 17 ms │ 63 ms │
 * └─────────┴───────┴───────┘
 *
 * 注意：数据行之间无分隔线（autocannon 风格），仅在表头与首行数据之间有分隔线
 */
internal fun buildTable(
    headers: List<String>,
    rows: List<List<String>>
): String {
    // 计算每列的最大宽度
    val widths = headers.indices.map { col ->
        maxOf(
            headers[col].length,
            if (rows.isEmpty()) 0 else rows.maxOf { it[col].length }
        )
    }

    fun border(
        left: String,
        middle: String,
        right: String
    ): String {
        return buildString {
            append(left)
            widths.forEachIndexed { index, width ->
                append("─".repeat(width + 2))
                if (index == widths.lastIndex) {
                    append(right)
                } else {
                    append(middle)
                }
            }
        }
    }

    fun row(values: List<String>): String {
        return buildString {
            append("│")
            values.forEachIndexed { index, value ->
                append(" ")
                append(value.padEnd(widths[index]))
                append(" │")
            }
        }
    }

    return buildString {
        appendLine(border("┌", "┬", "┐"))
        appendLine(row(headers))
        appendLine(border("├", "┼", "┤"))

        rows.forEachIndexed { index, row ->
            appendLine(row(row))
            if (index != rows.lastIndex) {
                appendLine(border("├", "┼", "┤"))
            }
        }

        append(border("└", "┴", "┘"))
    }
}
