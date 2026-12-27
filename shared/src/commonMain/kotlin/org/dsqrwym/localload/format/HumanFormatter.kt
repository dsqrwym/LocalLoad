package org.dsqrwym.localload.format

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.format
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Instant

object HumanFormatter {
    private const val NS_PER_US = 1_000.0
    private const val NS_PER_MS = 1_000_000.0
    private const val NS_PER_SEC = 1_000_000_000.0
    private const val MS_PER_SEC = 1_000.0
    private const val BYTES_PER_KB = 1_024.0
    private const val BYTES_PER_MB = 1_048_576.0
    private const val BYTES_PER_GB = 1_073_741_824.0
    private val TIMESTAMP_FORMAT = LocalDateTime.Format {
        date(LocalDate.Formats.ISO)
        char(' ')
        hour()
        char(':')
        minute()
        char(':')
        second()
    }

    fun formatLatencyNs(latencyNs: Double): String {
        if (!latencyNs.isFinite()) return "—"
        return when {
            abs(latencyNs) < NS_PER_MS -> "${formatFixed(latencyNs / NS_PER_US, 2)} µs"
            abs(latencyNs) < NS_PER_SEC -> "${formatFixed(latencyNs / NS_PER_MS, 2)} ms"
            else -> "${formatFixed(latencyNs / NS_PER_SEC, 2)} s"
        }
    }

    fun formatBytes(bytes: Double?): String {
        if (bytes == null || !bytes.isFinite()) return "—"
        val absBytes = abs(bytes)
        return when {
            absBytes >= BYTES_PER_GB -> "${formatFixed(bytes / BYTES_PER_GB, 2)} GB"
            absBytes >= BYTES_PER_MB -> "${formatFixed(bytes / BYTES_PER_MB, 2)} MB"
            absBytes >= BYTES_PER_KB -> "${formatFixed(bytes / BYTES_PER_KB, 2)} KB"
            else -> "${bytes.roundToLong()} B"
        }
    }

