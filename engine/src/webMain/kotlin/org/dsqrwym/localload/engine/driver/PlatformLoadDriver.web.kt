package org.dsqrwym.localload.engine.driver

import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.config.PreparedRequestSpec

internal actual class PlatformLoadDriver actual constructor() : LoadDriver {
    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = "Browser Fetch",
        supportsKeepAlive = false,
        supportsCompressionControl = false,
        supportsHttpVersionSelection = false,
        supportsHttp2 = false,
        supportsPipelining = false,
        supportsInsecureTls = false,
        supportsExactConcurrency = false,
        supportsExactByteCounts = true,
        limitations = listOf(
            EngineLimitation.BROWSER_CORS_RESTRICTED,
            EngineLimitation.BROWSER_CONNECTION_LIMIT,
            EngineLimitation.BROWSER_FORBIDDEN_HEADERS,
        ),
    )

    override suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        error("Browser Fetch load driver will be implemented in M3.")
    }
}
