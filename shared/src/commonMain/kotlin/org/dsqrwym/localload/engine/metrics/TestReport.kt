package org.dsqrwym.localload.engine.metrics

data class TestReport(
    val durationMs: Long,
    val statusCounts: Map<Int, Long>,
    // requests
    val totalRequests: Long,
    val successCount: Long,
    val errorCount: Long,

    val successRate: Double,
    val errorRate: Double,
    // latency
    val avgLatencyMs: Double,
    val stdevLatencyMs: Double,
    val maxLatencyMs: Long,
    // latency percentiles
    val p02p5LatencyMs: Long,
    val p50LatencyMs: Long,
    val p97p5LatencyMs: Long,
    val p99LatencyMs: Long,

    // req/sec
    val avgRps: Double,
    val minRps: Long,
    val maxRps: Long,
    val stdevRps: Double,

    val p01Rps: Long,
    val p02p5Rps: Long,
    val p50Rps: Long,
    val p97p5Rps: Long,

    // bytes/sec
    val avgBytesPerSec: Double,
    val stdevBytesPerSec: Double,
    val minBytesPerSec: Long,
    val maxBytesPerSec: Long,

    val p01BytesPerSec: Long,
    val p02p5BytesPerSec: Long,
    val p50BytesPerSec: Long,
    val p97p5BytesPerSec: Long,

    val totalBytesRead: Long
)