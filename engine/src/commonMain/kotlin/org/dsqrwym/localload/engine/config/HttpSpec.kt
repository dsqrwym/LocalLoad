package org.dsqrwym.localload.engine.config

public enum class HttpMethod {
    GET,
    POST,
    PUT,
    PATCH,
    DELETE,
    HEAD,
    OPTIONS,
}

public enum class HttpVersion {
    AUTO,
    HTTP_1_1,
    HTTP_2,
}

public data class HttpOptions(
    public val version: HttpVersion = HttpVersion.HTTP_1_1,
    public val connectTimeoutMs: Long = EngineConstants.DEFAULT_CONNECT_TIMEOUT_MS,
    public val requestTimeoutMs: Long = EngineConstants.DEFAULT_REQUEST_TIMEOUT_MS,
    public val keepAlive: Boolean = true,
    public val keepAliveDurationMs: Long = EngineConstants.DEFAULT_KEEP_ALIVE_DURATION_MS,
    public val compression: Boolean = false,
    public val followRedirects: Boolean = false,
    public val allowInsecureTls: Boolean = false,
    public val pipeliningFactor: Int = 1,
)
