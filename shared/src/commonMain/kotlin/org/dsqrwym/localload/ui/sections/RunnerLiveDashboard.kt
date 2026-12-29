package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.dsqrwym.localload.ui.theme.LocalMonospaceFontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.Button
import io.github.composefluent.component.Icon
import io.github.composefluent.component.InfoBar
import io.github.composefluent.component.InfoBarSeverity
import io.github.composefluent.component.ProgressBar
import io.github.composefluent.component.Text
import io.github.composefluent.component.scrollbar
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.Copy
import io.github.composefluent.icons.regular.Open
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_copy_summary
import org.dsqrwym.localload.shared.resources.action_view_full_report
import org.dsqrwym.localload.shared.resources.chart_live_latency
import org.dsqrwym.localload.shared.resources.chart_live_rps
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
import org.dsqrwym.localload.shared.resources.section_last_result
import org.dsqrwym.localload.shared.resources.section_live_metrics
import org.dsqrwym.localload.shared.resources.tooltip_body_bytes
import org.dsqrwym.localload.shared.resources.tooltip_copy_summary
import org.dsqrwym.localload.shared.resources.tooltip_wire_bytes
import org.dsqrwym.localload.ui.components.FluentDivider
import org.dsqrwym.localload.ui.components.FluentTooltip
import org.dsqrwym.localload.ui.components.LiveLatencyChartCard
import org.dsqrwym.localload.ui.components.LiveRpsChartCard
import org.dsqrwym.localload.ui.components.displayLabel
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.dsqrwym.localload.viewmodel.LiveChartPoint
import org.dsqrwym.localload.viewmodel.LoadTestFormState
import org.dsqrwym.localload.viewmodel.LoadTestViewModel
import org.dsqrwym.localload.viewmodel.StopConditionOption
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LiveColumn(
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
                    text = sessionState.displayLabel(),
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
                            val targetMs = (form.durationSecText.toLongOrNull() ?: LoadTestViewModel.DEFAULT_DURATION_SEC)
                                .coerceAtLeast(1L) * MS_PER_SECOND_FLOAT
                            (liveMetrics.elapsedMs.toFloat() / targetMs).coerceIn(0f, 1f)
                        }
                        StopConditionOption.TOTAL_REQUESTS -> {
                            val targetCount = (form.totalRequestsText.toLongOrNull() ?: LoadTestViewModel.DEFAULT_TOTAL_REQUESTS)
                                .coerceAtLeast(1L).toFloat()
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
                    title = { Text(sessionState.displayLabel()) },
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
            HumanFormatter.toAutocannonText(activeReport)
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
                            fontFamily = LocalMonospaceFontFamily.current,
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

@Suppress("unused")
@Preview
@Composable
private fun RunnerLiveDashboardPreview() {
    LocalLoadPreviewSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiveColumn(
                form = PreviewFixtures.sampleForm,
                capabilities = PreviewFixtures.sampleCapabilities,
                sessionState = SessionState.Completed(PreviewFixtures.sampleCurrentReport),
                isRunning = false,
                liveMetrics = PreviewFixtures.sampleLiveMetrics,
                chartPoints = PreviewFixtures.sampleChartPoints,
                activeReport = PreviewFixtures.sampleCurrentReport,
                activeConfigSummary = "Closed c=32 • 10s",
                onCopySummary = {},
                onViewFullReport = {},
            )
        }
    }
}
