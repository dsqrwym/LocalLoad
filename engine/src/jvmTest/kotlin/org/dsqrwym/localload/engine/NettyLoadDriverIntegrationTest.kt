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
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class NettyLoadDriverIntegrationTest {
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
    fun closedLoopKeepAliveExactCountAndBytes() {
        val payload = "A".repeat(128).encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload).use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/ping",
                    mode = LoadMode.ClosedLoop(concurrency = 8),
                    stopCondition = StopCondition.TotalRequests(500L),
                    http = HttpOptions(keepAlive = true),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(500L, completed.report.totalRequests)
            assertEquals(500L, completed.report.successCount)
            assertEquals(0L, completed.report.errorCount)
            assertEquals(500L * payload.size.toLong(), completed.report.totalBodyBytesRead)
            assertTrue(
                (completed.report.totalWireBytesRead ?: 0L) > completed.report.totalBodyBytesRead,
                "Expected wire bytes > body bytes: wire=${completed.report.totalWireBytesRead}, body=${completed.report.totalBodyBytesRead}",
            )
            assertEquals(mapOf(200 to 500L), completed.report.statusCounts)
            assertTrue(completed.report.latency.p50Ns > 0L)
        }
    }

    @Test
    fun connectionCloseReconnectsCleanly() {
        val payload = "close-ok".encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload).use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/close",
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    stopCondition = StopCondition.TotalRequests(100L),
                    http = HttpOptions(keepAlive = false),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(100L, completed.report.totalRequests)
            assertEquals(100L, completed.report.successCount)
            assertEquals(100L * payload.size.toLong(), completed.report.totalBodyBytesRead)
        }
    }

    @Test
    fun postEchoPreservesMethodHeaderAndBody() {
        LoopbackServerHarness().use { server ->
            val expectedEchoBytes = "POST|localload-v2|{\"hello\":\"world\"}".encodeToByteArray().size.toLong()
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/echo",
                    method = HttpMethod.POST,
                    headers = mapOf("X-Test" to "localload-v2", "Content-Type" to "application/json"),
                    body = "{\"hello\":\"world\"}".encodeToByteArray(),
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    stopCondition = StopCondition.TotalRequests(40L),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(40L, completed.report.successCount)
            assertEquals(40L * expectedEchoBytes, completed.report.totalBodyBytesRead)
        }
    }

    @Test
    fun headRequestWithContentLengthCompletesWithoutHanging() {
        LoopbackServerHarness().use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/head",
                    method = HttpMethod.HEAD,
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    stopCondition = StopCondition.TotalRequests(50L),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(50L, completed.report.successCount)
            assertEquals(0L, completed.report.totalBodyBytesRead)
            assertTrue(
                (completed.report.totalWireBytesRead ?: 0L) > 0L,
                "Expected HEAD wire bytes > 0, got ${completed.report.totalWireBytesRead}",
            )
        }
    }

    @Test
    fun pipeliningFactorFourCompletesExactRequests() {
        val payload = "pipe-payload-1234".encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload).use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/pipe",
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    stopCondition = StopCondition.TotalRequests(400L),
                    http = HttpOptions(keepAlive = true, pipeliningFactor = 4),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(400L, completed.report.successCount)
            assertEquals(400L * payload.size.toLong(), completed.report.totalBodyBytesRead)
        }
    }

    @Test
    fun compressionDecompressesGzipResponse() {
        val payload = "compressed-content-".repeat(100).encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload).use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/gzip",
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    stopCondition = StopCondition.TotalRequests(20L),
                    http = HttpOptions(compression = true),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(20L, completed.report.successCount)
            assertEquals(20L * payload.size.toLong(), completed.report.totalBodyBytesRead)
            assertTrue(
                (completed.report.totalWireBytesRead ?: Long.MAX_VALUE) < completed.report.totalBodyBytesRead,
                "Expected gzipped wire bytes < decoded body bytes: wire=${completed.report.totalWireBytesRead}, body=${completed.report.totalBodyBytesRead}",
            )
        }
    }

    @Test
    fun redirectsRespectFollowRedirectsSetting() {
        LoopbackServerHarness().use { server ->
            val noFollow = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/redirect",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(20L),
                        http = HttpOptions(followRedirects = false),
                    )
                )
            )
            assertEquals(mapOf(302 to 20L), noFollow.report.statusCounts)

            val follow = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/redirect",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(20L),
                        http = HttpOptions(followRedirects = true),
                    )
                )
            )
            assertEquals(mapOf(200 to 20L), follow.report.statusCounts)
            assertEquals(20L * "redirected-ok".encodeToByteArray().size.toLong(), follow.report.totalBodyBytesRead)
        }
    }

    @Test
    fun warmupExcludesWarmupRequestsFromMeasurement() {
        LoopbackServerHarness().use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/warmup",
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    warmupMs = 150L,
                    stopCondition = StopCondition.TotalRequests(100L),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertEquals(100L, completed.report.totalRequests)
            assertEquals(100L, completed.report.successCount)
        }
    }

    @Test
    fun openLoopPacesRequestsAndEnablesCoordinatedOmissionCorrection() {
        LoopbackServerHarness().use { server ->
            val terminal = runSession(
                LoadTestSpec(
                    url = "${server.baseUrl}/open",
                    mode = LoadMode.OpenLoop(
                        rate = RateSpec.Constant(rps = 400.0),
                        maxConcurrency = 32,
                    ),
                    stopCondition = StopCondition.Duration(durationMs = 1_000L),
                )
            )
            val completed = assertIs<SessionState.Completed>(terminal)
            assertTrue(
                completed.report.totalRequests in 250L..550L,
                "Expected open-loop count in 250..550, got ${completed.report.totalRequests}",
            )
            assertTrue(completed.report.coCorrected)
            assertEquals(0L, completed.report.errorCount)
        }
    }

    @Test
    fun mapsConnectionRefusedRequestTimeoutAndTlsErrors() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val refused = assertIs<SessionState.Completed>(
            runSession(
                LoadTestSpec(
                    url = "http://127.0.0.1:$closedPort/",
                    mode = LoadMode.ClosedLoop(concurrency = 1),
                    stopCondition = StopCondition.TotalRequests(3L),
                    http = HttpOptions(connectTimeoutMs = 500L),
                )
            )
        )
        assertTrue((refused.report.errorCounts[RequestErrorKind.CONNECTION_REFUSED] ?: 0L) >= 1L)

        LoopbackServerHarness(responseDelayMs = 400L).use { slowServer ->
            val timedOut = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${slowServer.baseUrl}/slow",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(4L),
                        http = HttpOptions(requestTimeoutMs = 100L),
                    )
                )
            )
            assertTrue((timedOut.report.errorCounts[RequestErrorKind.REQUEST_TIMEOUT] ?: 0L) >= 1L)
        }

        LoopbackServerHarness(useTls = true).use { tlsServer ->
            val rejected = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${tlsServer.baseUrl}/tls",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(4L),
                        http = HttpOptions(allowInsecureTls = false, connectTimeoutMs = 2_000L),
                    )
                )
            )
            assertTrue((rejected.report.errorCounts[RequestErrorKind.TLS_ERROR] ?: 0L) >= 1L)

            val allowed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${tlsServer.baseUrl}/tls",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(20L),
                        http = HttpOptions(allowInsecureTls = true, connectTimeoutMs = 2_000L),
                    )
                )
            )
            assertEquals(20L, allowed.report.successCount)
        }
    }

    @Test
    fun twentyConsecutiveRestartsLeakNoNettyThreads() = runBlocking {
        val baselineNettyThreads = countLiveNettyThreads()
        LoopbackServerHarness().use { server ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                // 10 normal completions
                repeat(10) {
                    val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                        LoadTestSession.create(
                            LoadTestSpec(
                                url = "${server.baseUrl}/leak-complete",
                                mode = LoadMode.ClosedLoop(concurrency = 8),
                                stopCondition = StopCondition.TotalRequests(100L),
                            ),
                            scope,
                        )
                    ).value
                    session.start()
                    assertIs<SessionState.Completed>(session.awaitCompletion())
                }

                // 10 mid-flight cancellations
                repeat(10) {
                    val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                        LoadTestSession.create(
                            LoadTestSpec(
                                url = "${server.baseUrl}/leak-cancel",
                                mode = LoadMode.ClosedLoop(concurrency = 8),
                                stopCondition = StopCondition.Duration(durationMs = 10_000L),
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
        val afterNettyThreads = countLiveNettyThreads()
        assertTrue(
            afterNettyThreads <= baselineNettyThreads,
            "Possible EventLoop thread leak: baseline=$baselineNettyThreads, after=$afterNettyThreads",
        )
    }

    @Test
    fun openLoopAgainstRefusedPortRecordsErrorsAndTerminates() = runBlocking {
        val closedPort = ServerSocket(0).use { it.localPort }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                LoadTestSession.create(
                    LoadTestSpec(
                        url = "http://127.0.0.1:$closedPort/",
                        mode = LoadMode.OpenLoop(
                            rate = RateSpec.Constant(rps = 200.0),
                            maxConcurrency = 4,
                        ),
                        stopCondition = StopCondition.TotalRequests(6L),
                        http = HttpOptions(connectTimeoutMs = 500L),
                    ),
                    scope,
                )
            ).value
            session.start()
            val completed = assertIs<SessionState.Completed>(
                withTimeout(5_000) { session.awaitCompletion() }
            )
            assertEquals(6L, completed.report.totalRequests)
            assertEquals(6L, completed.report.errorCount)
            assertTrue(
                (completed.report.errorCounts[RequestErrorKind.CONNECTION_REFUSED] ?: 0L) >= 1L,
                "Expected CONNECTION_REFUSED errors, got ${completed.report.errorCounts}",
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun redirectWithConnectionCloseCompletesSingleRequest() = runBlocking {
        LoopbackServerHarness().use { server ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                    LoadTestSession.create(
                        LoadTestSpec(
                            url = "${server.baseUrl}/redirect",
                            mode = LoadMode.ClosedLoop(concurrency = 1),
                            stopCondition = StopCondition.TotalRequests(1L),
                            http = HttpOptions(keepAlive = false, followRedirects = true),
                        ),
                        scope,
                    )
                ).value
                session.start()
                val completed = assertIs<SessionState.Completed>(
                    withTimeout(5_000) { session.awaitCompletion() }
                )
                assertEquals(1L, completed.report.totalRequests)
                assertEquals(1L, completed.report.successCount)
                assertEquals(mapOf(200 to 1L), completed.report.statusCounts)
            } finally {
                scope.cancel()
            }
        }
    }

    @Test
    fun redirectToSlowTargetTimesOutDeterministically() = runBlocking {
        LoopbackServerHarness(responseDelayMs = 400L).use { server ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                    LoadTestSession.create(
                        LoadTestSpec(
                            url = "${server.baseUrl}/redirect",
                            mode = LoadMode.ClosedLoop(concurrency = 1),
                            stopCondition = StopCondition.TotalRequests(1L),
                            http = HttpOptions(
                                keepAlive = true,
                                followRedirects = true,
                                requestTimeoutMs = 150L,
                            ),
                        ),
                        scope,
                    )
                ).value
                session.start()
                val completed = assertIs<SessionState.Completed>(
                    withTimeout(5_000) { session.awaitCompletion() }
                )
                assertEquals(1L, completed.report.totalRequests)
                assertEquals(1L, completed.report.errorCount)
                assertTrue(
                    (completed.report.errorCounts[RequestErrorKind.REQUEST_TIMEOUT] ?: 0L) >= 1L,
                    "Expected REQUEST_TIMEOUT errors, got ${completed.report.errorCounts}",
                )
            } finally {
                scope.cancel()
            }
        }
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
