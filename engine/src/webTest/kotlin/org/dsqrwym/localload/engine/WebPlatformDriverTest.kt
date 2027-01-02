@file:OptIn(ExperimentalWasmJsInterop::class)

package org.dsqrwym.localload.engine

import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.capabilities.currentEngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.unsafeCast
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private external interface KarmaConfig : JsAny {
    val localloadBenchUrl: String?
}

private external interface KarmaGlobal : JsAny {
    val config: KarmaConfig?
}

private external interface KarmaWindow : JsAny {
    val __karma__: KarmaGlobal?
}

private fun currentBrowserOrigin(): String? =
    runCatching { window.location.origin }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }

private fun karmaBenchUrl(): String? =
    runCatching { window.unsafeCast<KarmaWindow>().__karma__?.config?.localloadBenchUrl }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }

class WebPlatformDriverTest {
    private suspend fun runOnRealDispatcher(spec: LoadTestSpec): SessionState {
        val realScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                LoadTestSession.create(spec, realScope)
            ).value
            session.start()
            return session.awaitCompletion()
        } finally {
            realScope.cancel()
        }
    }

    @Test
    fun exposesHonestBrowserCapabilities() {
        val caps = currentEngineCapabilities()
        assertEquals("Browser Fetch", caps.engineName)
        assertFalse(caps.supportsKeepAlive)
        assertFalse(caps.supportsCompressionControl)
        assertFalse(caps.supportsHttpVersionSelection)
        assertFalse(caps.supportsHttp2)
        assertFalse(caps.supportsPipelining)
        assertFalse(caps.supportsConnectTimeout)
        assertFalse(caps.supportsInsecureTls)
        assertFalse(caps.supportsExactConcurrency)
        assertFalse(caps.supportsWireByteCounts)
        assertTrue(caps.limitations.contains(EngineLimitation.BROWSER_CORS_RESTRICTED))
        assertTrue(caps.limitations.contains(EngineLimitation.BROWSER_CONNECTION_LIMIT))
        assertTrue(caps.limitations.contains(EngineLimitation.BROWSER_FORBIDDEN_HEADERS))
        assertTrue(caps.limitations.contains(EngineLimitation.BROWSER_NO_WIRE_BYTE_COUNTS))
    }

    @Test
    fun executesRealFetchLoadSessionAgainstSameOriginPort() = runTest(timeout = 30.seconds) {
        val origin = currentBrowserOrigin() ?: return@runTest
        val completed = assertIs<SessionState.Completed>(
            runOnRealDispatcher(
                LoadTestSpec(
                    url = "$origin/",
                    mode = LoadMode.ClosedLoop(concurrency = 4),
                    stopCondition = StopCondition.TotalRequests(20L),
                )
            )
        )
        assertEquals(
            20L,
            completed.report.successCount,
            "errors=${completed.report.errorCounts} status=${completed.report.statusCounts} elapsed=${completed.report.elapsedMs} origin=$origin",
        )
        assertEquals(0L, completed.report.errorCount)
        assertTrue(completed.report.totalBodyBytesRead > 0L)
        assertNull(completed.report.totalWireBytesRead)
        assertNull(completed.report.wireBytesPerSec)
    }

    @Test
    fun executesPostWithBodyAndCustomHeadersAgainstSameOriginPort() = runTest(timeout = 30.seconds) {
        val origin = currentBrowserOrigin() ?: return@runTest
        val completed = assertIs<SessionState.Completed>(
            runOnRealDispatcher(
                LoadTestSpec(
                    url = "$origin/",
                    method = HttpMethod.POST,
                    headers = mapOf(
                        "X-Custom-Header" to "localload-web",
                        "Content-Type" to "application/json",
                    ),
                    body = """{"ping":true}""".encodeToByteArray(),
                    mode = LoadMode.ClosedLoop(concurrency = 2),
                    stopCondition = StopCondition.TotalRequests(5L),
                )
            )
        )
        assertEquals(5L, completed.report.totalRequests)
        assertTrue(completed.report.errorCounts.isEmpty(), "Unexpected transport errors: ${completed.report.errorCounts}")
        assertEquals(5L, completed.report.statusCounts.values.sum())
    }

    @Test
    fun mapsUnreachableLocalPortToErrorWithoutHanging() = runTest(timeout = 30.seconds) {
        val completed = assertIs<SessionState.Completed>(
            runOnRealDispatcher(
                LoadTestSpec(
                    url = "http://127.0.0.1:1/",
                    mode = LoadMode.ClosedLoop(concurrency = 1),
                    stopCondition = StopCondition.TotalRequests(2L),
                    http = HttpOptions(requestTimeoutMs = 1_500L),
                )
            )
        )
        assertEquals(2L, completed.report.errorCount)
    }

    @Test
    fun runsOptionalBenchUrlWhenConfigured() = runTest(timeout = 60.seconds) {
        val targetUrl = karmaBenchUrl() ?: return@runTest
        for (concurrency in listOf(6, 32)) {
            val completed = assertIs<SessionState.Completed>(
                runOnRealDispatcher(
                    LoadTestSpec(
                        url = targetUrl,
                        mode = LoadMode.ClosedLoop(concurrency = concurrency),
                        warmupMs = 500L,
                        stopCondition = StopCondition.Duration(3_000L),
                        http = HttpOptions(requestTimeoutMs = 5_000L),
                    )
                )
            )
            val r = completed.report
            val sec = r.elapsedMs.coerceAtLeast(1L) / 1_000.0
            val rps = (r.totalRequests.toDouble() / sec).roundToLong()
            val bodyMbPerSec = (r.totalBodyBytesRead.toDouble() / 1_048_576.0) / sec
            val p50Ms = r.latency.p50Ns / 1_000_000.0
            val p95Ms = r.latency.p95Ns / 1_000_000.0
            val p99Ms = r.latency.p99Ns / 1_000_000.0
            println(
                "WEB_BENCH[url=$targetUrl c=$concurrency]: elapsed=${r.elapsedMs}ms req=${r.totalRequests} ok=${r.successCount} err=${r.errorCount} rps=$rps bodyMBps=${formatTwo(bodyMbPerSec)} p50=${formatTwo(p50Ms)}ms p95=${formatTwo(p95Ms)}ms p99=${formatTwo(p99Ms)}ms errors=${r.errorCounts}"
            )
        }
    }

    private fun formatTwo(value: Double): String {
        val scaled = (value * 100.0).roundToLong()
        val whole = scaled / 100L
        val frac = kotlin.math.abs(scaled % 100L).toString().padStart(2, '0')
        return "$whole.$frac"
    }
}
