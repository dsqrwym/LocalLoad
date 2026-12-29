package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.ComboBox
import io.github.composefluent.component.Text
import io.github.composefluent.component.scrollbar
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.engine.metrics.MetricDelta
import org.dsqrwym.localload.engine.metrics.ReportDiff
import org.dsqrwym.localload.engine.metrics.ReportExporter
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.chart_compare_latency
import org.dsqrwym.localload.shared.resources.col_baseline
import org.dsqrwym.localload.shared.resources.col_current
import org.dsqrwym.localload.shared.resources.col_delta
import org.dsqrwym.localload.shared.resources.col_metric
import org.dsqrwym.localload.shared.resources.empty_compare_desc
import org.dsqrwym.localload.shared.resources.empty_compare_title
import org.dsqrwym.localload.shared.resources.field_baseline
import org.dsqrwym.localload.shared.resources.field_current
import org.dsqrwym.localload.shared.resources.kpi_avg_rps
import org.dsqrwym.localload.shared.resources.kpi_body_bandwidth
import org.dsqrwym.localload.shared.resources.kpi_error_rate
import org.dsqrwym.localload.shared.resources.kpi_latency_avg
import org.dsqrwym.localload.shared.resources.kpi_latency_p50
import org.dsqrwym.localload.shared.resources.kpi_latency_p95
import org.dsqrwym.localload.shared.resources.kpi_latency_p99
import org.dsqrwym.localload.shared.resources.kpi_wire_bandwidth
import org.dsqrwym.localload.storage.HistoryEntry
import org.dsqrwym.localload.ui.components.FluentDivider
import org.dsqrwym.localload.ui.components.InsetVerticalScrollbar
import org.dsqrwym.localload.ui.components.PercentileCurveCard
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.dsqrwym.localload.ui.theme.ChartColors
import org.jetbrains.compose.resources.stringResource

