package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.AccentButton
import io.github.composefluent.component.Button
import io.github.composefluent.component.ComboBox
import io.github.composefluent.component.Expander
import io.github.composefluent.component.Icon
import io.github.composefluent.component.InfoBar
import io.github.composefluent.component.InfoBarSeverity
import io.github.composefluent.component.SegmentedButton
import io.github.composefluent.component.SegmentedControl
import io.github.composefluent.component.SubtleButton
import io.github.composefluent.component.Switcher
import io.github.composefluent.component.Text
import io.github.composefluent.component.TextField
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.Add
import io.github.composefluent.icons.regular.Bookmark
import io.github.composefluent.icons.regular.Braces
import io.github.composefluent.icons.regular.Delete
import io.github.composefluent.icons.regular.Options
import io.github.composefluent.icons.regular.Play
import io.github.composefluent.icons.regular.Stop
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.format.JsonBodyFormatter.expectsJsonBody
import org.dsqrwym.localload.format.JsonBodyFormatter.validateJsonBody
import org.dsqrwym.localload.format.JsonBodyValidation
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_add_header
import org.dsqrwym.localload.shared.resources.action_add_step
import org.dsqrwym.localload.shared.resources.action_apply
import org.dsqrwym.localload.shared.resources.action_delete
import org.dsqrwym.localload.shared.resources.action_format_json
import org.dsqrwym.localload.shared.resources.action_save_preset
import org.dsqrwym.localload.shared.resources.action_start
import org.dsqrwym.localload.shared.resources.action_stop
import org.dsqrwym.localload.shared.resources.action_update_preset
import org.dsqrwym.localload.shared.resources.err_invalid_json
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
import org.dsqrwym.localload.shared.resources.field_io_threads
import org.dsqrwym.localload.shared.resources.field_keep_alive
import org.dsqrwym.localload.shared.resources.field_label
import org.dsqrwym.localload.shared.resources.field_label_placeholder
import org.dsqrwym.localload.shared.resources.field_max_concurrency
import org.dsqrwym.localload.shared.resources.field_max_error_rate_pct
import org.dsqrwym.localload.shared.resources.field_max_streams_alpn
import org.dsqrwym.localload.shared.resources.field_max_streams_h2
import org.dsqrwym.localload.shared.resources.field_method
import org.dsqrwym.localload.shared.resources.field_mode
import org.dsqrwym.localload.shared.resources.field_pipelining_auto
import org.dsqrwym.localload.shared.resources.field_pipelining_h1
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
import org.dsqrwym.localload.shared.resources.hint_h2_redirects_unsupported
import org.dsqrwym.localload.shared.resources.hint_header_count
import org.dsqrwym.localload.shared.resources.hint_json_valid
import org.dsqrwym.localload.shared.resources.hint_no_presets
import org.dsqrwym.localload.shared.resources.limitation_title
import org.dsqrwym.localload.shared.resources.mode_closed_loop
import org.dsqrwym.localload.shared.resources.mode_open_constant
import org.dsqrwym.localload.shared.resources.mode_open_ramp
import org.dsqrwym.localload.shared.resources.mode_open_step
import org.dsqrwym.localload.shared.resources.section_headers_body
import org.dsqrwym.localload.shared.resources.section_headers_only
import org.dsqrwym.localload.shared.resources.section_http_options
import org.dsqrwym.localload.shared.resources.section_presets
import org.dsqrwym.localload.shared.resources.section_target
import org.dsqrwym.localload.shared.resources.stop_duration
import org.dsqrwym.localload.shared.resources.stop_requests
import org.dsqrwym.localload.shared.resources.tooltip_auto_stop
import org.dsqrwym.localload.shared.resources.tooltip_compression
import org.dsqrwym.localload.shared.resources.tooltip_concurrency
import org.dsqrwym.localload.shared.resources.tooltip_connect_timeout_ms
import org.dsqrwym.localload.shared.resources.tooltip_duration_sec
import org.dsqrwym.localload.shared.resources.tooltip_follow_redirects
import org.dsqrwym.localload.shared.resources.tooltip_format_json
import org.dsqrwym.localload.shared.resources.tooltip_http_version
import org.dsqrwym.localload.shared.resources.tooltip_insecure_tls
import org.dsqrwym.localload.shared.resources.tooltip_io_threads
import org.dsqrwym.localload.shared.resources.tooltip_keep_alive
import org.dsqrwym.localload.shared.resources.tooltip_max_concurrency
import org.dsqrwym.localload.shared.resources.tooltip_max_error_rate_pct
import org.dsqrwym.localload.shared.resources.tooltip_max_streams_alpn
import org.dsqrwym.localload.shared.resources.tooltip_max_streams_h2
import org.dsqrwym.localload.shared.resources.tooltip_mode_closed
import org.dsqrwym.localload.shared.resources.tooltip_mode_constant
import org.dsqrwym.localload.shared.resources.tooltip_mode_ramp
import org.dsqrwym.localload.shared.resources.tooltip_mode_step
import org.dsqrwym.localload.shared.resources.tooltip_pipelining_auto
import org.dsqrwym.localload.shared.resources.tooltip_pipelining_h1
import org.dsqrwym.localload.shared.resources.tooltip_ramp_up_sec
import org.dsqrwym.localload.shared.resources.tooltip_request_timeout_ms
import org.dsqrwym.localload.shared.resources.tooltip_start
import org.dsqrwym.localload.shared.resources.tooltip_step_at_sec
import org.dsqrwym.localload.shared.resources.tooltip_step_rps
import org.dsqrwym.localload.shared.resources.tooltip_stop
import org.dsqrwym.localload.shared.resources.tooltip_target_rps
import org.dsqrwym.localload.shared.resources.tooltip_total_requests
import org.dsqrwym.localload.shared.resources.tooltip_update_preset
import org.dsqrwym.localload.shared.resources.tooltip_warmup
import org.dsqrwym.localload.storage.RequestPreset
import org.dsqrwym.localload.ui.components.FluentTooltip
import org.dsqrwym.localload.ui.components.InfoTipIcon
import org.dsqrwym.localload.ui.components.displayLabel
import org.dsqrwym.localload.ui.components.displayText
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.dsqrwym.localload.viewmodel.LoadModeOption
import org.dsqrwym.localload.viewmodel.LoadTestFormState
import org.dsqrwym.localload.viewmodel.StopConditionOption
import org.dsqrwym.localload.viewmodel.supportsRequestBody
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ConfigColumn(
    form: LoadTestFormState,
    capabilities: EngineCapabilities,
    isRunning: Boolean,
    presets: List<RequestPreset>,
    selectedPresetId: String?,
    callbacks: RunnerCallbacks,
) {
    var httpExpanded by remember { mutableStateOf(false) }
    var presetsExpanded by remember { mutableStateOf(false) }
    val selectedPresetIdx = presets.indexOfFirst { it.id == selectedPresetId }
        .takeIf { it >= 0 }
        ?: if (presets.isNotEmpty()) 0 else null
    val selectedPreset = selectedPresetIdx?.let { presets.getOrNull(it) }
    val showBodyEditor = form.method.supportsRequestBody()

    if (capabilities.limitations.isNotEmpty()) {
        InfoBar(
            title = { Text(stringResource(Res.string.limitation_title)) },
            message = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (lim in capabilities.limitations) {
                        Text(
                            text = "• ${lim.displayText()}",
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
                    text = stringResource(
                        if (showBodyEditor) Res.string.section_headers_body else Res.string.section_headers_only
                    ),
                    style = FluentTheme.typography.bodyStrong,
                )
                Text(
                    text = stringResource(Res.string.hint_header_count, form.headers.size),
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
                val expectsJson = remember(form.headers) { form.headers.expectsJsonBody() }
                val jsonValidation = remember(form.bodyText) { form.bodyText.validateJsonBody() }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.field_body),
                            style = FluentTheme.typography.body,
                        )
                        if (expectsJson && jsonValidation is JsonBodyValidation.Valid) {
                            Text(
                                text = "• ${stringResource(Res.string.hint_json_valid)}",
                                style = FluentTheme.typography.caption,
                                color = FluentTheme.colors.system.success,
                            )
                        }
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_format_json)) {
                        SubtleButton(
                            onClick = callbacks.onFormatBodyJson,
                            disabled = isRunning || jsonValidation !is JsonBodyValidation.Valid,
                        ) {
                            Icon(Icons.Regular.Braces, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(Res.string.action_format_json))
                        }
                    }
                }
                TextField(
                    value = form.bodyText,
                    onValueChange = callbacks.onBodyChange,
                    enabled = !isRunning,
                    singleLine = false,
                    maxLines = 6,
                    placeholder = { Text(stringResource(Res.string.field_body_placeholder)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (expectsJson && jsonValidation is JsonBodyValidation.Invalid) {
                    Text(
                        text = stringResource(Res.string.err_invalid_json, jsonValidation.detail),
                        style = FluentTheme.typography.caption,
                        color = FluentTheme.colors.system.critical,
                    )
                }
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
                            tooltip = stringResource(Res.string.tooltip_ramp_up_sec),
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
                                tooltip = stringResource(Res.string.tooltip_step_at_sec),
                                enabled = !isRunning,
                                modifier = Modifier.weight(1f),
                            )
                            ClampedNumberField(
                                value = step.rps,
                                onValueChange = { callbacks.onUpdateStep(step.id, step.atSec, it) },
                                onNormalize = callbacks.onNormalizeInputs,
                                label = stringResource(Res.string.field_step_rps),
                                tooltip = stringResource(Res.string.tooltip_step_rps),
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
                            tooltip = stringResource(Res.string.tooltip_duration_sec),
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
                            tooltip = stringResource(Res.string.tooltip_total_requests),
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
            val effectiveHttpVersion = if (capabilities.supportsHttpVersionSelection) {
                form.httpVersion
            } else {
                HttpVersion.HTTP_1_1
            }
            val isHttp2Selected = effectiveHttpVersion == HttpVersion.HTTP_2
            val trimmedUrl = form.url.trim()
            val isPlainHttpUrl = trimmedUrl.startsWith("http://", ignoreCase = true)
            val isHttpsUrl = trimmedUrl.startsWith("https://", ignoreCase = true)
            val usesHttp2OrAlpnPath = capabilities.supportsHttpVersionSelection && (
                isHttp2Selected || (effectiveHttpVersion == HttpVersion.AUTO && isHttpsUrl)
            )
            val effectiveKeepAlive = isHttp2Selected || !capabilities.supportsKeepAlive || form.keepAlive
            val effectiveFollowRedirects = !usesHttp2OrAlpnPath && form.followRedirects
            val isClosedLoopKeepAlive = form.modeOption == LoadModeOption.CLOSED_LOOP && effectiveKeepAlive
            val supportsIoThreads = capabilities.supportsExactConcurrency && capabilities.supportsPipelining

            ComboBox(
                items = HttpVersion.entries,
                selected = form.httpVersion.ordinal,
                disabled = isRunning || !capabilities.supportsHttpVersionSelection,
                header = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(Res.string.field_http_version))
                        InfoTipIcon(text = stringResource(Res.string.tooltip_http_version))
                    }
                },
                onSelectionChange = { _, version -> callbacks.onHttpVersionChange(version) },
                modifier = Modifier.fillMaxWidth(),
            ) { _, version ->
                Text(version.displayLabel(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!capabilities.supportsHttpVersionSelection) {
                UnsupportedHint()
            }

            if (!isHttp2Selected) {
                CapabilitySwitcher(
                    checked = form.keepAlive,
                    text = stringResource(Res.string.field_keep_alive),
                    tooltip = stringResource(Res.string.tooltip_keep_alive),
                    supported = capabilities.supportsKeepAlive,
                    enabled = !isRunning,
                    onChange = callbacks.onKeepAliveChange,
                )
            }
            CapabilitySwitcher(
                checked = form.compression,
                text = stringResource(Res.string.field_compression),
                tooltip = stringResource(Res.string.tooltip_compression),
                supported = capabilities.supportsCompressionControl,
                enabled = !isRunning,
                onChange = callbacks.onCompressionChange,
            )
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Switcher(
                        checked = effectiveFollowRedirects,
                        onCheckStateChange = callbacks.onFollowRedirectsChange,
                        text = stringResource(Res.string.field_follow_redirects),
                        enabled = !isRunning && !usesHttp2OrAlpnPath,
                    )
                    InfoTipIcon(text = stringResource(Res.string.tooltip_follow_redirects))
                }
                if (usesHttp2OrAlpnPath) {
                    Text(
                        text = stringResource(Res.string.hint_h2_redirects_unsupported),
                        style = FluentTheme.typography.caption,
                        color = FluentTheme.colors.text.text.tertiary,
                    )
                }
            }
            if (!(isPlainHttpUrl && !effectiveFollowRedirects)) {
                CapabilitySwitcher(
                    checked = form.allowInsecureTls,
                    text = stringResource(Res.string.field_insecure_tls),
                    tooltip = stringResource(Res.string.tooltip_insecure_tls),
                    supported = capabilities.supportsInsecureTls,
                    enabled = !isRunning,
                    onChange = callbacks.onAllowInsecureTlsChange,
                )
            }

            val pipeliningCopy = when {
                isHttp2Selected ->
                    Res.string.field_max_streams_h2 to Res.string.tooltip_max_streams_h2
                effectiveHttpVersion == HttpVersion.AUTO && isHttpsUrl && isClosedLoopKeepAlive ->
                    Res.string.field_pipelining_auto to Res.string.tooltip_pipelining_auto
                effectiveHttpVersion == HttpVersion.AUTO && isHttpsUrl ->
                    Res.string.field_max_streams_alpn to Res.string.tooltip_max_streams_alpn
                isClosedLoopKeepAlive ->
                    Res.string.field_pipelining_h1 to Res.string.tooltip_pipelining_h1
                else -> null
            }
            if (pipeliningCopy != null) {
                ClampedNumberField(
                    value = form.pipeliningText,
                    onValueChange = callbacks.onPipeliningChange,
                    onNormalize = callbacks.onNormalizeInputs,
                    label = stringResource(pipeliningCopy.first),
                    tooltip = stringResource(pipeliningCopy.second),
                    enabled = !isRunning && capabilities.supportsPipelining,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!capabilities.supportsPipelining) {
                    UnsupportedHint()
                }
                FieldErrorLine(form.fieldErrors["http.pipeliningFactor"])
            }

            if (supportsIoThreads) {
                ClampedNumberField(
                    value = form.ioThreadsText,
                    onValueChange = callbacks.onIoThreadsChange,
                    onNormalize = callbacks.onNormalizeInputs,
                    label = stringResource(Res.string.field_io_threads),
                    tooltip = stringResource(Res.string.tooltip_io_threads),
                    enabled = !isRunning,
                    modifier = Modifier.fillMaxWidth(),
                )
                FieldErrorLine(form.fieldErrors["http.ioThreads"])
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    ClampedNumberField(
                        value = form.connectTimeoutMsText,
                        onValueChange = callbacks.onConnectTimeoutChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_connect_timeout_ms),
                        tooltip = stringResource(Res.string.tooltip_connect_timeout_ms),
                        enabled = !isRunning && capabilities.supportsConnectTimeout,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!capabilities.supportsConnectTimeout) {
                        UnsupportedHint()
                    }
                    FieldErrorLine(form.fieldErrors["http.connectTimeoutMs"])
                }
                Column(Modifier.weight(1f)) {
                    ClampedNumberField(
                        value = form.requestTimeoutMsText,
                        onValueChange = callbacks.onRequestTimeoutChange,
                        onNormalize = callbacks.onNormalizeInputs,
                        label = stringResource(Res.string.field_request_timeout_ms),
                        tooltip = stringResource(Res.string.tooltip_request_timeout_ms),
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
                    tooltip = stringResource(Res.string.tooltip_max_error_rate_pct),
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
                    enabled = !isRunning,
                    singleLine = true,
                    header = { Text(stringResource(Res.string.field_preset_name)) },
                    placeholder = { Text(stringResource(Res.string.field_preset_name_placeholder)) },
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = callbacks.onSavePreset,
                    disabled = isRunning || (form.presetNameText.isBlank() && form.label.isBlank() && form.url.isBlank()),
                ) {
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
                    selected = selectedPresetIdx,
                    header = { Text(stringResource(Res.string.field_select_preset)) },
                    onSelectionChange = { _, preset -> callbacks.onSelectPreset(preset.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) { _, preset ->
                    Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { selectedPreset?.let { callbacks.onApplyPreset(it.id) } },
                        disabled = isRunning || selectedPreset == null,
                    ) {
                        Text(stringResource(Res.string.action_apply))
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_update_preset)) {
                        Button(
                            onClick = { selectedPreset?.let { callbacks.onUpdatePreset(it.id) } },
                            disabled = isRunning || selectedPreset == null,
                        ) {
                            Text(stringResource(Res.string.action_update_preset))
                        }
                    }
                    SubtleButton(
                        onClick = { selectedPreset?.let { callbacks.onDeletePreset(it.id) } },
                        disabled = selectedPreset == null,
                    ) {
                        Text(stringResource(Res.string.action_delete))
                    }
                }
            }
        }
    }
}

@Suppress("unused")
@Preview
@Composable
private fun RunnerConfigCardsPreview() {
    LocalLoadPreviewSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConfigColumn(
                form = PreviewFixtures.sampleForm,
                capabilities = PreviewFixtures.sampleCapabilities,
                isRunning = false,
                presets = PreviewFixtures.samplePresets,
                selectedPresetId = PreviewFixtures.samplePresets.first().id,
                callbacks = PreviewFixtures.sampleCallbacks,
            )
        }
    }
}
