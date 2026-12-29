package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.storage.RequestPreset
import org.dsqrwym.localload.ui.components.InsetVerticalScrollbar
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.dsqrwym.localload.viewmodel.LiveChartPoint
import org.dsqrwym.localload.viewmodel.LoadModeOption
import org.dsqrwym.localload.viewmodel.LoadTestFormState
import org.dsqrwym.localload.viewmodel.StopConditionOption

data class RunnerCallbacks(
    val onUrlChange: (String) -> Unit,
    val onMethodChange: (HttpMethod) -> Unit,
    val onLabelChange: (String) -> Unit,
    val onModeChange: (LoadModeOption) -> Unit,
    val onConcurrencyChange: (String) -> Unit,
    val onMaxConcurrencyChange: (String) -> Unit,
    val onTargetRpsChange: (String) -> Unit,
    val onRampStartRpsChange: (String) -> Unit,
    val onRampTargetRpsChange: (String) -> Unit,
    val onRampUpSecChange: (String) -> Unit,
    val onAddStep: () -> Unit,
    val onUpdateStep: (Long, String, String) -> Unit,
    val onRemoveStep: (Long) -> Unit,
    val onStopOptionChange: (StopConditionOption) -> Unit,
    val onDurationSecChange: (String) -> Unit,
    val onTotalRequestsChange: (String) -> Unit,
    val onWarmupSecChange: (String) -> Unit,
    val onAddHeader: () -> Unit,
    val onUpdateHeader: (Long, String, String) -> Unit,
    val onRemoveHeader: (Long) -> Unit,
    val onBodyChange: (String) -> Unit,
    val onFormatBodyJson: () -> Unit,
    val onHttpVersionChange: (HttpVersion) -> Unit,
    val onKeepAliveChange: (Boolean) -> Unit,
    val onCompressionChange: (Boolean) -> Unit,
    val onFollowRedirectsChange: (Boolean) -> Unit,
    val onAllowInsecureTlsChange: (Boolean) -> Unit,
    val onPipeliningChange: (String) -> Unit,
    val onIoThreadsChange: (String) -> Unit,
    val onConnectTimeoutChange: (String) -> Unit,
    val onRequestTimeoutChange: (String) -> Unit,
    val onAutoStopChange: (Boolean) -> Unit,
    val onMaxErrorRateChange: (String) -> Unit,
    val onPresetNameChange: (String) -> Unit,
    val onSelectPreset: (String) -> Unit,
    val onSavePreset: () -> Unit,
    val onUpdatePreset: (String) -> Unit,
    val onApplyPreset: (String) -> Unit,
    val onDeletePreset: (String) -> Unit,
    val onNormalizeInputs: () -> Unit,
    val onCopySummary: (String) -> Unit,
    val onViewFullReport: () -> Unit,
    val onStart: () -> Unit,
    val onStop: () -> Unit,
)

@Composable
fun RunnerSection(
    form: LoadTestFormState,
    capabilities: EngineCapabilities,
    sessionState: SessionState,
    isRunning: Boolean,
    liveMetrics: LiveMetricsSnapshot,
    chartPoints: List<LiveChartPoint>,
    activeReport: LoadTestReport?,
    activeConfigSummary: String?,
    presets: List<RequestPreset>,
    selectedPresetId: String?,
    compact: Boolean,
    callbacks: RunnerCallbacks,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
) {
    if (compact) {
        val scrollState = rememberScrollState()
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(start = 12.dp, end = 16.dp, top = topInset + 12.dp, bottom = bottomInset + 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConfigColumn(form, capabilities, isRunning, presets, selectedPresetId, callbacks)
                LiveColumn(
                    form = form,
                    capabilities = capabilities,
                    sessionState = sessionState,
                    isRunning = isRunning,
                    liveMetrics = liveMetrics,
                    chartPoints = chartPoints,
                    activeReport = activeReport,
                    activeConfigSummary = activeConfigSummary,
                    onCopySummary = callbacks.onCopySummary,
                    onViewFullReport = callbacks.onViewFullReport,
                )
            }
            InsetVerticalScrollbar(state = scrollState, topInset = topInset, bottomInset = bottomInset)
        }
    } else {
        val leftScroll = rememberScrollState()
        val rightScroll = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(0.44f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(leftScroll)
                        .padding(end = 14.dp, top = topInset + 14.dp, bottom = bottomInset + 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ConfigColumn(form, capabilities, isRunning, presets, selectedPresetId, callbacks)
                }
                InsetVerticalScrollbar(state = leftScroll, topInset = topInset, bottomInset = bottomInset)
            }
            Box(
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rightScroll)
                        .padding(end = 14.dp, top = topInset + 14.dp, bottom = bottomInset + 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LiveColumn(
                        form = form,
                        capabilities = capabilities,
                        sessionState = sessionState,
                        isRunning = isRunning,
                        liveMetrics = liveMetrics,
                        chartPoints = chartPoints,
                        activeReport = activeReport,
                        activeConfigSummary = activeConfigSummary,
                        onCopySummary = callbacks.onCopySummary,
                        onViewFullReport = callbacks.onViewFullReport,
                    )
                }
                InsetVerticalScrollbar(state = rightScroll, topInset = topInset, bottomInset = bottomInset)
            }
        }
    }
}

@Suppress("unused")
@Preview
@Composable
private fun RunnerSectionPreview() {
    LocalLoadPreviewSurface {
        RunnerSection(
            form = PreviewFixtures.sampleForm,
            capabilities = PreviewFixtures.sampleCapabilities,
            sessionState = SessionState.Idle,
            isRunning = false,
            liveMetrics = PreviewFixtures.sampleLiveMetrics,
            chartPoints = PreviewFixtures.sampleChartPoints,
            activeReport = PreviewFixtures.sampleCurrentReport,
            activeConfigSummary = "Closed c=32 • 10s",
            presets = PreviewFixtures.samplePresets,
            selectedPresetId = PreviewFixtures.samplePresets.first().id,
            compact = false,
            callbacks = PreviewFixtures.sampleCallbacks,
        )
    }
}