@Composable
fun CompareSection(
    history: List<HistoryEntry>,
    baselineId: String?,
    currentId: String?,
    diff: ReportDiff?,
    onSelectBaseline: (String) -> Unit,
    onSelectCurrent: (String) -> Unit,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
) {
    val pageScroll = rememberScrollState()
    val diffScroll = rememberScrollState()
    val labels = history.map { entry ->
        val r = entry.report
        val descriptor = buildList {
            r.label?.takeIf { it.isNotBlank() }?.let(::add)
            entry.configSummary?.takeIf { it.isNotBlank() }?.let(::add)
        }.joinToString(" • ").ifEmpty { r.method.name }
        "$descriptor • ${HumanFormatter.formatRps(r.rps.avg)} RPS • ${HumanFormatter.formatTimestamp(entry.savedAtEpochMs)}"
    }
    val baseIdx = history.indexOfFirst { it.report.id == baselineId }.takeIf { it >= 0 }
    val currIdx = history.indexOfFirst { it.report.id == currentId }.takeIf { it >= 0 }

    val baseReport = baseIdx?.let { history[it].report }
    val currReport = currIdx?.let { history[it].report }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(start = 20.dp, end = 20.dp, top = topInset + 14.dp, bottom = bottomInset + 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ComboBox(
                    items = labels,
                    selected = baseIdx,
                    disabled = history.isEmpty(),
                    header = { Text(stringResource(Res.string.field_baseline)) },
                    onSelectionChange = { idx, _ -> onSelectBaseline(history[idx].report.id) },
                    modifier = Modifier.weight(1f),
                ) { _, item ->
                    Text(item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ComboBox(
                    items = labels,
                    selected = currIdx,
                    disabled = history.isEmpty(),
                    header = { Text(stringResource(Res.string.field_current)) },
                    onSelectionChange = { idx, _ -> onSelectCurrent(history[idx].report.id) },
                    modifier = Modifier.weight(1f),
                ) { _, item ->
                    Text(item, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (diff == null || baseReport == null || currReport == null) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.empty_compare_title), style = FluentTheme.typography.subtitle)
                    Text(
                        stringResource(Res.string.empty_compare_desc),
                        style = FluentTheme.typography.body,
                        color = FluentTheme.colors.text.text.secondary,
                    )
                }
            }
            return@Column
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .scrollbar(diffScroll, Orientation.Horizontal)
                    .horizontalScroll(diffScroll)
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.widthIn(min = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(stringResource(Res.string.col_metric), style = FluentTheme.typography.caption, color = FluentTheme.colors.text.text.secondary, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 170.dp).padding(end = 8.dp))
                        Text(stringResource(Res.string.col_baseline), style = FluentTheme.typography.caption, color = FluentTheme.colors.text.text.secondary, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 130.dp).padding(end = 8.dp))
                        Text(stringResource(Res.string.col_current), style = FluentTheme.typography.caption, color = FluentTheme.colors.text.text.secondary, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 130.dp).padding(end = 8.dp))
                        Text(stringResource(Res.string.col_delta), style = FluentTheme.typography.caption, color = FluentTheme.colors.text.text.secondary, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 120.dp))
                    }
                    FluentDivider()
                    DiffRow(
                        label = stringResource(Res.string.kpi_avg_rps),
                        delta = diff.avgRps,
                        higherIsBetter = true,
                        formatter = { HumanFormatter.formatRps(it) },
                    )
                    DiffRow(
                        label = stringResource(Res.string.kpi_latency_avg),
                        delta = diff.avgLatencyNs,
                        higherIsBetter = false,
                        formatter = { HumanFormatter.formatLatencyNs(it) },
                    )
                    DiffRow(
                        label = stringResource(Res.string.kpi_latency_p50),
                        delta = diff.p50LatencyNs,
                        higherIsBetter = false,
                        formatter = { HumanFormatter.formatLatencyNs(it) },
                    )
                    DiffRow(
                        label = stringResource(Res.string.kpi_latency_p95),
                        delta = diff.p95LatencyNs,
                        higherIsBetter = false,
                        formatter = { HumanFormatter.formatLatencyNs(it) },
                    )
                    DiffRow(
                        label = stringResource(Res.string.kpi_latency_p99),
                        delta = diff.p99LatencyNs,
                        higherIsBetter = false,
                        formatter = { HumanFormatter.formatLatencyNs(it) },
                    )
                    DiffRow(
                        label = stringResource(Res.string.kpi_error_rate),
                        delta = diff.errorRate,
                        higherIsBetter = false,
                        formatter = { HumanFormatter.formatPercent(it) },
                    )
                    diff.avgWireBytesPerSec?.let { wireDelta ->
                        DiffRow(
                            label = stringResource(Res.string.kpi_wire_bandwidth),
                            delta = wireDelta,
                            higherIsBetter = true,
                            formatter = { HumanFormatter.formatBytesPerSec(it) },
                        )
                    }
                    DiffRow(
                        label = stringResource(Res.string.kpi_body_bandwidth),
                        delta = diff.avgBodyBytesPerSec,
                        higherIsBetter = true,
                        formatter = { HumanFormatter.formatBytesPerSec(it) },
                    )
                }
            }
        }

        val baseSeries = remember(baseReport.id, baseReport.histogramV2Base64) {
            runCatching { ReportExporter.extractPercentileSeries(baseReport) }.getOrDefault(emptyList())
        }
        val currSeries = remember(currReport.id, currReport.histogramV2Base64) {
            runCatching { ReportExporter.extractPercentileSeries(currReport) }.getOrDefault(emptyList())
        }

        PercentileCurveCard(
            title = stringResource(Res.string.chart_compare_latency),
            seriesList = listOf(
                (baseReport.label ?: stringResource(Res.string.col_baseline)) to baseSeries,
                (currReport.label ?: stringResource(Res.string.col_current)) to currSeries,
            ),
            colors = listOf(ChartColors.Baseline, ChartColors.Current),
        )
        }
        InsetVerticalScrollbar(state = pageScroll, topInset = topInset, bottomInset = bottomInset)
    }
}

@Composable
private fun DiffRow(
    label: String,
    delta: MetricDelta,
    higherIsBetter: Boolean,
    formatter: (Double) -> String,
) {
    val pct = delta.percentDiff
    val improved = if (higherIsBetter) delta.absoluteDiff > 0.0 else delta.absoluteDiff < 0.0
    val regressed = if (higherIsBetter) delta.absoluteDiff < 0.0 else delta.absoluteDiff > 0.0
    val deltaColor = when {
        improved -> FluentTheme.colors.system.success
        regressed -> FluentTheme.colors.system.critical
        else -> FluentTheme.colors.text.text.secondary
    }

    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = FluentTheme.typography.bodyStrong, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 170.dp).padding(end = 8.dp))
        Text(formatter(delta.baseline), style = FluentTheme.typography.body, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 130.dp).padding(end = 8.dp))
        Text(formatter(delta.current), style = FluentTheme.typography.body, softWrap = false, maxLines = 1, modifier = Modifier.widthIn(min = 130.dp).padding(end = 8.dp))
        Text(
            text = if (pct != null) HumanFormatter.formatDeltaPercent(pct) else formatter(delta.absoluteDiff),
            style = FluentTheme.typography.bodyStrong,
            color = deltaColor,
            softWrap = false,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 120.dp),
        )
    }
}

@Suppress("unused")
@Preview
@Composable
private fun CompareSectionPreview() {
    LocalLoadPreviewSurface {
        CompareSection(
            history = PreviewFixtures.sampleHistory,
            baselineId = PreviewFixtures.sampleBaselineReport.id,
            currentId = PreviewFixtures.sampleCurrentReport.id,
            diff = PreviewFixtures.sampleDiff,
            onSelectBaseline = {},
            onSelectCurrent = {},
        )
    }
}
