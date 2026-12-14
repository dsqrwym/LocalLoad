package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.AccentButton
import io.github.composefluent.component.Button
import io.github.composefluent.component.ComboBox
import io.github.composefluent.component.Expander
import io.github.composefluent.component.Icon
import io.github.composefluent.component.InfoBar
import io.github.composefluent.component.InfoBarSeverity
import io.github.composefluent.component.ProgressBar
import io.github.composefluent.component.SegmentedButton
import io.github.composefluent.component.SegmentedControl
import io.github.composefluent.component.SubtleButton
import io.github.composefluent.component.Switcher
import io.github.composefluent.component.Text
import io.github.composefluent.component.TextField
import io.github.composefluent.component.scrollbar
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.Add
import io.github.composefluent.icons.regular.Bookmark
import io.github.composefluent.icons.regular.Copy
import io.github.composefluent.icons.regular.Delete
import io.github.composefluent.icons.regular.Document
import io.github.composefluent.icons.regular.Open
import io.github.composefluent.icons.regular.Options
import io.github.composefluent.icons.regular.Play
import io.github.composefluent.icons.regular.Stop
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportExporter
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_add_header
import org.dsqrwym.localload.shared.resources.action_add_step
import org.dsqrwym.localload.shared.resources.action_apply
import org.dsqrwym.localload.shared.resources.action_copy_summary
import org.dsqrwym.localload.shared.resources.action_delete
import org.dsqrwym.localload.shared.resources.action_save_preset
import org.dsqrwym.localload.shared.resources.action_start
import org.dsqrwym.localload.shared.resources.action_stop
import org.dsqrwym.localload.shared.resources.action_view_full_report
import org.dsqrwym.localload.shared.resources.chart_live_latency
import org.dsqrwym.localload.shared.resources.chart_live_rps
import org.dsqrwym.localload.shared.resources.field_auto_stop_error
import org.dsqrwym.localload.shared.resources.field_body
import org.dsqrwym.localload.shared.resources.field_body_placeholder
import org.dsqrwym.localload.shared.resources.field_compression
import org.dsqrwym.localload.shared.resources.field_concurrency
import org.dsqrwym.localload.shared.resources.field_connect_timeout_ms
import org.dsqrwym.localload.shared.resources.field_duration_sec
import org.dsqrwym.localload.shared.resources.field_follow_redirects
import org.dsqrwym.localload.shared.resources.field_header_name
import org.dsqrwym.localload.shared.resources.field_header_value
import org.dsqrwym.localload.shared.resources.field_http_version
import org.dsqrwym.localload.shared.resources.field_insecure_tls
import org.dsqrwym.localload.shared.resources.field_keep_alive
import org.dsqrwym.localload.shared.resources.field_label
import org.dsqrwym.localload.shared.resources.field_label_placeholder
import org.dsqrwym.localload.shared.resources.field_max_concurrency
import org.dsqrwym.localload.shared.resources.field_max_error_rate_pct
import org.dsqrwym.localload.shared.resources.field_method
import org.dsqrwym.localload.shared.resources.field_mode
import org.dsqrwym.localload.shared.resources.field_pipelining
import org.dsqrwym.localload.shared.resources.field_preset_name
import org.dsqrwym.localload.shared.resources.field_preset_name_placeholder
import org.dsqrwym.localload.shared.resources.field_ramp_up_sec
import org.dsqrwym.localload.shared.resources.field_request_timeout_ms
import org.dsqrwym.localload.shared.resources.field_select_preset
import org.dsqrwym.localload.shared.resources.field_start_rps
import org.dsqrwym.localload.shared.resources.field_step_at_sec
import org.dsqrwym.localload.shared.resources.field_step_rps
import org.dsqrwym.localload.shared.resources.field_steps
import org.dsqrwym.localload.shared.resources.field_stop_condition
import org.dsqrwym.localload.shared.resources.field_target_rps
import org.dsqrwym.localload.shared.resources.field_total_requests
import org.dsqrwym.localload.shared.resources.field_url
import org.dsqrwym.localload.shared.resources.field_url_placeholder
import org.dsqrwym.localload.shared.resources.field_warmup_sec
import org.dsqrwym.localload.shared.resources.hint_no_presets
import org.dsqrwym.localload.shared.resources.hint_option_unsupported
import org.dsqrwym.localload.shared.resources.hint_wire_unsupported
import org.dsqrwym.localload.shared.resources.kpi_body_bandwidth
import org.dsqrwym.localload.shared.resources.kpi_body_read
import org.dsqrwym.localload.shared.resources.kpi_current_rps
import org.dsqrwym.localload.shared.resources.kpi_duration
import org.dsqrwym.localload.shared.resources.kpi_error_rate
import org.dsqrwym.localload.shared.resources.kpi_errors
import org.dsqrwym.localload.shared.resources.kpi_latency_avg
import org.dsqrwym.localload.shared.resources.kpi_latency_p50
import org.dsqrwym.localload.shared.resources.kpi_latency_p95
import org.dsqrwym.localload.shared.resources.kpi_latency_p99
import org.dsqrwym.localload.shared.resources.kpi_success
import org.dsqrwym.localload.shared.resources.kpi_total_requests
import org.dsqrwym.localload.shared.resources.kpi_wire_bandwidth
import org.dsqrwym.localload.shared.resources.kpi_wire_read
import org.dsqrwym.localload.shared.resources.limitation_title
import org.dsqrwym.localload.shared.resources.mode_closed_loop
import org.dsqrwym.localload.shared.resources.mode_open_constant
import org.dsqrwym.localload.shared.resources.mode_open_ramp
import org.dsqrwym.localload.shared.resources.mode_open_step
import org.dsqrwym.localload.shared.resources.section_headers_body
import org.dsqrwym.localload.shared.resources.section_http_options
import org.dsqrwym.localload.shared.resources.section_last_result
import org.dsqrwym.localload.shared.resources.section_live_metrics
import org.dsqrwym.localload.shared.resources.section_presets
import org.dsqrwym.localload.shared.resources.section_target
import org.dsqrwym.localload.shared.resources.stop_duration
import org.dsqrwym.localload.shared.resources.stop_requests
import org.dsqrwym.localload.shared.resources.tooltip_auto_stop
import org.dsqrwym.localload.shared.resources.tooltip_body_bytes
import org.dsqrwym.localload.shared.resources.tooltip_compression
import org.dsqrwym.localload.shared.resources.tooltip_concurrency
import org.dsqrwym.localload.shared.resources.tooltip_copy_summary
import org.dsqrwym.localload.shared.resources.tooltip_insecure_tls
import org.dsqrwym.localload.shared.resources.tooltip_keep_alive
import org.dsqrwym.localload.shared.resources.tooltip_max_concurrency
import org.dsqrwym.localload.shared.resources.tooltip_mode_closed
import org.dsqrwym.localload.shared.resources.tooltip_mode_constant
import org.dsqrwym.localload.shared.resources.tooltip_mode_ramp
import org.dsqrwym.localload.shared.resources.tooltip_mode_step
import org.dsqrwym.localload.shared.resources.tooltip_pipelining
import org.dsqrwym.localload.shared.resources.tooltip_start
import org.dsqrwym.localload.shared.resources.tooltip_stop
import org.dsqrwym.localload.shared.resources.tooltip_target_rps
import org.dsqrwym.localload.shared.resources.tooltip_warmup
import org.dsqrwym.localload.shared.resources.tooltip_wire_bytes
import org.dsqrwym.localload.storage.RequestPreset
import org.dsqrwym.localload.ui.components.FluentDivider
import org.dsqrwym.localload.ui.components.FluentTooltip
import org.dsqrwym.localload.ui.components.InfoTipIcon
import org.dsqrwym.localload.ui.components.LiveLatencyChartCard
import org.dsqrwym.localload.ui.components.LiveRpsChartCard
import org.dsqrwym.localload.ui.components.fieldErrorText
import org.dsqrwym.localload.ui.components.limitationText
import org.dsqrwym.localload.ui.components.sessionStateLabel
import org.dsqrwym.localload.viewmodel.FormFieldError
import org.dsqrwym.localload.viewmodel.LiveChartPoint
import org.dsqrwym.localload.viewmodel.LoadModeOption
import org.dsqrwym.localload.viewmodel.LoadTestFormState
import org.dsqrwym.localload.viewmodel.StopConditionOption
import org.dsqrwym.localload.viewmodel.supportsRequestBody
import org.jetbrains.compose.resources.stringResource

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

