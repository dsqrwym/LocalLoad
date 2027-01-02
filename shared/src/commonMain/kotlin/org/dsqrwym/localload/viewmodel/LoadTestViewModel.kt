package org.dsqrwym.localload.viewmodel

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportDiffCalculator
import org.dsqrwym.localload.engine.metrics.ReportExporter
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.format.JsonBodyFormatter.prettyPrintJsonOrNull
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.storage.*
import org.dsqrwym.localload.viewmodel.LoadTestFormMapper.formatCleanBound
import org.dsqrwym.localload.viewmodel.LoadTestFormMapper.formatConfigSummary
import org.dsqrwym.localload.viewmodel.LoadTestFormMapper.normalizeBounds
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

class LoadTestViewModel(
    private val capabilities: EngineCapabilities,
    private val historyStore: HistoryStore,
    private val settingsStore: SettingsStore,
    private val platformBridge: PlatformBridge,
    private val scope: CoroutineScope,
    private val clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val bannerAutoDismissMs: (BannerSeverity) -> Long = ::defaultBannerDismissMs,
) {
    private val _uiState = MutableStateFlow(MainUiState(capabilities = capabilities))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var activeSession: LoadTestSession? = null
    private var activeRunSummary: String? = null
    private var stateCollectorJob: Job? = null
    private var metricsCollectorJob: Job? = null
    private var bannerDismissJob: Job? = null
    private val historyMutex = Mutex()
    private val presetsMutex = Mutex()
    private val settingsMutex = Mutex()
    private var userModifiedSettings: Boolean = false
    private var isBannerAutoDismissPaused: Boolean = false
    private var nextBannerId: Long = 1L
    private var nextRowId: Long = 100L

    init {
        loadInitialData()
    }

    private fun loadInitialData() {
        scope.launch {
            settingsMutex.withLock {
                settingsStore.loadSettings().onSuccess { (val themeMode, val language) ->
                    if (!userModifiedSettings) {
                        _uiState.update {
                            it.copy(
                                themeMode = themeMode,
                                language = language,
                            )
                        }
                    }
                }
            }
            historyMutex.withLock {
                historyStore.loadHistory()
                    .onSuccess { entries ->
                        _uiState.update { state ->
                            val active = state.activeReport ?: entries.firstOrNull()?.report
                            val activeSummary = state.activeConfigSummary
                                ?: entries.firstOrNull { it.report.id == active?.id }?.configSummary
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
            }
            presetsMutex.withLock {
                historyStore.loadPresets()
                    .onSuccess { presets ->
                        _uiState.update { state ->
                            val nextSelected = state.selectedPresetId
                                ?.takeIf { id -> presets.any { it.id == id } }
                                ?: presets.firstOrNull()?.id
                            state.copy(
                                presets = presets,
                                selectedPresetId = nextSelected,
                            )
                        }
                    }
                    .onFailure { err ->
                        postBanner(BannerSeverity.WARNING, BannerMessageKey.STORAGE_FAILED, err.message)
                    }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun dismissBanner() {
        bannerDismissJob?.cancel()
        bannerDismissJob = null
        isBannerAutoDismissPaused = false
        _uiState.update { it.copy(banner = null) }
    }

    fun setBannerAutoDismissPaused(paused: Boolean) {
        isBannerAutoDismissPaused = paused
        if (paused) {
            bannerDismissJob?.cancel()
            bannerDismissJob = null
        } else {
            _uiState.value.banner?.let { scheduleBannerDismiss(it) }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        userModifiedSettings = true
        _uiState.update { it.copy(themeMode = mode) }
        scope.launch {
            settingsMutex.withLock {
                val current = _uiState.value
                settingsStore.saveSettings(AppSettings(themeMode = current.themeMode, language = current.language))
            }
        }
    }

    fun setLanguage(language: AppLanguage) {
        userModifiedSettings = true
        _uiState.update { it.copy(language = language) }
        scope.launch {
            settingsMutex.withLock {
                val current = _uiState.value
                settingsStore.saveSettings(AppSettings(themeMode = current.themeMode, language = current.language))
            }
        }
    }

    // Form mutations
    fun updateUrl(value: String) = updateForm { copy(url = value, fieldErrors = fieldErrors - "url") }
    fun updateMethod(value: HttpMethod) = updateForm { copy(method = value) }
    fun updateLabel(value: String) = updateForm { copy(label = value) }
    fun updateBodyText(value: String) = updateForm { copy(bodyText = value) }
    fun formatBodyJson() = updateForm {
        val formatted = bodyText.prettyPrintJsonOrNull() ?: return@updateForm this
        copy(bodyText = formatted)
    }
    fun updateModeOption(value: LoadModeOption) = updateForm { copy(modeOption = value, fieldErrors = fieldErrors - "mode") }
    fun updateConcurrency(value: String) = updateForm {
        copy(
            concurrencyText = LoadTestFormMapper.sanitizeIntInput(
                value,
                LoadTestFormMapper.MIN_CONCURRENCY,
                LoadTestFormMapper.MAX_CONCURRENCY,
            ),
            fieldErrors = fieldErrors - "mode.concurrency",
        )
    }
    fun updateMaxConcurrency(value: String) = updateForm {
        copy(
            maxConcurrencyText = LoadTestFormMapper.sanitizeIntInput(
                value,
                LoadTestFormMapper.MIN_CONCURRENCY,
                LoadTestFormMapper.MAX_CONCURRENCY,
            ),
            fieldErrors = fieldErrors - "mode.maxConcurrency",
        )
    }
    fun updateTargetRps(value: String) = updateForm {
        copy(
            targetRpsText = LoadTestFormMapper.sanitizeDecimalInput(
                value,
                LoadTestFormMapper.MIN_POSITIVE_RPS,
                LoadTestFormMapper.MAX_RPS,
            ),
            fieldErrors = fieldErrors - "mode.rate.rps",
        )
    }
    fun updateRampStartRps(value: String) = updateForm {
        copy(
            rampStartRpsText = LoadTestFormMapper.sanitizeDecimalInput(
                value,
                LoadTestFormMapper.MIN_NON_NEGATIVE_RPS,
                LoadTestFormMapper.MAX_RPS,
            ),
            fieldErrors = fieldErrors - "mode.rate.startRps",
        )
    }
    fun updateRampTargetRps(value: String) = updateForm {
        copy(
            rampTargetRpsText = LoadTestFormMapper.sanitizeDecimalInput(
                value,
                LoadTestFormMapper.MIN_POSITIVE_RPS,
                LoadTestFormMapper.MAX_RPS,
            ),
            fieldErrors = fieldErrors - "mode.rate.targetRps",
        )
    }
    fun updateRampUpSec(value: String) = updateForm {
        copy(
            rampUpSecText = LoadTestFormMapper.sanitizeLongInput(
                value,
                LoadTestFormMapper.MIN_DURATION_SEC,
                LoadTestFormMapper.MAX_DURATION_SEC,
            ),
            fieldErrors = fieldErrors - "mode.rate.rampUpMs",
        )
    }
    fun updateStopOption(value: StopConditionOption) = updateForm { copy(stopOption = value) }
    fun updateDurationSec(value: String) = updateForm {
        copy(
            durationSecText = LoadTestFormMapper.sanitizeLongInput(
                value,
                LoadTestFormMapper.MIN_DURATION_SEC,
                LoadTestFormMapper.MAX_DURATION_SEC,
            ),
            fieldErrors = fieldErrors - "stopCondition.durationMs",
        )
    }
    fun updateTotalRequests(value: String) = updateForm {
        copy(
            totalRequestsText = LoadTestFormMapper.sanitizeLongInput(
                value,
                LoadTestFormMapper.MIN_TOTAL_REQUESTS,
                LoadTestFormMapper.MAX_TOTAL_REQUESTS,
            ),
            fieldErrors = fieldErrors - "stopCondition.count",
        )
    }
    fun updateWarmupSec(value: String) = updateForm {
        copy(
            warmupSecText = LoadTestFormMapper.sanitizeLongInput(
                value,
                LoadTestFormMapper.MIN_WARMUP_SEC,
                LoadTestFormMapper.MAX_WARMUP_SEC,
            ),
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
            pipeliningText = LoadTestFormMapper.sanitizeIntInput(
                value,
                LoadTestFormMapper.MIN_PIPELINING,
                LoadTestFormMapper.MAX_PIPELINING,
            ),
            fieldErrors = fieldErrors - "http.pipeliningFactor",
        )
    }
    fun updateIoThreads(value: String) = updateForm {
        copy(
            ioThreadsText = LoadTestFormMapper.sanitizeIntInput(
                value,
                LoadTestFormMapper.MIN_IO_THREADS,
                LoadTestFormMapper.MAX_IO_THREADS,
            ),
            fieldErrors = fieldErrors - "http.ioThreads",
        )
    }
    fun updateConnectTimeoutMs(value: String) = updateForm {
        copy(
            connectTimeoutMsText = LoadTestFormMapper.sanitizeLongInput(
                value,
                LoadTestFormMapper.MIN_TIMEOUT_MS,
                LoadTestFormMapper.MAX_TIMEOUT_MS,
            ),
            fieldErrors = fieldErrors - "http.connectTimeoutMs",
        )
    }
    fun updateRequestTimeoutMs(value: String) = updateForm {
        copy(
            requestTimeoutMsText = LoadTestFormMapper.sanitizeLongInput(
                value,
                LoadTestFormMapper.MIN_TIMEOUT_MS,
                LoadTestFormMapper.MAX_TIMEOUT_MS,
            ),
            fieldErrors = fieldErrors - "http.requestTimeoutMs",
        )
    }
    fun updateAutoStopOnError(value: Boolean) = updateForm { copy(autoStopOnError = value) }
    fun updateMaxErrorRatePct(value: String) = updateForm {
        copy(
            maxErrorRatePctText = LoadTestFormMapper.sanitizeDecimalInput(
                value,
                LoadTestFormMapper.MIN_ERROR_RATE_PCT,
                LoadTestFormMapper.MAX_ERROR_RATE_PCT,
            ),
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
        val cleanAt = LoadTestFormMapper.sanitizeLongInput(
            atSec,
            LoadTestFormMapper.MIN_STEP_AT_SEC,
            LoadTestFormMapper.MAX_STEP_AT_SEC,
        )
        val cleanRps = LoadTestFormMapper.sanitizeDecimalInput(
            rps,
            LoadTestFormMapper.MIN_NON_NEGATIVE_RPS,
            LoadTestFormMapper.MAX_RPS,
        )
        copy(
            steps = steps.map { if (it.id == id) it.copy(atSec = cleanAt, rps = cleanRps) else it },
            fieldErrors = fieldErrors - "mode.rate.steps",
        )
    }

    fun normalizeFormBounds() {
        _uiState.update { state ->
            state.copy(form = state.form.normalizeBounds())
        }
    }

    fun removeStep(id: Long) = updateForm {
        if (steps.size <= 1) this else copy(steps = steps.filterNot { it.id == id })
    }

    private fun updateForm(transform: LoadTestFormState.() -> LoadTestFormState) {
        _uiState.update { it.copy(form = it.form.transform()) }
    }

    private fun LoadTestFormState.toRequestPreset(id: String, name: String): RequestPreset = RequestPreset(
        id = id,
        name = name,
        label = label.trim(),
        url = url.trim(),
        method = method,
        headers = headers.filter { it.name.isNotBlank() }.map { it.name.trim() to it.value },
        bodyText = bodyText,
        modeOption = modeOption.name,
        concurrency = concurrencyText.toIntOrNull() ?: LoadTestFormMapper.DEFAULT_CONCURRENCY,
        targetRps = targetRpsText.toDoubleOrNull() ?: LoadTestFormMapper.DEFAULT_TARGET_RPS,
        rampStartRps = rampStartRpsText.toDoubleOrNull() ?: LoadTestFormMapper.DEFAULT_RAMP_START_RPS,
        rampTargetRps = rampTargetRpsText.toDoubleOrNull() ?: LoadTestFormMapper.DEFAULT_TARGET_RPS,
        rampUpSec = rampUpSecText.toLongOrNull() ?: LoadTestFormMapper.DEFAULT_RAMP_UP_SEC,
        steps = steps.mapNotNull { step ->
            val atSec = step.atSec.trim().toLongOrNull()
            val rps = step.rps.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            if (atSec != null && rps != null) PresetStep(atSec = atSec, rps = rps) else null
        },
        maxConcurrency = maxConcurrencyText.toIntOrNull() ?: LoadTestFormMapper.DEFAULT_MAX_CONCURRENCY,
        stopOption = stopOption.name,
        durationSec = durationSecText.toLongOrNull() ?: LoadTestFormMapper.DEFAULT_DURATION_SEC,
        totalRequests = totalRequestsText.toLongOrNull() ?: LoadTestFormMapper.DEFAULT_TOTAL_REQUESTS,
        warmupSec = warmupSecText.toLongOrNull() ?: 0L,
        httpVersion = httpVersion,
        keepAlive = keepAlive,
        compression = compression,
        followRedirects = followRedirects,
        allowInsecureTls = allowInsecureTls,
        pipeliningFactor = pipeliningText.toIntOrNull() ?: 1,
        ioThreads = ioThreadsText.toIntOrNull() ?: LoadTestFormMapper.DEFAULT_IO_THREADS,
        connectTimeoutMs = connectTimeoutMsText.toLongOrNull() ?: LoadTestFormMapper.DEFAULT_CONNECT_TIMEOUT_MS,
        requestTimeoutMs = requestTimeoutMsText.toLongOrNull() ?: LoadTestFormMapper.DEFAULT_REQUEST_TIMEOUT_MS,
        autoStopOnError = autoStopOnError,
        maxErrorRatePct = maxErrorRatePctText.toDoubleOrNull()?.takeIf { it.isFinite() }
            ?: LoadTestFormMapper.DEFAULT_MAX_ERROR_RATE_PCT,
    )

    fun selectPreset(presetId: String) {
        _uiState.update { state ->
            if (state.presets.any { it.id == presetId }) {
                state.copy(selectedPresetId = presetId)
            } else {
                state
            }
        }
    }

    fun saveCurrentAsPreset() {
        val form = _uiState.value.form.normalizeBounds()
        val name = form.presetNameText.trim().ifEmpty { form.label.trim().ifEmpty { form.url.trim().take(36) } }
        if (name.isEmpty()) return

        val preset = form.toRequestPreset(
            id = "preset-${clockEpochMs()}-${nextRowId++}",
            name = name,
        )
        val updated = listOf(preset) + _uiState.value.presets.filterNot { it.name == name }
        _uiState.update {
            it.copy(
                presets = updated,
                selectedPresetId = preset.id,
                form = form.copy(presetNameText = ""),
            )
        }
        scope.launch {
            presetsMutex.withLock {
                historyStore.savePresets(_uiState.value.presets)
                    .onSuccess { postBanner(BannerSeverity.SUCCESS, BannerMessageKey.PRESET_SAVED) }
                    .onFailure { postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, it.message) }
            }
        }
    }

    fun updatePreset(presetId: String) {
        val currentPresets = _uiState.value.presets
        val existingIndex = currentPresets.indexOfFirst { it.id == presetId }
        if (existingIndex < 0) return

        val existing = currentPresets[existingIndex]
        val form = _uiState.value.form.normalizeBounds()
        val targetName = form.presetNameText.trim().ifEmpty { existing.name }
        val replacement = form.toRequestPreset(id = existing.id, name = targetName)
        val updated = buildList(currentPresets.size) {
            currentPresets.forEachIndexed { idx, preset ->
                if (idx == existingIndex) {
                    add(replacement)
                } else if (preset.name != targetName) {
                    add(preset)
                }
            }
        }
        _uiState.update {
            it.copy(
                presets = updated,
                selectedPresetId = replacement.id,
                form = form.copy(presetNameText = ""),
            )
        }
        scope.launch {
            presetsMutex.withLock {
                historyStore.savePresets(_uiState.value.presets)
                    .onSuccess { postBanner(BannerSeverity.SUCCESS, BannerMessageKey.PRESET_UPDATED) }
                    .onFailure { postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, it.message) }
            }
        }
    }

    fun applyPreset(presetId: String) {
        val preset = _uiState.value.presets.firstOrNull { it.id == presetId } ?: return
        val modeOption = LoadModeOption.entries.firstOrNull { it.name == preset.modeOption } ?: LoadModeOption.CLOSED_LOOP
        val stopOption = StopConditionOption.entries.firstOrNull { it.name == preset.stopOption } ?: StopConditionOption.DURATION
        _uiState.update {
            val restoredSteps = if (preset.steps.isNotEmpty()) {
                preset.steps.map { step ->
                    StepRow(
                        id = nextRowId++,
                        atSec = step.atSec.toString(),
                        rps = step.rps.formatCleanBound(),
                    )
                }
            } else {
                it.form.steps
            }
            it.copy(
                selectedPresetId = preset.id,
                form = it.form.copy(
                    label = preset.label,
                    url = preset.url,
                    method = preset.method,
                    headers = preset.headers.map { [k, v] -> HeaderRow(id = nextRowId++, name = k, value = v) },
                    bodyText = preset.bodyText,
                    modeOption = modeOption,
                    concurrencyText = preset.concurrency.toString(),
                    targetRpsText = preset.targetRps.formatCleanBound(),
                    rampStartRpsText = preset.rampStartRps.formatCleanBound(),
                    rampTargetRpsText = preset.rampTargetRps.formatCleanBound(),
                    rampUpSecText = preset.rampUpSec.toString(),
                    steps = restoredSteps,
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
                    ioThreadsText = preset.ioThreads.toString(),
                    connectTimeoutMsText = preset.connectTimeoutMs.toString(),
                    requestTimeoutMsText = preset.requestTimeoutMs.toString(),
                    autoStopOnError = preset.autoStopOnError,
                    maxErrorRatePctText = preset.maxErrorRatePct.formatCleanBound(),
                    presetNameText = "",
                    fieldErrors = emptyMap(),
                )
            )
        }
        postBanner(BannerSeverity.INFO, BannerMessageKey.PRESET_APPLIED)
    }

    fun deletePreset(presetId: String) {
        val currentPresets = _uiState.value.presets
        val deletedIndex = currentPresets.indexOfFirst { it.id == presetId }
        if (deletedIndex < 0) return

        val updated = currentPresets.filterNot { it.id == presetId }
        _uiState.update { state ->
            val nextSelected = if (state.selectedPresetId == presetId) {
                updated.getOrNull(deletedIndex.coerceAtMost(updated.lastIndex))?.id
            } else {
                state.selectedPresetId
            }
            state.copy(presets = updated, selectedPresetId = nextSelected)
        }
        scope.launch {
            presetsMutex.withLock {
                historyStore.savePresets(_uiState.value.presets)
                    .onSuccess { postBanner(BannerSeverity.INFO, BannerMessageKey.PRESET_DELETED) }
                    .onFailure { postBanner(BannerSeverity.ERROR, BannerMessageKey.STORAGE_FAILED, it.message) }
            }
        }
    }

    fun startTest() {
        if (_uiState.value.isRunning) return

        val normalizedForm = _uiState.value.form.normalizeBounds()
        _uiState.update { it.copy(form = normalizedForm) }

        val spec = buildSpecFromForm(normalizedForm)
        if (spec == null) {
            postBanner(BannerSeverity.WARNING, BannerMessageKey.VALIDATION_FAILED)
            return
        }

        when (val sessionResult = LoadTestSession.create(spec = spec, scope = scope, clockEpochMs = clockEpochMs)) {
            is ValidationResult.Invalid -> {
                val mapped = LinkedHashMap<String, FormFieldError>()
                for ((val field, val code) in sessionResult.errors) {
                    mapped[field] = FormFieldError(
                        kind = FormErrorKind.VALIDATION_ERROR,
                        code = code,
                    )
                }
                _uiState.update {
                    it.copy(
                        form = it.form.copy(fieldErrors = mapped),
                    )
                }
                postBanner(BannerSeverity.WARNING, BannerMessageKey.VALIDATION_FAILED)
            }
            is ValidationResult.Valid -> {
                val session = sessionResult.value
                cancelCollectors()
                dismissBanner()
                activeSession = session
                activeRunSummary = spec.formatConfigSummary()

                _uiState.update {
                    it.copy(
                        form = it.form.copy(fieldErrors = emptyMap()),
                        sessionState = SessionState.Preparing,
                        liveMetrics = LiveMetricsSnapshot.EMPTY,
                        liveChartPoints = emptyList(),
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

    internal fun buildSpecFromForm(form: LoadTestFormState): LoadTestSpec? {
        return when (val result = LoadTestFormMapper.buildSpec(form, capabilities)) {
            is SpecBuildResult.Success -> result.spec
            is SpecBuildResult.Failure -> {
                _uiState.update { it.copy(form = it.form.copy(fieldErrors = result.fieldErrors)) }
                null
            }
        }
    }

    private fun handleSessionState(state: SessionState) {
        if (state is SessionState.Completed) {
            val report = state.report
            val runSummary = activeRunSummary
            cancelCollectors()
            activeSession = null
            // Expose completed report and terminal live metrics immediately so UI never trails collector cancellation.
            val finalSnapshot = LiveMetricsSnapshot(
                elapsedMs = report.elapsedMs,
                totalRequests = report.totalRequests,
                successCount = report.successCount,
                errorCount = report.errorCount,
                totalWireBytesRead = report.totalWireBytesRead,
                totalBodyBytesRead = report.totalBodyBytesRead,
                currentRps = report.rps.avg,
                currentWireBytesPerSec = report.wireBytesPerSec?.avg,
                currentBodyBytesPerSec = report.bodyBytesPerSec.avg,
                errorRate = report.errorRate,
                avgLatencyNs = report.latency.avgNs,
                p50LatencyNs = report.latency.p50Ns,
                p95LatencyNs = report.latency.p95Ns,
                p99LatencyNs = report.latency.p99Ns,
            )
            _uiState.update { current ->
                current.copy(
                    sessionState = state,
                    activeReport = report,
                    activeConfigSummary = runSummary,
                    liveMetrics = finalSnapshot,
                    liveChartPoints = appendLiveChartPoint(current.liveChartPoints, finalSnapshot),
                )
            }
            scope.launch {
                historyMutex.withLock {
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
                                )
                            }
                            postBanner(BannerSeverity.WARNING, BannerMessageKey.STORAGE_FAILED, err.message)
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
        _uiState.update { state ->
            state.copy(
                liveMetrics = snapshot,
                liveChartPoints = appendLiveChartPoint(state.liveChartPoints, snapshot),
            )
        }
    }

    private fun appendLiveChartPoint(
        existing: List<LiveChartPoint>,
        snapshot: LiveMetricsSnapshot,
    ): List<LiveChartPoint> {
        if (snapshot.elapsedMs <= 0L && snapshot.totalRequests == 0L) return existing
        val point = LiveChartPoint(
            elapsedMs = snapshot.elapsedMs,
            rps = snapshot.currentRps,
            p50Ms = snapshot.p50LatencyNs.toDouble() / NS_PER_MS,
            p95Ms = snapshot.p95LatencyNs.toDouble() / NS_PER_MS,
            p99Ms = snapshot.p99LatencyNs.toDouble() / NS_PER_MS,
        )
        val last = existing.lastOrNull()
        if (last != null && last.elapsedMs == point.elapsedMs) return existing
        val next = existing + point
        return if (next.size > MAX_LIVE_CHART_POINTS) next.drop(next.size - MAX_LIVE_CHART_POINTS) else next
    }

    fun openHistoryReport(reportId: String) {
        (val report, val configSummary) = _uiState.value.history.firstOrNull { it.report.id == reportId } ?: return
        _uiState.update {
            it.copy(
                activeReport = report,
                activeConfigSummary = configSummary,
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
            )
        }
        postBanner(BannerSeverity.INFO, BannerMessageKey.BASELINE_SET)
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
            historyMutex.withLock {
                historyStore.deleteReport(_uiState.value.history, reportId)
                    .onSuccess { updated ->
                        _uiState.update { state ->
                            val deletedActive = state.activeReport?.id == reportId
                            val nextActive = if (deletedActive) updated.firstOrNull()?.report else state.activeReport
                            val nextActiveSummary = if (deletedActive) updated.firstOrNull()?.configSummary else state.activeConfigSummary
                            val nextBaseline = if (state.baselineReportId == reportId) null else state.baselineReportId
                            val nextCurrent = if (state.compareCurrentReportId == reportId) updated.firstOrNull()?.report?.id else state.compareCurrentReportId
                            state.copy(
                                history = updated,
                                activeReport = nextActive,
                                activeConfigSummary = nextActiveSummary,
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
    }

    fun buildExportContent(report: LoadTestReport, format: ExportFormat): String = when (format) {
        ExportFormat.HGRM -> ReportExporter.toHgrm(report)
        ExportFormat.CSV -> ReportExporter.toCsv(report)
        ExportFormat.JSON -> {
            (val activeReport, val activeConfigSummary, val history) = _uiState.value
            val summary = history.firstOrNull { it.report.id == report.id }?.configSummary
                ?: if (activeReport?.id == report.id) activeConfigSummary else null
            historyStore.exportReportJson(report, configSummary = summary)
        }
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
            historyMutex.withLock {
                historyStore.importJson(_uiState.value.history, rawJson)
                    .onSuccess { [merged, count] ->
                        _uiState.update { state ->
                            val nextActive = state.activeReport ?: merged.firstOrNull()?.report
                            val nextActiveSummary = if (state.activeReport == null) {
                                merged.firstOrNull()?.configSummary
                            } else {
                                state.activeConfigSummary
                            }
                            val nextBaseline = state.baselineReportId ?: merged.getOrNull(1)?.report?.id
                            val nextCurrent = state.compareCurrentReportId ?: merged.firstOrNull()?.report?.id
                            state.copy(
                                history = merged,
                                activeReport = nextActive,
                                activeConfigSummary = nextActiveSummary,
                                baselineReportId = nextBaseline,
                                compareCurrentReportId = nextCurrent,
                                activeDiff = computeDiff(merged, nextBaseline, nextCurrent),
                                transferDialog = null,
                            )
                        }
                        postBanner(BannerSeverity.SUCCESS, BannerMessageKey.IMPORTED, count.toString())
                    }
                    .onFailure { err ->
                        postBanner(BannerSeverity.ERROR, BannerMessageKey.IMPORT_FAILED, err.message ?: "Invalid JSON")
                    }
            }
        }
    }

    fun notifyCopied() {
        postBanner(BannerSeverity.INFO, BannerMessageKey.COPIED)
    }

    fun close() {
        bannerDismissJob?.cancel()
        bannerDismissJob = null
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
        val banner = FeedbackBanner(
            severity = severity,
            messageKey = key,
            argument = argument,
            id = nextBannerId++,
        )
        isBannerAutoDismissPaused = false
        _uiState.update { it.copy(banner = banner) }
        scheduleBannerDismiss(banner)
    }

    private fun scheduleBannerDismiss(banner: FeedbackBanner) {
        bannerDismissJob?.cancel()
        bannerDismissJob = null
        val durationMs = bannerAutoDismissMs(banner.severity)
        if (durationMs <= 0L || isBannerAutoDismissPaused) return
        val bannerId = banner.id
        bannerDismissJob = scope.launch {
            delay(durationMs.milliseconds)
            _uiState.update { current ->
                if (current.banner?.id == bannerId) current.copy(banner = null) else current
            }
            bannerDismissJob = null
        }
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

    internal companion object {
        const val MAX_LIVE_CHART_POINTS = 180
        private const val NS_PER_MS = 1_000_000.0
        const val TOAST_DURATION_SHORT_MS = 3_000L
        const val TOAST_DURATION_WARNING_MS = 5_000L
        const val TOAST_DURATION_ERROR_MS = 6_000L
        const val DEFAULT_DURATION_SEC = LoadTestFormMapper.DEFAULT_DURATION_SEC
        const val DEFAULT_TOTAL_REQUESTS = LoadTestFormMapper.DEFAULT_TOTAL_REQUESTS

        internal fun defaultBannerDismissMs(severity: BannerSeverity): Long = when (severity) {
            BannerSeverity.INFO, BannerSeverity.SUCCESS -> TOAST_DURATION_SHORT_MS
            BannerSeverity.WARNING -> TOAST_DURATION_WARNING_MS
            BannerSeverity.ERROR -> TOAST_DURATION_ERROR_MS
        }

        internal fun sanitizeIntInput(raw: String, min: Int, max: Int): String =
            LoadTestFormMapper.sanitizeIntInput(raw, min, max)

        internal fun sanitizeLongInput(raw: String, min: Long, max: Long): String =
            LoadTestFormMapper.sanitizeLongInput(raw, min, max)

        internal fun sanitizeDecimalInput(raw: String, min: Double, max: Double): String =
            LoadTestFormMapper.sanitizeDecimalInput(raw, min, max)
    }
}
