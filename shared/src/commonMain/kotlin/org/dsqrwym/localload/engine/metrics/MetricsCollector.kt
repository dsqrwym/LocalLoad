package org.dsqrwym.localload.engine.metrics

import io.github.sooniln.fastcollect.longs.LongArrayList
import io.ktor.http.*
import io.ktor.util.collections.*
import io.ktor.utils.io.*
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.internal.SynchronizedObject
import kotlinx.coroutines.internal.synchronized
import org.dsqrwym.localload.engine.config.LoadTestConfig
import org.dsqrwym.localload.engine.execution.ExecutionRecorder
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.math.sqrt

@OptIn(ExperimentalAtomicApi::class)
class MetricsCollector(val config: LoadTestConfig) : ExecutionRecorder {
    private data class DistributionStats(
        val avg: Double, // 平均值
        val stdev: Double, // 标准差

        val min: Long,
        val max: Long,

        val p01: Long, // 排序后位于 1% 位置的值
        val p02p5: Long, // 排序后位于 2.5% 位置的值
        val p50: Long, // 中位数(Median)
        val p97p5: Long // 排序后位于 97.5% 位置的值
    )

    // 无锁原子类 AtomicLong
    private val totalRequests = AtomicLong(0)
    private val successCount = AtomicLong(0)
    private val errorCount = AtomicLong(0)
    private val totalBytesRead = AtomicLong(0)

    /**
     * 状态码计数器
     */
    private val statusCounts = ConcurrentMap<Int, AtomicLong>()

    /**
     * 延迟数组，使用原始类型 LongArray 替代 List<Long>，避免了包装类 Long 的自动装箱（Auto-boxing）
     * @Volatile 保证了多线程环境下数组引用的内存可见性（当数组扩容指向新引用时，其他线程能立刻感知）。
     */
    @Volatile
    private var latencies = LongArray(10000)

    @Volatile
    private var latencyCount = 0

    /**
     * 耗时存储锁：专用于保护 latencies 数组的写入与动态扩容，防止多线程同时写入导致数据覆盖或越界
     */
    @OptIn(InternalCoroutinesApi::class)
    private val latencyLock = SynchronizedObject()

    /**
     *  运行时的实时算术平均耗时
     */
    @Volatile
    private var mean = 0.0

    /**
     * 运行时每个耗时与均值差值的平方和临时量
     */
    @Volatile
    private var m2 = 0.0

    /**
     * 历史每秒请求数（RPS）分桶列表：存储每一秒内发生的请求总数
     */
    private val secondBuckets = LongArrayList(config.durationMs.div(1000).toInt())

    /**
     * 当前这一秒内的请求累加计数器
     */
    private val currentSecondCount = AtomicLong(0)

    /**
     * 历史每秒网络带宽分桶列表：存储每一秒内下载的总字节数
     */
    private val secondByteBuckets = LongArrayList(config.durationMs.div(1000).toInt())

    /**
     * 当前这一秒内的字节累加计数器
     */
    private val currentSecondBytes = AtomicLong(0)

    /**
     * 核心记录函数：每个请求执行完成后异步回调此函数进行指标登记
     * @param latencyMs 请求耗时（毫秒）
     * @param success 是否请求成功
     * @param statusCode HTTP 状态码
     * @param bytesRead 响应体大小（字节数）
     */
    override fun record(
        latencyMs: Long,
        success: Boolean,
        statusCode: HttpStatusCode?,
        bytesRead: Long
    ) {
        totalRequests.incrementAndFetch()
        if (success) {
            successCount.incrementAndFetch()
        } else {
            errorCount.incrementAndFetch()
        }

        totalBytesRead.addAndFetch(bytesRead)
        currentSecondBytes.addAndFetch(bytesRead)

        statusCode?.value?.let { code ->
            // computeIfAbsent 确保线程安全地初始化或获取对应的 AtomicLong 并自增
            statusCounts.computeIfAbsent(code) { AtomicLong(0) }.incrementAndFetch()
        }

        currentSecondCount.incrementAndFetch()

        recordLatency(latencyMs)
    }

    /**
     * 登记耗时细节与均值方差更新
     */
    @OptIn(InternalAPI::class, InternalCoroutinesApi::class)
    private fun recordLatency(latencyMs: Long) {
        synchronized(latencyLock) {
            if (latencyCount >= latencies.size) {
                // copyOf 底层是高度优化的 native 级别内存搬运（System.arraycopy）
                latencies = latencies.copyOf(latencies.size * 2)
            }

            latencies[latencyCount++] = latencyMs

            // Welford 增量方差计算
            val count = totalRequests.load()
            // Welford 算法通过逐步计算“当前值与旧均值的差值”和“当前值与新均值的差值”来增量更新方差临时量 M2
            val delta = latencyMs - mean
            mean += delta / count
            m2 += delta * (latencyMs - mean)
        }
    }

    /**
     * Engine 每秒调用一次将瞬时数据沉淀为历史秒级分桶数据
     * 无锁不可以并发也不应该并发调用
     */
    @OptIn(InternalCoroutinesApi::class)
    fun tick() {
        secondBuckets.add(currentSecondCount.exchange(0))
        secondByteBuckets.add(currentSecondBytes.exchange(0))
    }

