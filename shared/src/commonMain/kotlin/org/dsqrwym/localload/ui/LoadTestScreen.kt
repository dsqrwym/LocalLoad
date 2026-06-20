package org.dsqrwym.localload.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.composefluent.component.Button
import io.github.composefluent.component.Text
import io.github.composefluent.component.TextField
import org.dsqrwym.localload.ui.viewmodel.LoadTestViewModel
import org.dsqrwym.localload.util.roundToDisplay
import org.dsqrwym.localload.util.toFormattedReport

@Composable
fun LoadTestScreen(
    viewModel: LoadTestViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val report by viewModel.report.collectAsState()

    LazyColumn(
        modifier = Modifier
            .padding(16.dp)
            .fillMaxWidth()
    ) {
        item {
            Text("LocalLoad")
            Spacer(Modifier.height(16.dp))

            TextField(
                value = state.url,
                onValueChange = viewModel::onUrlChange,
                placeholder = { Text("https://example.com") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row {
                Button(
                    onClick = { viewModel.startTest() },
                    disabled = state.isRunning
                ) {
                    Text("Start")
                }

                Spacer(Modifier.width(8.dp))

                Button(
                    onClick = { viewModel.stopTest() },
                    disabled = state.isRunning
                ) {
                    Text("Stop")
                }
            }
        }

        item {
            StatusCard(value = if (state.isRunning) "RUNNING" else "IDLE")
        }

        item {
            MetricsCard(
                totalRequests = state.totalRequests,
                currentRps = state.currentRps,
                avgLatencyMs = state.avgLatencyMs,
                errorRate = state.errorRate,
                currentThroughput = state.currentThroughput,
                totalBytesRead = state.totalBytesRead
            )
            Spacer(Modifier.height(12.dp))

            state.message?.let {
                Text(it)
            }
        }
        report?.let {
            item {
                SelectionContainer {
                    Text(
                        text = it.toFormattedReport(),
                        fontFamily = FontFamily.Monospace
                    )
                }
                Button(
                    onClick = viewModel::clearReport,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun MetricsCard(
    totalRequests: Long,
    currentRps: Double,
    avgLatencyMs: Double,
    errorRate: Double,
    currentThroughput: String,
    totalBytesRead: String
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Metrics")
            HorizontalDivider()
            Text("Total Requests: $totalRequests")
            Text("Total Bytes: $totalBytesRead")
            Text("Current RPS: ${currentRps.roundToDisplay()}")
            Text("Throughput: $currentThroughput")
            Text("Average Latency: ${avgLatencyMs.roundToDisplay()} ms")
            Text("Error Rate: ${errorRate.roundToDisplay()} %")
        }
    }
}

@Composable
private fun StatusCard(
    value: String
) {

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text("Status")
            Spacer(Modifier.height(4.dp))
            Text(value)
        }
    }
}