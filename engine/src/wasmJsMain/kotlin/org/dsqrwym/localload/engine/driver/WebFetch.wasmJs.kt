@file:OptIn(ExperimentalWasmJsInterop::class)

package org.dsqrwym.localload.engine.driver

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private fun wasmCreateUint8Array(length: Int): JsAny =
    js("new Uint8Array(length)")

private fun wasmSetUint8Byte(array: JsAny, index: Int, value: Int): Unit =
    js("array[index] = value")

private fun wasmStartFetch(
    url: String,
    method: String,
    headersRaw: String,
    bodyArray: JsAny?,
    followRedirects: Boolean,
    requestTimeoutMs: Double,
    onDone: (statusCode: Int, bytesRead: Double, errorCode: Int) -> Unit,
): JsAny = js(
    """(() => {
        const controller = new AbortController();
        let timedOut = false;
        const timerId = setTimeout(() => {
            timedOut = true;
            controller.abort();
        }, requestTimeoutMs);

        const headers = {};
        if (headersRaw.length > 0) {
            const lines = headersRaw.split('\n');
            for (let i = 0; i < lines.length; i++) {
                const line = lines[i];
                const sep = line.indexOf('\0');
                if (sep > 0) {
                    headers[line.slice(0, sep)] = line.slice(sep + 1);
                }
            }
        }

        const init = {
            method: method,
            headers: headers,
            cache: 'no-store',
            redirect: followRedirects ? 'follow' : 'manual',
            signal: controller.signal
        };
        if (bodyArray !== null) {
            init.body = bodyArray;
        }

        const mapErr = (err) => {
            const name = err && err.name ? String(err.name) : '';
            if (timedOut || name === 'AbortError') return 1;
            if (name === 'TypeError') return 2;
            return 3;
        };

        fetch(url, init).then(
            (response) => {
                if (response.type === 'opaqueredirect') {
                    clearTimeout(timerId);
                    onDone(302, 0, 0);
                    return;
                }
                const status = response.status | 0;
                if (!response.body) {
                    clearTimeout(timerId);
                    onDone(status, 0, 0);
                    return;
                }
                const reader = response.body.getReader();
                let totalBytes = 0;
                const pump = () => reader.read().then(
                    (chunk) => {
                        if (chunk.done) {
                            clearTimeout(timerId);
                            onDone(status, totalBytes, 0);
                            return;
                        }
                        if (chunk.value && typeof chunk.value.byteLength === 'number') {
                            totalBytes += chunk.value.byteLength;
                        }
                        return pump();
                    },
                    (err) => {
                        clearTimeout(timerId);
                        onDone(0, totalBytes, mapErr(err));
                    }
                );
                return pump();
            },
            (err) => {
                clearTimeout(timerId);
                onDone(0, 0, mapErr(err));
            }
        );

        return () => {
            clearTimeout(timerId);
            controller.abort();
        };
    })()"""
)

private fun wasmInvokeCancel(cancelFn: JsAny): Unit =
    js("cancelFn()")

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
    val bodyArray: JsAny? = if (bodyBytes.isNotEmpty()) {
        val arr = wasmCreateUint8Array(bodyBytes.size)
        for (i in bodyBytes.indices) {
            wasmSetUint8Byte(arr, i, bodyBytes[i].toInt() and 0xFF)
        }
        arr
    } else {
        null
    }

    return suspendCancellableCoroutine { cont ->
        val cancelFn = wasmStartFetch(
            url = url,
            method = method,
            headersRaw = headersRaw,
            bodyArray = bodyArray,
            followRedirects = followRedirects,
            requestTimeoutMs = requestTimeoutMs.toDouble(),
        ) { statusCode, bytesRead, errorCode ->
            if (!cont.isActive) return@wasmStartFetch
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
            wasmInvokeCancel(cancelFn)
        }
    }
}