@Composable
private fun ConfigColumn(
    form: LoadTestFormState,
    capabilities: EngineCapabilities,
    isRunning: Boolean,
    presets: List<RequestPreset>,
    callbacks: RunnerCallbacks,
) {
    var httpExpanded by remember { mutableStateOf(false) }
    var presetsExpanded by remember { mutableStateOf(false) }
    var selectedPresetIdx by remember(presets) { mutableStateOf(if (presets.isNotEmpty()) 0 else null) }
    val showBodyEditor = form.method.supportsRequestBody()

    if (capabilities.limitations.isNotEmpty()) {
        InfoBar(
            title = { Text(stringResource(Res.string.limitation_title)) },
            message = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (lim in capabilities.limitations) {
                        Text(
                            text = "• ${limitationText(lim)}",
                            style = FluentTheme.typography.caption,
                        )
                    }
                }
            },
            severity = InfoBarSeverity.Warning,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // 1. Target & Primary Start/Stop Card
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(Res.string.section_target),
                style = FluentTheme.typography.bodyStrong,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ComboBox(
                    items = HttpMethod.entries,
                    selected = form.method.ordinal,
                    disabled = isRunning,
                    header = { Text(stringResource(Res.string.field_method)) },
                    onSelectionChange = { _, method ->
                        callbacks.onMethodChange(method)
                    },
                    modifier = Modifier.width(120.dp),
                ) { _, method ->
                    Text(method.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextField(
                    value = form.url,
                    onValueChange = callbacks.onUrlChange,
                    enabled = !isRunning,
                    singleLine = true,
                    header = { Text(stringResource(Res.string.field_url)) },
                    placeholder = { Text(stringResource(Res.string.field_url_placeholder)) },
                    modifier = Modifier.weight(1f),
                )
            }
            FieldErrorLine(form.fieldErrors["url"])

            TextField(
                value = form.label,
                onValueChange = callbacks.onLabelChange,
                enabled = !isRunning,
                singleLine = true,
                header = { Text(stringResource(Res.string.field_label)) },
                placeholder = { Text(stringResource(Res.string.field_label_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FluentTooltip(
                    text = stringResource(Res.string.tooltip_start),
                    modifier = Modifier.weight(1f),
                ) {
                    AccentButton(
                        onClick = callbacks.onStart,
                        disabled = isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Regular.Play, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(Res.string.action_start))
                    }
                }
                FluentTooltip(
                    text = stringResource(Res.string.tooltip_stop),
                    modifier = Modifier.weight(1f),
                ) {
                    Button(
                        onClick = callbacks.onStop,
                        disabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Regular.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(Res.string.action_stop))
                    }
                }
            }
        }
    }

    // 2. Headers & Body Card (placed directly beneath Method / URL!)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.section_headers_body),
                    style = FluentTheme.typography.bodyStrong,
                )
                Text(
                    text = "${form.headers.size} headers",
                    style = FluentTheme.typography.caption,
                    color = FluentTheme.colors.text.text.secondary,
                )
            }
            for (row in form.headers) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    TextField(
                        value = row.name,
                        onValueChange = { callbacks.onUpdateHeader(row.id, it, row.value) },
                        enabled = !isRunning,
                        singleLine = true,
                        placeholder = { Text(stringResource(Res.string.field_header_name)) },
                        modifier = Modifier.weight(0.45f),
                    )
                    TextField(
                        value = row.value,
                        onValueChange = { callbacks.onUpdateHeader(row.id, row.name, it) },
                        enabled = !isRunning,
                        singleLine = true,
                        placeholder = { Text(stringResource(Res.string.field_header_value)) },
                        modifier = Modifier.weight(0.55f),
                    )
                    SubtleButton(
                        onClick = { callbacks.onRemoveHeader(row.id) },
                        disabled = isRunning,
                        iconOnly = true,
                    ) {
                        Icon(Icons.Regular.Delete, contentDescription = stringResource(Res.string.action_delete))
                    }
                }
            }
            form.fieldErrors.entries.firstOrNull { it.key.startsWith("headers.") }?.let {
                FieldErrorLine(it.value)
            }
            Button(onClick = callbacks.onAddHeader, disabled = isRunning) {
                Icon(Icons.Regular.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.action_add_header))
            }
            // Hide Request Body completely for GET / HEAD / OPTIONS instead of showing a disabled box.
            if (showBodyEditor) {
                TextField(
                    value = form.bodyText,
                    onValueChange = callbacks.onBodyChange,
                    enabled = !isRunning,
                    singleLine = false,
                    maxLines = 6,
                    header = { Text(stringResource(Res.string.field_body)) },
                    placeholder = { Text(stringResource(Res.string.field_body_placeholder)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // 3. Load Mode & Stop Condition Card
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(Res.string.field_mode),
                style = FluentTheme.typography.bodyStrong,
            )
            SegmentedControl(modifier = Modifier.fillMaxWidth()) {
                FluentTooltip(
                    text = stringResource(Res.string.tooltip_mode_closed),
                    modifier = Modifier.weight(1f),
                ) {
                    SegmentedButton(
                        checked = form.modeOption == LoadModeOption.CLOSED_LOOP,
                        onCheckedChanged = { callbacks.onModeChange(LoadModeOption.CLOSED_LOOP) },
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.mode_closed_loop), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                FluentTooltip(
                    text = stringResource(Res.string.tooltip_mode_constant),
                    modifier = Modifier.weight(1f),
                ) {
                    SegmentedButton(
                        checked = form.modeOption == LoadModeOption.OPEN_CONSTANT,
                        onCheckedChanged = { callbacks.onModeChange(LoadModeOption.OPEN_CONSTANT) },
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.mode_open_constant), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                FluentTooltip(
                    text = stringResource(Res.string.tooltip_mode_ramp),
                    modifier = Modifier.weight(1f),
                ) {
                    SegmentedButton(
                        checked = form.modeOption == LoadModeOption.OPEN_RAMP,
                        onCheckedChanged = { callbacks.onModeChange(LoadModeOption.OPEN_RAMP) },
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.mode_open_ramp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                FluentTooltip(
                    text = stringResource(Res.string.tooltip_mode_step),
                    modifier = Modifier.weight(1f),
                ) {
                    SegmentedButton(
                        checked = form.modeOption == LoadModeOption.OPEN_STEP,
                        onCheckedChanged = { callbacks.onModeChange(LoadModeOption.OPEN_STEP) },
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(Res.string.mode_open_step), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }

            when (form.modeOption) {
                LoadModeOption.CLOSED_LOOP -> {
                    ClampedNumberField(
                        value = form.concurrencyText,
                        onValueChange = callbacks.onConcurrencyChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_concurrency),
                        tooltip = stringResource(Res.string.tooltip_concurrency),
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FieldErrorLine(form.fieldErrors["mode.concurrency"])
                }
                LoadModeOption.OPEN_CONSTANT -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            ClampedNumberField(
                                value = form.targetRpsText,
                                onValueChange = callbacks.onTargetRpsChange,
                                onNormalize = callbacks.onNormalizeInputs,
                                label = stringResource(Res.string.field_target_rps),
                                tooltip = stringResource(Res.string.tooltip_target_rps),
                                enabled = !isRunning,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            FieldErrorLine(form.fieldErrors["mode.rate.rps"])
                        }
                        Column(Modifier.weight(1f)) {
                            ClampedNumberField(
                                value = form.maxConcurrencyText,
                                onValueChange = callbacks.onMaxConcurrencyChange,
                                onNormalize = callbacks.onNormalizeInputs,
                                label = stringResource(Res.string.field_max_concurrency),
                                tooltip = stringResource(Res.string.tooltip_max_concurrency),
                                enabled = !isRunning,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            FieldErrorLine(form.fieldErrors["mode.maxConcurrency"])
                        }
                    }
                }
                LoadModeOption.OPEN_RAMP -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClampedNumberField(
                            value = form.rampStartRpsText,
                            onValueChange = callbacks.onRampStartRpsChange,
                            onNormalize = callbacks.onNormalizeInputs,
                            label = stringResource(Res.string.field_start_rps),
                            tooltip = stringResource(Res.string.tooltip_target_rps),
                            enabled = !isRunning,
                            modifier = Modifier.weight(1f),
                        )
                        ClampedNumberField(
                            value = form.rampTargetRpsText,
                            onValueChange = callbacks.onRampTargetRpsChange,
                            onNormalize = callbacks.onNormalizeInputs,
                            label = stringResource(Res.string.field_target_rps),
                            tooltip = stringResource(Res.string.tooltip_target_rps),
                            enabled = !isRunning,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClampedNumberField(
                            value = form.rampUpSecText,
                            onValueChange = callbacks.onRampUpSecChange,
                            onNormalize = callbacks.onNormalizeInputs,
                            label = stringResource(Res.string.field_ramp_up_sec),
                            tooltip = null,
                            enabled = !isRunning,
                            modifier = Modifier.weight(1f),
                        )
                        ClampedNumberField(
                            value = form.maxConcurrencyText,
                            onValueChange = callbacks.onMaxConcurrencyChange,
                            onNormalize = callbacks.onNormalizeInputs,
                            label = stringResource(Res.string.field_max_concurrency),
                            tooltip = stringResource(Res.string.tooltip_max_concurrency),
                            enabled = !isRunning,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FieldErrorLine(
                        form.fieldErrors["mode.rate.startRps"]
                            ?: form.fieldErrors["mode.rate.targetRps"]
                            ?: form.fieldErrors["mode.rate.rampUpMs"]
                            ?: form.fieldErrors["mode.maxConcurrency"]
                    )
                }
                LoadModeOption.OPEN_STEP -> {
                    ClampedNumberField(
                        value = form.maxConcurrencyText,
                        onValueChange = callbacks.onMaxConcurrencyChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_max_concurrency),
                        tooltip = stringResource(Res.string.tooltip_max_concurrency),
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(Res.string.field_steps),
                        style = FluentTheme.typography.caption,
                        color = FluentTheme.colors.text.text.secondary,
                    )
                    for (step in form.steps) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            ClampedNumberField(
                                value = step.atSec,
                                onValueChange = { callbacks.onUpdateStep(step.id, it, step.rps) },
                                onNormalize = callbacks.onNormalizeInputs,
                                label = stringResource(Res.string.field_step_at_sec),
                                tooltip = null,
                                enabled = !isRunning,
                                modifier = Modifier.weight(1f),
                            )
                            ClampedNumberField(
                                value = step.rps,
                                onValueChange = { callbacks.onUpdateStep(step.id, step.atSec, it) },
                                onNormalize = callbacks.onNormalizeInputs,
                                label = stringResource(Res.string.field_step_rps),
                                tooltip = null,
                                enabled = !isRunning,
                                modifier = Modifier.weight(1f),
                            )
                            SubtleButton(
                                onClick = { callbacks.onRemoveStep(step.id) },
                                disabled = isRunning || form.steps.size <= 1,
                                iconOnly = true,
                            ) {
                                Icon(Icons.Regular.Delete, contentDescription = stringResource(Res.string.action_delete))
                            }
                        }
                    }
                    Button(onClick = callbacks.onAddStep, disabled = isRunning) {
                        Icon(Icons.Regular.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(Res.string.action_add_step))
                    }
                    FieldErrorLine(form.fieldErrors["mode.rate.steps"] ?: form.fieldErrors["mode.maxConcurrency"])
                }
            }

            Text(
                text = stringResource(Res.string.field_stop_condition),
                style = FluentTheme.typography.caption,
                color = FluentTheme.colors.text.text.secondary,
            )
            SegmentedControl(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    checked = form.stopOption == StopConditionOption.DURATION,
                    onCheckedChanged = { callbacks.onStopOptionChange(StopConditionOption.DURATION) },
                    enabled = !isRunning,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(Res.string.stop_duration), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                SegmentedButton(
                    checked = form.stopOption == StopConditionOption.TOTAL_REQUESTS,
                    onCheckedChanged = { callbacks.onStopOptionChange(StopConditionOption.TOTAL_REQUESTS) },
                    enabled = !isRunning,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(Res.string.stop_requests), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    if (form.stopOption == StopConditionOption.DURATION) {
                        ClampedNumberField(
                            value = form.durationSecText,
                            onValueChange = callbacks.onDurationSecChange,
                            onNormalize = callbacks.onNormalizeInputs,
                            label = stringResource(Res.string.field_duration_sec),
                            tooltip = null,
                            enabled = !isRunning,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FieldErrorLine(form.fieldErrors["stopCondition.durationMs"])
                    } else {
                        ClampedNumberField(
                            value = form.totalRequestsText,
                            onValueChange = callbacks.onTotalRequestsChange,
                            onNormalize = callbacks.onNormalizeInputs,
                            label = stringResource(Res.string.field_total_requests),
                            tooltip = null,
                            enabled = !isRunning,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FieldErrorLine(form.fieldErrors["stopCondition.count"])
                    }
                }
                Column(Modifier.weight(1f)) {
                    ClampedNumberField(
                        value = form.warmupSecText,
                        onValueChange = callbacks.onWarmupSecChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_warmup_sec),
                        tooltip = stringResource(Res.string.tooltip_warmup),
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FieldErrorLine(form.fieldErrors["warmupMs"])
                }
            }
        }
    }

    // 4. HTTP & Advanced Options Expander (capability-gated)
    Expander(
        expanded = httpExpanded,
        onExpandedChanged = { httpExpanded = it },
        modifier = Modifier.fillMaxWidth(),
        icon = { Icon(Icons.Regular.Options, contentDescription = null) },
        heading = { Text(stringResource(Res.string.section_http_options)) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ComboBox(
                items = HttpVersion.entries,
                selected = form.httpVersion.ordinal,
                disabled = isRunning || !capabilities.supportsHttpVersionSelection,
                header = { Text(stringResource(Res.string.field_http_version)) },
                onSelectionChange = { _, version -> callbacks.onHttpVersionChange(version) },
                modifier = Modifier.fillMaxWidth(),
            ) { _, version ->
                Text(version.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!capabilities.supportsHttpVersionSelection) {
                UnsupportedHint()
            }

            CapabilitySwitcher(
                checked = form.keepAlive,
                text = stringResource(Res.string.field_keep_alive),
                tooltip = stringResource(Res.string.tooltip_keep_alive),
                supported = capabilities.supportsKeepAlive,
                enabled = !isRunning,
                onChange = callbacks.onKeepAliveChange,
            )
            CapabilitySwitcher(
                checked = form.compression,
                text = stringResource(Res.string.field_compression),
                tooltip = stringResource(Res.string.tooltip_compression),
                supported = capabilities.supportsCompressionControl,
                enabled = !isRunning,
                onChange = callbacks.onCompressionChange,
            )
            Switcher(
                checked = form.followRedirects,
                onCheckStateChange = callbacks.onFollowRedirectsChange,
                text = stringResource(Res.string.field_follow_redirects),
                enabled = !isRunning,
            )
            CapabilitySwitcher(
                checked = form.allowInsecureTls,
                text = stringResource(Res.string.field_insecure_tls),
                tooltip = stringResource(Res.string.tooltip_insecure_tls),
                supported = capabilities.supportsInsecureTls,
                enabled = !isRunning,
                onChange = callbacks.onAllowInsecureTlsChange,
            )

            ClampedNumberField(
                value = form.pipeliningText,
                onValueChange = callbacks.onPipeliningChange,
                onNormalize = callbacks.onNormalizeInputs,
                label = stringResource(Res.string.field_pipelining),
                tooltip = stringResource(Res.string.tooltip_pipelining),
                enabled = !isRunning && capabilities.supportsPipelining,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!capabilities.supportsPipelining) {
                UnsupportedHint()
            }
            FieldErrorLine(form.fieldErrors["http.pipeliningFactor"])

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    ClampedNumberField(
                        value = form.connectTimeoutMsText,
                        onValueChange = callbacks.onConnectTimeoutChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_connect_timeout_ms),
                        tooltip = null,
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FieldErrorLine(form.fieldErrors["http.connectTimeoutMs"])
                }
                Column(Modifier.weight(1f)) {
                    ClampedNumberField(
                        value = form.requestTimeoutMsText,
                        onValueChange = callbacks.onRequestTimeoutChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_request_timeout_ms),
                        tooltip = null,
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FieldErrorLine(form.fieldErrors["http.requestTimeoutMs"])
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Switcher(
                    checked = form.autoStopOnError,
                    onCheckStateChange = callbacks.onAutoStopChange,
                    text = stringResource(Res.string.field_auto_stop_error),
                    enabled = !isRunning,
                )
                InfoTipIcon(text = stringResource(Res.string.tooltip_auto_stop))
            }
            if (form.autoStopOnError) {
                ClampedNumberField(
                    value = form.maxErrorRatePctText,
                    onValueChange = callbacks.onMaxErrorRateChange,
                    onNormalize = callbacks.onNormalizeInputs,
                    label = stringResource(Res.string.field_max_error_rate_pct),
                    tooltip = null,
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth(),
                )
                FieldErrorLine(form.fieldErrors["thresholds.maxErrorRate"])
            }
        }
    }

    // 5. Presets Expander
    Expander(
        expanded = presetsExpanded,
        onExpandedChanged = { presetsExpanded = it },
        modifier = Modifier.fillMaxWidth(),
        icon = { Icon(Icons.Regular.Bookmark, contentDescription = null) },
        heading = { Text(stringResource(Res.string.section_presets)) },
        caption = { Text("${presets.size}") },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                TextField(
                    value = form.presetNameText,
                    onValueChange = callbacks.onPresetNameChange,
                    singleLine = true,
                    header = { Text(stringResource(Res.string.field_preset_name)) },
                    placeholder = { Text(stringResource(Res.string.field_preset_name_placeholder)) },
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = callbacks.onSavePreset) {
                    Text(stringResource(Res.string.action_save_preset))
                }
            }
            if (presets.isEmpty()) {
                Text(
                    text = stringResource(Res.string.hint_no_presets),
                    style = FluentTheme.typography.caption,
                    color = FluentTheme.colors.text.text.secondary,
                )
            } else {
                ComboBox(
                    items = presets,
                    selected = selectedPresetIdx?.coerceIn(0, presets.lastIndex),
                    header = { Text(stringResource(Res.string.field_select_preset)) },
                    onSelectionChange = { idx, _ -> selectedPresetIdx = idx },
                    modifier = Modifier.fillMaxWidth(),
                ) { _, preset ->
                    Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val chosen = selectedPresetIdx?.let { presets.getOrNull(it) }
                    Button(
                        onClick = { chosen?.let { callbacks.onApplyPreset(it.id) } },
                        disabled = isRunning || chosen == null,
                    ) {
                        Text(stringResource(Res.string.action_apply))
                    }
                    SubtleButton(
                        onClick = { chosen?.let { callbacks.onDeletePreset(it.id) } },
                        disabled = chosen == null,
                    ) {
                        Text(stringResource(Res.string.action_delete))
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveColumn(
    form: LoadTestFormState,
    capabilities: EngineCapabilities,
    sessionState: SessionState,
    isRunning: Boolean,
    liveMetrics: LiveMetricsSnapshot,
    chartPoints: List<LiveChartPoint>,
    activeReport: LoadTestReport?,
    activeConfigSummary: String?,
    onCopySummary: (String) -> Unit,
    onViewFullReport: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.section_live_metrics),
                    style = FluentTheme.typography.bodyStrong,
                )
                Text(
                    text = sessionStateLabel(sessionState),
                    style = FluentTheme.typography.bodyStrong,
                    color = when (sessionState) {
                        is SessionState.Running -> FluentTheme.colors.system.success
                        is SessionState.Failed -> FluentTheme.colors.system.critical
                        is SessionState.WarmingUp -> FluentTheme.colors.system.caution
                        else -> FluentTheme.colors.text.accent.primary
                    },
                )
            }
            if (isRunning) {
                val progress: Float? = when (sessionState) {
                    is SessionState.WarmingUp -> if (sessionState.totalWarmupMs > 0L) {
                        (sessionState.elapsedMs.toFloat() / sessionState.totalWarmupMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    is SessionState.Running -> when (form.stopOption) {
                        StopConditionOption.DURATION -> {
                            val targetMs = (form.durationSecText.toLongOrNull() ?: 10L).coerceAtLeast(1L) * 1_000f
                            (liveMetrics.elapsedMs.toFloat() / targetMs).coerceIn(0f, 1f)
                        }
                        StopConditionOption.TOTAL_REQUESTS -> {
                            val targetCount = (form.totalRequestsText.toLongOrNull() ?: 1_000L).coerceAtLeast(1L).toFloat()
                            (liveMetrics.totalRequests.toFloat() / targetCount).coerceIn(0f, 1f)
                        }
                    }
                    else -> null
                }
                // Use determinate ProgressBar while Running to avoid 144fps animation competing with Netty workers.
                if (progress != null) {
                    ProgressBar(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    ProgressBar(modifier = Modifier.fillMaxWidth())
                }
            }
            if (sessionState is SessionState.Failed) {
                InfoBar(
                    title = { Text(sessionStateLabel(sessionState)) },
                    message = { Text(sessionState.message) },
                    severity = InfoBarSeverity.Critical,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiTile(
                    label = stringResource(Res.string.kpi_current_rps),
                    value = HumanFormatter.formatRps(liveMetrics.currentRps),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_total_requests),
                    value = HumanFormatter.formatCount(liveMetrics.totalRequests),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_duration),
                    value = HumanFormatter.formatDurationMs(liveMetrics.elapsedMs),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiTile(
                    label = stringResource(Res.string.kpi_latency_avg),
                    value = HumanFormatter.formatLatencyNs(liveMetrics.avgLatencyNs),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_latency_p50),
                    value = HumanFormatter.formatLatencyNs(liveMetrics.p50LatencyNs.toDouble()),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_latency_p95),
                    value = HumanFormatter.formatLatencyNs(liveMetrics.p95LatencyNs.toDouble()),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_latency_p99),
                    value = HumanFormatter.formatLatencyNs(liveMetrics.p99LatencyNs.toDouble()),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiTile(
                    label = stringResource(Res.string.kpi_wire_bandwidth),
                    value = if (capabilities.supportsWireByteCounts) {
                        HumanFormatter.formatBytesPerSec(liveMetrics.currentWireBytesPerSec)
                    } else {
                        "—"
                    },
                    subtitle = if (capabilities.supportsWireByteCounts) {
                        "${stringResource(Res.string.kpi_wire_read)}: ${HumanFormatter.formatBytes(liveMetrics.totalWireBytesRead?.toDouble())}"
                    } else {
                        stringResource(Res.string.hint_wire_unsupported)
                    },
                    tooltip = stringResource(Res.string.tooltip_wire_bytes),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_body_bandwidth),
                    value = HumanFormatter.formatBytesPerSec(liveMetrics.currentBodyBytesPerSec),
                    subtitle = "${stringResource(Res.string.kpi_body_read)}: ${HumanFormatter.formatBytes(liveMetrics.totalBodyBytesRead.toDouble())}",
                    tooltip = stringResource(Res.string.tooltip_body_bytes),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_error_rate),
                    value = HumanFormatter.formatPercent(liveMetrics.errorRate),
                    subtitle = "${stringResource(Res.string.kpi_success)}: ${liveMetrics.successCount} | ${stringResource(Res.string.kpi_errors)}: ${liveMetrics.errorCount}",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    // Immediate autocannon-style Unicode result table after completion
    if (activeReport != null && !isRunning) {
        val summaryText = remember(activeReport.id, activeReport.histogramV2Base64) {
            ReportExporter.toAutocannonText(activeReport)
        }
        val resultScroll = rememberScrollState()
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(Res.string.section_last_result),
                            style = FluentTheme.typography.bodyStrong,
                        )
                        if (!activeConfigSummary.isNullOrBlank()) {
                            Text(
                                text = activeConfigSummary,
                                style = FluentTheme.typography.caption,
                                color = FluentTheme.colors.text.text.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FluentTooltip(text = stringResource(Res.string.tooltip_copy_summary)) {
                            Button(onClick = { onCopySummary(summaryText) }) {
                                Icon(Icons.Regular.Copy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(Res.string.action_copy_summary))
                            }
                        }
                        Button(onClick = onViewFullReport) {
                            Icon(Icons.Regular.Open, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(Res.string.action_view_full_report))
                        }
                    }
                }
                FluentDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollbar(resultScroll, Orientation.Horizontal)
                        .horizontalScroll(resultScroll)
                        .padding(bottom = 10.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = summaryText,
                            fontFamily = FontFamily.Monospace,
                            style = FluentTheme.typography.caption,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    LiveRpsChartCard(
        title = stringResource(Res.string.chart_live_rps),
        points = chartPoints,
    )
    LiveLatencyChartCard(
        title = stringResource(Res.string.chart_live_latency),
        points = chartPoints,
    )
}

@Composable
private fun ClampedNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    onNormalize: () -> Unit,
    label: String,
    tooltip: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var hadFocus by remember { mutableStateOf(false) }
    TextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        header = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(label)
                if (tooltip != null) {
                    InfoTipIcon(text = tooltip)
                }
            }
        },
        modifier = modifier.onFocusChanged { focusState ->
            if (hadFocus && !focusState.isFocused) {
                onNormalize()
            }
            hadFocus = focusState.isFocused
        },
    )
}

@Composable
internal fun KpiTile(
    label: String,
    value: String,
    subtitle: String? = null,
    tooltip: String? = null,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = label,
                    style = FluentTheme.typography.caption,
                    color = FluentTheme.colors.text.text.secondary,
                )
                if (tooltip != null) {
                    InfoTipIcon(text = tooltip)
                }
            }
            Text(
                text = value,
                style = FluentTheme.typography.bodyLarge,
                color = FluentTheme.colors.text.text.primary,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = FluentTheme.typography.caption,
                    color = FluentTheme.colors.text.text.tertiary,
                )
            }
        }
    }
}

@Composable
private fun CapabilitySwitcher(
    checked: Boolean,
    text: String,
    tooltip: String,
    supported: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Switcher(
                checked = if (supported) checked else false,
                onCheckStateChange = onChange,
                text = text,
                enabled = enabled && supported,
            )
            InfoTipIcon(text = tooltip)
        }
        if (!supported) {
            UnsupportedHint()
        }
    }
}

@Composable
private fun UnsupportedHint() {
    Text(
        text = stringResource(Res.string.hint_option_unsupported),
        style = FluentTheme.typography.caption,
        color = FluentTheme.colors.text.text.tertiary,
    )
}

@Composable
private fun FieldErrorLine(error: FormFieldError?) {
    if (error == null) return
    Text(
        text = fieldErrorText(error),
        style = FluentTheme.typography.caption,
        color = FluentTheme.colors.system.critical,
    )
}
