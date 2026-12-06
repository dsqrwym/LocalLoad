package org.dsqrwym.localload.engine.metrics

import io.github.dsqrwym.hdrhistogram.Histogram
import org.dsqrwym.localload.engine.config.MS_PER_SECOND
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND
import kotlin.math.abs
import kotlin.math.roundToLong

public object ReportExporter {
    public fun toAutocannonText(report: LoadTestReport): String = buildString {
        appendLine("Target  : ${report.method.name} ${report.url}")
        appendLine("Engine  : ${report.engineName} (${report.httpVersionUsed.name})")
        appendLine("Duration: ${formatFixed(report.elapsedMs.toDouble() / MS_PER_SECOND, 2)} s | CO-Corrected: ${report.coCorrected}")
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
            for ((code, count) in report.statusCounts.entries.sortedBy { it.key }) {
                appendLine("  $code : $count")
            }
        }

        if (report.errorCounts.isNotEmpty()) {
            appendLine()
            appendLine("Errors:")
            for ((kind, count) in report.errorCounts.entries.sortedBy { it.key.name }) {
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

    public fun toHgrm(
        report: LoadTestReport,
        percentileTicksPerHalfDistance: Int = 5,
        outputValueUnitScalingRatio: Double = NS_PER_MILLISECOND.toDouble(),
    ): String {
        val histogram = Histogram.decodeFromCompressedBase64(report.histogramV2Base64)
        return histogram.outputPercentileDistribution(
            percentileTicksPerHalfDistance = percentileTicksPerHalfDistance,
            outputValueUnitScalingRatio = outputValueUnitScalingRatio,
            useCsvFormat = false,
        )
    }

    public fun toCsv(
        report: LoadTestReport,
        percentileTicksPerHalfDistance: Int = 5,
        outputValueUnitScalingRatio: Double = NS_PER_MILLISECOND.toDouble(),
    ): String {
        val histogram = Histogram.decodeFromCompressedBase64(report.histogramV2Base64)
        return histogram.outputPercentileDistribution(
            percentileTicksPerHalfDistance = percentileTicksPerHalfDistance,
            outputValueUnitScalingRatio = outputValueUnitScalingRatio,
            useCsvFormat = true,
        )
    }

    public fun extractPercentileSeries(
        report: LoadTestReport,
        percentileTicksPerHalfDistance: Int = 5,
    ): List<PercentilePoint> {
        val histogram = Histogram.decodeFromCompressedBase64(report.histogramV2Base64)
        val result = mutableListOf<PercentilePoint>()
        for (entry in histogram.percentiles(percentileTicksPerHalfDistance)) {
            result.add(
                PercentilePoint(
                    percentile = entry.percentileLevelIteratedTo,
                    latencyNs = entry.valueIteratedTo,
                    totalCountToValue = entry.totalCountToThisValue,
                )
            )
        }
        return result
    }

    private fun formatNsAsMs(latencyNs: Double): String =
        formatFixed(latencyNs / NS_PER_MILLISECOND.toDouble(), 2)

    private fun formatBytes(bytes: Double): String {
        val absBytes = abs(bytes)
        return when {
            absBytes >= 1_073_741_824.0 -> "${formatFixed(bytes / 1_073_741_824.0, 2)} GB"
            absBytes >= 1_048_576.0 -> "${formatFixed(bytes / 1_048_576.0, 2)} MB"
            absBytes >= 1_024.0 -> "${formatFixed(bytes / 1_024.0, 2)} KB"
            else -> "${bytes.roundToLong()} B"
        }
    }

    // Pure-Kotlin locale-neutral fixed decimal formatter for all KMP targets.
    private fun formatFixed(value: Double, decimals: Int): String {
        if (!value.isFinite()) return value.toString()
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

        val integerPart = absScaled / factor
        val fracPart = (absScaled % factor).toString().padStart(decimals, '0')
        return "$sign$integerPart.$fracPart"
    }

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
}
