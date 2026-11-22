package org.dsqrwym.localload.engine.metrics

import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion

public data class LiveMetricsSnapshot(
    public val elapsedMs: Long,
    public val totalRequests: Long,
    public val successCount: Long,
    public val errorCount: Long,
    public val totalWireBytesRead: Long?,
    public val totalBodyBytesRead: Long,
    public val currentRps: Double,
    public val currentWireBytesPerSec: Double?,
    public val currentBodyBytesPerSec: Double,
    public val errorRate: Double,
    public val avgLatencyNs: Double,
    public val p50LatencyNs: Long,
    public val p95LatencyNs: Long,
    public val p99LatencyNs: Long,
) {
    public companion object {
        public val EMPTY: LiveMetricsSnapshot = LiveMetricsSnapshot(
            elapsedMs = 0L,
            totalRequests = 0L,
            successCount = 0L,
            errorCount = 0L,
            totalWireBytesRead = null,
            totalBodyBytesRead = 0L,
            currentRps = 0.0,
            currentWireBytesPerSec = null,
            currentBodyBytesPerSec = 0.0,
            errorRate = 0.0,
            avgLatencyNs = 0.0,
            p50LatencyNs = 0L,
            p95LatencyNs = 0L,
            p99LatencyNs = 0L,
        )
    }
}

public data class LatencyStats(
    public val minNs: Long,
    public val maxNs: Long,
    public val avgNs: Double,
    public val stdevNs: Double,
    public val p50Ns: Long,
    public val p75Ns: Long,
    public val p90Ns: Long,
    public val p95Ns: Long,
    public val p99Ns: Long,
    public val p999Ns: Long,
)

public data class DistributionStats(
    public val min: Long,
    public val max: Long,
    public val avg: Double,
    public val stdev: Double,
    public val p01: Long,
    public val p02p5: Long,
    public val p50: Long,
    public val p97p5: Long,
)

public data class LoadTestReport(
    public val id: String,
    public val label: String?,
    public val startedAtEpochMs: Long,
    public val elapsedMs: Long,
    public val url: String,
    public val method: HttpMethod,
    public val httpVersionUsed: HttpVersion,
    public val engineName: String,
    public val coCorrected: Boolean,
    public val totalRequests: Long,
    public val successCount: Long,
    public val errorCount: Long,
    public val successRate: Double,
    public val errorRate: Double,
    public val totalWireBytesRead: Long?,
    public val totalBodyBytesRead: Long,
    public val latency: LatencyStats,
    public val rps: DistributionStats,
    public val wireBytesPerSec: DistributionStats?,
    public val bodyBytesPerSec: DistributionStats,
    public val statusCounts: Map<Int, Long>,
    public val errorCounts: Map<RequestErrorKind, Long>,
    public val histogramV2Base64: String,
)

public data class MetricDelta(
    public val baseline: Double,
    public val current: Double,
    public val absoluteDiff: Double,
    public val percentDiff: Double?,
)

public data class ReportDiff(
    public val baselineId: String,
    public val currentId: String,
    public val avgRps: MetricDelta,
    public val avgLatencyNs: MetricDelta,
    public val p50LatencyNs: MetricDelta,
    public val p95LatencyNs: MetricDelta,
    public val p99LatencyNs: MetricDelta,
    public val errorRate: MetricDelta,
    public val avgWireBytesPerSec: MetricDelta?,
    public val avgBodyBytesPerSec: MetricDelta,
)

public data class PercentilePoint(
    public val percentile: Double,
    public val latencyNs: Long,
    public val totalCountToValue: Long,
)
