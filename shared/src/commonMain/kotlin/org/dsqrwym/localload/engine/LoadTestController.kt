package org.dsqrwym.localload.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.dsqrwym.localload.engine.config.LoadTestConfig
import org.dsqrwym.localload.engine.metrics.MetricsCollector
import org.dsqrwym.localload.engine.metrics.TestReport
import org.dsqrwym.localload.engine.scheduler.Scheduler

// Controller State Model
enum class ControllerState {
    Idle,
    Starting,
    Running,
    Stopping
}

class LoadTestController(
    private val scheduler: Scheduler,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: LoadTestEngine? = null
    private var currentConfig: LoadTestConfig? = null
    var lastReport: TestReport? = null
        private set

    private val _state = MutableStateFlow(ControllerState.Idle)
    val state: StateFlow<ControllerState> = _state.asStateFlow()

    // START TEST
    fun start(config: LoadTestConfig) {
        val oldEngine = engine
        _state.value = ControllerState.Starting

        scope.launch {
            if (oldEngine != null) {
                oldEngine.stop()
                oldEngine.awaitTermination()
            }

            val newEngine = LoadTestEngine(
                config = config,
                scheduler = scheduler,
            )

            engine = newEngine
            currentConfig = config
            lastReport = null

            newEngine.start()

            scope.launch {
                newEngine.awaitTermination()
                lastReport = newEngine.metricsCollector().buildReport()
                if (engine == newEngine) {
                    engine = null
                    currentConfig = null
                }
                _state.value = ControllerState.Idle
            }

            _state.value = ControllerState.Running
        }
    }

    // STOP TEST
    fun stop() {
        val e = engine ?: return
        _state.value = ControllerState.Stopping
        e.stop()
    }

    // STATUS
    fun isRunning(): Boolean = engine != null

    fun getCurrentConfig(): LoadTestConfig? = currentConfig

    fun metricsCollector(): MetricsCollector? {
        return engine?.metricsCollector()
    }
}
