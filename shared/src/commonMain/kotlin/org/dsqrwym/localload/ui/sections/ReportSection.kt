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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import org.dsqrwym.localload.ui.theme.LocalMonospaceFontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.AccentButton
import io.github.composefluent.component.Button
import io.github.composefluent.component.Icon
import io.github.composefluent.component.Text
import io.github.composefluent.component.scrollbar
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.ArrowDownload
import io.github.composefluent.icons.regular.BranchCompare
import io.github.composefluent.icons.regular.Copy
import io.github.composefluent.icons.regular.Flag
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.engine.metrics.DistributionStats
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportExporter
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_compare
import org.dsqrwym.localload.shared.resources.action_copy_summary
import org.dsqrwym.localload.shared.resources.action_export_csv
import org.dsqrwym.localload.shared.resources.action_export_hgrm
import org.dsqrwym.localload.shared.resources.action_export_json
import org.dsqrwym.localload.shared.resources.action_set_baseline
import org.dsqrwym.localload.shared.resources.chart_percentile_curve
import org.dsqrwym.localload.shared.resources.col_avg
import org.dsqrwym.localload.shared.resources.col_body_sec
import org.dsqrwym.localload.shared.resources.col_count
import org.dsqrwym.localload.shared.resources.col_max
import org.dsqrwym.localload.shared.resources.col_min
import org.dsqrwym.localload.shared.resources.col_req_sec
import org.dsqrwym.localload.shared.resources.col_stat
import org.dsqrwym.localload.shared.resources.col_stdev
import org.dsqrwym.localload.shared.resources.col_wire_sec
import org.dsqrwym.localload.shared.resources.empty_report_desc
import org.dsqrwym.localload.shared.resources.empty_report_title
import org.dsqrwym.localload.shared.resources.hint_baseline_badge
import org.dsqrwym.localload.shared.resources.hint_co_corrected
import org.dsqrwym.localload.shared.resources.hint_no_errors
import org.dsqrwym.localload.shared.resources.hint_no_status_codes
import org.dsqrwym.localload.shared.resources.hint_wire_unsupported
import org.dsqrwym.localload.shared.resources.kpi_avg_rps
import org.dsqrwym.localload.shared.resources.kpi_body_read
import org.dsqrwym.localload.shared.resources.kpi_duration
import org.dsqrwym.localload.shared.resources.kpi_error_rate
import org.dsqrwym.localload.shared.resources.kpi_total_requests
import org.dsqrwym.localload.shared.resources.kpi_wire_read
import org.dsqrwym.localload.shared.resources.section_errors
import org.dsqrwym.localload.shared.resources.section_latency_percentiles
import org.dsqrwym.localload.shared.resources.section_raw_summary
import org.dsqrwym.localload.shared.resources.section_status_codes
import org.dsqrwym.localload.shared.resources.section_throughput_distribution
import org.dsqrwym.localload.shared.resources.tooltip_body_bytes
import org.dsqrwym.localload.shared.resources.tooltip_compare
import org.dsqrwym.localload.shared.resources.tooltip_copy_summary
import org.dsqrwym.localload.shared.resources.tooltip_export_csv
import org.dsqrwym.localload.shared.resources.tooltip_export_hgrm
import org.dsqrwym.localload.shared.resources.tooltip_export_json
import org.dsqrwym.localload.shared.resources.tooltip_set_baseline
import org.dsqrwym.localload.shared.resources.tooltip_wire_bytes
import org.dsqrwym.localload.ui.components.FluentDivider
import org.dsqrwym.localload.ui.components.FluentTooltip
import org.dsqrwym.localload.ui.components.InsetVerticalScrollbar
import org.dsqrwym.localload.ui.components.PercentileCurveCard
import org.dsqrwym.localload.ui.components.displayLabel
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.dsqrwym.localload.ui.theme.ChartColors
import org.dsqrwym.localload.viewmodel.ExportFormat
import org.jetbrains.compose.resources.stringResource

