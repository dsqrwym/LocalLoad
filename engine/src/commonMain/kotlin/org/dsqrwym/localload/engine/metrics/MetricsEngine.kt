package org.dsqrwym.localload.engine.metrics

import io.github.dsqrwym.hdrhistogram.Histogram
import io.github.dsqrwym.hdrhistogram.Recorder
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.*
import org.dsqrwym.localload.engine.driver.MetricsSink
import kotlin.concurrent.atomics.*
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
    private val supportsWireByteCounts: Boolean = true,
    initialRecordingActive: Boolean = (spec.warmupMs == 0L),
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

    private val recordingActive = AtomicBoolean(initialRecordingActive)
    private val coCorrectedUsed = AtomicBoolean(false)

    private val totalRequests = AtomicLong(0L)
    private val completedResponses = AtomicLong(0L)
    private val successCount = AtomicLong(0L)
    private val errorCount = AtomicLong(0L)
    private val totalWireBytesRead = AtomicLong(0L)
    private val totalBodyBytesRead = AtomicLong(0L)
    private val overflowLatencyCount = AtomicLong(0L)

    private val statusCodeCounts = AtomicLongArray(HTTP_STATUS_SLOTS)
    private val errorKindCounts = AtomicLongArray(RequestErrorKind.entries.size)

    // 仅由单线程 sample() / buildReport() 访问，不在热路径触碰。
    private var lastSampleElapsedMs = 0L
    private var lastSampleCompletedResponses = 0L
    private var lastSampleWireBytes = 0L
    private var lastSampleBodyBytes = 0L
    private var lastSecondMarkMs = 0L
    private var lastSecondCompletedResponses = 0L
    private var lastSecondWireBytes = 0L
    private var lastSecondBodyBytes = 0L
    private var secondRpsBuckets = LongArray(INITIAL_SECOND_BUCKETS_CAPACITY)
    private var secondWireByteBuckets = LongArray(INITIAL_SECOND_BUCKETS_CAPACITY)
    private var secondBodyByteBuckets = LongArray(INITIAL_SECOND_BUCKETS_CAPACITY)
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

    override fun onWireBytesRead(bytes: Long) {
        if (!supportsWireByteCounts || !recordingActive.load() || bytes <= 0L) return
        totalWireBytesRead += bytes
    }

    override fun onSuccess(
        latencyNs: Long,
        statusCode: Int,
        bodyBytesRead: Long,
        expectedIntervalNs: Long,
    ) {
        if (!recordingActive.load()) return

        recordLatency(latencyNs, expectedIntervalNs)
        totalRequests += 1L
        completedResponses += 1L
        if (statusCode in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX) {
            successCount += 1L
        } else {
            errorCount += 1L
        }
        if (bodyBytesRead > 0L) {
            totalBodyBytesRead += bodyBytesRead
        }

        val statusSlot = statusCode - HTTP_STATUS_MIN
        if (statusSlot in 0 until HTTP_STATUS_SLOTS) {
            val _ = statusCodeCounts.fetchAndAddAt(statusSlot, 1L)
        }
    }

    override fun onError(
        latencyNs: Long,
        errorKind: RequestErrorKind,
        expectedIntervalNs: Long,
    ) {
        if (!recordingActive.load()) return

        // Transport/timeout failures increment error counters only; never pollute HTTP response latency or Req/Sec.
        totalRequests += 1L
        errorCount += 1L
        val _ = errorKindCounts.fetchAndAddAt(errorKind.ordinal, 1L)
    }

    private fun recordLatency(latencyNs: Long, expectedIntervalNs: Long) {
        val clampedNs = when {
            latencyNs < 0L -> 0L
            latencyNs > maxRecordableNs -> {
                overflowLatencyCount += 1L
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

        val currentCompleted = completedResponses.load()
        val currentWireBytes = if (supportsWireByteCounts) totalWireBytesRead.load() else 0L
        val currentBodyBytes = totalBodyBytesRead.load()

        val reqInInterval = (currentCompleted - lastSampleCompletedResponses).coerceAtLeast(0L)
        val wireBytesInInterval = (currentWireBytes - lastSampleWireBytes).coerceAtLeast(0L)
        val bodyBytesInInterval = (currentBodyBytes - lastSampleBodyBytes).coerceAtLeast(0L)
        lastSampleCompletedResponses = currentCompleted
        lastSampleWireBytes = currentWireBytes
        lastSampleBodyBytes = currentBodyBytes

        flushElapsedSecondBuckets(elapsedMs, currentCompleted, currentWireBytes, currentBodyBytes)

        val total = totalRequests.load()
        val errors = errorCount.load()
        val hasIntervalSamples = interval.totalCount > 0L

        return LiveMetricsSnapshot(
            elapsedMs = elapsedMs,
            totalRequests = total,
            successCount = successCount.load(),
            errorCount = errors,
            totalWireBytesRead = if (supportsWireByteCounts) currentWireBytes else null,
            totalBodyBytesRead = currentBodyBytes,
            currentRps = reqInInterval.toDouble() * MS_PER_SECOND / dtMs.toDouble(),
            currentWireBytesPerSec = if (supportsWireByteCounts) {
                wireBytesInInterval.toDouble() * MS_PER_SECOND / dtMs.toDouble()
            } else {
                null
            },
            currentBodyBytesPerSec = bodyBytesInInterval.toDouble() * MS_PER_SECOND / dtMs.toDouble(),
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

        val finalCompleted = completedResponses.load()
        val finalWireBytes = if (supportsWireByteCounts) totalWireBytesRead.load() else 0L
        val finalBodyBytes = totalBodyBytesRead.load()
        lastSampleCompletedResponses = finalCompleted
        lastSampleWireBytes = finalWireBytes
        lastSampleBodyBytes = finalBodyBytes
        flushFinalSecondBucket(finalElapsedMs, finalCompleted, finalWireBytes, finalBodyBytes)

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

        val safeElapsedMs = finalElapsedMs.coerceAtLeast(0L)
        val timeScale = if (safeElapsedMs > 0L) MS_PER_SECOND.toDouble() / safeElapsedMs.toDouble() else null
        val rpsAvg = timeScale?.let { completedResponses.load().toDouble() * it }
        val wireAvg = if (supportsWireByteCounts) timeScale?.let { totalWireBytesRead.load().toDouble() * it } else null
        val bodyAvg = timeScale?.let { totalBodyBytesRead.load().toDouble() * it }

        return LoadTestReport(
            id = runId,
            label = spec.label,
            startedAtEpochMs = startedAtEpochMs,
            elapsedMs = safeElapsedMs,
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
            totalWireBytesRead = if (supportsWireByteCounts) totalWireBytesRead.load() else null,
            totalBodyBytesRead = totalBodyBytesRead.load(),
            latency = latencyStats,
            rps = computeDistribution(secondRpsBuckets, secondBucketCount, timeWeightedAvg = rpsAvg),
            wireBytesPerSec = if (supportsWireByteCounts) {
                computeDistribution(secondWireByteBuckets, secondBucketCount, timeWeightedAvg = wireAvg)
            } else {
                null
            },
            bodyBytesPerSec = computeDistribution(secondBodyByteBuckets, secondBucketCount, timeWeightedAvg = bodyAvg),
            statusCounts = statusMap,
            errorCounts = errorMap,
            histogramV2Base64 = totalHistogram.encodeToCompressedBase64(),
        )
    }

    private fun flushElapsedSecondBuckets(
        elapsedMs: Long,
        currentCompleted: Long,
        currentWireBytes: Long,
        currentBodyBytes: Long,
    ) {
        val elapsedSinceLastSecMs = elapsedMs - lastSecondMarkMs
        if (elapsedSinceLastSecMs < MS_PER_SECOND) return

        val req = (currentCompleted - lastSecondCompletedResponses).coerceAtLeast(0L)
        val wireBytes = (currentWireBytes - lastSecondWireBytes).coerceAtLeast(0L)
        val bodyBytes = (currentBodyBytes - lastSecondBodyBytes).coerceAtLeast(0L)
        lastSecondCompletedResponses = currentCompleted
        lastSecondWireBytes = currentWireBytes
        lastSecondBodyBytes = currentBodyBytes

        val scale = MS_PER_SECOND.toDouble() / elapsedSinceLastSecMs.toDouble()
        appendSecondBucket(
            rps = (req.toDouble() * scale).roundToLong(),
            wireBytesPerSec = (wireBytes.toDouble() * scale).roundToLong(),
            bodyBytesPerSec = (bodyBytes.toDouble() * scale).roundToLong(),
        )
        lastSecondMarkMs = elapsedMs
    }

    private fun flushFinalSecondBucket(
        finalElapsedMs: Long,
        finalCompleted: Long,
        finalWireBytes: Long,
        finalBodyBytes: Long,
    ) {
        val remainingReq = (finalCompleted - lastSecondCompletedResponses).coerceAtLeast(0L)
        val remainingWireBytes = (finalWireBytes - lastSecondWireBytes).coerceAtLeast(0L)
        val remainingBodyBytes = (finalBodyBytes - lastSecondBodyBytes).coerceAtLeast(0L)
        lastSecondCompletedResponses = finalCompleted
        lastSecondWireBytes = finalWireBytes
        lastSecondBodyBytes = finalBodyBytes
        if (remainingReq == 0L && remainingWireBytes == 0L && remainingBodyBytes == 0L) return

        val spanMs = finalElapsedMs - lastSecondMarkMs
        // Avoid magnifying a short trailing slice into a distorted 1-second bucket; totals remain exact.
        if (secondBucketCount > 0 && spanMs < MIN_FINAL_BUCKET_SPAN_MS) {
            return
        }
        val safeSpanMs = spanMs.coerceAtLeast(1L)
        val scale = MS_PER_SECOND.toDouble() / safeSpanMs.toDouble()
        appendSecondBucket(
            rps = (remainingReq.toDouble() * scale).roundToLong(),
            wireBytesPerSec = (remainingWireBytes.toDouble() * scale).roundToLong(),
            bodyBytesPerSec = (remainingBodyBytes.toDouble() * scale).roundToLong(),
        )
        lastSecondMarkMs = finalElapsedMs
    }

    private fun appendSecondBucket(rps: Long, wireBytesPerSec: Long, bodyBytesPerSec: Long) {
        if (secondBucketCount >= secondRpsBuckets.size) {
            val newSize = secondRpsBuckets.size * 2
            secondRpsBuckets = secondRpsBuckets.copyOf(newSize)
            secondWireByteBuckets = secondWireByteBuckets.copyOf(newSize)
            secondBodyByteBuckets = secondBodyByteBuckets.copyOf(newSize)
        }
        secondRpsBuckets[secondBucketCount] = rps
        secondWireByteBuckets[secondBucketCount] = wireBytesPerSec
        secondBodyByteBuckets[secondBucketCount] = bodyBytesPerSec
        secondBucketCount++
    }

    private fun computeDistribution(
        values: LongArray,
        count: Int,
        timeWeightedAvg: Double?,
    ): DistributionStats {
        if (count == 0) {
            return DistributionStats(0L, 0L, 0.0, 0.0, 0L, 0L, 0L, 0L)
        }
        val sorted = values.copyOf(count)
        sorted.sort()

        var sum = 0.0
        for (value in sorted) {
            sum += value.toDouble()
        }
        val bucketMean = sum / count.toDouble()

        var varianceSum = 0.0
        for (value in sorted) {
            val diff = value.toDouble() - bucketMean
            varianceSum += diff * diff
        }
        val stdev = sqrt(varianceSum / count.toDouble())

        return DistributionStats(
            min = sorted[0],
            max = sorted[count - 1],
            avg = timeWeightedAvg ?: bucketMean,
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

    private companion object {
        const val MIN_FINAL_BUCKET_SPAN_MS = 500L
    }
}
