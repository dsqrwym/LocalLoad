package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.composefluent.component.scrollbar
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.storage.RequestPreset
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
    val onSavePreset: () -> Unit,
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
    compact: Boolean,
    callbacks: RunnerCallbacks,
) {
    if (compact) {
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .scrollbar(scrollState, Orientation.Vertical)
                .verticalScroll(scrollState)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConfigColumn(form, capabilities, isRunning, presets, callbacks)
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
    } else {
        val leftScroll = rememberScrollState()
        val rightScroll = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.44f)
                    .scrollbar(leftScroll, Orientation.Vertical)
                    .verticalScroll(leftScroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConfigColumn(form, capabilities, isRunning, presets, callbacks)
            }
            Column(
                modifier = Modifier
                    .weight(0.56f)
                    .scrollbar(rightScroll, Orientation.Vertical)
                    .verticalScroll(rightScroll),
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
        }
    }
}
