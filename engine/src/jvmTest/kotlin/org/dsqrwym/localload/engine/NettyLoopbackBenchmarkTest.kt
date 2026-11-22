package org.dsqrwym.localload.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NettyLoopbackBenchmarkTest {
    @Test
    fun runsHttp11LoopbackBenchmarks() = runBlocking {
        val payload = ByteArray(64) { 'x'.code.toByte() }
        val os = System.getProperty("os.name")
        val jdk = System.getProperty("java.version")
        val cpus = Runtime.getRuntime().availableProcessors()

        LoopbackServerHarness(responsePayload = payload).use { server ->
            val cases = listOf(
                Triple("c64-p1", 64, 1),
                Triple("c256-p1", 256, 1),
                Triple("c64-p4", 64, 4),
            )
            println("BENCH_ENV: os=$os | cpus=$cpus | jdk=$jdk | payload=${payload.size}B | warmup=1000ms | duration=3000ms")
            for ((name, concurrency, pipelining) in cases) {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                try {
                    val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                        LoadTestSession.create(
                            LoadTestSpec(
                                url = "${server.baseUrl}/bench",
                                mode = LoadMode.ClosedLoop(concurrency = concurrency),
                                warmupMs = 1_000L,
                                stopCondition = StopCondition.Duration(durationMs = 3_000L),
                                http = HttpOptions(keepAlive = true, pipeliningFactor = pipelining),
                            ),
                            scope,
                        )
                    ).value
                    session.start()
                    val completed = assertIs<SessionState.Completed>(session.awaitCompletion())
                    val report = completed.report
                    val durationSec = report.elapsedMs.coerceAtLeast(1L) / 1_000.0
                    val avgRps = report.totalRequests.toDouble() / durationSec
                    val wireMbPerSec = ((report.totalWireBytesRead ?: 0L).toDouble() / 1_048_576.0) / durationSec
                    val bodyMbPerSec = (report.totalBodyBytesRead.toDouble() / 1_048_576.0) / durationSec
                    println(
                        String.format(
                            Locale.ROOT,
                            "BENCH_CASE[%s]: engine=%s elapsed=%dms req=%d err=%d rps=%.0f wireMBps=%.2f bodyMBps=%.2f p50=%.3fms p95=%.3fms p99=%.3fms max=%.3fms",
                            name,
                            report.engineName,
                            report.elapsedMs,
                            report.totalRequests,
                            report.errorCount,
                            avgRps,
                            wireMbPerSec,
                            bodyMbPerSec,
                            report.latency.p50Ns / 1_000_000.0,
                            report.latency.p95Ns / 1_000_000.0,
                            report.latency.p99Ns / 1_000_000.0,
                            report.latency.maxNs / 1_000_000.0,
                        )
                    )
                    assertEquals(0L, report.errorCount, "Expected zero errors for benchmark case $name")
                    assertTrue(avgRps > 1_000.0, "Expected avgRps > 1000 for $name, got $avgRps")
                } finally {
                    scope.cancel()
                }
            }
        }
    }

    @Test
    fun runsHttp2LoopbackBenchmarks() = runBlocking {
        val payload = ByteArray(64) { 'y'.code.toByte() }
        LoopbackServerHarness(responsePayload = payload, enableHttp2 = true).use { server ->
            val cases = listOf(
                Triple("h2c-c16-s8", 16, 8),
                Triple("h2c-c64-s4", 64, 4),
            )
            for ((name, concurrency, streams) in cases) {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                try {
                    val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                        LoadTestSession.create(
                            LoadTestSpec(
                                url = "${server.baseUrl}/bench-h2",
                                mode = LoadMode.ClosedLoop(concurrency = concurrency),
                                warmupMs = 1_000L,
                                stopCondition = StopCondition.Duration(durationMs = 3_000L),
                                http = HttpOptions(
                                    version = HttpVersion.HTTP_2,
                                    keepAlive = true,
                                    pipeliningFactor = streams,
                                ),
                            ),
                            scope,
                        )
                    ).value
                    session.start()
                    val completed = assertIs<SessionState.Completed>(session.awaitCompletion())
                    val report = completed.report
                    val durationSec = report.elapsedMs.coerceAtLeast(1L) / 1_000.0
                    val avgRps = report.totalRequests.toDouble() / durationSec
                    val wireMbPerSec = ((report.totalWireBytesRead ?: 0L).toDouble() / 1_048_576.0) / durationSec
                    val bodyMbPerSec = (report.totalBodyBytesRead.toDouble() / 1_048_576.0) / durationSec
                    println(
                        String.format(
                            Locale.ROOT,
                            "BENCH_CASE[%s]: engine=%s elapsed=%dms req=%d err=%d rps=%.0f wireMBps=%.2f bodyMBps=%.2f p50=%.3fms p95=%.3fms p99=%.3fms max=%.3fms",
                            name,
                            report.engineName,
                            report.elapsedMs,
                            report.totalRequests,
                            report.errorCount,
                            avgRps,
                            wireMbPerSec,
                            bodyMbPerSec,
                            report.latency.p50Ns / 1_000_000.0,
                            report.latency.p95Ns / 1_000_000.0,
                            report.latency.p99Ns / 1_000_000.0,
                            report.latency.maxNs / 1_000_000.0,
                        )
                    )
                    assertEquals(0L, report.errorCount, "Expected zero errors for benchmark case $name")
                    assertTrue(avgRps > 1_000.0, "Expected avgRps > 1000 for $name, got $avgRps")
                } finally {
                    scope.cancel()
                }
            }
        }
    }
}
