@file:OptIn(ExperimentalWasmJsInterop::class)

package org.dsqrwym.localload.engine.driver

import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.toInt8Array
import org.w3c.fetch.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.Promise

private const val HTTP_OPAQUE_REDIRECT_STATUS = 302

private external interface AbortSignal : JsAny

private external class AbortController : JsAny {
    val signal: AbortSignal
    fun abort()
}

private external interface AbortableRequestInit : JsAny {
    var signal: AbortSignal?
}

private external interface ReadableStreamReadResult : JsAny {
    val done: Boolean
    val value: Uint8Array?
}

private external interface ReadableStreamDefaultReader : JsAny {
    fun read(): Promise<ReadableStreamReadResult>
}

private external interface ReadableStream : JsAny {
    fun getReader(): ReadableStreamDefaultReader
}

private external interface JsErrorLike : JsAny {
    val name: String?
}

private class WebPlatformLoadDriver : LoadDriver {
    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = "Browser Fetch",
        supportsKeepAlive = false,
        supportsCompressionControl = false,
        supportsHttpVersionSelection = false,
        supportsHttp2 = false,
        supportsPipelining = false,
        supportsConnectTimeout = false,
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
        val fetchHeaders = Headers().apply {
            for ([name, value] in allowedHeaders) {
                append(name, value)
            }
        }
        val bodyBuffer: Int8Array? = if (allowBody) spec.bodyBytes.toInt8Array() else null
        val redirectMode = if (spec.spec.http.followRedirects) RequestRedirect.FOLLOW else RequestRedirect.MANUAL
        val timeoutMs = spec.spec.http.requestTimeoutMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()

        CoroutineLoadRunner.execute(
            spec = spec,
            sink = sink,
            onWarmupFinished = onWarmupFinished,
            stopSignal = stopSignal,
        ) {
            executeWebFetch(
                url = spec.spec.url,
                method = methodName,
                headers = fetchHeaders,
                bodyBuffer = bodyBuffer,
                redirectMode = redirectMode,
                timeoutMs = timeoutMs,
                stopSignal = stopSignal,
            )
        }
    }
}

private suspend fun executeWebFetch(
    url: String,
    method: String,
    headers: Headers,
    bodyBuffer: Int8Array?,
    redirectMode: RequestRedirect,
    timeoutMs: Int,
    stopSignal: StopSignal,
): SingleRequestOutcome {
    if (stopSignal.isStopped) {
        throw CancellationException("Load test stopped")
    }

    return suspendCancellableCoroutine { cont ->
        val controller = AbortController()
        var timedOut = false
        val timerId = window.setTimeout(
            handler = {
                timedOut = true
                controller.abort()
                null
            },
            timeout = timeoutMs,
        )

        // Pass explicit Fetch-spec defaults because WasmJS cannot distinguish JS undefined from null.
        val init = RequestInit(
            method = method,
            headers = headers,
            body = bodyBuffer,
            referrer = "about:client",
            referrerPolicy = "".toJsString(),
            mode = RequestMode.CORS,
            credentials = RequestCredentials.SAME_ORIGIN,
            cache = RequestCache.NO_STORE,
            redirect = redirectMode,
            integrity = "",
            keepalive = false,
            window = null,
        )
        init.unsafeCast<AbortableRequestInit>().signal = controller.signal

        fun finishOk(statusCode: Int, bytesRead: Long) {
            window.clearTimeout(timerId)
            if (!cont.isActive) return
            cont.resume(SingleRequestOutcome(statusCode = statusCode, bodyBytesRead = bytesRead))
        }

        fun finishError(bytesRead: Long, err: JsPromiseError) {
            window.clearTimeout(timerId)
            if (!cont.isActive) return
            if (stopSignal.isStopped) {
                cont.resumeWithException(CancellationException("Load test stopped"))
                return
            }
            val errName = err.asJsException().thrownValue?.unsafeCast<JsErrorLike>()?.name ?: ""
            val kind = when {
                timedOut || errName == "AbortError" -> RequestErrorKind.REQUEST_TIMEOUT
                errName == "TypeError" -> RequestErrorKind.CONNECTION_REFUSED
                else -> RequestErrorKind.OTHER
            }
            cont.resume(SingleRequestOutcome(statusCode = 0, bodyBytesRead = bytesRead, errorKind = kind))
        }

        val _ = window.fetch(url, init).then<JsAny?>(
            onFulfilled = { response ->
                if (response.type.toString() == "opaqueredirect") {
                    finishOk(HTTP_OPAQUE_REDIRECT_STATUS, 0L)
                    return@then null
                }
                val status = response.status.toInt()
                val bodyStream = response.body?.unsafeCast<ReadableStream>()
                if (bodyStream == null) {
                    finishOk(status, 0L)
                    return@then null
                }
                val reader = bodyStream.getReader()
                var totalBytes = 0L

                fun drain() {
                    val _ = reader.read().then<JsAny?>(
                        onFulfilled = { chunk ->
                            if (chunk.done) {
                                finishOk(status, totalBytes)
                            } else {
                                val len = chunk.value?.byteLength ?: 0
                                if (len > 0) {
                                    totalBytes += len.toLong()
                                }
                                drain()
                            }
                            null
                        },
                        onRejected = { err ->
                            finishError(totalBytes, err)
                            null
                        },
                    )
                }
                drain()
                null
            },
            onRejected = { err ->
                finishError(0L, err)
                null
            },
        )

        cont.invokeOnCancellation {
            window.clearTimeout(timerId)
            controller.abort()
        }
    }
}

internal actual fun createPlatformLoadDriver(): LoadDriver = WebPlatformLoadDriver()
