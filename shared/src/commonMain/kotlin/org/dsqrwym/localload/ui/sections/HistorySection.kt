package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.AccentButton
import io.github.composefluent.component.Button
import io.github.composefluent.component.Icon
import io.github.composefluent.component.SubtleButton
import io.github.composefluent.component.Text
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.ArrowDownload
import io.github.composefluent.icons.regular.ArrowImport
import io.github.composefluent.icons.regular.BranchCompare
import io.github.composefluent.icons.regular.Delete
import io.github.composefluent.icons.regular.Flag
import io.github.composefluent.icons.regular.Open
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_compare
import org.dsqrwym.localload.shared.resources.action_delete
import org.dsqrwym.localload.shared.resources.action_export_json
import org.dsqrwym.localload.shared.resources.action_import_json
import org.dsqrwym.localload.shared.resources.action_open
import org.dsqrwym.localload.shared.resources.action_set_baseline
import org.dsqrwym.localload.shared.resources.empty_history_desc
import org.dsqrwym.localload.shared.resources.empty_history_title
import org.dsqrwym.localload.shared.resources.hint_baseline_badge
import org.dsqrwym.localload.storage.HistoryEntry
import org.dsqrwym.localload.ui.components.InsetVerticalScrollbar
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.jetbrains.compose.resources.stringResource

@Composable
fun HistorySection(
    history: List<HistoryEntry>,
    baselineId: String?,
    onOpenReport: (String) -> Unit,
    onSetBaseline: (String) -> Unit,
    onCompareWith: (String) -> Unit,
    onDelete: (String) -> Unit,
    onExportAllJson: () -> Unit,
    onImportJson: () -> Unit,
    topInset: Dp = 0.dp,
    bottomInset: Dp = 0.dp,
) {
    if (history.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 20.dp, top = topInset + 14.dp, bottom = bottomInset + 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HistoryActionsRow(
                exportDisabled = true,
                onImportJson = onImportJson,
                onExportAllJson = onExportAllJson,
            )
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.empty_history_title), style = FluentTheme.typography.subtitle)
                    Text(
                        stringResource(Res.string.empty_history_desc),
                        style = FluentTheme.typography.body,
                        color = FluentTheme.colors.text.text.secondary,
                    )
                }
            }
        }
    } else {
        val listState = rememberLazyListState()
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = topInset + 14.dp, bottom = bottomInset + 14.dp),
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            item(key = "actions") {
                Box(modifier = Modifier.padding(bottom = 4.dp)) {
                    HistoryActionsRow(
                        exportDisabled = false,
                        onImportJson = onImportJson,
                        onExportAllJson = onExportAllJson,
                    )
                }
            }
            items(history, key = { it.report.id }) { entry ->
                val r = entry.report
                val isBaseline = r.id == baselineId
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${r.method.name} ${r.url}",
                                    style = FluentTheme.typography.bodyStrong,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (isBaseline) {
                                    Text(
                                        text = stringResource(Res.string.hint_baseline_badge),
                                        style = FluentTheme.typography.caption,
                                        color = FluentTheme.colors.text.accent.primary,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Text(
                                text = buildString {
                                    append(HumanFormatter.formatTimestamp(entry.savedAtEpochMs))
                                    if (!entry.configSummary.isNullOrBlank()) {
                                        append(" • ")
                                        append(entry.configSummary)
                                    }
                                    if (!r.label.isNullOrBlank()) {
                                        append(" • ")
                                        append(r.label)
                                    }
                                    append(" • ")
                                    append(r.engineName)
                                    append(" • RPS ")
                                    append(HumanFormatter.formatRps(r.rps.avg))
                                    append(" • P50 ")
                                    append(HumanFormatter.formatLatencyNs(r.latency.p50Ns.toDouble()))
                                    append(" • P99 ")
                                    append(HumanFormatter.formatLatencyNs(r.latency.p99Ns.toDouble()))
                                    append(" • Err ")
                                    append(HumanFormatter.formatPercent(r.errorRate))
                                },
                                style = FluentTheme.typography.caption,
                                color = FluentTheme.colors.text.text.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { onOpenReport(r.id) }) {
                                Icon(Icons.Regular.Open, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(Res.string.action_open))
                            }
                            Button(onClick = { onSetBaseline(r.id) }, disabled = isBaseline) {
                                Icon(Icons.Regular.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(Res.string.action_set_baseline))
                            }
                            Button(onClick = { onCompareWith(r.id) }) {
                                Icon(Icons.Regular.BranchCompare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(Res.string.action_compare))
                            }
                            SubtleButton(onClick = { onDelete(r.id) }, iconOnly = true) {
                                Icon(Icons.Regular.Delete, contentDescription = stringResource(Res.string.action_delete))
                            }
                        }
                    }
                }
            }
            }
            InsetVerticalScrollbar(state = listState, topInset = topInset, bottomInset = bottomInset)
        }
    }
}

@Composable
private fun HistoryActionsRow(
    exportDisabled: Boolean,
    onImportJson: () -> Unit,
    onExportAllJson: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccentButton(onClick = onImportJson) {
            Icon(Icons.Regular.ArrowImport, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.action_import_json))
        }
        Button(onClick = onExportAllJson, disabled = exportDisabled) {
            Icon(Icons.Regular.ArrowDownload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(Res.string.action_export_json))
        }
    }
}

@Suppress("unused")
@Preview
@Composable
private fun HistorySectionPreview() {
    LocalLoadPreviewSurface {
        HistorySection(
            history = PreviewFixtures.sampleHistory,
            baselineId = PreviewFixtures.sampleBaselineReport.id,
            onOpenReport = {},
            onSetBaseline = {},
            onCompareWith = {},
            onDelete = {},
            onExportAllJson = {},
            onImportJson = {},
        )
    }
}
