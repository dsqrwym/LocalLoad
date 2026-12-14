package org.dsqrwym.localload

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.composefluent.background.Mica
import io.github.composefluent.component.Button
import io.github.composefluent.component.InfoBar
import io.github.composefluent.component.InfoBarSeverity
import io.github.composefluent.component.Text
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.platform.ProvideAppLocale
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_close
import org.dsqrwym.localload.ui.components.JsonTransferDialog
import org.dsqrwym.localload.ui.components.TopCommandBar
import org.dsqrwym.localload.ui.components.bannerText
import org.dsqrwym.localload.ui.sections.CompareSection
import org.dsqrwym.localload.ui.sections.HistorySection
import org.dsqrwym.localload.ui.sections.ReportSection
import org.dsqrwym.localload.ui.sections.RunnerCallbacks
import org.dsqrwym.localload.ui.sections.RunnerSection
import org.dsqrwym.localload.ui.theme.LocalLoadTheme
import org.dsqrwym.localload.viewmodel.AppTab
import org.dsqrwym.localload.viewmodel.BannerSeverity
import org.jetbrains.compose.resources.stringResource

@Suppress("DEPRECATION")
@Composable
fun App(container: AppContainer) {
    val vm = container.viewModel
    val uiState by vm.uiState.collectAsState()
    val clipboard = LocalClipboardManager.current

    val runnerCallbacks = remember(vm) {
        RunnerCallbacks(
            onUrlChange = vm::updateUrl,
            onMethodChange = vm::updateMethod,
            onLabelChange = vm::updateLabel,
            onModeChange = vm::updateModeOption,
            onConcurrencyChange = vm::updateConcurrency,
            onMaxConcurrencyChange = vm::updateMaxConcurrency,
            onTargetRpsChange = vm::updateTargetRps,
            onRampStartRpsChange = vm::updateRampStartRps,
            onRampTargetRpsChange = vm::updateRampTargetRps,
            onRampUpSecChange = vm::updateRampUpSec,
            onAddStep = vm::addStep,
            onUpdateStep = vm::updateStep,
            onRemoveStep = vm::removeStep,
            onStopOptionChange = vm::updateStopOption,
            onDurationSecChange = vm::updateDurationSec,
            onTotalRequestsChange = vm::updateTotalRequests,
            onWarmupSecChange = vm::updateWarmupSec,
            onAddHeader = vm::addHeader,
            onUpdateHeader = vm::updateHeader,
            onRemoveHeader = vm::removeHeader,
            onBodyChange = vm::updateBodyText,
            onHttpVersionChange = vm::updateHttpVersion,
            onKeepAliveChange = vm::updateKeepAlive,
            onCompressionChange = vm::updateCompression,
            onFollowRedirectsChange = vm::updateFollowRedirects,
            onAllowInsecureTlsChange = vm::updateAllowInsecureTls,
            onPipeliningChange = vm::updatePipelining,
            onConnectTimeoutChange = vm::updateConnectTimeoutMs,
            onRequestTimeoutChange = vm::updateRequestTimeoutMs,
            onAutoStopChange = vm::updateAutoStopOnError,
            onMaxErrorRateChange = vm::updateMaxErrorRatePct,
            onPresetNameChange = vm::updatePresetName,
            onSavePreset = vm::saveCurrentAsPreset,
            onApplyPreset = vm::applyPreset,
            onDeletePreset = vm::deletePreset,
            onNormalizeInputs = vm::normalizeFormBounds,
            onCopySummary = { text ->
                clipboard.setText(AnnotatedString(text))
                vm.notifyCopied()
            },
            onViewFullReport = { vm.selectTab(AppTab.REPORT) },
            onStart = vm::startTest,
            onStop = vm::stopTest,
        )
    }

    ProvideAppLocale(languageTag = uiState.language.tag) {
        LocalLoadTheme(themeMode = uiState.themeMode) {
            Mica(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val compact = maxWidth < 860.dp

                    Column(modifier = Modifier.fillMaxSize()) {
                        TopCommandBar(
                            selectedTab = uiState.selectedTab,
                            engineName = uiState.capabilities.engineName,
                            themeMode = uiState.themeMode,
                            language = uiState.language,
                            compact = compact,
                            onSelectTab = vm::selectTab,
                            onThemeChange = vm::setThemeMode,
                            onLanguageChange = vm::setLanguage,
                        )

                        uiState.banner?.let { banner ->
                            val severity = when (banner.severity) {
                                BannerSeverity.INFO -> InfoBarSeverity.Informational
                                BannerSeverity.SUCCESS -> InfoBarSeverity.Success
                                BannerSeverity.WARNING -> InfoBarSeverity.Warning
                                BannerSeverity.ERROR -> InfoBarSeverity.Critical
                            }
                            InfoBar(
                                title = { Text(bannerText(banner)) },
                                message = {},
                                severity = severity,
                                closeAction = {
                                    Button(onClick = vm::dismissBanner) {
                                        Text(stringResource(Res.string.action_close))
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }

                        when (uiState.selectedTab) {
                            AppTab.RUNNER -> RunnerSection(
                                form = uiState.form,
                                capabilities = uiState.capabilities,
                                sessionState = uiState.sessionState,
                                isRunning = uiState.isRunning,
                                liveMetrics = uiState.liveMetrics,
                                chartPoints = uiState.liveChartPoints,
                                activeReport = uiState.activeReport,
                                activeConfigSummary = uiState.activeConfigSummary,
                                presets = uiState.presets,
                                compact = compact,
                                callbacks = runnerCallbacks,
                            )

                            AppTab.REPORT -> ReportSection(
                                report = uiState.activeReport,
                                configSummary = uiState.activeConfigSummary,
                                isBaseline = uiState.activeReport?.id != null &&
                                    uiState.activeReport?.id == uiState.baselineReportId,
                                onSetBaseline = vm::setBaseline,
                                onCompare = vm::openCompareWith,
                                onCopyText = { text ->
                                    clipboard.setText(AnnotatedString(text))
                                    vm.notifyCopied()
                                },
                                onExport = vm::exportReport,
                            )

                            AppTab.HISTORY -> HistorySection(
                                history = uiState.history,
                                baselineId = uiState.baselineReportId,
                                onOpenReport = vm::openHistoryReport,
                                onSetBaseline = vm::setBaseline,
                                onCompareWith = vm::openCompareWith,
                                onDelete = vm::deleteHistoryEntry,
                                onExportAllJson = vm::exportAllHistoryJson,
                                onImportJson = vm::requestImportJson,
                            )

                            AppTab.COMPARE -> CompareSection(
                                history = uiState.history,
                                baselineId = uiState.baselineReportId,
                                currentId = uiState.compareCurrentReportId,
                                diff = uiState.activeDiff,
                                onSelectBaseline = vm::setBaseline,
                                onSelectCurrent = vm::setCompareCurrent,
                            )
                        }
                    }

                    JsonTransferDialog(
                        state = uiState.transferDialog,
                        onUpdateImportText = vm::updateImportDialogText,
                        onConfirmImport = vm::importHistoryJson,
                        onCopyContent = { text ->
                            clipboard.setText(AnnotatedString(text))
                            vm.notifyCopied()
                            vm.dismissTransferDialog()
                        },
                        onDismiss = vm::dismissTransferDialog,
                    )
                }
            }
        }
    }
}
