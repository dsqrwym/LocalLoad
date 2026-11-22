package org.dsqrwym.localload.engine.metrics

public object ReportDiffCalculator {
    public fun diff(
        baseline: LoadTestReport,
        current: LoadTestReport,
    ): ReportDiff = ReportDiff(
        baselineId = baseline.id,
        currentId = current.id,
        avgRps = delta(baseline.rps.avg, current.rps.avg),
        avgLatencyNs = delta(baseline.latency.avgNs, current.latency.avgNs),
        p50LatencyNs = delta(baseline.latency.p50Ns.toDouble(), current.latency.p50Ns.toDouble()),
        p95LatencyNs = delta(baseline.latency.p95Ns.toDouble(), current.latency.p95Ns.toDouble()),
        p99LatencyNs = delta(baseline.latency.p99Ns.toDouble(), current.latency.p99Ns.toDouble()),
        errorRate = delta(baseline.errorRate, current.errorRate),
        avgWireBytesPerSec = if (baseline.wireBytesPerSec != null && current.wireBytesPerSec != null) {
            delta(baseline.wireBytesPerSec.avg, current.wireBytesPerSec.avg)
        } else {
            null
        },
        avgBodyBytesPerSec = delta(baseline.bodyBytesPerSec.avg, current.bodyBytesPerSec.avg),
    )

    private fun delta(baseline: Double, current: Double): MetricDelta {
        val absoluteDiff = current - baseline
        val percentDiff = if (baseline == 0.0) null else (absoluteDiff / baseline) * 100.0
        return MetricDelta(
            baseline = baseline,
            current = current,
            absoluteDiff = absoluteDiff,
            percentDiff = percentDiff,
        )
    }
}
