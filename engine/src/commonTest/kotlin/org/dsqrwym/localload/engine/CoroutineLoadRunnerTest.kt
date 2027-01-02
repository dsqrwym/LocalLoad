package org.dsqrwym.localload.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidatedLoadTestSpec
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.driver.CoroutineLoadRunner
import org.dsqrwym.localload.engine.driver.SingleRequestOutcome
import org.dsqrwym.localload.engine.driver.StopSignal
import org.dsqrwym.localload.engine.driver.filterFetchForbiddenHeaders
import org.dsqrwym.localload.engine.metrics.MetricsEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class CoroutineLoadRunnerTest {
    private fun validated(spec: LoadTestSpec): ValidatedLoadTestSpec =
        assertIs<ValidationResult.Valid<ValidatedLoadTestSpec>>(SpecValidator.validate(spec)).value

    @Test
    fun closedLoopRespectsTotalRequestsAndBytes() = runTest {
        val v = validated(
            LoadTestSpec(
                url = "https://example.com/api",
                mode = LoadMode.ClosedLoop(concurrency = 4),
                stopCondition = StopCondition.TotalRequests(25L),
            )
        )
        val metrics = MetricsEngine(v.spec, "TestRunner", 1_000L, "cl-25")
        val stopSignal = StopSignal()

        CoroutineLoadRunner.execute(
            spec = v.prepared,
            sink = metrics,
            onWarmupFinished = { metrics.markWarmupFinished() },
            stopSignal = stopSignal,
        ) {
            SingleRequestOutcome(statusCode = 200, bodyBytesRead = 64L)
        }

        val report = metrics.buildReport(finalElapsedMs = 500L)
        assertEquals(25L, report.totalRequests)
        assertEquals(25L, report.successCount)
        assertEquals(25L * 64L, report.totalBodyBytesRead)
    }

    @Test
    fun excludesWarmupRequestsFromTotalRequestsBudget() = runTest {
        val v = validated(
            LoadTestSpec(
                url = "https://example.com/warm",
                mode = LoadMode.ClosedLoop(concurrency = 2),
                warmupMs = 100L,
                stopCondition = StopCondition.TotalRequests(10L),
            )
        )
        val metrics = MetricsEngine(v.spec, "TestRunner", 1_000L, "warm-10")
        val stopSignal = StopSignal()

        CoroutineLoadRunner.execute(
            spec = v.prepared,
            sink = metrics,
            onWarmupFinished = { metrics.markWarmupFinished() },
            stopSignal = stopSignal,
        ) {
            delay(25.milliseconds)
            SingleRequestOutcome(statusCode = 200, bodyBytesRead = 10L)
        }

        val report = metrics.buildReport(finalElapsedMs = 500L)
        assertEquals(10L, report.totalRequests)
        assertEquals(100L, report.totalBodyBytesRead)
    }

    @Test
    fun openLoopRecordsErrorsAndEnablesCoordinatedOmission() = runTest {
        val v = validated(
            LoadTestSpec(
                url = "https://example.com/open",
                mode = LoadMode.OpenLoop(
                    rate = RateSpec.Constant(rps = 50.0),
                    maxConcurrency = 4,
                ),
                stopCondition = StopCondition.TotalRequests(10L),
            )
        )
        val metrics = MetricsEngine(v.spec, "TestRunner", 1_000L, "open-10")
        val stopSignal = StopSignal()
        var counter = 0

        CoroutineLoadRunner.execute(
            spec = v.prepared,
            sink = metrics,
            onWarmupFinished = { metrics.markWarmupFinished() },
            stopSignal = stopSignal,
        ) {
            counter++
            if (counter % 5 == 0) {
                SingleRequestOutcome(statusCode = 0, bodyBytesRead = 0L, errorKind = RequestErrorKind.REQUEST_TIMEOUT)
            } else {
                SingleRequestOutcome(statusCode = 200, bodyBytesRead = 16L)
            }
        }

        val report = metrics.buildReport(finalElapsedMs = 1_000L)
        assertEquals(10L, report.totalRequests)
        assertEquals(2L, report.errorCount)
        assertEquals(mapOf(RequestErrorKind.REQUEST_TIMEOUT to 2L), report.errorCounts)
        assertTrue(report.coCorrected)
    }

    @Test
    fun filterFetchForbiddenHeadersStripsRestrictedNamesOnly() {
        val filtered = filterFetchForbiddenHeaders(
            listOf(
                "Host" to "example.com",
                "Connection" to "keep-alive",
                "Accept-Encoding" to "identity",
                "Content-Length" to "42",
                "Sec-Fetch-Mode" to "cors",
                "Proxy-Authorization" to "Basic abc",
                "Authorization" to "Bearer token",
                "Content-Type" to "application/json",
                "X-Custom" to "ok",
            )
        )
        assertEquals(
            listOf(
                "Authorization" to "Bearer token",
                "Content-Type" to "application/json",
                "X-Custom" to "ok",
            ),
            filtered,
        )
    }

    @Test
    fun openLoopIsThreadSafeOnMultithreadedDispatcher() = runTest {
        val v = validated(
            LoadTestSpec(
                url = "https://example.com/open-mt",
                mode = LoadMode.OpenLoop(
                    rate = RateSpec.Constant(rps = 5_000.0),
                    maxConcurrency = 64,
                ),
                stopCondition = StopCondition.TotalRequests(150L),
            )
        )
        val metrics = MetricsEngine(v.spec, "TestRunner", 1_000L, "open-mt")
        val stopSignal = StopSignal()

        withContext(Dispatchers.Default) {
            CoroutineLoadRunner.execute(
                spec = v.prepared,
                sink = metrics,
                onWarmupFinished = { metrics.markWarmupFinished() },
                stopSignal = stopSignal,
            ) {
                delay(1.milliseconds)
                SingleRequestOutcome(statusCode = 200, bodyBytesRead = 8L)
            }
        }

        val report = metrics.buildReport(finalElapsedMs = 500L)
        assertEquals(150L, report.totalRequests)
        assertEquals(150L, report.successCount)
        assertEquals(0L, report.errorCount)
    }
}
