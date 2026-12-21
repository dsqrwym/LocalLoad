package org.dsqrwym.localload.engine.session

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.*
import org.dsqrwym.localload.engine.driver.LoadDriver
import org.dsqrwym.localload.engine.driver.StopSignal
import org.dsqrwym.localload.engine.driver.createPlatformLoadDriver
import org.dsqrwym.localload.engine.metrics.LiveMetricsSnapshot
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.MetricsEngine
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

public enum class SessionFailureKind {
    VALIDATION_ERROR,
    DRIVER_INIT_ERROR,
    UNEXPECTED_ERROR,
}

public sealed interface SessionState {
    public data object Idle : SessionState
    public data object Preparing : SessionState
    public data class WarmingUp(
        public val elapsedMs: Long,
        public val totalWarmupMs: Long,
    ) : SessionState

    public data class Running(public val elapsedMs: Long) : SessionState
    public data object Stopping : SessionState
    public data class Completed(public val report: LoadTestReport) : SessionState
    public data class Failed(
        public val errorKind: SessionFailureKind,
        public val message: String,
    ) : SessionState

    public data object Cancelled : SessionState
}

/**
 * 一次性压测会话：每次压测创建独立实例，状态严格单向流转，严禁跨次复用。
 */
@OptIn(ExperimentalAtomicApi::class)
public class LoadTestSession private constructor(
    private val validated: ValidatedLoadTestSpec,
    private val driver: LoadDriver,
    private val scope: CoroutineScope,
    runId: String,
    startedAtEpochMs: Long,
) {
    private val spec: LoadTestSpec = validated.spec
    private val metrics = MetricsEngine(
        spec = spec,
        engineName = driver.capabilities.engineName,
        startedAtEpochMs = startedAtEpochMs,
        runId = runId,
        supportsWireByteCounts = driver.capabilities.supportsWireByteCounts,
        initialRecordingActive = false,
    )
    private val stopSignal = StopSignal()
    private val started = AtomicBoolean(false)
    private val userCancelled = AtomicBoolean(false)
    private val warmupFinishedFlag = AtomicBoolean(false)

    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    public val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _liveMetrics = MutableStateFlow(LiveMetricsSnapshot.EMPTY)
    public val liveMetrics: StateFlow<LiveMetricsSnapshot> = _liveMetrics.asStateFlow()

    public val capabilities: EngineCapabilities
        get() = driver.capabilities

    public fun start() {
        if (!started.compareAndSet(expectedValue = false, newValue = true)) return

        scope.launch {
            runSession()
        }
    }

    public fun stop() {
        userCancelled.store(true)
        stopSignal.requestStop()
        val current = _state.value
        if (
            current is SessionState.Preparing ||
            current is SessionState.WarmingUp ||
            current is SessionState.Running
        ) {
            _state.value = SessionState.Stopping
        }
    }

    public suspend fun awaitCompletion(): SessionState = _state.first {
        it is SessionState.Completed || it is SessionState.Failed || it is SessionState.Cancelled
    }

    private suspend fun runSession() {
        _state.value = SessionState.Preparing

        val sessionStartMark = TimeSource.Monotonic.markNow()
        val measurementStartMark = AtomicReference<TimeMark?>(null)
        val durationTimerJob = AtomicReference<Job?>(null)
        var samplerJob: Job? = null
        val durationTriggered = AtomicBoolean(false)
        val thresholdTriggered = AtomicBoolean(false)
        val stopElapsedMs = AtomicLong(-1L)

        fun markMeasurementStopped() {
            val _ = measurementStartMark.load()?.let { mark ->
                stopElapsedMs.compareAndSet(expectedValue = -1L, newValue = mark.elapsedNow().inWholeMilliseconds)
            }
        }

        fun startMeasurementPhase() {
            // Single-entry guaranteed by warmupFinishedFlag.compareAndSet in onWarmupFinished.
            measurementStartMark.store(TimeSource.Monotonic.markNow())
            metrics.markWarmupFinished()
            if (!stopSignal.isStopped) {
                _state.value = SessionState.Running(elapsedMs = 0L)
            }
            val stopCondition = spec.stopCondition
            if (stopCondition is StopCondition.Duration && durationTimerJob.load() == null) {
                val timer = scope.launch {
                    delay(stopCondition.durationMs.milliseconds)
                    markMeasurementStopped()
                    durationTriggered.store(true)
                    stopSignal.requestStop()
                }
                if (!durationTimerJob.compareAndSet(expectedValue = null, newValue = timer)) {
                    timer.cancel()
                }
            }
        }

        val onWarmupFinished: () -> Unit = {
            if (warmupFinishedFlag.compareAndSet(expectedValue = false, newValue = true)) {
                startMeasurementPhase()
            }
        }

        try {
            if (spec.warmupMs > 0L) {
                _state.value = SessionState.WarmingUp(elapsedMs = 0L, totalWarmupMs = spec.warmupMs)
            } else {
                // Keep Preparing until the driver finishes EventLoop/SSL/template init and calls onWarmupFinished().
                _state.value = SessionState.Preparing
            }

            samplerJob = scope.launch {
                while (isActive && !stopSignal.isStopped) {
                    delay(spec.sampleIntervalMs.milliseconds)
                    if (stopSignal.isStopped) break

                    val measureMark = measurementStartMark.load()
                    if (measureMark == null) {
                        if (!stopSignal.isStopped && spec.warmupMs > 0L) {
                            val warmupElapsed = sessionStartMark.elapsedNow().inWholeMilliseconds
                            _state.value = SessionState.WarmingUp(
                                elapsedMs = warmupElapsed.coerceAtMost(spec.warmupMs),
                                totalWarmupMs = spec.warmupMs,
                            )
                        }
                    } else {
                        val elapsedMs = measureMark.elapsedNow().inWholeMilliseconds
                        val snapshot = metrics.sample(elapsedMs)
                        if (stopSignal.isStopped) break
                        _liveMetrics.value = snapshot
                        _state.value = SessionState.Running(elapsedMs)
                        if (
                            spec.thresholds.autoStopOnError &&
                            snapshot.totalRequests > 0L &&
                            snapshot.errorRate > spec.thresholds.maxErrorRate
                        ) {
                            markMeasurementStopped()
                            thresholdTriggered.store(true)
                            stopSignal.requestStop()
                        }
                    }
                }
            }

            driver.execute(
                spec = validated.prepared,
                sink = metrics,
                onWarmupFinished = onWarmupFinished,
                stopSignal = stopSignal,
            )
            markMeasurementStopped()

            samplerJob.cancelAndJoin()
            durationTimerJob.load()?.cancel()

            _state.value = SessionState.Stopping
            val finalElapsedMs = stopElapsedMs.load().takeIf { it >= 0L }
                ?: (measurementStartMark.load()?.elapsedNow()?.inWholeMilliseconds ?: 0L)

            val isCancelled = userCancelled.load() && !durationTriggered.load() && !thresholdTriggered.load()
            if (isCancelled) {
                _state.value = SessionState.Cancelled
            } else {
                val report = metrics.buildReport(finalElapsedMs)
                _liveMetrics.value = LiveMetricsSnapshot(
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
                _state.value = SessionState.Completed(report)
            }
        } catch (e: CancellationException) {
            _state.value = SessionState.Cancelled
            throw e
        } catch (e: Throwable) {
            _state.value = SessionState.Failed(
                errorKind = SessionFailureKind.UNEXPECTED_ERROR,
                message = e.message ?: e::class.simpleName ?: "Unknown error",
            )
        } finally {
            samplerJob?.cancel()
            durationTimerJob.load()?.cancel()
            stopSignal.requestStop()
        }
    }

    public companion object {
        private val runSequence = AtomicLong(1L)

        public fun create(
            spec: LoadTestSpec,
            scope: CoroutineScope,
            clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
        ): ValidationResult<LoadTestSession> = when (val result = SpecValidator.validate(spec)) {
            is ValidationResult.Valid -> ValidationResult.Valid(create(result.value, scope, clockEpochMs))
            is ValidationResult.Invalid -> result
        }

        public fun create(
            validated: ValidatedLoadTestSpec,
            scope: CoroutineScope,
            clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
        ): LoadTestSession {
            val epochMs = clockEpochMs()
            val seq = runSequence.fetchAndAdd(1L)
            return LoadTestSession(
                validated = validated,
                driver = createPlatformLoadDriver(),
                scope = scope,
                runId = "run-$epochMs-$seq",
                startedAtEpochMs = epochMs,
            )
        }

        internal fun createWithDriver(
            validated: ValidatedLoadTestSpec,
            driver: LoadDriver,
            scope: CoroutineScope,
            runId: String,
            startedAtEpochMs: Long,
        ): LoadTestSession = LoadTestSession(
            validated = validated,
            driver = driver,
            scope = scope,
            runId = runId,
            startedAtEpochMs = startedAtEpochMs,
        )
    }
}
