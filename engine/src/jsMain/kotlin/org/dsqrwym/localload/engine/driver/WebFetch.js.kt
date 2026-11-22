package org.dsqrwym.localload.engine.driver

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private fun runJsFetch(
    url: String,
    method: String,
    headersRaw: String,
    bodyBytes: ByteArray?,
    followRedirects: Boolean,
    requestTimeoutMs: Double,
    onDone: (statusCode: Int, bytesRead: Double, errorCode: Int) -> Unit,
): dynamic {
    val controller = js("new AbortController()")
    var timedOut = false
    val timerId = js("setTimeout")(
        {
            timedOut = true
            controller.abort()
        },
        requestTimeoutMs,
    )

    val headersObj = js("({})")
    if (headersRaw.isNotEmpty()) {
        val lines = headersRaw.split('\n')
        for (line in lines) {
            val sep = line.indexOf('\u0000')
            if (sep > 0) {
                headersObj[line.substring(0, sep)] = line.substring(sep + 1)
            }
        }
    }

    val init = js("({})")
    init.method = method
    init.headers = headersObj
    init.cache = "no-store"
    init.redirect = if (followRedirects) "follow" else "manual"
    init.signal = controller.signal
    if (bodyBytes != null && bodyBytes.isNotEmpty()) {
        val uint8 = js("new Uint8Array(bodyBytes.length)")
        for (i in bodyBytes.indices) {
            uint8[i] = bodyBytes[i].toInt() and 0xFF
        }
        init.body = uint8
    }

    val fetchPromise: dynamic = js("fetch")(url, init)
    fetchPromise.then(
        { response: dynamic ->
            val respType = response.type as? String ?: ""
            if (respType == "opaqueredirect") {
                js("clearTimeout")(timerId)
                onDone(302, 0.0, 0)
                return@then null
            }
            val status = (response.status as? Number)?.toInt() ?: 0
            val body = response.body
            if (body == null || body == undefined) {
                js("clearTimeout")(timerId)
                onDone(status, 0.0, 0)
                return@then null
            }
            val reader = body.getReader()
            var totalBytes = 0.0

            fun drain(): dynamic = reader.read().then(
                { chunk: dynamic ->
                    if (chunk.done == true) {
                        js("clearTimeout")(timerId)
                        onDone(status, totalBytes, 0)
                        null
                    } else {
                        val value = chunk.value
                        if (value != null && value != undefined) {
                            totalBytes += (value.byteLength as? Number)?.toDouble() ?: 0.0
                        }
                        drain()
                    }
                },
                { err: dynamic ->
                    js("clearTimeout")(timerId)
                    val errName = err?.name as? String ?: ""
                    val code = when {
                        timedOut || errName == "AbortError" -> 1
                        errName == "TypeError" -> 2
                        else -> 3
                    }
                    onDone(0, totalBytes, code)
                    null
                },
            )
            drain()
        },
        { err: dynamic ->
            js("clearTimeout")(timerId)
            val errName = err?.name as? String ?: ""
            val code = when {
                timedOut || errName == "AbortError" -> 1
                errName == "TypeError" -> 2
                else -> 3
            }
            onDone(0, 0.0, code)
            null
        },
    )

    return {
        js("clearTimeout")(timerId)
        controller.abort()
    }
}

internal actual suspend fun executeWebFetch(
    url: String,
    method: String,
    headers: List<Pair<String, String>>,
    bodyBytes: ByteArray,
    followRedirects: Boolean,
    requestTimeoutMs: Long,
    stopSignal: StopSignal,
): SingleRequestOutcome {
    if (stopSignal.isStopped) {
        throw CancellationException("Load test stopped")
    }
    val headersRaw = headers.joinToString("\n") { (k, v) -> "$k\u0000$v" }
    val bodyArg = if (bodyBytes.isNotEmpty()) bodyBytes else null

    return suspendCancellableCoroutine { cont ->
        val cancelHandle = runJsFetch(
            url = url,
            method = method,
            headersRaw = headersRaw,
            bodyBytes = bodyArg,
            followRedirects = followRedirects,
            requestTimeoutMs = requestTimeoutMs.toDouble(),
        ) { statusCode, bytesRead, errorCode ->
            if (!cont.isActive) return@runJsFetch
            if (errorCode == 0) {
                cont.resume(SingleRequestOutcome(statusCode = statusCode, bodyBytesRead = bytesRead.toLong()))
            } else if (stopSignal.isStopped) {
                cont.resumeWithException(CancellationException("Load test stopped"))
            } else {
                val kind = when (errorCode) {
                    1 -> RequestErrorKind.REQUEST_TIMEOUT
                    2 -> RequestErrorKind.CONNECTION_REFUSED
                    else -> RequestErrorKind.OTHER
                }
                cont.resume(SingleRequestOutcome(statusCode = 0, bodyBytesRead = bytesRead.toLong(), errorKind = kind))
            }
        }
        cont.invokeOnCancellation {
            cancelHandle()
        }
    }
}
