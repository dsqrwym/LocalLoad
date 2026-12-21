package org.dsqrwym.localload.engine

import kotlinx.coroutines.*
import org.dsqrwym.localload.engine.config.*
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val BENCH_PAYLOAD_BYTES = 64
private const val DISCARD_WARMUP_MS = 2_000L
private const val ROUND_WARMUP_MS = 1_500L
private const val ROUND_DURATION_MS = 3_000L
private const val MEASURED_ROUNDS = 3
private const val BYTES_PER_MIB = 1_048_576.0
private const val NS_PER_MS = 1_000_000.0
private const val MIN_MEDIAN_RPS = 20_000.0

private data class RoundResult(
    val rps: Double,
    val wireMbPerSec: Double,
    val bodyMbPerSec: Double,
    val p50Ms: Double,
    val p95Ms: Double,
    val p99Ms: Double,
    val maxMs: Double,
    val gcCount: Long,
    val gcMs: Long,
    val heapUsedMb: Double,
    val heapCommittedMb: Double,
    val directMb: Double,
    val rssMb: Double,
)

class NettyLoopbackBenchmarkTest {
    @Test
    fun runsHttp11LoopbackBenchmarks() = runBlocking {
        val payload = ByteArray(BENCH_PAYLOAD_BYTES) { 'x'.code.toByte() }
        val os = System.getProperty("os.name")
        val jdk = System.getProperty("java.version")
        val cpus = Runtime.getRuntime().availableProcessors()
        val gcNames = ManagementFactory.getGarbageCollectorMXBeans().joinToString(",") { it.name }
        val gcArgs = ManagementFactory.getRuntimeMXBean().inputArguments
            .filter { it.startsWith("-XX:") || it.startsWith("-Xm") }
            .joinToString(" ")

        LoopbackServerHarness(responsePayload = payload).use { server ->
            val cases = listOf(
                Triple("c64-p1", 64, 1),
                Triple("c256-p1", 256, 1),
                Triple("c64-p4", 64, 4),
            )
            println(
                "BENCH_ENV: os=$os | cpus=$cpus | jdk=$jdk | payload=${payload.size}B | " +
                    "discard=${DISCARD_WARMUP_MS}ms | warmup=${ROUND_WARMUP_MS}ms | " +
                    "duration=${ROUND_DURATION_MS}ms | rounds=$MEASURED_ROUNDS | " +
                    "gc=[$gcNames] | args=[$gcArgs]"
            )
            // Discard JIT warmup round so the first measured case does not pay cold C2 compilation cost.
            runSingleRound(
                url = "${server.baseUrl}/bench-warmup",
                concurrency = 32,
                pipelining = 1,
                version = HttpVersion.HTTP_1_1,
                warmupMs = 500L,
                durationMs = DISCARD_WARMUP_MS,
            )
            val warmupRss = queryWorkingSetMb()
            println(String.format(Locale.ROOT, "BENCH_RSS[h1-after-warmup]: workingSetMB=%.1f", warmupRss))

            for ([name, concurrency, pipelining] in cases) {
                runAndReportCase(
                    name = name,
                    url = "${server.baseUrl}/bench",
                    concurrency = concurrency,
                    pipelining = pipelining,
                    version = HttpVersion.HTTP_1_1,
                )
            }
            println(String.format(Locale.ROOT, "BENCH_RSS[h1-final]: workingSetMB=%.1f", queryWorkingSetMb()))
        }
    }

    @Test
    fun runsHttp2LoopbackBenchmarks() = runBlocking {
        val payload = ByteArray(BENCH_PAYLOAD_BYTES) { 'y'.code.toByte() }
        LoopbackServerHarness(responsePayload = payload, enableHttp2 = true).use { server ->
            val cases = listOf(
                Triple("h2c-c16-s8", 16, 8),
                Triple("h2c-c64-s4", 64, 4),
            )
            runSingleRound(
                url = "${server.baseUrl}/bench-h2-warmup",
                concurrency = 16,
                pipelining = 4,
                version = HttpVersion.HTTP_2,
                warmupMs = 500L,
                durationMs = DISCARD_WARMUP_MS,
            )
            val warmupRss = queryWorkingSetMb()
            println(String.format(Locale.ROOT, "BENCH_RSS[h2-after-warmup]: workingSetMB=%.1f", warmupRss))

            for ([name, concurrency, streams] in cases) {
                runAndReportCase(
                    name = name,
                    url = "${server.baseUrl}/bench-h2",
                    concurrency = concurrency,
                    pipelining = streams,
                    version = HttpVersion.HTTP_2,
                )
            }
            println(String.format(Locale.ROOT, "BENCH_RSS[h2-final]: workingSetMB=%.1f", queryWorkingSetMb()))
        }
    }

