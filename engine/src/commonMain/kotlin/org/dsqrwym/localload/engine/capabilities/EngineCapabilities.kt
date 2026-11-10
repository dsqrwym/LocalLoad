package org.dsqrwym.localload.engine.capabilities

import org.dsqrwym.localload.engine.driver.PlatformLoadDriver

public enum class EngineLimitation {
    BROWSER_CORS_RESTRICTED,
    BROWSER_CONNECTION_LIMIT,
    BROWSER_FORBIDDEN_HEADERS,
    SYSTEM_MANAGED_HTTP_VERSION,
}

public data class EngineCapabilities(
    public val engineName: String,
    public val supportsKeepAlive: Boolean,
    public val supportsCompressionControl: Boolean,
    public val supportsHttpVersionSelection: Boolean,
    public val supportsHttp2: Boolean,
    public val supportsPipelining: Boolean,
    public val supportsInsecureTls: Boolean,
    public val supportsExactConcurrency: Boolean,
    public val supportsExactByteCounts: Boolean,
    public val limitations: List<EngineLimitation> = emptyList(),
)

public enum class RequestErrorKind {
    CONNECT_TIMEOUT,
    REQUEST_TIMEOUT,
    CONNECTION_REFUSED,
    CONNECTION_RESET,
    TLS_ERROR,
    DNS_ERROR,
    PROTOCOL_ERROR,
    OTHER,
}

public fun currentEngineCapabilities(): EngineCapabilities = PlatformLoadDriver().capabilities
