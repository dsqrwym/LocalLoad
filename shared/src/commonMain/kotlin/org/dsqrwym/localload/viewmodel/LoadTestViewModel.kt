package org.dsqrwym.localload.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.EngineConstants
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.StopThresholds
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportDiffCalculator
import org.dsqrwym.localload.engine.metrics.ReportExporter
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppSettings
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.storage.HistoryEntry
import org.dsqrwym.localload.storage.HistoryStore
import org.dsqrwym.localload.storage.RequestPreset
import org.dsqrwym.localload.storage.SettingsStore
import kotlin.time.Clock

class LoadTestViewModel(
    private val capabilities: EngineCapabilities,
    private val historyStore: HistoryStore,
    private val settingsStore: SettingsStore,
    private val platformBridge: PlatformBridge,
    private val scope: CoroutineScope,
    private val clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _uiState = MutableStateFlow(MainUiState(capabilities = capabilities))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var activeSession: LoadTestSession? = null
    private var activeRunSummary: String? = null
    private var stateCollectorJob: Job? = null
    private var metricsCollectorJob: Job? = null
    private var nextRowId: Long = 100L

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        scope.launch {
            settingsStore.loadSettings().onSuccess { settings ->
                _uiState.update {
                    it.copy(
                        themeMode = settings.themeMode,
                        language = settings.language,
                    )
                }
            }
            historyStore.loadHistory()
                .onSuccess { entries ->
                    _uiState.update { state ->
                        val active = state.activeReport ?: entries.firstOrNull()?.report
                        val activeSummary = state.activeConfigSummary ?: entries.firstOrNull { it.report.id == active?.id }?.configSummary
                        val compareCurrent = state.compareCurrentReportId ?: entries.firstOrNull()?.report?.id
                        val baseline = state.baselineReportId ?: entries.getOrNull(1)?.report?.id
                        state.copy(
                            history = entries,
                            activeReport = active,
                            activeConfigSummary = activeSummary,
                            compareCurrentReportId = compareCurrent,
                            baselineReportId = baseline,
                            activeDiff = computeDiff(entries, baseline, compareCurrent),
                        )
                    }
                }
                .onFailure { err ->
                    postBanner(BannerSeverity.WARNING, BannerMessageKey.STORAGE_FAILED, err.message)
                }
            historyStore.loadPresets().onSuccess { presets ->
                _uiState.update { it.copy(presets = presets) }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(banner = null) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        _uiState.update { it.copy(themeMode = mode) }
        val lang = _uiState.value.language
        scope.launch {
            settingsStore.saveSettings(AppSettings(themeMode = mode, language = lang))
        }
    }

    fun setLanguage(language: AppLanguage) {
        _uiState.update { it.copy(language = language) }
        val mode = _uiState.value.themeMode
        scope.launch {
            settingsStore.saveSettings(AppSettings(themeMode = mode, language = language))
        }
    }

    // Form mutations
    fun updateUrl(value: String) = updateForm { copy(url = value, fieldErrors = fieldErrors - "url") }
    fun updateMethod(value: HttpMethod) = updateForm { copy(method = value) }
    fun updateLabel(value: String) = updateForm { copy(label = value) }
    fun updateBodyText(value: String) = updateForm { copy(bodyText = value) }
    fun updateModeOption(value: LoadModeOption) = updateForm { copy(modeOption = value, fieldErrors = fieldErrors - "mode") }
    fun updateConcurrency(value: String) = updateForm {
        copy(
            concurrencyText = sanitizeIntInput(value, MIN_CONCURRENCY, MAX_CONCURRENCY),
            fieldErrors = fieldErrors - "mode.concurrency",
        )
    }
    fun updateMaxConcurrency(value: String) = updateForm {
        copy(
            maxConcurrencyText = sanitizeIntInput(value, MIN_CONCURRENCY, MAX_CONCURRENCY),
            fieldErrors = fieldErrors - "mode.maxConcurrency",
        )
    }
    fun updateTargetRps(value: String) = updateForm {
        copy(
            targetRpsText = sanitizeDecimalInput(value, MIN_POSITIVE_RPS, MAX_RPS),
            fieldErrors = fieldErrors - "mode.rate.rps",
        )
    }
    fun updateRampStartRps(value: String) = updateForm {
        copy(
            rampStartRpsText = sanitizeDecimalInput(value, MIN_NON_NEGATIVE_RPS, MAX_RPS),
            fieldErrors = fieldErrors - "mode.rate.startRps",
        )
    }
    fun updateRampTargetRps(value: String) = updateForm {
        copy(
            rampTargetRpsText = sanitizeDecimalInput(value, MIN_POSITIVE_RPS, MAX_RPS),
            fieldErrors = fieldErrors - "mode.rate.targetRps",
        )
    }
    fun updateRampUpSec(value: String) = updateForm {
        copy(
            rampUpSecText = sanitizeLongInput(value, MIN_DURATION_SEC, MAX_DURATION_SEC),
            fieldErrors = fieldErrors - "mode.rate.rampUpMs",
        )
    }
    fun updateStopOption(value: StopConditionOption) = updateForm { copy(stopOption = value) }
    fun updateDurationSec(value: String) = updateForm {
        copy(
            durationSecText = sanitizeLongInput(value, MIN_DURATION_SEC, MAX_DURATION_SEC),
            fieldErrors = fieldErrors - "stopCondition.durationMs",
        )
    }
    fun updateTotalRequests(value: String) = updateForm {
        copy(
            totalRequestsText = sanitizeLongInput(value, MIN_TOTAL_REQUESTS, MAX_TOTAL_REQUESTS),
            fieldErrors = fieldErrors - "stopCondition.count",
        )
    }
    fun updateWarmupSec(value: String) = updateForm {
        copy(
            warmupSecText = sanitizeLongInput(value, MIN_WARMUP_SEC, MAX_WARMUP_SEC),
            fieldErrors = fieldErrors - "warmupMs",
        )
    }
    fun updateHttpVersion(value: HttpVersion) = updateForm { copy(httpVersion = value) }
    fun updateKeepAlive(value: Boolean) = updateForm { copy(keepAlive = value) }
    fun updateCompression(value: Boolean) = updateForm { copy(compression = value) }
    fun updateFollowRedirects(value: Boolean) = updateForm { copy(followRedirects = value) }
    fun updateAllowInsecureTls(value: Boolean) = updateForm { copy(allowInsecureTls = value) }
    fun updatePipelining(value: String) = updateForm {
        copy(
            pipeliningText = sanitizeIntInput(value, MIN_PIPELINING, MAX_PIPELINING),
            fieldErrors = fieldErrors - "http.pipeliningFactor",
        )
    }
    fun updateConnectTimeoutMs(value: String) = updateForm {
        copy(
            connectTimeoutMsText = sanitizeLongInput(value, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS),
            fieldErrors = fieldErrors - "http.connectTimeoutMs",
        )
    }
    fun updateRequestTimeoutMs(value: String) = updateForm {
        copy(
            requestTimeoutMsText = sanitizeLongInput(value, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS),
            fieldErrors = fieldErrors - "http.requestTimeoutMs",
        )
    }
    fun updateAutoStopOnError(value: Boolean) = updateForm { copy(autoStopOnError = value) }
    fun updateMaxErrorRatePct(value: String) = updateForm {
        copy(
            maxErrorRatePctText = sanitizeDecimalInput(value, MIN_ERROR_RATE_PCT, MAX_ERROR_RATE_PCT),
            fieldErrors = fieldErrors - "thresholds.maxErrorRate",
        )
    }
    fun updatePresetName(value: String) = updateForm { copy(presetNameText = value) }

    fun addHeader() = updateForm {
        copy(headers = headers + HeaderRow(id = nextRowId++, name = "", value = ""))
    }

    fun updateHeader(id: Long, name: String, value: String) = updateForm {
        copy(headers = headers.map { if (it.id == id) it.copy(name = name, value = value) else it })
    }

    fun removeHeader(id: Long) = updateForm {
        copy(headers = headers.filterNot { it.id == id })
    }

    fun addStep() = updateForm {
        val lastAt = steps.lastOrNull()?.atSec?.toLongOrNull() ?: 0L
        copy(steps = steps + StepRow(id = nextRowId++, atSec = (lastAt + 5L).toString(), rps = "100"))
    }

    fun updateStep(id: Long, atSec: String, rps: String) = updateForm {
        val cleanAt = sanitizeLongInput(atSec, MIN_STEP_AT_SEC, MAX_STEP_AT_SEC)
        val cleanRps = sanitizeDecimalInput(rps, MIN_NON_NEGATIVE_RPS, MAX_RPS)
        copy(
            steps = steps.map { if (it.id == id) it.copy(atSec = cleanAt, rps = cleanRps) else it },
            fieldErrors = fieldErrors - "mode.rate.steps",
        )
    }

    fun normalizeFormBounds() {
        _uiState.update { state ->
            state.copy(form = normalizeForm(state.form))
        }
    }

    fun removeStep(id: Long) = updateForm {
        if (steps.size <= 1) this else copy(steps = steps.filterNot { it.id == id })
    }

    private fun updateForm(transform: LoadTestFormState.() -> LoadTestFormState) {
        _uiState.update { it.copy(form = it.form.transform()) }
    }

    fun saveCurrentAsPreset() {
        val form = _uiState.value.form
        val name = form.presetNameText.trim().ifEmpty { form.label.trim().ifEmpty { form.url.trim().take(36) } }
        if (name.isEmpty()) return

        val preset = RequestPreset(
            id = "preset-${clockEpochMs()}-${nextRowId++}",
            name = name,
            url = form.url.trim(),
            method = form.method,
            headers = form.headers.filter { it.name.isNotBlank() }.map { it.name.trim() to it.value },
            bodyText = form.bodyText,
            modeOption = form.modeOption.name,
            concurrency = form.concurrencyText.toIntOrNull() ?: DEFAULT_CONCURRENCY,
            targetRps = form.targetRpsText.toDoubleOrNull() ?: DEFAULT_TARGET_RPS,
            rampStartRps = form.rampStartRpsText.toDoubleOrNull() ?: 10.0,
            rampTargetRps = form.rampTargetRpsText.toDoubleOrNull() ?: DEFAULT_TARGET_RPS,
            rampUpSec = form.rampUpSecText.toLongOrNull() ?: 10L,
            maxConcurrency = form.maxConcurrencyText.toIntOrNull() ?: DEFAULT_MAX_CONCURRENCY,
            stopOption = form.stopOption.name,
            durationSec = form.durationSecText.toLongOrNull() ?: DEFAULT_DURATION_SEC,
            totalRequests = form.totalRequestsText.toLongOrNull() ?: 1_000L,
            warmupSec = form.warmupSecText.toLongOrNull() ?: 0L,
            httpVersion = form.httpVersion,
            keepAlive = form.keepAlive,
            compression = form.compression,
            followRedirects = form.followRedirects,
            allowInsecureTls = form.allowInsecureTls,
            pipeliningFactor = form.pipeliningText.toIntOrNull() ?: 1,
            connectTimeoutMs = form.connectTimeoutMsText.toLongOrNull() ?: 3_000L,
            requestTimeoutMs = form.requestTimeoutMsText.toLongOrNull() ?: 10_000L,
        )
        val updated = listOf(preset) + _uiState.value.presets.filterNot { it.name == name }
        _uiState.update { it.copy(presets = updated, form = it.form.copy(presetNameText = "")) }
        scope.launch {
            historyStore.savePresets(updated)
                .onSuccess { postBanner(BannerSeverity.SUCCESS, BannerMessageKey.PRESET_SAVED) }
                .onFailure { postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, it.message) }
        }
    }

    fun applyPreset(presetId: String) {
        val preset = _uiState.value.presets.firstOrNull { it.id == presetId } ?: return
        val modeOption = LoadModeOption.entries.firstOrNull { it.name == preset.modeOption } ?: LoadModeOption.CLOSED_LOOP
        val stopOption = StopConditionOption.entries.firstOrNull { it.name == preset.stopOption } ?: StopConditionOption.DURATION
        _uiState.update {
            it.copy(
                form = it.form.copy(
                    url = preset.url,
                    method = preset.method,
                    headers = preset.headers.map { (k, v) -> HeaderRow(id = nextRowId++, name = k, value = v) },
                    bodyText = preset.bodyText,
                    modeOption = modeOption,
                    concurrencyText = preset.concurrency.toString(),
                    targetRpsText = preset.targetRps.toString(),
                    rampStartRpsText = preset.rampStartRps.toString(),
                    rampTargetRpsText = preset.rampTargetRps.toString(),
                    rampUpSecText = preset.rampUpSec.toString(),
                    maxConcurrencyText = preset.maxConcurrency.toString(),
                    stopOption = stopOption,
                    durationSecText = preset.durationSec.toString(),
                    totalRequestsText = preset.totalRequests.toString(),
                    warmupSecText = preset.warmupSec.toString(),
                    httpVersion = preset.httpVersion,
                    keepAlive = preset.keepAlive,
                    compression = preset.compression,
                    followRedirects = preset.followRedirects,
                    allowInsecureTls = preset.allowInsecureTls,
                    pipeliningText = preset.pipeliningFactor.toString(),
                    connectTimeoutMsText = preset.connectTimeoutMs.toString(),
                    requestTimeoutMsText = preset.requestTimeoutMs.toString(),
                    fieldErrors = emptyMap(),
                )
            )
        }
    }

    fun deletePreset(presetId: String) {
        val updated = _uiState.value.presets.filterNot { it.id == presetId }
        _uiState.update { it.copy(presets = updated) }
        scope.launch {
            historyStore.savePresets(updated)
                .onSuccess { postBanner(BannerSeverity.INFO, BannerMessageKey.PRESET_DELETED) }
                .onFailure { postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, it.message) }
        }
    }

    fun startTest() {
        if (_uiState.value.isRunning) return

        val normalizedForm = normalizeForm(_uiState.value.form)
        _uiState.update { it.copy(form = normalizedForm) }

        val spec = buildSpecFromForm(normalizedForm)
        if (spec == null) {
            postBanner(BannerSeverity.WARNING, BannerMessageKey.VALIDATION_FAILED)
            return
        }

        val sessionResult = LoadTestSession.create(spec = spec, scope = scope, clockEpochMs = clockEpochMs)
        when (sessionResult) {
            is ValidationResult.Invalid -> {
                val mapped = LinkedHashMap<String, FormFieldError>()
                for (err in sessionResult.errors) {
                    mapped[err.field] = FormFieldError(
                        kind = FormErrorKind.VALIDATION_ERROR,
                        code = err.code,
                    )
                }
                _uiState.update {
                    it.copy(
                        form = it.form.copy(fieldErrors = mapped),
                        banner = FeedbackBanner(BannerSeverity.WARNING, BannerMessageKey.VALIDATION_FAILED),
                    )
                }
            }
            is ValidationResult.Valid -> {
                val session = sessionResult.value
                cancelCollectors()
                activeSession = session
                activeRunSummary = formatConfigSummary(spec)

                _uiState.update {
                    it.copy(
                        form = it.form.copy(fieldErrors = emptyMap()),
                        sessionState = SessionState.Preparing,
                        liveMetrics = LiveMetricsSnapshot.EMPTY,
                        liveChartPoints = emptyList(),
                        banner = null,
                    )
                }

                stateCollectorJob = scope.launch {
                    session.state.collect { state ->
                        handleSessionState(state)
                    }
                }
                metricsCollectorJob = scope.launch {
                    session.liveMetrics.collect { snapshot ->
                        handleLiveSnapshot(snapshot)
                    }
                }
                session.start()
            }
        }
    }

    fun stopTest() {
        activeSession?.stop()
    }

    private fun handleSessionState(state: SessionState) {
        if (state is SessionState.Completed) {
            val report = state.report
            val runSummary = activeRunSummary
            cancelCollectors()
            activeSession = null
            // Expose the completed report immediately so the result table renders without waiting for disk I/O.
            _uiState.update {
                it.copy(
                    sessionState = state,
                    activeReport = report,
                    activeConfigSummary = runSummary,
                )
            }
            scope.launch {
                val currentHistory = _uiState.value.history
                historyStore.appendReport(currentHistory, report, configSummary = runSummary)
                    .onSuccess { updatedHistory ->
                        _uiState.update { current ->
                            val baselineId = current.baselineReportId
                            val currentId = report.id
                            current.copy(
                                activeReport = report,
                                activeConfigSummary = runSummary,
                                history = updatedHistory,
                                compareCurrentReportId = currentId,
                                activeDiff = computeDiff(updatedHistory, baselineId, currentId),
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                activeReport = report,
                                activeConfigSummary = runSummary,
                                banner = FeedbackBanner(BannerSeverity.WARNING, BannerMessageKey.STORAGE_FAILED, err.message),
                            )
                        }
                    }
            }
        } else {
            _uiState.update { it.copy(sessionState = state) }
            if (state is SessionState.Cancelled || state is SessionState.Failed) {
                cancelCollectors()
                activeSession = null
            }
        }
    }

    private fun handleLiveSnapshot(snapshot: LiveMetricsSnapshot) {
        if (snapshot.elapsedMs <= 0L && snapshot.totalRequests == 0L) {
            _uiState.update { it.copy(liveMetrics = snapshot) }
            return
        }
        val point = LiveChartPoint(
            elapsedMs = snapshot.elapsedMs,
            rps = snapshot.currentRps,
            p50Ms = snapshot.p50LatencyNs.toDouble() / 1_000_000.0,
            p95Ms = snapshot.p95LatencyNs.toDouble() / 1_000_000.0,
            p99Ms = snapshot.p99LatencyNs.toDouble() / 1_000_000.0,
        )
        _uiState.update { state ->
            val last = state.liveChartPoints.lastOrNull()
            val updatedPoints = if (last != null && last.elapsedMs == point.elapsedMs) {
                state.liveChartPoints
            } else {
                val next = state.liveChartPoints + point
                if (next.size > MAX_LIVE_CHART_POINTS) next.drop(next.size - MAX_LIVE_CHART_POINTS) else next
            }
            state.copy(
                liveMetrics = snapshot,
                liveChartPoints = updatedPoints,
            )
        }
    }

    fun openHistoryReport(reportId: String) {
        val entry = _uiState.value.history.firstOrNull { it.report.id == reportId } ?: return
        _uiState.update {
            it.copy(
                activeReport = entry.report,
                activeConfigSummary = entry.configSummary,
                selectedTab = AppTab.REPORT,
            )
        }
    }

    fun setBaseline(reportId: String) {
        _uiState.update { state ->
            val currentId = state.compareCurrentReportId
                ?.takeIf { it != reportId }
                ?: state.history.firstOrNull { it.report.id != reportId }?.report?.id
            state.copy(
                baselineReportId = reportId,
                compareCurrentReportId = currentId,
                activeDiff = computeDiff(state.history, reportId, currentId),
                banner = FeedbackBanner(BannerSeverity.INFO, BannerMessageKey.BASELINE_SET),
            )
        }
    }

    fun setCompareCurrent(reportId: String) {
        _uiState.update { state ->
            state.copy(
                compareCurrentReportId = reportId,
                activeDiff = computeDiff(state.history, state.baselineReportId, reportId),
            )
        }
    }

    fun openCompareWith(reportId: String) {
        _uiState.update { state ->
            val baselineId = state.baselineReportId
                ?: state.history.firstOrNull { it.report.id != reportId }?.report?.id
            state.copy(
                baselineReportId = baselineId,
                compareCurrentReportId = reportId,
                activeDiff = computeDiff(state.history, baselineId, reportId),
                selectedTab = AppTab.COMPARE,
            )
        }
    }

    fun deleteHistoryEntry(reportId: String) {
        scope.launch {
            historyStore.deleteReport(_uiState.value.history, reportId)
                .onSuccess { updated ->
                    _uiState.update { state ->
                        val nextActive = if (state.activeReport?.id == reportId) updated.firstOrNull()?.report else state.activeReport
                        val nextBaseline = if (state.baselineReportId == reportId) null else state.baselineReportId
                        val nextCurrent = if (state.compareCurrentReportId == reportId) updated.firstOrNull()?.report?.id else state.compareCurrentReportId
                        state.copy(
                            history = updated,
                            activeReport = nextActive,
                            baselineReportId = nextBaseline,
                            compareCurrentReportId = nextCurrent,
                            activeDiff = computeDiff(updated, nextBaseline, nextCurrent),
                        )
                    }
                }
                .onFailure { err ->
                    postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, err.message)
                }
        }
    }

    fun buildExportContent(report: LoadTestReport, format: ExportFormat): String = when (format) {
        ExportFormat.TEXT -> ReportExporter.toAutocannonText(report)
        ExportFormat.HGRM -> ReportExporter.toHgrm(report)
        ExportFormat.CSV -> ReportExporter.toCsv(report)
        ExportFormat.JSON -> historyStore.exportReportJson(report)
    }

    fun exportReport(report: LoadTestReport, format: ExportFormat) {
        val content = buildExportContent(report, format)
        val fileName = "localload-${report.id}.${format.extension}"
        if (platformBridge.supportsNativeFileDialogs) {
            scope.launch {
                platformBridge.saveExportFile(fileName, content)
                    .onSuccess { path ->
                        if (path != null) {
                            postBanner(BannerSeverity.SUCCESS, BannerMessageKey.EXPORTED_TO, path)
                        }
                    }
                    .onFailure { err ->
                        postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, err.message)
                    }
            }
        } else {
            _uiState.update {
                it.copy(transferDialog = TransferDialogState.ExportContent(title = fileName, content = content))
            }
        }
    }

    fun exportAllHistoryJson() {
        val content = historyStore.exportAllJson(_uiState.value.history)
        val fileName = "localload-history-${clockEpochMs()}.json"
        if (platformBridge.supportsNativeFileDialogs) {
            scope.launch {
                platformBridge.saveExportFile(fileName, content)
                    .onSuccess { path ->
                        if (path != null) {
                            postBanner(BannerSeverity.SUCCESS, BannerMessageKey.EXPORTED_TO, path)
                        }
                    }
                    .onFailure { err ->
                        postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, err.message)
                    }
            }
        } else {
            _uiState.update {
                it.copy(transferDialog = TransferDialogState.ExportContent(title = fileName, content = content))
            }
        }
    }

    fun requestImportJson() {
        if (platformBridge.supportsNativeFileDialogs) {
            scope.launch {
                platformBridge.pickImportFile()
                    .onSuccess { raw ->
                        if (raw != null) {
                            importHistoryJson(raw)
                        }
                    }
                    .onFailure { err ->
                        postBanner(BannerSeverity.ERROR, BannerMessageKey.IMPORT_FAILED, err.message)
                    }
            }
        } else {
            _uiState.update { it.copy(transferDialog = TransferDialogState.ImportJson()) }
        }
    }

    fun updateImportDialogText(text: String) {
        _uiState.update { state ->
            val current = state.transferDialog
            if (current is TransferDialogState.ImportJson) {
                state.copy(transferDialog = current.copy(text = text))
            } else {
                state
            }
        }
    }

    fun dismissTransferDialog() {
        _uiState.update { it.copy(transferDialog = null) }
    }

    fun importHistoryJson(rawJson: String) {
        scope.launch {
            historyStore.importJson(_uiState.value.history, rawJson)
                .onSuccess { (merged, count) ->
                    _uiState.update { state ->
                        val nextActive = state.activeReport ?: merged.firstOrNull()?.report
                        val nextBaseline = state.baselineReportId ?: merged.getOrNull(1)?.report?.id
                        val nextCurrent = state.compareCurrentReportId ?: merged.firstOrNull()?.report?.id
                        state.copy(
                            history = merged,
                            activeReport = nextActive,
                            baselineReportId = nextBaseline,
                            compareCurrentReportId = nextCurrent,
                            activeDiff = computeDiff(merged, nextBaseline, nextCurrent),
                            transferDialog = null,
                            banner = FeedbackBanner(BannerSeverity.SUCCESS, BannerMessageKey.IMPORTED, count.toString()),
                        )
                    }
                }
                .onFailure { err ->
                    postBanner(BannerSeverity.ERROR, BannerMessageKey.IMPORT_FAILED, err.message ?: "Invalid JSON")
                }
        }
    }

    fun notifyCopied() {
        postBanner(BannerSeverity.INFO, BannerMessageKey.COPIED)
    }

    fun close() {
        activeSession?.stop()
        cancelCollectors()
        scope.cancel()
    }

    private fun cancelCollectors() {
        stateCollectorJob?.cancel()
        metricsCollectorJob?.cancel()
        stateCollectorJob = null
        metricsCollectorJob = null
    }

    private fun postBanner(severity: BannerSeverity, key: BannerMessageKey, argument: String? = null) {
        _uiState.update { it.copy(banner = FeedbackBanner(severity, key, argument)) }
    }

    private fun computeDiff(
        history: List<HistoryEntry>,
        baselineId: String?,
        currentId: String?,
    ) = if (baselineId != null && currentId != null) {
        val base = history.firstOrNull { it.report.id == baselineId }?.report
        val curr = history.firstOrNull { it.report.id == currentId }?.report
        if (base != null && curr != null) ReportDiffCalculator.diff(base, curr) else null
    } else {
        null
    }

    private fun buildSpecFromForm(form: LoadTestFormState): LoadTestSpec? {
        val errors = LinkedHashMap<String, FormFieldError>()

        fun parseLong(field: String, raw: String): Long? {
            val v = raw.trim().toLongOrNull()
            if (v == null) errors[field] = FormFieldError(FormErrorKind.INVALID_NUMBER)
            return v
        }

        fun parseInt(field: String, raw: String): Int? {
            val v = raw.trim().toIntOrNull()
            if (v == null) errors[field] = FormFieldError(FormErrorKind.INVALID_NUMBER)
            return v
        }

        fun parseDouble(field: String, raw: String): Double? {
            val v = raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            if (v == null) errors[field] = FormFieldError(FormErrorKind.INVALID_NUMBER)
            return v
        }

        val mode: LoadMode? = when (form.modeOption) {
            LoadModeOption.CLOSED_LOOP -> {
                val c = parseInt("mode.concurrency", form.concurrencyText)
                c?.let { LoadMode.ClosedLoop(concurrency = it) }
            }
            LoadModeOption.OPEN_CONSTANT -> {
                val maxC = parseInt("mode.maxConcurrency", form.maxConcurrencyText)
                val rps = parseDouble("mode.rate.rps", form.targetRpsText)
                if (maxC != null && rps != null) LoadMode.OpenLoop(RateSpec.Constant(rps), maxC) else null
            }
            LoadModeOption.OPEN_RAMP -> {
                val maxC = parseInt("mode.maxConcurrency", form.maxConcurrencyText)
                val startRps = parseDouble("mode.rate.startRps", form.rampStartRpsText)
                val targetRps = parseDouble("mode.rate.targetRps", form.rampTargetRpsText)
                val rampSec = parseLong("mode.rate.rampUpMs", form.rampUpSecText)
                if (maxC != null && startRps != null && targetRps != null && rampSec != null) {
                    LoadMode.OpenLoop(RateSpec.Ramp(startRps, targetRps, rampSec * 1_000L), maxC)
                } else null
            }
            LoadModeOption.OPEN_STEP -> {
                val maxC = parseInt("mode.maxConcurrency", form.maxConcurrencyText)
                val stepPoints = mutableListOf<RateSpec.StepPoint>()
                var stepsOk = true
                for (step in form.steps) {
                    val atSec = step.atSec.trim().toLongOrNull()
                    val rps = step.rps.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    if (atSec == null || rps == null) {
                        stepsOk = false
                        errors["mode.rate.steps"] = FormFieldError(FormErrorKind.INVALID_NUMBER)
                    } else {
                        stepPoints.add(RateSpec.StepPoint(atMs = atSec * 1_000L, rps = rps))
                    }
                }
                if (maxC != null && stepsOk) LoadMode.OpenLoop(RateSpec.Step(stepPoints), maxC) else null
            }
        }

        val stopCondition: StopCondition? = when (form.stopOption) {
            StopConditionOption.DURATION -> {
                val sec = parseLong("stopCondition.durationMs", form.durationSecText)
                sec?.let { StopCondition.Duration(durationMs = it * 1_000L) }
            }
            StopConditionOption.TOTAL_REQUESTS -> {
                val count = parseLong("stopCondition.count", form.totalRequestsText)
                count?.let { StopCondition.TotalRequests(count = it) }
            }
        }

        val warmupSec = parseLong("warmupMs", form.warmupSecText)
        val connectTimeoutMs = parseLong("http.connectTimeoutMs", form.connectTimeoutMsText)
        val requestTimeoutMs = parseLong("http.requestTimeoutMs", form.requestTimeoutMsText)
        val pipelining = if (capabilities.supportsPipelining) {
            parseInt("http.pipeliningFactor", form.pipeliningText)
        } else {
            1
        }
        val maxErrorPct = if (form.autoStopOnError) {
            parseDouble("thresholds.maxErrorRate", form.maxErrorRatePctText)
        } else {
            100.0
        }

        if (errors.isNotEmpty() || mode == null || stopCondition == null || warmupSec == null ||
            connectTimeoutMs == null || requestTimeoutMs == null || pipelining == null || maxErrorPct == null
        ) {
            _uiState.update { it.copy(form = it.form.copy(fieldErrors = errors)) }
            return null
        }

        val headersMap = LinkedHashMap<String, String>()
        for (row in form.headers) {
            if (row.name.isNotBlank()) {
                headersMap[row.name.trim()] = row.value
            }
        }

        val bodyBytes = if (form.bodyText.isNotEmpty() && form.method.supportsRequestBody()) {
            form.bodyText.encodeToByteArray()
        } else {
            null
        }

        val httpOptions = HttpOptions(
            version = if (capabilities.supportsHttpVersionSelection) form.httpVersion else HttpVersion.HTTP_1_1,
            connectTimeoutMs = connectTimeoutMs,
            requestTimeoutMs = requestTimeoutMs,
            keepAlive = if (capabilities.supportsKeepAlive) form.keepAlive else true,
            compression = if (capabilities.supportsCompressionControl) form.compression else false,
            followRedirects = form.followRedirects,
            allowInsecureTls = if (capabilities.supportsInsecureTls) form.allowInsecureTls else false,
            pipeliningFactor = pipelining,
        )

        val candidate = LoadTestSpec(
            url = form.url,
            method = form.method,
            headers = headersMap,
            body = bodyBytes,
            mode = mode,
            stopCondition = stopCondition,
            warmupMs = warmupSec * 1_000L,
            http = httpOptions,
            thresholds = StopThresholds(
                autoStopOnError = form.autoStopOnError,
                maxErrorRate = maxErrorPct / 100.0,
            ),
            label = form.label.trim().ifEmpty { null },
        )

        val validation = SpecValidator.validate(candidate)
        if (validation is ValidationResult.Invalid) {
            for (err in validation.errors) {
                errors[err.field] = FormFieldError(FormErrorKind.VALIDATION_ERROR, err.code)
            }
            _uiState.update { it.copy(form = it.form.copy(fieldErrors = errors)) }
            return null
        }

        return candidate
    }

    private fun normalizeForm(form: LoadTestFormState): LoadTestFormState = form.copy(
        concurrencyText = normalizeInt(form.concurrencyText, MIN_CONCURRENCY, MAX_CONCURRENCY, DEFAULT_CONCURRENCY),
        maxConcurrencyText = normalizeInt(form.maxConcurrencyText, MIN_CONCURRENCY, MAX_CONCURRENCY, DEFAULT_MAX_CONCURRENCY),
        targetRpsText = normalizeDecimal(form.targetRpsText, MIN_POSITIVE_RPS, MAX_RPS, DEFAULT_TARGET_RPS),
        rampStartRpsText = normalizeDecimal(form.rampStartRpsText, MIN_NON_NEGATIVE_RPS, MAX_RPS, DEFAULT_RAMP_START_RPS),
        rampTargetRpsText = normalizeDecimal(form.rampTargetRpsText, MIN_POSITIVE_RPS, MAX_RPS, DEFAULT_TARGET_RPS),
        rampUpSecText = normalizeLong(form.rampUpSecText, MIN_DURATION_SEC, MAX_DURATION_SEC, DEFAULT_RAMP_UP_SEC),
        steps = form.steps.map { step ->
            step.copy(
                atSec = normalizeLong(step.atSec, MIN_STEP_AT_SEC, MAX_STEP_AT_SEC, 0L),
                rps = normalizeDecimal(step.rps, MIN_NON_NEGATIVE_RPS, MAX_RPS, DEFAULT_TARGET_RPS),
            )
        },
        durationSecText = normalizeLong(form.durationSecText, MIN_DURATION_SEC, MAX_DURATION_SEC, DEFAULT_DURATION_SEC),
        totalRequestsText = normalizeLong(form.totalRequestsText, MIN_TOTAL_REQUESTS, MAX_TOTAL_REQUESTS, DEFAULT_TOTAL_REQUESTS),
        warmupSecText = normalizeLong(form.warmupSecText, MIN_WARMUP_SEC, MAX_WARMUP_SEC, 0L),
        pipeliningText = normalizeInt(form.pipeliningText, MIN_PIPELINING, MAX_PIPELINING, 1),
        connectTimeoutMsText = normalizeLong(form.connectTimeoutMsText, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS, DEFAULT_CONNECT_TIMEOUT_MS),
        requestTimeoutMsText = normalizeLong(form.requestTimeoutMsText, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS, DEFAULT_REQUEST_TIMEOUT_MS),
        maxErrorRatePctText = normalizeDecimal(form.maxErrorRatePctText, MIN_ERROR_RATE_PCT, MAX_ERROR_RATE_PCT, DEFAULT_MAX_ERROR_RATE_PCT),
    )

    internal companion object {
        const val MAX_LIVE_CHART_POINTS = 180
        const val MIN_CONCURRENCY = 1
        const val MAX_CONCURRENCY = EngineConstants.MAX_CONCURRENCY
        const val DEFAULT_CONCURRENCY = 32
        const val DEFAULT_MAX_CONCURRENCY = 64
        const val MIN_PIPELINING = 1
        const val MAX_PIPELINING = EngineConstants.MAX_PIPELINING_FACTOR
        const val MIN_DURATION_SEC = 1L
        const val MAX_DURATION_SEC = 86_400L
        const val DEFAULT_DURATION_SEC = 10L
        const val DEFAULT_RAMP_UP_SEC = 10L
        const val MIN_STEP_AT_SEC = 0L
        const val MAX_STEP_AT_SEC = 86_400L
        const val MIN_TOTAL_REQUESTS = 1L
        const val MAX_TOTAL_REQUESTS = 100_000_000L
        const val DEFAULT_TOTAL_REQUESTS = 1_000L
        const val MIN_WARMUP_SEC = 0L
        const val MAX_WARMUP_SEC = 3_600L
        const val MIN_TIMEOUT_MS = 1L
        const val MAX_TIMEOUT_MS = 300_000L
        const val DEFAULT_CONNECT_TIMEOUT_MS = EngineConstants.DEFAULT_CONNECT_TIMEOUT_MS
        const val DEFAULT_REQUEST_TIMEOUT_MS = EngineConstants.DEFAULT_REQUEST_TIMEOUT_MS
        const val MIN_POSITIVE_RPS = 0.1
        const val MIN_NON_NEGATIVE_RPS = 0.0
        const val MAX_RPS = 10_000_000.0
        const val DEFAULT_TARGET_RPS = 100.0
        const val DEFAULT_RAMP_START_RPS = 10.0
        const val MIN_ERROR_RATE_PCT = 0.0
        const val MAX_ERROR_RATE_PCT = 100.0
        const val DEFAULT_MAX_ERROR_RATE_PCT = 5.0

        internal fun sanitizeIntInput(raw: String, min: Int, max: Int): String {
            val digits = raw.filter { it.isDigit() }
            if (digits.isEmpty()) return ""
            val parsed = digits.toLongOrNull() ?: return max.toString()
            return parsed.coerceIn(min.toLong(), max.toLong()).toString()
        }

        internal fun sanitizeLongInput(raw: String, min: Long, max: Long): String {
            val digits = raw.filter { it.isDigit() }
            if (digits.isEmpty()) return ""
            val parsed = digits.toLongOrNull() ?: return max.toString()
            return parsed.coerceIn(min, max).toString()
        }

        internal fun sanitizeDecimalInput(raw: String, min: Double, max: Double): String {
            val cleaned = buildString(raw.length) {
                var seenDot = false
                for (ch in raw) {
                    when {
                        ch.isDigit() -> append(ch)
                        ch == '.' && !seenDot -> {
                            seenDot = true
                            append(ch)
                        }
                    }
                }
            }
            if (cleaned.isEmpty() || cleaned == ".") return cleaned
            val parsed = cleaned.toDoubleOrNull() ?: return formatCleanBound(max)
            if (!parsed.isFinite() || parsed > max) return formatCleanBound(max)
            if (!cleaned.contains('.') && min >= 1.0 && parsed < min) return formatCleanBound(min)
            return cleaned
        }

        private fun normalizeInt(raw: String, min: Int, max: Int, defaultValue: Int): String {
            val parsed = raw.trim().toLongOrNull() ?: return defaultValue.toString()
            return parsed.coerceIn(min.toLong(), max.toLong()).toString()
        }

        private fun normalizeLong(raw: String, min: Long, max: Long, defaultValue: Long): String {
            val parsed = raw.trim().toLongOrNull() ?: return defaultValue.toString()
            return parsed.coerceIn(min, max).toString()
        }

        private fun normalizeDecimal(raw: String, min: Double, max: Double, defaultValue: Double): String {
            val parsed = raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: return formatCleanBound(defaultValue)
            return formatCleanBound(parsed.coerceIn(min, max))
        }

        private fun formatCleanBound(value: Double): String {
            val asLong = value.toLong()
            return if (value == asLong.toDouble()) asLong.toString() else value.toString()
        }

        private fun formatConfigSummary(spec: LoadTestSpec): String = buildString {
            when (val mode = spec.mode) {
                is LoadMode.ClosedLoop -> append("Closed c=${mode.concurrency}")
                is LoadMode.OpenLoop -> when (val rate = mode.rate) {
                    is RateSpec.Constant -> append("Open ${formatCleanBound(rate.rps)} RPS (max c=${mode.maxConcurrency})")
                    is RateSpec.Ramp -> append("Ramp ${formatCleanBound(rate.startRps)}→${formatCleanBound(rate.targetRps)} RPS (max c=${mode.maxConcurrency})")
                    is RateSpec.Step -> append("Step ${rate.steps.size}x (max c=${mode.maxConcurrency})")
                    is RateSpec.Composite -> append("Composite (max c=${mode.maxConcurrency})")
                }
            }
            if (spec.http.pipeliningFactor > 1) {
                append(" • p=${spec.http.pipeliningFactor}")
            }
            when (val stop = spec.stopCondition) {
                is StopCondition.Duration -> append(" • ${stop.durationMs / 1_000L}s")
                is StopCondition.TotalRequests -> append(" • ${stop.count} req")
            }
            if (spec.warmupMs > 0L) {
                append(" • w=${spec.warmupMs / 1_000L}s")
            }
        }
    }
}

fun HttpMethod.supportsRequestBody(): Boolean =
    this == HttpMethod.POST ||
        this == HttpMethod.PUT ||
        this == HttpMethod.PATCH ||
        this == HttpMethod.DELETE
