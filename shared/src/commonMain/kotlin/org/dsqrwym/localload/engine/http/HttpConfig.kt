package org.dsqrwym.localload.engine.http

data class HttpConfig(
    val version: HttpVersion = HttpVersion.HTTP2,
    /**
     * 连接超时时间（毫秒）
     */
    val connectTimeoutMs: Long = 3_000,
    /**
     * 请求超时时间（毫秒）
     */
    val requestTimeoutMs: Long = 3_000,
    /**
     * 是否跟随重定向
     */
    val followRedirects: Boolean = false,
    /**
     * 复用 TCP 连接
     */
    val keepAlive: Boolean = true,
    /**
     * 空闲 TCP 连接在池中的最长存活时间（毫秒）
     */
    val keepAliveDurationMs: Long = 10_000,
    /**
     * 是否允许服务器返回 gzip/deflate/br 压缩响应
     */
    val compression: Boolean = false,
)