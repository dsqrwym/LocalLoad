package org.dsqrwym.localload.engine.metrics

import io.github.dsqrwym.hdrhistogram.Histogram
import io.github.dsqrwym.hdrhistogram.Recorder
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HISTOGRAM_HIGHEST_NS
import org.dsqrwym.localload.engine.config.HISTOGRAM_LOWEST_NS
import org.dsqrwym.localload.engine.config.HISTOGRAM_SIGNIFICANT_DIGITS
import org.dsqrwym.localload.engine.config.HTTP_STATUS_MIN
import org.dsqrwym.localload.engine.config.HTTP_STATUS_SLOTS
import org.dsqrwym.localload.engine.config.HTTP_SUCCESS_MAX
import org.dsqrwym.localload.engine.config.HTTP_SUCCESS_MIN
import org.dsqrwym.localload.engine.config.INITIAL_SECOND_BUCKETS_CAPACITY
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.MS_PER_SECOND
import org.dsqrwym.localload.engine.driver.MetricsSink
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicLongArray
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * 基于 HdrHistogram-Kotlin 双缓冲 Recorder 的无锁统计引擎。
 * 热路径只执行原子递增与无锁直方图记录；区间回收与秒级桶归并仅由单个汇报协程串行调用。
 */
@OptIn(ExperimentalAtomicApi::class)
internal class MetricsEngine(
    private val spec: LoadTestSpec,
    private val engineName: String,
    private val startedAtEpochMs: Long,
    private val runId: String,
) : MetricsSink {
    private val recorder = Recorder(
        lowestDiscernibleValue = HISTOGRAM_LOWEST_NS,
        highestTrackableValue = HISTOGRAM_HIGHEST_NS,
        numberOfSignificantValueDigits = HISTOGRAM_SIGNIFICANT_DIGITS,
    )
    private val totalHistogram = Histogram(
        lowestDiscernibleValue = HISTOGRAM_LOWEST_NS,
        highestTrackableValue = HISTOGRAM_HIGHEST_NS,
        numberOfSignificantValueDigits = HISTOGRAM_SIGNIFICANT_DIGITS,
    )
    private val maxRecordableNs = totalHistogram.highestRecordableValue
    private var recycledIntervalHistogram: Histogram? = null

    private val recordingActive = AtomicBoolean(spec.warmupMs == 0L)
    private val coCorrectedUsed = AtomicBoolean(false)

    private val totalRequests = AtomicLong(0L)
    private val successCount = AtomicLong(0L)
    private val errorCount = AtomicLong(0L)
    private val totalBytesRead = AtomicLong(0L)
    private val overflowLatencyCount = AtomicLong(0L)

    private val intervalRequests = AtomicLong(0L)
    private val intervalBytes = AtomicLong(0L)
    private val secondRequests = AtomicLong(0L)
    private val secondBytes = AtomicLong(0L)

    private val statusCodeCounts = AtomicLongArray(HTTP_STATUS_SLOTS)
    private val errorKindCounts = AtomicLongArray(RequestErrorKind.entries.size)

    // 仅由单线程 sample() / buildReport() 访问，不在热路径触碰。
    private var lastSampleElapsedMs = 0L
    private var lastSecondMarkMs = 0L
    private var secondRpsBuckets = LongArray(INITIAL_SECOND_BUCKETS_CAPACITY)
    private var secondByteBuckets = LongArray(INITIAL_SECOND_BUCKETS_CAPACITY)
    private var secondBucketCount = 0

    fun markWarmupFinished() {
        recordingActive.store(true)
    }

    val isRecordingActive: Boolean
        get() = recordingActive.load()

    val currentTotalRequests: Long
        get() = totalRequests.load()

    val currentErrorCount: Long
        get() = errorCount.load()

    val overflowCount: Long
        get() = overflowLatencyCount.load()

    override fun onSuccess(
        latencyNs: Long,
        statusCode: Int,
        bytesRead: Long,
        expectedIntervalNs: Long,
    ) {
        if (!recordingActive.load()) return

        recordLatency(latencyNs, expectedIntervalNs)
        totalRequests.fetchAndAdd(1L)
        if (statusCode in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX) {
            successCount.fetchAndAdd(1L)
        } else {
            errorCount.fetchAndAdd(1L)
        }
        if (bytesRead > 0L) {
            totalBytesRead.fetchAndAdd(bytesRead)
            intervalBytes.fetchAndAdd(bytesRead)
            secondBytes.fetchAndAdd(bytesRead)
        }
        intervalRequests.fetchAndAdd(1L)
        secondRequests.fetchAndAdd(1L)

        val statusSlot = statusCode - HTTP_STATUS_MIN
        if (statusSlot in 0 until HTTP_STATUS_SLOTS) {
            statusCodeCounts.fetchAndAddAt(statusSlot, 1L)
        }
    }

    override fun onError(
        latencyNs: Long,
        errorKind: RequestErrorKind,
        expectedIntervalNs: Long,
    ) {
        if (!recordingActive.load()) return

        recordLatency(latencyNs, expectedIntervalNs)
        totalRequests.fetchAndAdd(1L)
        errorCount.fetchAndAdd(1L)
        intervalRequests.fetchAndAdd(1L)
        secondRequests.fetchAndAdd(1L)
        errorKindCounts.fetchAndAddAt(errorKind.ordinal, 1L)
    }

    private fun recordLatency(latencyNs: Long, expectedIntervalNs: Long) {
        val clampedNs = when {
            latencyNs < 0L -> 0L
            latencyNs > maxRecordableNs -> {
                overflowLatencyCount.fetchAndAdd(1L)
                maxRecordableNs
            }
            else -> latencyNs
        }
        if (expectedIntervalNs > 0L) {
            coCorrectedUsed.store(true)
            recorder.recordValueWithExpectedInterval(clampedNs, expectedIntervalNs)
        } else {
            recorder.recordValue(clampedNs)
        }
    }

    /**
     * 回收一个区间直方图并归并至总分布，同时产出当前瞬时快照。
     * 禁止并发调用。
     */
    fun sample(elapsedMs: Long): LiveMetricsSnapshot {
        val interval = recorder.getIntervalHistogram(recycledIntervalHistogram)
        recycledIntervalHistogram = interval
        totalHistogram.add(interval)

        val dtMs = (elapsedMs - lastSampleElapsedMs).coerceAtLeast(1L)
        lastSampleElapsedMs = elapsedMs

        val reqInInterval = intervalRequests.exchange(0L)
        val bytesInInterval = intervalBytes.exchange(0L)
        flushElapsedSecondBuckets(elapsedMs)

        val total = totalRequests.load()
        val errors = errorCount.load()
        val hasIntervalSamples = interval.totalCount > 0L

        return LiveMetricsSnapshot(
            elapsedMs = elapsedMs,
            totalRequests = total,
            successCount = successCount.load(),
            errorCount = errors,
            totalBytesRead = totalBytesRead.load(),
            currentRps = reqInInterval.toDouble() * MS_PER_SECOND / dtMs.toDouble(),
            currentBytesPerSec = bytesInInterval.toDouble() * MS_PER_SECOND / dtMs.toDouble(),
            errorRate = if (total == 0L) 0.0 else errors.toDouble() / total.toDouble(),
            avgLatencyNs = if (hasIntervalSamples) interval.mean else 0.0,
            p50LatencyNs = if (hasIntervalSamples) interval.valueAtPercentile(50.0) else 0L,
            p95LatencyNs = if (hasIntervalSamples) interval.valueAtPercentile(95.0) else 0L,
            p99LatencyNs = if (hasIntervalSamples) interval.valueAtPercentile(99.0) else 0L,
        )
    }

    /**
     * 在压测停止且所有并发写入完成后调用，执行最后一次区间归并并构建最终报告。
     */
    fun buildReport(finalElapsedMs: Long): LoadTestReport {
        val finalInterval = recorder.getIntervalHistogram(recycledIntervalHistogram)
        recycledIntervalHistogram = finalInterval
        totalHistogram.add(finalInterval)

        intervalRequests.exchange(0L)
        intervalBytes.exchange(0L)
        flushFinalSecondBucket(finalElapsedMs)

        val total = totalRequests.load()
        val successes = successCount.load()
        val errors = errorCount.load()

        val latencyStats = if (totalHistogram.totalCount == 0L) {
            LatencyStats(0L, 0L, 0.0, 0.0, 0L, 0L, 0L, 0L, 0L, 0L)
        } else {
            LatencyStats(
                minNs = totalHistogram.minValue,
                maxNs = totalHistogram.maxValue,
                avgNs = totalHistogram.mean,
                stdevNs = totalHistogram.stdDeviation,
                p50Ns = totalHistogram.valueAtPercentile(50.0),
                p75Ns = totalHistogram.valueAtPercentile(75.0),
                p90Ns = totalHistogram.valueAtPercentile(90.0),
                p95Ns = totalHistogram.valueAtPercentile(95.0),
                p99Ns = totalHistogram.valueAtPercentile(99.0),
                p999Ns = totalHistogram.valueAtPercentile(99.9),
            )
        }

        val statusMap = LinkedHashMap<Int, Long>()
        for (slot in 0 until HTTP_STATUS_SLOTS) {
            val count = statusCodeCounts.loadAt(slot)
            if (count > 0L) {
                statusMap[HTTP_STATUS_MIN + slot] = count
            }
        }

        val errorMap = LinkedHashMap<RequestErrorKind, Long>()
        for (kind in RequestErrorKind.entries) {
            val count = errorKindCounts.loadAt(kind.ordinal)
            if (count > 0L) {
                errorMap[kind] = count
            }
        }

        return LoadTestReport(
            id = runId,
            label = spec.label,
            startedAtEpochMs = startedAtEpochMs,
            elapsedMs = finalElapsedMs.coerceAtLeast(0L),
            url = spec.url,
            method = spec.method,
            httpVersionUsed = spec.http.version,
            engineName = engineName,
            coCorrected = coCorrectedUsed.load(),
            totalRequests = total,
            successCount = successes,
            errorCount = errors,
            successRate = if (total == 0L) 0.0 else successes.toDouble() / total.toDouble(),
            errorRate = if (total == 0L) 0.0 else errors.toDouble() / total.toDouble(),
            totalBytesRead = totalBytesRead.load(),
            latency = latencyStats,
            rps = computeDistribution(secondRpsBuckets, secondBucketCount),
            bytesPerSec = computeDistribution(secondByteBuckets, secondBucketCount),
            statusCounts = statusMap,
            errorCounts = errorMap,
            histogramV2Base64 = totalHistogram.encodeToCompressedBase64(),
        )
    }

    private fun flushElapsedSecondBuckets(elapsedMs: Long) {
        val elapsedSinceLastSecMs = elapsedMs - lastSecondMarkMs
        if (elapsedSinceLastSecMs < MS_PER_SECOND) return

        val req = secondRequests.exchange(0L)
        val bytes = secondBytes.exchange(0L)
        val normalizedRps = (req.toDouble() * MS_PER_SECOND / elapsedSinceLastSecMs.toDouble()).roundToLong()
        val normalizedBytes = (bytes.toDouble() * MS_PER_SECOND / elapsedSinceLastSecMs.toDouble()).roundToLong()
        appendSecondBucket(normalizedRps, normalizedBytes)
        lastSecondMarkMs = elapsedMs
    }

    private fun flushFinalSecondBucket(finalElapsedMs: Long) {
        val remainingReq = secondRequests.exchange(0L)
        val remainingBytes = secondBytes.exchange(0L)
        if (remainingReq == 0L && remainingBytes == 0L) return

        val spanMs = (finalElapsedMs - lastSecondMarkMs).coerceAtLeast(1L)
        val normalizedRps = (remainingReq.toDouble() * MS_PER_SECOND / spanMs.toDouble()).roundToLong()
        val normalizedBytes = (remainingBytes.toDouble() * MS_PER_SECOND / spanMs.toDouble()).roundToLong()
        appendSecondBucket(normalizedRps, normalizedBytes)
        lastSecondMarkMs = finalElapsedMs
    }

    private fun appendSecondBucket(rps: Long, bytesPerSec: Long) {
        if (secondBucketCount >= secondRpsBuckets.size) {
            val newSize = secondRpsBuckets.size * 2
            secondRpsBuckets = secondRpsBuckets.copyOf(newSize)
            secondByteBuckets = secondByteBuckets.copyOf(newSize)
        }
        secondRpsBuckets[secondBucketCount] = rps
        secondByteBuckets[secondBucketCount] = bytesPerSec
        secondBucketCount++
    }

    private fun computeDistribution(values: LongArray, count: Int): DistributionStats {
        if (count == 0) {
            return DistributionStats(0L, 0L, 0.0, 0.0, 0L, 0L, 0L, 0L)
        }
        val sorted = values.copyOf(count)
        sorted.sort()

        var sum = 0.0
        for (value in sorted) {
            sum += value.toDouble()
        }
        val avg = sum / count.toDouble()

        var varianceSum = 0.0
        for (value in sorted) {
            val diff = value.toDouble() - avg
            varianceSum += diff * diff
        }
        val stdev = sqrt(varianceSum / count.toDouble())

        return DistributionStats(
            min = sorted[0],
            max = sorted[count - 1],
            avg = avg,
            stdev = stdev,
            p01 = sorted[percentileIndex(count, 1.0)],
            p02p5 = sorted[percentileIndex(count, 2.5)],
            p50 = sorted[percentileIndex(count, 50.0)],
            p97p5 = sorted[percentileIndex(count, 97.5)],
        )
    }

    private fun percentileIndex(size: Int, percentile: Double): Int {
        return ((percentile / 100.0) * (size - 1)).toInt().coerceIn(0, size - 1)
    }
}
