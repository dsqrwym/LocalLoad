package org.dsqrwym.localload.engine

import io.netty.util.ResourceLeakDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class NettyHttp2IntegrationTest {
    private var previousLeakLevel: ResourceLeakDetector.Level = ResourceLeakDetector.Level.SIMPLE

    @BeforeTest
    fun enableParanoidLeakDetector() {
        previousLeakLevel = ResourceLeakDetector.getLevel()
        ResourceLeakDetector.setLevel(ResourceLeakDetector.Level.PARANOID)
    }

    @AfterTest
    fun restoreLeakDetectorLevel() {
        ResourceLeakDetector.setLevel(previousLeakLevel)
    }

    private fun runSession(spec: LoadTestSpec): SessionState = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                LoadTestSession.create(spec, scope)
            ).value
            session.start()
            session.awaitCompletion()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun h2cPriorKnowledgeMultiplexesExactCountAndBytes() {
        val payload = "h2c-ok-payload".encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload, enableHttp2 = true).use { server ->
            val completed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/ping",
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(400L),
                        http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 8),
                    )
                )
            )
            assertEquals(400L, completed.report.successCount)
            assertEquals(0L, completed.report.errorCount)
            assertEquals(400L * payload.size.toLong(), completed.report.totalBodyBytesRead)
            assertTrue(
                (completed.report.totalWireBytesRead ?: 0L) > completed.report.totalBodyBytesRead,
                "Expected H2 wire bytes > body bytes: wire=${completed.report.totalWireBytesRead}, body=${completed.report.totalBodyBytesRead}",
            )
        }
    }

    @Test
    fun httpsAlpnHttp2Succeeds() {
        val payload = "h2-tls-alpn".encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload, useTls = true, enableHttp2 = true).use { server ->
            val completed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/tls-h2",
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(200L),
                        http = HttpOptions(
                            version = HttpVersion.HTTP_2,
                            allowInsecureTls = true,
                            pipeliningFactor = 4,
                        ),
                    )
                )
            )
            assertEquals(200L, completed.report.successCount)
            assertEquals(200L * payload.size.toLong(), completed.report.totalBodyBytesRead)
        }
    }

    @Test
    fun httpsAutoNegotiatesH2AndFallsBackToHttp11() {
        LoopbackServerHarness(responsePayload = "auto-h2".encodeToByteArray(), useTls = true, enableHttp2 = true).use { h2Server ->
            val h2Completed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${h2Server.baseUrl}/auto",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(50L),
                        http = HttpOptions(version = HttpVersion.AUTO, allowInsecureTls = true, pipeliningFactor = 4),
                    )
                )
            )
            assertEquals(50L, h2Completed.report.successCount)
        }

        LoopbackServerHarness(responsePayload = "auto-h1".encodeToByteArray(), useTls = true, enableHttp2 = false).use { h1Server ->
            val h1Completed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${h1Server.baseUrl}/auto",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(50L),
                        http = HttpOptions(version = HttpVersion.AUTO, allowInsecureTls = true, pipeliningFactor = 2),
                    )
                )
            )
            assertEquals(50L, h1Completed.report.successCount)
            assertEquals(50L * "auto-h1".encodeToByteArray().size.toLong(), h1Completed.report.totalBodyBytesRead)
        }
    }

    @Test
    fun http2PostEchoAndGzipCompressionWork() {
        val rawText = "h2-gzip-".repeat(250).encodeToByteArray()
        LoopbackServerHarness(responsePayload = rawText, enableHttp2 = true).use { server ->
            val expectedEcho = "POST|h2-header|{\"k\":1}".encodeToByteArray().size.toLong()
            val echo = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/echo",
                        method = HttpMethod.POST,
                        headers = mapOf("X-Test" to "h2-header", "Content-Type" to "application/json"),
                        body = "{\"k\":1}".encodeToByteArray(),
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(30L),
                        http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 4),
                    )
                )
            )
            assertEquals(30L, echo.report.successCount)
            assertEquals(30L * expectedEcho, echo.report.totalBodyBytesRead)

            val gzip = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/gzip",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(20L),
                        http = HttpOptions(version = HttpVersion.HTTP_2, compression = true, pipeliningFactor = 2),
                    )
                )
            )
            assertEquals(20L, gzip.report.successCount)
            assertEquals(20L * rawText.size.toLong(), gzip.report.totalBodyBytesRead)
            assertTrue(
                (gzip.report.totalWireBytesRead ?: Long.MAX_VALUE) < gzip.report.totalBodyBytesRead,
                "Expected H2 gzipped wire bytes < decoded body bytes: wire=${gzip.report.totalWireBytesRead}, body=${gzip.report.totalBodyBytesRead}",
            )
        }
    }

    @Test
    fun http2OpenLoopWithWarmupEnablesCoordinatedOmissionCorrection() {
        LoopbackServerHarness(enableHttp2 = true).use { server ->
            val completed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/open-h2",
                        mode = LoadMode.OpenLoop(
                            rate = RateSpec.Constant(rps = 300.0),
                            maxConcurrency = 8,
                        ),
                        warmupMs = 150L,
                        stopCondition = StopCondition.Duration(durationMs = 800L),
                        http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 4),
                    )
                )
            )
            assertTrue(
                completed.report.totalRequests in 150L..400L,
                "Expected open-loop H2 count in 150..400, got ${completed.report.totalRequests}",
            )
            assertTrue(completed.report.coCorrected)
            assertEquals(0L, completed.report.errorCount)
        }
    }

    @Test
    fun httpsAutoTlsRejectionTerminatesWithTlsErrors() = runBlocking {
        LoopbackServerHarness(useTls = true, enableHttp2 = false).use { server ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                    LoadTestSession.create(
                        LoadTestSpec(
                            url = "${server.baseUrl}/tls-rejected",
                            mode = LoadMode.ClosedLoop(concurrency = 2),
                            stopCondition = StopCondition.TotalRequests(4L),
                            http = HttpOptions(
                                version = HttpVersion.AUTO,
                                allowInsecureTls = false,
                                connectTimeoutMs = 2_000L,
                            ),
                        ),
                        scope,
                    )
                ).value
                session.start()
                val completed = assertIs<SessionState.Completed>(
                    withTimeout(5_000) { session.awaitCompletion() }
                )
                assertEquals(4L, completed.report.errorCount)
                assertTrue(
                    (completed.report.errorCounts[RequestErrorKind.TLS_ERROR] ?: 0L) >= 1L,
                    "Expected TLS_ERROR errors, got ${completed.report.errorCounts}",
                )
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun httpsAutoOpenLoopTlsRejectionTerminatesWithTlsErrors() = runBlocking {
        LoopbackServerHarness(useTls = true, enableHttp2 = false).use { server ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                    LoadTestSession.create(
                        LoadTestSpec(
                            url = "${server.baseUrl}/tls-rejected-open",
                            mode = LoadMode.OpenLoop(
                                rate = RateSpec.Constant(rps = 200.0),
                                maxConcurrency = 2,
                            ),
                            stopCondition = StopCondition.TotalRequests(4L),
                            http = HttpOptions(
                                version = HttpVersion.AUTO,
                                allowInsecureTls = false,
                                connectTimeoutMs = 2_000L,
                            ),
                        ),
                        scope,
                    )
                ).value
                session.start()
                val completed = assertIs<SessionState.Completed>(
                    withTimeout(5_000) { session.awaitCompletion() }
                )
                assertEquals(4L, completed.report.totalRequests)
                assertEquals(4L, completed.report.errorCount)
                assertTrue(
                    (completed.report.errorCounts[RequestErrorKind.TLS_ERROR] ?: 0L) >= 1L,
                    "Expected TLS_ERROR errors, got ${completed.report.errorCounts}",
                )
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun tenConsecutiveHttp2RestartsLeakNoThreads() = runBlocking {
        val baseline = countLiveNettyThreads()
        LoopbackServerHarness(enableHttp2 = true).use { server ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                repeat(5) {
                    val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                        LoadTestSession.create(
                            LoadTestSpec(
                                url = "${server.baseUrl}/h2-complete",
                                mode = LoadMode.ClosedLoop(concurrency = 4),
                                stopCondition = StopCondition.TotalRequests(100L),
                                http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 4),
                            ),
                            scope,
                        )
                    ).value
                    session.start()
                    assertIs<SessionState.Completed>(session.awaitCompletion())
                }
                repeat(5) {
                    val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                        LoadTestSession.create(
                            LoadTestSpec(
                                url = "${server.baseUrl}/h2-cancel",
                                mode = LoadMode.ClosedLoop(concurrency = 4),
                                stopCondition = StopCondition.Duration(durationMs = 10_000L),
                                http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 4),
                            ),
                            scope,
                        )
                    ).value
                    session.start()
                    delay(40.milliseconds)
                    session.stop()
                    assertEquals(SessionState.Cancelled, session.awaitCompletion())
                }
            } finally {
                scope.cancel()
            }
        }
        delay(200.milliseconds)
        val after = countLiveNettyThreads()
        assertTrue(
            after <= baseline,
            "Possible HTTP/2 EventLoop thread leak: baseline=$baseline, after=$after",
        )
    }

    private fun countLiveNettyThreads(): Int {
        return Thread.getAllStackTraces().keys.count { thread ->
            val name = thread.name.lowercase()
            thread.isAlive && (
                "nioeventloopgroup" in name ||
                    "epolleventloopgroup" in name ||
                    "kqueueeventloopgroup" in name ||
                    "localload-pacer" in name
                )
        }
    }
}
