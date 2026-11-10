package org.dsqrwym.localload.engine.driver

import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.config.PreparedRequestSpec

internal actual class PlatformLoadDriver actual constructor() : LoadDriver {
    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = "Darwin NSURLSession",
        supportsKeepAlive = true,
        supportsCompressionControl = true,
        supportsHttpVersionSelection = false,
        supportsHttp2 = true,
        supportsPipelining = false,
        supportsInsecureTls = true,
        supportsExactConcurrency = true,
        supportsExactByteCounts = true,
        limitations = listOf(EngineLimitation.SYSTEM_MANAGED_HTTP_VERSION),
    )

    override suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        error("Darwin NSURLSession load driver will be implemented in M3.")
    }
}
