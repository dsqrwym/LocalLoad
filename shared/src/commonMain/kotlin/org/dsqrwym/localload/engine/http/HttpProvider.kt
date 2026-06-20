package org.dsqrwym.localload.engine.http

import io.ktor.client.*
import io.ktor.client.plugins.*

expect class HttpProvider(httpConfig: HttpConfig, concurrency: Int = Int.MAX_VALUE) {
    val capabilities: HttpProviderCapabilities
    val client: HttpClient
    fun close()
}

internal fun HttpClientConfig<*>.installCommonConfig(httpConfig: HttpConfig) {
    followRedirects = httpConfig.followRedirects
    install(HttpTimeout) {
        connectTimeoutMillis = httpConfig.connectTimeoutMs
        requestTimeoutMillis = httpConfig.requestTimeoutMs
    }
}