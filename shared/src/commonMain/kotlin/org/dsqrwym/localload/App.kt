package org.dsqrwym.localload

import androidx.compose.animation.*
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.background.ElevationDefaults
import io.github.composefluent.background.Mica
import io.github.composefluent.background.elevation
import io.github.composefluent.component.InfoBar
import io.github.composefluent.component.InfoBarDefaults
import io.github.composefluent.component.InfoBarSeverity
import io.github.composefluent.component.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.platform.ProvideAppLocale
import org.dsqrwym.localload.platform.createPlainTextClipEntry
import org.dsqrwym.localload.ui.components.JsonTransferDialog
import org.dsqrwym.localload.ui.components.TopCommandBar
import org.dsqrwym.localload.ui.components.bannerText
import org.dsqrwym.localload.ui.sections.*
import org.dsqrwym.localload.ui.theme.LocalLoadTheme
import org.dsqrwym.localload.viewmodel.AppTab
import org.dsqrwym.localload.viewmodel.BannerSeverity
import org.dsqrwym.localload.viewmodel.FeedbackBanner

@Composable
fun App(container: AppContainer) {
    val vm = container.viewModel
    val uiState by vm.uiState.collectAsState()
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val copyToClipboard: (String) -> Unit = remember(clipboard, clipboardScope, vm) {
        { text ->
            clipboardScope.launch {
                runCatching {
                    clipboard.setClipEntry(createPlainTextClipEntry(text))
                }.onFailure {
                    if (it is CancellationException) throw it
                }.onSuccess {
                    vm.notifyCopied()
                }
            }
        }
    }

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
            onIoThreadsChange = vm::updateIoThreads,
            onConnectTimeoutChange = vm::updateConnectTimeoutMs,
            onRequestTimeoutChange = vm::updateRequestTimeoutMs,
            onAutoStopChange = vm::updateAutoStopOnError,
            onMaxErrorRateChange = vm::updateMaxErrorRatePct,
            onPresetNameChange = vm::updatePresetName,
            onSavePreset = vm::saveCurrentAsPreset,
            onApplyPreset = vm::applyPreset,
            onDeletePreset = vm::deletePreset,
            onNormalizeInputs = vm::normalizeFormBounds,
            onCopySummary = copyToClipboard,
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
                                onCopyText = copyToClipboard,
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

                    // Windows 11 floating toast: anchored bottom-end, auto-dismissed, hover-to-pause.
                    val lastBannerHolder = remember { BannerHolder() }
                    val activeBanner = uiState.banner
                    SideEffect {
                        if (activeBanner != null) {
                            lastBannerHolder.value = activeBanner
                        }
                    }
                    val displayBanner = activeBanner ?: lastBannerHolder.value
                    val toastInteraction = remember { MutableInteractionSource() }
                    val toastHovered by toastInteraction.collectIsHoveredAsState()
                    LaunchedEffect(activeBanner?.id, toastHovered) {
                        if (activeBanner != null) {
                            vm.setBannerAutoDismissPaused(toastHovered)
                        }
                    }

                    AnimatedVisibility(
                        visible = activeBanner != null,
                        enter = fadeIn() + slideInVertically { it / 2 },
                        exit = fadeOut() + slideOutVertically { it / 2 },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(20.dp),
                    ) {
                        displayBanner?.let { banner ->
                            val severity = when (banner.severity) {
                                BannerSeverity.INFO -> InfoBarSeverity.Informational
                                BannerSeverity.SUCCESS -> InfoBarSeverity.Success
                                BannerSeverity.WARNING -> InfoBarSeverity.Warning
                                BannerSeverity.ERROR -> InfoBarSeverity.Critical
                            }
                            val toastShape = FluentTheme.shapes.control
                            val toastBackdrop = FluentTheme.colors.background.solid.secondary
                            val defaultToastColors = InfoBarDefaults.colors(severity)
                            val opaqueToastColors = remember(defaultToastColors, toastBackdrop) {
                                defaultToastColors.copy(
                                    backgroundColor = defaultToastColors.backgroundColor.compositeOver(toastBackdrop),
                                )
                            }
                            InfoBar(
                                title = { Text(bannerText(banner)) },
                                message = {},
                                severity = severity,
                                colors = opaqueToastColors,
                                closeAction = {
                                    InfoBarDefaults.CloseActionButton(onClick = vm::dismissBanner)
                                },
                                modifier = Modifier
                                    .widthIn(min = 240.dp, max = 440.dp)
                                    .hoverable(toastInteraction)
                                    .elevation(
                                        elevation = ElevationDefaults.tooltip,
                                        shape = toastShape,
                                    ),
                            )
                        }
                    }

                    JsonTransferDialog(
                        state = uiState.transferDialog,
                        onUpdateImportText = vm::updateImportDialogText,
                        onConfirmImport = vm::importHistoryJson,
                        onCopyContent = { text ->
                            copyToClipboard(text)
                            vm.dismissTransferDialog()
                        },
                        onDismiss = vm::dismissTransferDialog,
                    )
                }
            }
        }
    }
}

private class BannerHolder(var value: FeedbackBanner? = null)
