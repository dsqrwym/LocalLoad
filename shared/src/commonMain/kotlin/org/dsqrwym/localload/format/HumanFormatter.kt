package org.dsqrwym.localload.format

import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.time.Instant

object HumanFormatter {
    fun formatLatencyNs(latencyNs: Double): String {
        if (!latencyNs.isFinite()) return "—"
        return when {
            abs(latencyNs) < 1_000_000.0 -> "${formatFixed(latencyNs / 1_000.0, 2)} µs"
            abs(latencyNs) < 1_000_000_000.0 -> "${formatFixed(latencyNs / 1_000_000.0, 2)} ms"
            else -> "${formatFixed(latencyNs / 1_000_000_000.0, 2)} s"
        }
    }

    fun formatBytes(bytes: Double?): String {
        if (bytes == null || !bytes.isFinite()) return "—"
        val absBytes = abs(bytes)
        return when {
            absBytes >= 1_073_741_824.0 -> "${formatFixed(bytes / 1_073_741_824.0, 2)} GB"
            absBytes >= 1_048_576.0 -> "${formatFixed(bytes / 1_048_576.0, 2)} MB"
            absBytes >= 1_024.0 -> "${formatFixed(bytes / 1_024.0, 2)} KB"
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
        val sec = durationMs.coerceAtLeast(0L).toDouble() / 1_000.0
        return "${formatFixed(sec, 2)} s"
    }

    fun formatTimestamp(epochMs: Long): String {
        val dt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
        val y = dt.year.toString().padStart(4, '0')
        val mo = dt.month.number.toString().padStart(2, '0')
        val d = dt.day.toString().padStart(2, '0')
        val h = dt.hour.toString().padStart(2, '0')
        val mi = dt.minute.toString().padStart(2, '0')
        val s = dt.second.toString().padStart(2, '0')
        return "$y-$mo-$d $h:$mi:$s"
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
