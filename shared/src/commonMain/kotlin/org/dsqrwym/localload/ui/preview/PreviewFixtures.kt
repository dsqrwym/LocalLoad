package org.dsqrwym.localload.ui.preview

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.composefluent.background.Mica
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.DistributionStats
import org.dsqrwym.localload.engine.metrics.LatencyStats
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportDiff
import org.dsqrwym.localload.engine.metrics.ReportDiffCalculator
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.storage.HistoryEntry
import org.dsqrwym.localload.storage.PresetStep
import org.dsqrwym.localload.storage.RequestPreset
import org.dsqrwym.localload.ui.sections.RunnerCallbacks
import org.dsqrwym.localload.ui.theme.LocalLoadTheme
import org.dsqrwym.localload.viewmodel.HeaderRow
import org.dsqrwym.localload.viewmodel.LiveChartPoint
import org.dsqrwym.localload.viewmodel.LoadTestFormState

internal object PreviewFixtures {
    val sampleCapabilities = EngineCapabilities(
        engineName = "Netty 4",
        supportsKeepAlive = true,
        supportsCompressionControl = true,
        supportsHttpVersionSelection = true,
        supportsHttp2 = true,
        supportsPipelining = true,
        supportsConnectTimeout = true,
        supportsInsecureTls = true,
        supportsExactConcurrency = true,
        supportsWireByteCounts = true,
    )

    val sampleForm = LoadTestFormState(
        url = "https://api.example.com/v1/orders",
        method = HttpMethod.POST,
        label = "orders-v2",
        headers = listOf(
            HeaderRow(id = 1L, name = "Content-Type", value = "application/json"),
            HeaderRow(id = 2L, name = "Accept", value = "application/json"),
        ),
        bodyText = "{\n    \"orderId\": 1024,\n    \"dryRun\": true\n}",
        concurrencyText = "32",
        durationSecText = "10",
    )

    val sampleCallbacks = RunnerCallbacks(
        onUrlChange = {},
        onMethodChange = {},
        onLabelChange = {},
        onModeChange = {},
        onConcurrencyChange = {},
        onMaxConcurrencyChange = {},
        onTargetRpsChange = {},
        onRampStartRpsChange = {},
        onRampTargetRpsChange = {},
        onRampUpSecChange = {},
        onAddStep = {},
        onUpdateStep = { _, _, _ -> },
        onRemoveStep = {},
        onStopOptionChange = {},
        onDurationSecChange = {},
        onTotalRequestsChange = {},
        onWarmupSecChange = {},
        onAddHeader = {},
        onUpdateHeader = { _, _, _ -> },
        onRemoveHeader = {},
        onBodyChange = {},
        onFormatBodyJson = {},
        onHttpVersionChange = {},
        onKeepAliveChange = {},
        onCompressionChange = {},
        onFollowRedirectsChange = {},
        onAllowInsecureTlsChange = {},
        onPipeliningChange = {},
        onIoThreadsChange = {},
        onConnectTimeoutChange = {},
        onRequestTimeoutChange = {},
        onAutoStopChange = {},
        onMaxErrorRateChange = {},
        onPresetNameChange = {},
        onSelectPreset = {},
        onSavePreset = {},
        onUpdatePreset = {},
        onApplyPreset = {},
        onDeletePreset = {},
        onNormalizeInputs = {},
        onCopySummary = {},
        onViewFullReport = {},
        onStart = {},
        onStop = {},
    )

    val sampleLiveMetrics = LiveMetricsSnapshot(
        elapsedMs = 5_000L,
        totalRequests = 64_200L,
        successCount = 64_180L,
        errorCount = 20L,
        totalWireBytesRead = 19_260_000L,
        totalBodyBytesRead = 9_630_000L,
        currentRps = 12_840.0,
        currentWireBytesPerSec = 3_852_000.0,
        currentBodyBytesPerSec = 1_926_000.0,
        errorRate = 0.00031,
        avgLatencyNs = 2_450_000.0,
        p50LatencyNs = 1_900_000L,
        p95LatencyNs = 4_800_000L,
        p99LatencyNs = 8_200_000L,
    )

    val sampleChartPoints = listOf(
        LiveChartPoint(elapsedMs = 1_000L, rps = 10_200.0, p50Ms = 2.2, p95Ms = 5.4, p99Ms = 9.1),
        LiveChartPoint(elapsedMs = 2_000L, rps = 11_900.0, p50Ms = 2.0, p95Ms = 5.0, p99Ms = 8.4),
        LiveChartPoint(elapsedMs = 3_000L, rps = 12_600.0, p50Ms = 1.9, p95Ms = 4.9, p99Ms = 8.2),
        LiveChartPoint(elapsedMs = 4_000L, rps = 12_950.0, p50Ms = 1.85, p95Ms = 4.7, p99Ms = 7.9),
        LiveChartPoint(elapsedMs = 5_000L, rps = 12_840.0, p50Ms = 1.9, p95Ms = 4.8, p99Ms = 8.2),
    )

    val sampleBaselineReport = buildSampleReport(
        id = "preview-base",
        label = "baseline-v1",
        avgRps = 10_200.0,
        baseLatencyNs = 2_400_000L,
        totalRequests = 102_000L,
    )

