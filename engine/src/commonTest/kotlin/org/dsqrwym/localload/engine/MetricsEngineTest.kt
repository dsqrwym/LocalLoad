package org.dsqrwym.localload.engine

import io.github.dsqrwym.hdrhistogram.Histogram
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.metrics.MetricsEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetricsEngineTest {
    @Test
    fun excludesWarmupSamplesFromFinalReport() {
        val engine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/", warmupMs = 1_000L),
            engineName = "TestDriver",
            startedAtEpochMs = 1_000L,
            runId = "warmup-test",
        )

        engine.onWireBytesRead(200L)
        engine.onSuccess(latencyNs = 5_000_000L, statusCode = 200, bodyBytesRead = 100L)
        engine.onError(latencyNs = 9_000_000L, errorKind = RequestErrorKind.CONNECTION_RESET)
        assertEquals(0L, engine.currentTotalRequests)

        engine.markWarmupFinished()
        engine.onWireBytesRead(160L)
        engine.onSuccess(latencyNs = 250_000L, statusCode = 200, bodyBytesRead = 64L)
        engine.onWireBytesRead(110L)
        engine.onSuccess(latencyNs = 500_000L, statusCode = 404, bodyBytesRead = 32L)
        engine.onError(latencyNs = 1_500_000L, errorKind = RequestErrorKind.REQUEST_TIMEOUT)

        val report = engine.buildReport(finalElapsedMs = 1_000L)
        assertEquals(3L, report.totalRequests)
        assertEquals(1L, report.successCount)
        assertEquals(2L, report.errorCount)
        assertEquals(270L, report.totalWireBytesRead)
        assertEquals(96L, report.totalBodyBytesRead)
        assertEquals(mapOf(200 to 1L, 404 to 1L), report.statusCounts)
        assertEquals(mapOf(RequestErrorKind.REQUEST_TIMEOUT to 1L), report.errorCounts)
        assertTrue(report.latency.minNs in 249_000L..251_000L)
        assertFalse(report.coCorrected)
    }

    @Test
    fun preservesSubMillisecondPrecisionAndRoundTripsV2Base64() {
        val engine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/fast"),
            engineName = "TestDriver",
            startedAtEpochMs = 2_000L,
            runId = "precision-test",
        )

        repeat(100) { idx ->
            val latencyNs = 100_000L + idx * 1_000L // 0.100ms .. 0.199ms
            engine.onSuccess(latencyNs = latencyNs, statusCode = 200, bodyBytesRead = 128L)
        }

        val snapshot = engine.sample(elapsedMs = 1_000L)
        assertEquals(100L, snapshot.totalRequests)
        assertTrue(snapshot.p50LatencyNs in 140_000L..160_000L)
        assertTrue(snapshot.p99LatencyNs in 195_000L..202_000L)

        val report = engine.buildReport(finalElapsedMs = 1_000L)
        val decoded = Histogram.decodeFromCompressedBase64(report.histogramV2Base64)
        assertEquals(100L, decoded.totalCount)
        assertEquals(report.latency.p99Ns, decoded.valueAtPercentile(99.0))
    }

    @Test
    fun clampsOverflowLatenciesAndAppliesCoordinatedOmissionCorrection() {
        val engine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/co"),
            engineName = "TestDriver",
            startedAtEpochMs = 3_000L,
            runId = "co-test",
        )

        // Single huge latency with expected 1ms interval should trigger backfill samples.
        engine.onSuccess(
            latencyNs = 10_000_000L,
            statusCode = 200,
            bodyBytesRead = 10L,
            expectedIntervalNs = 1_000_000L,
        )
        // Value above 60s trackable bound should clamp safely without throwing.
        engine.onSuccess(
            latencyNs = 120_000_000_000L,
            statusCode = 200,
            bodyBytesRead = 10L,
        )
        // Errors must increment error totals without polluting HTTP response latency or Req/Sec.
        engine.onError(
            latencyNs = 50_000_000_000L,
            errorKind = RequestErrorKind.CONNECT_TIMEOUT,
        )

        val report = engine.buildReport(finalElapsedMs = 1_000L)
        assertEquals(3L, report.totalRequests)
        assertEquals(2L, report.successCount)
        assertEquals(1L, report.errorCount)
        assertEquals(2.0, report.rps.avg)
        assertEquals(1L, engine.overflowCount)
        assertTrue(report.coCorrected)

        val decoded = Histogram.decodeFromCompressedBase64(report.histogramV2Base64)
        assertTrue(decoded.totalCount > 2L)
    }

    @Test
    fun omitsWireByteFieldsWhenWireCountsUnsupported() {
        val engine = MetricsEngine(
            spec = LoadTestSpec(url = "https://example.com/web"),
            engineName = "Browser Fetch",
            startedAtEpochMs = 4_000L,
            runId = "no-wire",
            supportsWireByteCounts = false,
        )

        engine.onWireBytesRead(512L)
        engine.onSuccess(latencyNs = 300_000L, statusCode = 200, bodyBytesRead = 42L)

        val snapshot = engine.sample(elapsedMs = 1_000L)
        kotlin.test.assertNull(snapshot.totalWireBytesRead)
        kotlin.test.assertNull(snapshot.currentWireBytesPerSec)
        assertEquals(42L, snapshot.totalBodyBytesRead)

        val report = engine.buildReport(finalElapsedMs = 1_000L)
        kotlin.test.assertNull(report.totalWireBytesRead)
        kotlin.test.assertNull(report.wireBytesPerSec)
        assertEquals(42L, report.totalBodyBytesRead)
    }
}