    /**
     * 运行时瞬时状态快照（常用于 UI/CLI 的每秒轮询看板）
     */
    fun snapshot(): MetricsSnapshot {
        val total = totalRequests.load()
        val rps = if (secondBuckets.isEmpty()) {
            currentSecondCount.load().toDouble()
        } else {
            secondBuckets.last().toDouble()
        }
        val throughput = if (secondByteBuckets.isEmpty()) {
            currentSecondBytes.load().toDouble()
        } else {
            secondByteBuckets.last().toDouble()
        }
        return MetricsSnapshot(
            totalRequests = total,
            successCount = successCount.load(),
            errorCount = errorCount.load(),
            totalBytesRead = totalBytesRead.load(),
            currentRps = rps,
            currentThroughput = throughput,
            errorRate = if (total == 0L) 0.0 else errorCount.load().toDouble() / total,
            avgLatencyMs = mean
        )
    }

    /**
     * 压测完全结束后调用：聚合历史分桶及耗时数组，输出最终的总报告
     * 一切结束后调用，无锁不可以并发也不应该并发调用
     */
    @OptIn(InternalCoroutinesApi::class)
    fun buildReport(): TestReport {
        val latencyCopy = latencies.copyOf(latencyCount)
        // 对拷贝出的基本类型耗时数组进行快速排序（O(N log N)），为计算百分位数做准备
        latencyCopy.sort()

        val total = totalRequests.load()
        // 计算耗时总体方差与标准差
        val variance = if (total > 1) {
            m2 / (total - 1)
        } else {
            0.0
        }
        // 标准差，反映耗时抖动
        val stdev = sqrt(variance)
        val rpsStats = calculateDistribution(secondBuckets)

        val byteValues = secondByteBuckets.toList()
        val bytesStats = calculateDistribution(byteValues)

        val successCount = successCount.load()
        val errorCount = errorCount.load()
        return TestReport(
            durationMs = config.durationMs,
            statusCounts = statusCounts.mapValues { it.value.load() },
            totalRequests = total,
            successCount = successCount,
            errorCount = errorCount,
            successRate = if (total == 0L) 0.0 else successCount.toDouble() / total,
            errorRate = if (total == 0L) 0.0 else errorCount.toDouble() / total,
            // 耗时指标
            avgLatencyMs = mean,
            stdevLatencyMs = stdev,
            p02p5LatencyMs = percentile(latencyCopy, 2.5),
            p50LatencyMs = percentile(latencyCopy, 50.0),
            p97p5LatencyMs = percentile(latencyCopy, 97.5),
            p99LatencyMs = percentile(latencyCopy, 99.0),
            maxLatencyMs = latencyCopy.lastOrNull() ?: 0,
            // RPS 指标
            avgRps = rpsStats.avg,
            minRps = rpsStats.min,
            maxRps = rpsStats.max,
            stdevRps = rpsStats.stdev,
            p01Rps = rpsStats.p01,
            p02p5Rps = rpsStats.p02p5,
            p50Rps = rpsStats.p50,
            p97p5Rps = rpsStats.p97p5,
            // 网络带宽指标
            avgBytesPerSec = bytesStats.avg,
            stdevBytesPerSec = bytesStats.stdev,
            minBytesPerSec = bytesStats.min,
            maxBytesPerSec = bytesStats.max,
            p01BytesPerSec = bytesStats.p01,
            p02p5BytesPerSec = bytesStats.p02p5,
            p50BytesPerSec = bytesStats.p50,
            p97p5BytesPerSec = bytesStats.p97p5,
            totalBytesRead = totalBytesRead.load()
        )
    }

    /**
     * 辅助计算函数：从已排序的耗时数组中获取指定百分位数的值
     * @param values 已排序的耗时数组
     * @param percentile 百分位数（例如 50.0 表示中位数）
     * @return 指定百分位数的值
     * 假设 100 个请求，P50 (中位数)：index = (50 / 100) * 99 = 49。直接去拿排在第 50 位的那个耗时。
     */
    private fun percentile(
        values: LongArray,
        percentile: Double
    ): Long {
        if (values.isEmpty()) return 0
        val index = ((percentile / 100.0) * (values.size - 1)).toInt()
        return values[index]
    }

    private fun percentile(
        values: List<Long>,
        percentile: Double
    ): Long {
        if (values.isEmpty()) return 0
        val index = ((percentile / 100.0) * (values.size - 1)).toInt()
        return values[index]
    }

    /**
     * 辅助计算函数：聚合计算一组历史分桶数据的分布指标（平均、方差、极值、百分位）
     */
    private fun calculateDistribution(
        values: List<Long>
    ): DistributionStats {
        if (values.isEmpty()) {
            return DistributionStats(
                avg = 0.0,
                stdev = 0.0,
                min = 0,
                max = 0,
                p01 = 0,
                p02p5 = 0,
                p50 = 0,
                p97p5 = 0
            )
        }

        val sorted = values.sorted()

        val avg = sorted.average()

        val variance = sorted.fold(0.0) { acc, value ->
            acc + (value - avg) * (value - avg)
        } / sorted.size

        return DistributionStats(
            avg = avg,
            stdev = sqrt(variance),
            min = sorted.first(),
            max = sorted.last(),

            p01 = percentile(sorted, 1.0),
            p02p5 = percentile(sorted, 2.5),
            p50 = percentile(sorted, 50.0),
            p97p5 = percentile(sorted, 97.5)
        )
    }
}