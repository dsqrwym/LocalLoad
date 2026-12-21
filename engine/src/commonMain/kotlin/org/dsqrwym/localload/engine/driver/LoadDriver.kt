package org.dsqrwym.localload.engine.driver

import kotlinx.coroutines.CompletableDeferred
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
internal class StopSignal {
    private val stopped = AtomicBoolean(false)
    private val deferred = CompletableDeferred<Unit>()

    val isStopped: Boolean
        get() = stopped.load()

    fun requestStop() {
        if (stopped.compareAndSet(expectedValue = false, newValue = true)) {
            deferred.complete(Unit)
        }
    }

    suspend fun awaitStop() {
        deferred.await()
    }
}

internal interface MetricsSink {
    fun onWireBytesRead(bytes: Long) {}

    fun onSuccess(
        latencyNs: Long,
        statusCode: Int,
        bodyBytesRead: Long,
        expectedIntervalNs: Long = 0L,
    )

    fun onError(
        latencyNs: Long,
        errorKind: RequestErrorKind,
        expectedIntervalNs: Long = 0L,
    )
}

internal interface LoadDriver {
    val capabilities: EngineCapabilities

    suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    )
}

internal expect fun createPlatformLoadDriver(): LoadDriver
