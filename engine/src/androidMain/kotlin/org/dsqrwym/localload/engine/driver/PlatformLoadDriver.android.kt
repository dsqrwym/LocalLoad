package org.dsqrwym.localload.engine.driver

import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.PreparedRequestSpec

internal actual class PlatformLoadDriver actual constructor() : LoadDriver {
    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = "Netty 4 (Android NIO)",
        supportsKeepAlive = true,
        supportsCompressionControl = true,
        supportsHttpVersionSelection = true,
        supportsHttp2 = true,
        supportsPipelining = true,
        supportsInsecureTls = true,
        supportsExactConcurrency = true,
        supportsExactByteCounts = true,
        limitations = emptyList(),
    )

    override suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        error("Netty Android load driver will be implemented in M2.")
    }
}
