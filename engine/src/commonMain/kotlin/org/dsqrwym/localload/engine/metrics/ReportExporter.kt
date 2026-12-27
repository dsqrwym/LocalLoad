package org.dsqrwym.localload.engine.metrics

import io.github.dsqrwym.hdrhistogram.Histogram
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND

public object ReportExporter {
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
}