    private suspend fun runAndReportCase(
        name: String,
        url: String,
        concurrency: Int,
        pipelining: Int,
        version: HttpVersion,
    ) {
        val results = ArrayList<RoundResult>(MEASURED_ROUNDS)
        repeat(MEASURED_ROUNDS) {
            results += runSingleRound(
                url = url,
                concurrency = concurrency,
                pipelining = pipelining,
                version = version,
                warmupMs = ROUND_WARMUP_MS,
                durationMs = ROUND_DURATION_MS,
            )
        }
        val sortedRps = results.map { it.rps }.sorted()
        val medianRps = median(sortedRps)
        val minRps = sortedRps.first()
        val maxRps = sortedRps.last()
        val medWire = median(results.map { it.wireMbPerSec }.sorted())
        val medBody = median(results.map { it.bodyMbPerSec }.sorted())
        val medP50 = median(results.map { it.p50Ms }.sorted())
        val medP95 = median(results.map { it.p95Ms }.sorted())
        val medP99 = median(results.map { it.p99Ms }.sorted())
        val medMax = median(results.map { it.maxMs }.sorted())
        val totalGcCount = results.sumOf { it.gcCount }
        val totalGcMs = results.sumOf { it.gcMs }
        val maxHeapUsed = results.maxOf { it.heapUsedMb }
        val maxHeapCommitted = results.maxOf { it.heapCommittedMb }
        val maxDirect = results.maxOf { it.directMb }
        val maxRss = results.maxOf { it.rssMb }

        println(
            String.format(
                Locale.ROOT,
                "BENCH_SUMMARY[%s]: medianRps=%.0f (min=%.0f max=%.0f) wireMBps=%.2f bodyMBps=%.2f " +
                    "p50=%.3fms p95=%.3fms p99=%.3fms max=%.3fms gc=%d/%dms " +
                    "heapUsedMB=%.1f heapCommittedMB=%.1f directMB=%.1f rssMB=%.1f",
                name,
                medianRps,
                minRps,
                maxRps,
                medWire,
                medBody,
                medP50,
                medP95,
                medP99,
                medMax,
                totalGcCount,
                totalGcMs,
                maxHeapUsed,
                maxHeapCommitted,
                maxDirect,
                maxRss,
            )
        )
        assertTrue(medianRps > MIN_MEDIAN_RPS, "Expected medianRps > $MIN_MEDIAN_RPS for $name, got $medianRps")
    }

    private suspend fun runSingleRound(
        url: String,
        concurrency: Int,
        pipelining: Int,
        version: HttpVersion,
        warmupMs: Long,
        durationMs: Long,
    ): RoundResult {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                LoadTestSession.create(
                    LoadTestSpec(
                        url = url,
                        mode = LoadMode.ClosedLoop(concurrency = concurrency),
                        warmupMs = warmupMs,
                        stopCondition = StopCondition.Duration(durationMs = durationMs),
                        http = HttpOptions(
                            version = version,
                            keepAlive = true,
                            pipeliningFactor = pipelining,
                        ),
                    ),
                    scope,
                )
            ).value

            val gcBefore = snapshotGc()
            session.start()
            val completed = assertIs<SessionState.Completed>(session.awaitCompletion())
            val gcAfter = snapshotGc()

            val report = completed.report
            assertEquals(0L, report.errorCount, "Expected zero errors for $url")

            val durationSec = report.elapsedMs.coerceAtLeast(1L) / 1_000.0
            val rt = Runtime.getRuntime()
            val heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / BYTES_PER_MIB
            val heapCommittedMb = rt.totalMemory() / BYTES_PER_MIB
            val directMb = (ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java)
                .firstOrNull { it.name == "direct" }?.memoryUsed ?: 0L) / BYTES_PER_MIB
            val rssMb = queryWorkingSetMb()

            return RoundResult(
                rps = report.totalRequests.toDouble() / durationSec,
                wireMbPerSec = ((report.totalWireBytesRead ?: 0L).toDouble() / BYTES_PER_MIB) / durationSec,
                bodyMbPerSec = (report.totalBodyBytesRead.toDouble() / BYTES_PER_MIB) / durationSec,
                p50Ms = report.latency.p50Ns / NS_PER_MS,
                p95Ms = report.latency.p95Ns / NS_PER_MS,
                p99Ms = report.latency.p99Ns / NS_PER_MS,
                maxMs = report.latency.maxNs / NS_PER_MS,
                gcCount = gcAfter.first - gcBefore.first,
                gcMs = gcAfter.second - gcBefore.second,
                heapUsedMb = heapUsedMb,
                heapCommittedMb = heapCommittedMb,
                directMb = directMb,
                rssMb = rssMb,
            )
        } finally {
            scope.cancel()
        }
    }

    private fun snapshotGc(): Pair<Long, Long> {
        var count = 0L
        var timeMs = 0L
        for (bean in ManagementFactory.getGarbageCollectorMXBeans()) {
            val c = bean.collectionCount
            val t = bean.collectionTime
            if (c > 0L) count += c
            if (t > 0L) timeMs += t
        }
        return count to timeMs
    }

    private fun queryWorkingSetMb(): Double {
        val os = System.getProperty("os.name").lowercase(Locale.ROOT)
        if (!os.contains("win")) return -1.0
        return try {
            val pid = ProcessHandle.current().pid()
            val proc = ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-Command",
                "(Get-Process -Id $pid).WorkingSet64",
            ).redirectErrorStream(true).start()
            val text = proc.inputStream.bufferedReader().readText().trim()
            val exit = proc.waitFor()
            if (exit == 0) {
                text.toLongOrNull()?.let { it / BYTES_PER_MIB } ?: -1.0
            } else {
                -1.0
            }
        } catch (_: Throwable) {
            -1.0
        }
    }

    private fun median(sorted: List<Double>): Double {
        val n = sorted.size
        if (n == 0) return 0.0
        val mid = n / 2
        return if (n % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}
