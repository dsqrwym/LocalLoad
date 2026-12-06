package org.dsqrwym.localload.engine

import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.metrics.MetricsEngine
import org.dsqrwym.localload.engine.metrics.ReportDiffCalculator
import org.dsqrwym.localload.engine.metrics.ReportExporter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReportDiffAndExportTest {
    @Test
    fun computesDiffAndHandlesZeroBaselinePercentSafely() {
        val baselineEngine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/api"),
            engineName = "TestDriver",
            startedAtEpochMs = 100L,
            runId = "base",
        )
        repeat(100) {
            baselineEngine.onWireBytesRead(200L)
            baselineEngine.onSuccess(latencyNs = 2_000_000L, statusCode = 200, bodyBytesRead = 100L)
        }
        val baseline = baselineEngine.buildReport(finalElapsedMs = 1_000L)

        val currentEngine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/api"),
            engineName = "TestDriver",
            startedAtEpochMs = 200L,
            runId = "curr",
        )
        repeat(200) {
            currentEngine.onWireBytesRead(200L)
            currentEngine.onSuccess(latencyNs = 1_000_000L, statusCode = 200, bodyBytesRead = 100L)
        }
        currentEngine.onError(latencyNs = 5_000_000L, errorKind = RequestErrorKind.CONNECTION_REFUSED)
        val current = currentEngine.buildReport(finalElapsedMs = 1_000L)

        val diff = ReportDiffCalculator.diff(baseline, current)
        assertEquals("base", diff.baselineId)
        assertEquals("curr", diff.currentId)
        assertTrue((diff.avgRps.percentDiff ?: 0.0) > 99.0)
        assertTrue((diff.avgWireBytesPerSec?.percentDiff ?: 0.0) > 99.0)
        assertTrue((diff.avgBodyBytesPerSec.percentDiff ?: 0.0) > 99.0)
        assertTrue((diff.p50LatencyNs.percentDiff ?: 0.0) < -45.0)
        assertNull(diff.errorRate.percentDiff)
        assertTrue(diff.errorRate.absoluteDiff > 0.0)
    }

    @Test
    fun diffHandlesUnsupportedWireBytesGracefully() {
        val baseEngine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/web"),
            engineName = "Browser Fetch",
            startedAtEpochMs = 100L,
            runId = "web-base",
            supportsWireByteCounts = false,
        )
        baseEngine.onSuccess(latencyNs = 1_000_000L, statusCode = 200, bodyBytesRead = 100L)
        val baseReport = baseEngine.buildReport(finalElapsedMs = 1_000L)

        val currEngine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/wire"),
            engineName = "Netty 4",
            startedAtEpochMs = 200L,
            runId = "wire-curr",
            supportsWireByteCounts = true,
        )
        currEngine.onWireBytesRead(220L)
        currEngine.onSuccess(latencyNs = 1_000_000L, statusCode = 200, bodyBytesRead = 100L)
        val currReport = currEngine.buildReport(finalElapsedMs = 1_000L)

        val diff = ReportDiffCalculator.diff(baseReport, currReport)
        assertNull(diff.avgWireBytesPerSec)
        assertEquals(0.0, diff.avgBodyBytesPerSec.absoluteDiff)

        val webText = ReportExporter.toAutocannonText(baseReport)
        assertTrue(webText.contains("Body/Sec"))
        assertTrue(!webText.contains("Wire/Sec"))
        assertTrue(webText.contains("Wire Read      : N/A"))
    }

    @Test
    fun exportsAutocannonTextHgrmCsvAndPercentileSeries() {
        val engine = MetricsEngine(
            spec = LoadTestSpec(url = "http://localhost:8080/export"),
            engineName = "TestDriver",
            startedAtEpochMs = 300L,
            runId = "exp",
        )
        repeat(50) { idx ->
            engine.onWireBytesRead(380L)
            engine.onSuccess(latencyNs = (idx + 1) * 100_000L, statusCode = 200, bodyBytesRead = 256L)
        }
        engine.onError(latencyNs = 9_000_000L, errorKind = RequestErrorKind.TLS_ERROR)
        val report = engine.buildReport(finalElapsedMs = 1_000L)

        val text = ReportExporter.toAutocannonText(report)
        assertTrue(text.contains("┌"))
        assertTrue(text.contains("└"))
        assertTrue(text.contains("Latency (ms):"))
        assertTrue(text.contains("Throughput:"))
        assertTrue(text.contains("Wire/Sec"))
        assertTrue(text.contains("Body/Sec"))
        assertTrue(text.contains("Wire Read      :"))
        assertTrue(text.contains("Body Read      :"))
        assertTrue(text.contains("200 : 50"))
        assertTrue(text.contains("TLS_ERROR : 1"))

        val hgrm = ReportExporter.toHgrm(report)
        assertTrue(hgrm.contains("Percentile"))
        assertTrue(hgrm.contains("Total count"))

        val csv = ReportExporter.toCsv(report)
        assertTrue(csv.startsWith("\"Value\",\"Percentile\",\"TotalCount\",\"1/(1-Percentile)\""))

        val series = ReportExporter.extractPercentileSeries(report)
        assertTrue(series.isNotEmpty())
        assertEquals(100.0, series.last().percentile)
    }
}