@Composable
fun ReportSection(
    report: LoadTestReport?,
    configSummary: String?,
    isBaseline: Boolean,
    onSetBaseline: (String) -> Unit,
    onCompare: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onExport: (LoadTestReport, ExportFormat) -> Unit,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
) {
    if (report == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 32.dp, end = 32.dp, top = topInset + 32.dp, bottom = bottomInset + 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.empty_report_title), style = FluentTheme.typography.subtitle)
                Text(
                    stringResource(Res.string.empty_report_desc),
                    style = FluentTheme.typography.body,
                    color = FluentTheme.colors.text.text.secondary,
                )
            }
        }
        return
    }

    val percentileSeries = remember(report.id, report.histogramV2Base64) {
        runCatching { ReportExporter.extractPercentileSeries(report) }.getOrDefault(emptyList())
    }
    val rawSummary = remember(report.id, report.histogramV2Base64) {
        HumanFormatter.toAutocannonText(report)
    }

    val pageScroll = rememberScrollState()
    val actionsScroll = rememberScrollState()
    val latencyScroll = rememberScrollState()
    val throughputScroll = rememberScrollState()
    val rawScroll = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(start = 20.dp, end = 20.dp, top = topInset + 14.dp, bottom = bottomInset + 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        // Header card & actions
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
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "${report.method.name} ${report.url}",
                            style = FluentTheme.typography.subtitle,
                        )
                        val versionText = report.httpVersionUsed.displayLabel()
                        val meta = buildString {
                            append(report.engineName)
                            append(" • ")
                            append(versionText)
                            append(" • ")
                            append(HumanFormatter.formatTimestamp(report.startedAtEpochMs))
                            if (!configSummary.isNullOrBlank()) {
                                append(" • ")
                                append(configSummary)
                            }
                            if (!report.label.isNullOrBlank()) {
                                append(" • ")
                                append(report.label)
                            }
                        }
                        Text(
                            text = meta,
                            style = FluentTheme.typography.caption,
                            color = FluentTheme.colors.text.text.secondary,
                        )
                    }
                    if (isBaseline) {
                        Text(
                            text = stringResource(Res.string.hint_baseline_badge),
                            style = FluentTheme.typography.bodyStrong,
                            color = FluentTheme.colors.text.accent.primary,
                        )
                    }
                }
                if (report.coCorrected) {
                    Text(
                        text = stringResource(Res.string.hint_co_corrected),
                        style = FluentTheme.typography.caption,
                        color = FluentTheme.colors.system.success,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollbar(actionsScroll, Orientation.Horizontal)
                        .horizontalScroll(actionsScroll)
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FluentTooltip(text = stringResource(Res.string.tooltip_set_baseline)) {
                        AccentButton(onClick = { onSetBaseline(report.id) }) {
                            Icon(Icons.Regular.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.action_set_baseline))
                        }
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_compare)) {
                        Button(onClick = { onCompare(report.id) }) {
                            Icon(Icons.Regular.BranchCompare, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.action_compare))
                        }
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_copy_summary)) {
                        Button(onClick = { onCopyText(rawSummary) }) {
                            Icon(Icons.Regular.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.action_copy_summary))
                        }
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_export_hgrm)) {
                        Button(onClick = { onExport(report, ExportFormat.HGRM) }) {
                            Icon(Icons.Regular.ArrowDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.action_export_hgrm))
                        }
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_export_csv)) {
                        Button(onClick = { onExport(report, ExportFormat.CSV) }) {
                            Text(stringResource(Res.string.action_export_csv))
                        }
                    }
                    FluentTooltip(text = stringResource(Res.string.tooltip_export_json)) {
                        Button(onClick = { onExport(report, ExportFormat.JSON) }) {
                            Text(stringResource(Res.string.action_export_json))
                        }
                    }
                }
            }
        }

        // Summary KPI grid (2 rows of 3 tiles so 920dp windows never crush values)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiTile(
                    label = stringResource(Res.string.kpi_avg_rps),
                    value = HumanFormatter.formatRps(report.rps.avg),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_total_requests),
                    value = HumanFormatter.formatCount(report.totalRequests),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_duration),
                    value = HumanFormatter.formatDurationMs(report.elapsedMs),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                KpiTile(
                    label = stringResource(Res.string.kpi_wire_read),
                    value = HumanFormatter.formatBytes(report.totalWireBytesRead?.toDouble()),
                    subtitle = if (report.totalWireBytesRead == null) stringResource(Res.string.hint_wire_unsupported) else null,
                    tooltip = stringResource(Res.string.tooltip_wire_bytes),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_body_read),
                    value = HumanFormatter.formatBytes(report.totalBodyBytesRead.toDouble()),
                    tooltip = stringResource(Res.string.tooltip_body_bytes),
                    modifier = Modifier.weight(1f),
                )
                KpiTile(
                    label = stringResource(Res.string.kpi_error_rate),
                    value = HumanFormatter.formatPercent(report.errorRate),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Latency Percentile Table (horizontally scrollable with min width & Fluent scrollbar)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(Res.string.section_latency_percentiles), style = FluentTheme.typography.bodyStrong)
                val l = report.latency
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollbar(latencyScroll, Orientation.Horizontal)
                        .horizontalScroll(latencyScroll)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.widthIn(min = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SimpleTableRow(
                            cells = listOf(
                                stringResource(Res.string.col_min),
                                "P50", "P75", "P90", "P95", "P99", "P99.9",
                                stringResource(Res.string.col_max),
                                stringResource(Res.string.col_avg),
                                stringResource(Res.string.col_stdev),
                            ),
                            isHeader = true,
                            minCellWidth = 76.dp,
                        )
                        FluentDivider()
                        SimpleTableRow(
                            cells = listOf(
                                HumanFormatter.formatLatencyNs(l.minNs.toDouble()),
                                HumanFormatter.formatLatencyNs(l.p50Ns.toDouble()),
                                HumanFormatter.formatLatencyNs(l.p75Ns.toDouble()),
                                HumanFormatter.formatLatencyNs(l.p90Ns.toDouble()),
                                HumanFormatter.formatLatencyNs(l.p95Ns.toDouble()),
                                HumanFormatter.formatLatencyNs(l.p99Ns.toDouble()),
                                HumanFormatter.formatLatencyNs(l.p999Ns.toDouble()),
                                HumanFormatter.formatLatencyNs(l.maxNs.toDouble()),
                                HumanFormatter.formatLatencyNs(l.avgNs),
                                HumanFormatter.formatLatencyNs(l.stdevNs),
                            ),
                            minCellWidth = 76.dp,
                        )
                    }
                }
            }
        }

        // Throughput Distribution Table (horizontally scrollable with min width)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(Res.string.section_throughput_distribution), style = FluentTheme.typography.bodyStrong)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollbar(throughputScroll, Orientation.Horizontal)
                        .horizontalScroll(throughputScroll)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.widthIn(min = 720.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SimpleTableRow(
                            cells = listOf(
                                stringResource(Res.string.col_stat),
                                "1%", "2.5%", "50%", "97.5%",
                                stringResource(Res.string.col_avg),
                                stringResource(Res.string.col_stdev),
                                stringResource(Res.string.col_min),
                                stringResource(Res.string.col_max),
                            ),
                            isHeader = true,
                            minCellWidth = 80.dp,
                        )
                        FluentDivider()
                        DistributionRow(stringResource(Res.string.col_req_sec), report.rps) { HumanFormatter.formatRps(it) }
                        report.wireBytesPerSec?.let { wire ->
                            DistributionRow(stringResource(Res.string.col_wire_sec), wire) { HumanFormatter.formatBytesPerSec(it) }
                        }
                        DistributionRow(stringResource(Res.string.col_body_sec), report.bodyBytesPerSec) { HumanFormatter.formatBytesPerSec(it) }
                    }
                }
            }
        }

        // Percentile Curve Chart
        PercentileCurveCard(
            title = stringResource(Res.string.chart_percentile_curve),
            seriesList = listOf((report.label ?: report.method.name) to percentileSeries),
            colors = listOf(ChartColors.Rps),
        )

        // Status Codes & Errors side-by-side
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(Res.string.section_status_codes), style = FluentTheme.typography.bodyStrong)
                    FluentDivider()
                    if (report.statusCounts.isEmpty()) {
                        Text(
                            stringResource(Res.string.hint_no_status_codes),
                            style = FluentTheme.typography.caption,
                            color = FluentTheme.colors.text.text.secondary,
                        )
                    } else {
                        for ([code, count] in report.statusCounts.entries.sortedBy { it.key }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(code.toString(), style = FluentTheme.typography.bodyStrong)
                                Text(HumanFormatter.formatCount(count), style = FluentTheme.typography.body)
                            }
                        }
                    }
                }
            }
            Card(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(Res.string.section_errors), style = FluentTheme.typography.bodyStrong)
                    FluentDivider()
                    if (report.errorCounts.isEmpty()) {
                        Text(
                            stringResource(Res.string.hint_no_errors),
                            style = FluentTheme.typography.caption,
                            color = FluentTheme.colors.text.text.secondary,
                        )
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(Res.string.col_stat), style = FluentTheme.typography.caption)
                            Text(stringResource(Res.string.col_count), style = FluentTheme.typography.caption)
                        }
                        for ([kind, count] in report.errorCounts.entries.sortedBy { it.key.name }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(kind.name, style = FluentTheme.typography.bodyStrong, color = FluentTheme.colors.system.critical)
                                Text(HumanFormatter.formatCount(count), style = FluentTheme.typography.body)
                            }
                        }
                    }
                }
            }
        }

        // Unicode Autocannon-style Text Summary (expanded directly for immediate readability)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.section_raw_summary), style = FluentTheme.typography.bodyStrong)
                    FluentTooltip(text = stringResource(Res.string.tooltip_copy_summary)) {
                        Button(onClick = { onCopyText(rawSummary) }) {
                            Icon(Icons.Regular.Copy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(Res.string.action_copy_summary))
                        }
                    }
                }
                FluentDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .scrollbar(rawScroll, Orientation.Horizontal)
                        .horizontalScroll(rawScroll)
                        .padding(bottom = 10.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = rawSummary,
                            fontFamily = LocalMonospaceFontFamily.current,
                            style = FluentTheme.typography.caption,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        }
        InsetVerticalScrollbar(state = pageScroll, topInset = topInset, bottomInset = bottomInset)
    }
}

