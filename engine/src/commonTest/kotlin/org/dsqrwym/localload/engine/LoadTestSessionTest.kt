package org.dsqrwym.localload.engine

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.StopThresholds
import org.dsqrwym.localload.engine.config.ValidatedLoadTestSpec
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.driver.LoadDriver
import org.dsqrwym.localload.engine.driver.MetricsSink
import org.dsqrwym.localload.engine.driver.StopSignal
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class LoadTestSessionTest {
    private val fakeCapabilities = EngineCapabilities(
        engineName = "FakeDriver",
        supportsKeepAlive = true,
        supportsCompressionControl = true,
        supportsHttpVersionSelection = true,
        supportsHttp2 = true,
        supportsPipelining = true,
        supportsConnectTimeout = true,
        supportsInsecureTls = true,
        supportsExactConcurrency = true,
        supportsWireByteCounts = true,
    )

    private fun validated(spec: LoadTestSpec): ValidatedLoadTestSpec {
        return assertIs<ValidationResult.Valid<ValidatedLoadTestSpec>>(SpecValidator.validate(spec)).value
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun runsWarmupThenMeasurementAndCompletesWithReport() = runTest {
        val observedStates = mutableListOf<SessionState>()
        val driver = object : LoadDriver {
            override val capabilities = fakeCapabilities
            override suspend fun execute(
                spec: PreparedRequestSpec,
                sink: MetricsSink,
                onWarmupFinished: () -> Unit,
                stopSignal: StopSignal,
            ) {
                sink.onWireBytesRead(100L)
                sink.onSuccess(latencyNs = 5_000_000L, statusCode = 200, bodyBytesRead = 10L) // warmup
                onWarmupFinished()
                sink.onWireBytesRead(120L)
                sink.onSuccess(latencyNs = 200_000L, statusCode = 200, bodyBytesRead = 50L)
                sink.onWireBytesRead(130L)
                sink.onSuccess(latencyNs = 400_000L, statusCode = 200, bodyBytesRead = 50L)
            }
        }

        val session = LoadTestSession.createWithDriver(
            validated = validated(
                LoadTestSpec(
                    url = "http://127.0.0.1:8080/ok",
                    warmupMs = 50L,
                    stopCondition = StopCondition.TotalRequests(2L),
                )
            ),
            driver = driver,
            scope = this,
            runId = "session-ok",
            startedAtEpochMs = 1_000L,
        )
        val collectorJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            session.state.collect { observedStates.add(it) }
        }

        session.start()
        session.start() // idempotent
        val terminal = session.awaitCompletion()
        collectorJob.cancel()

        val completed = assertIs<SessionState.Completed>(terminal)
        assertEquals(2L, completed.report.totalRequests)
        assertEquals(250L, completed.report.totalWireBytesRead)
        assertEquals(100L, completed.report.totalBodyBytesRead)
        assertTrue(observedStates.any { it is SessionState.WarmingUp })
        assertTrue(observedStates.any { it is SessionState.Running })
        assertTrue(observedStates.last() is SessionState.Completed)
    }

    @Test
    fun manualStopTransitionsToCancelled() = runTest {
        val driver = object : LoadDriver {
            override val capabilities = fakeCapabilities
            override suspend fun execute(
                spec: PreparedRequestSpec,
                sink: MetricsSink,
                onWarmupFinished: () -> Unit,
                stopSignal: StopSignal,
            ) {
                onWarmupFinished()
                stopSignal.awaitStop()
            }
        }

        val session = LoadTestSession.createWithDriver(
            validated = validated(
                LoadTestSpec(
                    url = "http://127.0.0.1:8080/cancel",
                    stopCondition = StopCondition.Duration(10_000L),
                )
            ),
            driver = driver,
            scope = this,
            runId = "session-cancel",
            startedAtEpochMs = 2_000L,
        )
        session.start()
        delay(50.milliseconds)
        session.stop()
        session.stop() // idempotent

        assertEquals(SessionState.Cancelled, session.awaitCompletion())
    }

    @Test
    fun autoStopOnErrorThresholdCompletesSession() = runTest {
        val driver = object : LoadDriver {
            override val capabilities = fakeCapabilities
            override suspend fun execute(
                spec: PreparedRequestSpec,
                sink: MetricsSink,
                onWarmupFinished: () -> Unit,
                stopSignal: StopSignal,
            ) {
                onWarmupFinished()
                while (!stopSignal.isStopped) {
                    sink.onError(latencyNs = 100_000L, errorKind = RequestErrorKind.CONNECTION_REFUSED)
                    delay(10.milliseconds)
                }
            }
        }

        val session = LoadTestSession.createWithDriver(
            validated = validated(
                LoadTestSpec(
                    url = "http://127.0.0.1:8080/fail",
                    stopCondition = StopCondition.Duration(30_000L),
                    sampleIntervalMs = 100L,
                    thresholds = StopThresholds(autoStopOnError = true, maxErrorRate = 0.5),
                )
            ),
            driver = driver,
            scope = this,
            runId = "session-threshold",
            startedAtEpochMs = 3_000L,
        )
        session.start()
        val terminal = session.awaitCompletion()
        val completed = assertIs<SessionState.Completed>(terminal)
        assertTrue(completed.report.errorRate > 0.5)
    }

    @Test
    fun driverFailureTransitionsToFailedState() = runTest {
        val driver = object : LoadDriver {
            override val capabilities = fakeCapabilities
            override suspend fun execute(
                spec: PreparedRequestSpec,
                sink: MetricsSink,
                onWarmupFinished: () -> Unit,
                stopSignal: StopSignal,
            ) {
                throw IllegalStateException("boom")
            }
        }

        val session = LoadTestSession.createWithDriver(
            validated = validated(LoadTestSpec(url = "http://127.0.0.1:8080/boom")),
            driver = driver,
            scope = this,
            runId = "session-fail",
            startedAtEpochMs = 4_000L,
        )
        session.start()
        val terminal = session.awaitCompletion()
        val failed = assertIs<SessionState.Failed>(terminal)
        assertEquals("boom", failed.message)
    }
}