    val sampleCurrentReport = buildSampleReport(
        id = "preview-curr",
        label = "orders-v2",
        avgRps = 12_840.0,
        baseLatencyNs = 1_900_000L,
        totalRequests = 128_400L,
    )

    val sampleHistory = listOf(
        HistoryEntry(
            report = sampleCurrentReport,
            savedAtEpochMs = 1_760_000_060_000L,
            configSummary = "Closed c=32 • 10s",
        ),
        HistoryEntry(
            report = sampleBaselineReport,
            savedAtEpochMs = 1_760_000_000_000L,
            configSummary = "Closed c=32 • 10s",
        ),
    )

    val sampleDiff: ReportDiff = ReportDiffCalculator.diff(sampleBaselineReport, sampleCurrentReport)

    val samplePresets = listOf(
        RequestPreset(
            id = "preset-preview-1",
            name = "Orders API",
            label = "orders-v2",
            url = "https://api.example.com/v1/orders",
            method = HttpMethod.POST,
            headers = listOf("Content-Type" to "application/json"),
            bodyText = "{\n    \"orderId\": 1024\n}",
            modeOption = "CLOSED_LOOP",
            concurrency = 32,
            targetRps = 100.0,
            rampStartRps = 10.0,
            rampTargetRps = 100.0,
            rampUpSec = 10L,
            steps = listOf(PresetStep(atSec = 0L, rps = 50.0), PresetStep(atSec = 5L, rps = 150.0)),
            maxConcurrency = 64,
            stopOption = "DURATION",
            durationSec = 10L,
            totalRequests = 1_000L,
            warmupSec = 1L,
            httpVersion = HttpVersion.HTTP_2,
            keepAlive = true,
            compression = false,
            followRedirects = false,
            allowInsecureTls = false,
            pipeliningFactor = 1,
            ioThreads = 0,
            connectTimeoutMs = 3_000L,
            requestTimeoutMs = 10_000L,
            autoStopOnError = false,
            maxErrorRatePct = 5.0,
        ),
    )

    private fun buildSampleReport(
        id: String,
        label: String,
        avgRps: Double,
        baseLatencyNs: Long,
        totalRequests: Long,
    ): LoadTestReport {
        val avgRpsLong = avgRps.toLong()
        val avgWirePerSec = avgRpsLong * 320L
        val avgBodyPerSec = avgRpsLong * 160L
        return LoadTestReport(
            id = id,
            label = label,
            startedAtEpochMs = 1_760_000_000_000L,
            elapsedMs = 10_000L,
            url = "https://api.example.com/v1/orders",
            method = HttpMethod.POST,
            httpVersionUsed = HttpVersion.HTTP_2,
            engineName = "Netty 4",
            coCorrected = false,
            totalRequests = totalRequests,
            successCount = totalRequests,
            errorCount = 0L,
            successRate = 1.0,
            errorRate = 0.0,
            totalWireBytesRead = totalRequests * 320L,
            totalBodyBytesRead = totalRequests * 160L,
            latency = LatencyStats(
                minNs = baseLatencyNs / 2L,
                maxNs = baseLatencyNs * 5L,
                avgNs = baseLatencyNs * 1.18,
                stdevNs = baseLatencyNs * 0.42,
                p50Ns = baseLatencyNs,
                p75Ns = (baseLatencyNs * 1.35).toLong(),
                p90Ns = (baseLatencyNs * 1.8).toLong(),
                p95Ns = (baseLatencyNs * 2.2).toLong(),
                p99Ns = (baseLatencyNs * 3.4).toLong(),
                p999Ns = (baseLatencyNs * 4.6).toLong(),
            ),
            rps = DistributionStats(
                min = (avgRpsLong * 0.85).toLong(),
                max = (avgRpsLong * 1.12).toLong(),
                avg = avgRps,
                stdev = avgRps * 0.06,
                p01 = (avgRpsLong * 0.86).toLong(),
                p02p5 = (avgRpsLong * 0.88).toLong(),
                p50 = avgRpsLong,
                p97p5 = (avgRpsLong * 1.10).toLong(),
            ),
            wireBytesPerSec = DistributionStats(
                min = (avgWirePerSec * 0.85).toLong(),
                max = (avgWirePerSec * 1.12).toLong(),
                avg = avgWirePerSec.toDouble(),
                stdev = avgWirePerSec * 0.06,
                p01 = (avgWirePerSec * 0.86).toLong(),
                p02p5 = (avgWirePerSec * 0.88).toLong(),
                p50 = avgWirePerSec,
                p97p5 = (avgWirePerSec * 1.10).toLong(),
            ),
            bodyBytesPerSec = DistributionStats(
                min = (avgBodyPerSec * 0.85).toLong(),
                max = (avgBodyPerSec * 1.12).toLong(),
                avg = avgBodyPerSec.toDouble(),
                stdev = avgBodyPerSec * 0.06,
                p01 = (avgBodyPerSec * 0.86).toLong(),
                p02p5 = (avgBodyPerSec * 0.88).toLong(),
                p50 = avgBodyPerSec,
                p97p5 = (avgBodyPerSec * 1.10).toLong(),
            ),
            statusCounts = mapOf(200 to totalRequests),
            errorCounts = emptyMap(),
            histogramV2Base64 = "",
        )
    }
}

@Composable
internal fun LocalLoadPreviewSurface(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    LocalLoadTheme(themeMode = themeMode) {
        Mica(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}