@Composable
private fun DistributionRow(
    label: String,
    stats: DistributionStats,
    formatter: (Double) -> String,
) {
    SimpleTableRow(
        cells = listOf(
            label,
            formatter(stats.p01.toDouble()),
            formatter(stats.p02p5.toDouble()),
            formatter(stats.p50.toDouble()),
            formatter(stats.p97p5.toDouble()),
            formatter(stats.avg),
            formatter(stats.stdev),
            formatter(stats.min.toDouble()),
            formatter(stats.max.toDouble()),
        ),
        minCellWidth = 80.dp,
    )
}

@Composable
internal fun SimpleTableRow(
    cells: List<String>,
    isHeader: Boolean = false,
    minCellWidth: Dp = 76.dp,
) {
    Row {
        for (cell in cells) {
            Text(
                text = cell,
                style = if (isHeader) FluentTheme.typography.caption else FluentTheme.typography.body,
                color = if (isHeader) FluentTheme.colors.text.text.secondary else FluentTheme.colors.text.text.primary,
                softWrap = false,
                maxLines = 1,
                modifier = Modifier.widthIn(min = minCellWidth).padding(end = 8.dp),
            )
        }
    }
}

@Suppress("unused")
@Preview
@Composable
private fun ReportSectionPreview() {
    LocalLoadPreviewSurface {
        ReportSection(
            report = PreviewFixtures.sampleCurrentReport,
            configSummary = "Closed c=32 • 10s",
            isBaseline = false,
            onSetBaseline = {},
            onCompare = {},
            onCopyText = {},
            onExport = { _, _ -> },
        )
    }
}
