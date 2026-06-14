package org.dsqrwym.localload.util

import org.dsqrwym.localload.engine.metrics.TestReport

/**
 * 将 TestReport 格式化为 autocannon 风格的终端报告字符串
 */
fun TestReport.toFormattedReport(): String {
    return buildString {
        appendLine("Latency Statistics: ")
        appendLine(
            buildTable(
                headers = listOf(
                    "Stat",
                    "2.5%",
                    "50%",
                    "97.5%",
                    "99%",
                    "Avg",
                    "Stdev",
                    "Max"
                ),
                rows = listOf(
                    listOf(
                        "Latency",
                        "$p02p5LatencyMs ms",
                        "$p50LatencyMs ms",
                        "$p97p5LatencyMs ms",
                        "$p99LatencyMs ms",
                        "${avgLatencyMs.roundToDisplay()} ms",
                        "${stdevLatencyMs.roundToDisplay()} ms",
                        "$maxLatencyMs ms"
                    )
                )
            )
        )

        appendLine()
        appendLine("Throughput Statistics: ")
        appendLine(
            buildTable(
                headers = listOf(
                    "Stat",
                    "1%",
                    "2.5%",
                    "50%",
                    "97.5%",
                    "Avg",
                    "Stdev",
                    "Min",
                    "Max"
                ),
                rows = listOf(
                    listOf(
                        "Req/Sec",
                        p01Rps.toString(),
                        p02p5Rps.toString(),
                        p50Rps.toString(),
                        p97p5Rps.toString(),
                        avgRps.roundToDisplay(),
                        stdevRps.roundToDisplay(),
                        minRps.toString(),
                        maxRps.toString()
                    ),
                    listOf(
                        "Bytes/Sec",
                        p01BytesPerSec.toBytesDisplay(),
                        p02p5BytesPerSec.toBytesDisplay(),
                        p50BytesPerSec.toBytesDisplay(),
                        p97p5BytesPerSec.toBytesDisplay(),
                        avgBytesPerSec.toLong().toBytesDisplay(),
                        stdevBytesPerSec.toLong().toBytesDisplay(),
                        minBytesPerSec.toBytesDisplay(),
                        maxBytesPerSec.toBytesDisplay()
                    )
                )
            )
        )

        appendLine()

        if (statusCounts.isNotEmpty()) {
            appendLine("Status Codes: ")
            // 按状态码升序排列
            statusCounts.entries
                .sortedBy { it.key }
                .forEach { (code, count) ->
                    appendLine("$code : $count")
                }

            appendLine()
        }

        appendLine("Summary:")
        appendLine("Duration       : ${durationMs.toDurationDisplay()}")
        appendLine("Total Requests : $totalRequests")
        appendLine("Success Count  : $successCount")
        appendLine("Error Count    : $errorCount")
        appendLine("Success Rate   : ${successRate.toPercentDisplay()}")
        appendLine("Error Rate     : ${errorRate.toPercentDisplay()}")
        appendLine("Total Read     : ${totalBytesRead.toBytesDisplay()}")
    }
}
