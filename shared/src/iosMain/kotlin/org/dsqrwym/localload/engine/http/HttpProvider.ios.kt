package org.dsqrwym.localload.engine.http

import io.ktor.client.*
import io.ktor.client.engine.darwin.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData

actual class HttpProvider actual constructor(val httpConfig: HttpConfig, concurrency: Int) {
    actual val capabilities: HttpProviderCapabilities =
        object : HttpProviderCapabilities {
            override val supportsKeepAlive = true
            override val supportsCompressionControl = true
            override val supportsHttpVersionSelection = false // Darwin engine has limited control over version per request
        }

    actual val client: HttpClient = HttpClient(Darwin) {
        installCommonConfig(httpConfig)

        defaultRequest {
            if (!httpConfig.keepAlive) {
                header("Connection", "close")
            }
            if (!httpConfig.compression) {
                header("Accept-Encoding", "identity")
            }
        }

        engine {
            configureSession {
                HTTPMaximumConnectionsPerHost = concurrency.toLong()
                requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
                // iOS uses NSURLSession, which manages connection pooling and compression automatically.
            }
        }
    }

    actual fun close() {
        client.close()
    }
}