    fun formatBytesPerSec(bytesPerSec: Double?): String {
        if (bytesPerSec == null || !bytesPerSec.isFinite()) return "—"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatRps(rps: Double): String {
        if (!rps.isFinite()) return "—"
        return if (abs(rps) >= 100.0) {
            formatWithGrouping(rps.roundToLong())
        } else {
            formatFixed(rps, 1)
        }
    }

    fun formatCount(count: Long): String = formatWithGrouping(count)

    fun formatPercent(ratio: Double): String {
        if (!ratio.isFinite()) return "—"
        return "${formatFixed(ratio * 100.0, 2)}%"
    }

    fun formatDeltaPercent(percentDiff: Double?): String {
        if (percentDiff == null || !percentDiff.isFinite()) return "N/A"
        val prefix = if (percentDiff > 0.0) "+" else ""
        return "$prefix${formatFixed(percentDiff, 1)}%"
    }

    fun formatDurationMs(durationMs: Long): String {
        val sec = durationMs.coerceAtLeast(0L).toDouble() / MS_PER_SEC
        return "${formatFixed(sec, 2)} s"
    }

    fun formatTimestamp(epochMs: Long): String {
        val dt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        return dt.format(TIMESTAMP_FORMAT)
    }

    fun formatFixed(value: Double, decimals: Int): String {
        if (!value.isFinite()) return "—"
        val factor = when (decimals) {
            0 -> 1L
            1 -> 10L
            2 -> 100L
            else -> {
                var f = 1L
                repeat(decimals) { f *= 10L }
                f
            }
        }
        val scaled = (value * factor).roundToLong()
        val sign = if (scaled < 0L) "-" else ""
        val absScaled = abs(scaled)
        if (decimals == 0) return "$sign$absScaled"
        val whole = absScaled / factor
        val frac = (absScaled % factor).toString().padStart(decimals, '0')
        return "$sign$whole.$frac"
    }

    fun toAutocannonText(report: LoadTestReport): String = buildString {
        appendLine("Target  : ${report.method.name} ${report.url}")
        appendLine("Engine  : ${report.engineName} (${report.httpVersionUsed.name})")
        appendLine("Duration: ${formatFixed(report.elapsedMs.toDouble() / MS_PER_SEC, 2)} s | CO-Corrected: ${report.coCorrected}")
        appendLine()

        appendLine("Latency (ms):")
        appendLine(
            formatTable(
                headers = listOf("Stat", "Min", "50%", "75%", "90%", "95%", "99%", "99.9%", "Max", "Avg", "Stdev"),
                rows = listOf(
                    listOf(
                        "Latency",
                        formatNsAsMs(report.latency.minNs.toDouble()),
                        formatNsAsMs(report.latency.p50Ns.toDouble()),
                        formatNsAsMs(report.latency.p75Ns.toDouble()),
                        formatNsAsMs(report.latency.p90Ns.toDouble()),
                        formatNsAsMs(report.latency.p95Ns.toDouble()),
                        formatNsAsMs(report.latency.p99Ns.toDouble()),
                        formatNsAsMs(report.latency.p999Ns.toDouble()),
                        formatNsAsMs(report.latency.maxNs.toDouble()),
                        formatNsAsMs(report.latency.avgNs),
                        formatNsAsMs(report.latency.stdevNs),
                    )
                ),
            )
        )
        appendLine()

        appendLine("Throughput:")
        val throughputRows = buildList {
            add(
                listOf(
                    "Req/Sec",
                    report.rps.p01.toString(),
                    report.rps.p02p5.toString(),
                    report.rps.p50.toString(),
                    report.rps.p97p5.toString(),
                    formatFixed(report.rps.avg, 2),
                    formatFixed(report.rps.stdev, 2),
                    report.rps.min.toString(),
                    report.rps.max.toString(),
                )
            )
            val wireStats = report.wireBytesPerSec
            if (wireStats != null) {
                add(
                    listOf(
                        "Wire/Sec",
                        formatBytes(wireStats.p01.toDouble()),
                        formatBytes(wireStats.p02p5.toDouble()),
                        formatBytes(wireStats.p50.toDouble()),
                        formatBytes(wireStats.p97p5.toDouble()),
                        formatBytes(wireStats.avg),
                        formatBytes(wireStats.stdev),
                        formatBytes(wireStats.min.toDouble()),
                        formatBytes(wireStats.max.toDouble()),
                    )
                )
            }
            add(
                listOf(
                    "Body/Sec",
                    formatBytes(report.bodyBytesPerSec.p01.toDouble()),
                    formatBytes(report.bodyBytesPerSec.p02p5.toDouble()),
                    formatBytes(report.bodyBytesPerSec.p50.toDouble()),
                    formatBytes(report.bodyBytesPerSec.p97p5.toDouble()),
                    formatBytes(report.bodyBytesPerSec.avg),
                    formatBytes(report.bodyBytesPerSec.stdev),
                    formatBytes(report.bodyBytesPerSec.min.toDouble()),
                    formatBytes(report.bodyBytesPerSec.max.toDouble()),
                )
            )
        }
        appendLine(
            formatTable(
                headers = listOf("Stat", "1%", "2.5%", "50%", "97.5%", "Avg", "Stdev", "Min", "Max"),
                rows = throughputRows,
            )
        )

        if (report.statusCounts.isNotEmpty()) {
            appendLine()
            appendLine("Status Codes:")
            for ([code, count] in report.statusCounts.entries.sortedBy { it.key }) {
                appendLine("  $code : $count")
            }
        }

        if (report.errorCounts.isNotEmpty()) {
            appendLine()
            appendLine("Errors:")
            for ([kind, count] in report.errorCounts.entries.sortedBy { it.key.name }) {
                appendLine("  ${kind.name} : $count")
            }
        }

        appendLine()
        appendLine("Summary:")
        appendLine("  Total Requests : ${report.totalRequests}")
        appendLine("  Success Count  : ${report.successCount} (${formatFixed(report.successRate * 100.0, 2)}%)")
        appendLine("  Error Count    : ${report.errorCount} (${formatFixed(report.errorRate * 100.0, 2)}%)")
        appendLine("  Wire Read      : ${report.totalWireBytesRead?.let { formatBytes(it.toDouble()) } ?: "N/A"}")
        appendLine("  Body Read      : ${formatBytes(report.totalBodyBytesRead.toDouble())}")
    }

    private fun formatNsAsMs(latencyNs: Double): String =
        formatFixed(latencyNs / NS_PER_MS, 2)

    private fun formatTable(
        headers: List<String>,
        rows: List<List<String>>,
    ): String {
        val widths = IntArray(headers.size) { col -> headers[col].length }
        for (row in rows) {
            for (col in row.indices) {
                if (row[col].length > widths[col]) {
                    widths[col] = row[col].length
                }
            }
        }
        val topBorder = widths.joinToString("─┬─", prefix = "┌─", postfix = "─┐") { "─".repeat(it) }
        val midBorder = widths.joinToString("─┼─", prefix = "├─", postfix = "─┤") { "─".repeat(it) }
        val bottomBorder = widths.joinToString("─┴─", prefix = "└─", postfix = "─┘") { "─".repeat(it) }
        fun formatRow(cells: List<String>): String =
            cells.mapIndexed { col, text -> text.padEnd(widths[col]) }
                .joinToString(" │ ", prefix = "│ ", postfix = " │")

        return buildString {
            appendLine(topBorder)
            appendLine(formatRow(headers))
            appendLine(midBorder)
            for (row in rows) {
                appendLine(formatRow(row))
            }
            append(bottomBorder)
        }
    }

    private fun formatWithGrouping(value: Long): String {
        val sign = if (value < 0L) "-" else ""
        val digits = abs(value).toString()
        if (digits.length <= 3) return "$sign$digits"
        val out = StringBuilder(sign)
        val firstGroupLen = digits.length % 3
        if (firstGroupLen > 0) {
            out.append(digits, 0, firstGroupLen)
        }
        var i = firstGroupLen
        while (i < digits.length) {
            if (i > 0) out.append(',')
            out.append(digits, i, i + 3)
            i += 3
        }
        return out.toString()
    }
}
