package org.dsqrwym.localload.viewmodel

import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.ValidationErrorCode
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportDiff
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.storage.HistoryEntry
import org.dsqrwym.localload.storage.RequestPreset

enum class AppTab {
    RUNNER,
    REPORT,
    HISTORY,
    COMPARE,
}

enum class LoadModeOption {
    CLOSED_LOOP,
    OPEN_CONSTANT,
    OPEN_RAMP,
    OPEN_STEP,
}

enum class StopConditionOption {
    DURATION,
    TOTAL_REQUESTS,
}

data class HeaderRow(
    val id: Long,
    val name: String,
    val value: String,
)

data class StepRow(
    val id: Long,
    val atSec: String,
    val rps: String,
)

data class LiveChartPoint(
    val elapsedMs: Long,
    val rps: Double,
    val p50Ms: Double,
    val p95Ms: Double,
    val p99Ms: Double,
)

enum class FormErrorKind {
    INVALID_NUMBER,
    VALIDATION_ERROR,
}

data class FormFieldError(
    val kind: FormErrorKind,
    val code: ValidationErrorCode? = null,
)

data class LoadTestFormState(
    val url: String = "http://127.0.0.1:8080/",
    val method: HttpMethod = HttpMethod.GET,
    val label: String = "",
    val headers: List<HeaderRow> = emptyList(),
    val bodyText: String = "",
    val modeOption: LoadModeOption = LoadModeOption.CLOSED_LOOP,
    val concurrencyText: String = "32",
    val maxConcurrencyText: String = "64",
    val targetRpsText: String = "100",
    val rampStartRpsText: String = "10",
    val rampTargetRpsText: String = "100",
    val rampUpSecText: String = "10",
    val steps: List<StepRow> = listOf(
        StepRow(id = 1L, atSec = "0", rps = "50"),
        StepRow(id = 2L, atSec = "5", rps = "150"),
    ),
    val stopOption: StopConditionOption = StopConditionOption.DURATION,
    val durationSecText: String = "10",
    val totalRequestsText: String = "1000",
    val warmupSecText: String = "0",
    val httpVersion: HttpVersion = HttpVersion.HTTP_1_1,
    val keepAlive: Boolean = true,
    val compression: Boolean = false,
    val followRedirects: Boolean = false,
    val allowInsecureTls: Boolean = false,
    val pipeliningText: String = "1",
    val connectTimeoutMsText: String = "3000",
    val requestTimeoutMsText: String = "10000",
    val autoStopOnError: Boolean = false,
    val maxErrorRatePctText: String = "5",
    val presetNameText: String = "",
    val fieldErrors: Map<String, FormFieldError> = emptyMap(),
)

enum class BannerSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

enum class BannerMessageKey {
    COPIED,
    EXPORTED,
    EXPORTED_TO,
    IMPORTED,
    IMPORT_FAILED,
    STORAGE_FAILED,
    PRESET_SAVED,
    PRESET_DELETED,
    BASELINE_SET,
    VALIDATION_FAILED,
}

data class FeedbackBanner(
    val severity: BannerSeverity,
    val messageKey: BannerMessageKey,
    val argument: String? = null,
)

sealed interface TransferDialogState {
    data class ExportContent(
        val title: String,
        val content: String,
    ) : TransferDialogState

    data class ImportJson(
        val text: String = "",
    ) : TransferDialogState
}

enum class ExportFormat(val extension: String) {
    TEXT("txt"),
    HGRM("hgrm"),
    CSV("csv"),
    JSON("json"),
}

data class MainUiState(
    val selectedTab: AppTab = AppTab.RUNNER,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val capabilities: EngineCapabilities,
    val form: LoadTestFormState = LoadTestFormState(),
    val sessionState: SessionState = SessionState.Idle,
    val liveMetrics: LiveMetricsSnapshot = LiveMetricsSnapshot.EMPTY,
    val liveChartPoints: List<LiveChartPoint> = emptyList(),
    val activeReport: LoadTestReport? = null,
    val activeConfigSummary: String? = null,
    val history: List<HistoryEntry> = emptyList(),
    val presets: List<RequestPreset> = emptyList(),
    val baselineReportId: String? = null,
    val compareCurrentReportId: String? = null,
    val activeDiff: ReportDiff? = null,
    val banner: FeedbackBanner? = null,
    val transferDialog: TransferDialogState? = null,
) {
    val isRunning: Boolean
        get() = sessionState is SessionState.Preparing ||
            sessionState is SessionState.WarmingUp ||
            sessionState is SessionState.Running ||
            sessionState is SessionState.Stopping

    val runSummaries: Map<String, String>
        get() = buildMap {
            for (entry in history) {
                entry.configSummary?.takeIf { it.isNotBlank() }?.let { put(entry.report.id, it) }
            }
            val active = activeReport
            val activeSummary = activeConfigSummary
            if (active != null && !activeSummary.isNullOrBlank()) {
                put(active.id, activeSummary)
            }
        }
}
