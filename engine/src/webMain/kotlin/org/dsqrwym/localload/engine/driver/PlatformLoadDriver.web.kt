package org.dsqrwym.localload.engine.driver

import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.config.PreparedRequestSpec

internal expect suspend fun executeWebFetch(
    url: String,
    method: String,
    headers: List<Pair<String, String>>,
    bodyBytes: ByteArray,
    followRedirects: Boolean,
    requestTimeoutMs: Long,
    stopSignal: StopSignal,
): SingleRequestOutcome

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
        supportsWireByteCounts = false,
        limitations = listOf(
            EngineLimitation.BROWSER_CORS_RESTRICTED,
            EngineLimitation.BROWSER_CONNECTION_LIMIT,
            EngineLimitation.BROWSER_FORBIDDEN_HEADERS,
            EngineLimitation.BROWSER_NO_WIRE_BYTE_COUNTS,
        ),
    )

    override suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        val allowedHeaders = filterFetchForbiddenHeaders(spec.normalizedHeaders)
        val methodName = spec.spec.method.name
        val allowBody = methodName != "GET" && methodName != "HEAD" && spec.bodyBytes.isNotEmpty()
        val bodyBytes = if (allowBody) spec.bodyBytes else ByteArray(0)
        val followRedirects = spec.spec.http.followRedirects
        val requestTimeoutMs = spec.spec.http.requestTimeoutMs

        CoroutineLoadRunner.execute(
            spec = spec,
            sink = sink,
            onWarmupFinished = onWarmupFinished,
            stopSignal = stopSignal,
        ) {
            executeWebFetch(
                url = spec.spec.url,
                method = methodName,
                headers = allowedHeaders,
                bodyBytes = bodyBytes,
                followRedirects = followRedirects,
                requestTimeoutMs = requestTimeoutMs,
                stopSignal = stopSignal,
            )
        }
    }
}
