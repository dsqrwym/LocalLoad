package org.dsqrwym.localload.engine.driver.netty

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.handler.codec.http.HttpMessage
import io.netty.handler.codec.http.HttpResponseDecoder
import io.netty.handler.codec.http2.DefaultHttp2Headers
import io.netty.handler.codec.http2.Http2Headers
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import java.io.ByteArrayOutputStream

internal const val MAX_INITIAL_LINE_LENGTH = 8_192
internal const val MAX_HEADER_SIZE = 16_384
internal const val MAX_CHUNK_SIZE = 65_536
internal const val MAX_REDIRECTS = 5
internal const val RECONNECT_BACKOFF_MS = 10L
internal const val SHUTDOWN_QUIET_PERIOD_SEC = 0L
internal const val SHUTDOWN_TIMEOUT_SEC = 2L
internal const val OPEN_LOOP_IDLE_PARK_NS = 200_000L

internal fun encodeHttp11Request(spec: PreparedRequestSpec): ByteArray {
    return buildRawHttp11Bytes(
        method = spec.spec.method,
        pathAndQuery = spec.url.pathAndQuery,
        headers = spec.normalizedHeaders,
        bodyBytes = spec.bodyBytes,
    )
}

internal fun encodeHttp11RedirectRequest(
    method: HttpMethod,
    hostHeader: String,
    pathAndQuery: String,
    spec: PreparedRequestSpec,
    bodyBytes: ByteArray,
): ByteArray {
    val headers = ArrayList<Pair<String, String>>(spec.normalizedHeaders.size + 1)
    for ((name, value) in spec.normalizedHeaders) {
        val lower = name.asciiLowercase()
        if (lower == "host" || lower == "content-length" || lower == "transfer-encoding") {
            continue
        }
        headers.add(name to value)
    }
    headers.add(0, "Host" to hostHeader)
    if (bodyBytes.isNotEmpty() || method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.PATCH) {
        headers.add("Content-Length" to bodyBytes.size.toString())
    }
    return buildRawHttp11Bytes(
        method = method,
        pathAndQuery = pathAndQuery,
        headers = headers,
        bodyBytes = bodyBytes,
    )
}

internal fun allocateRequestTemplate(rawBytes: ByteArray): ByteBuf {
    val buf = Unpooled.directBuffer(rawBytes.size)
    buf.writeBytes(rawBytes)
    return buf.asReadOnly()
}

internal fun allocateBodyTemplate(bodyBytes: ByteArray): ByteBuf? {
    if (bodyBytes.isEmpty()) return null
    val buf = Unpooled.directBuffer(bodyBytes.size)
    buf.writeBytes(bodyBytes)
    return buf.asReadOnly()
}

internal fun buildHttp2Headers(spec: PreparedRequestSpec): Http2Headers {
    val headers = DefaultHttp2Headers(false)
        .method(spec.spec.method.name)
        .scheme(spec.url.scheme)
        .authority(spec.url.hostHeader)
        .path(spec.url.pathAndQuery)
    for ((rawName, value) in spec.normalizedHeaders) {
        val lower = rawName.asciiLowercase()
        // RFC 9113 forbids connection-specific headers and replaces Host with :authority.
        if (
            lower == "host" ||
            lower == "connection" ||
            lower == "keep-alive" ||
            lower == "proxy-connection" ||
            lower == "transfer-encoding" ||
            lower == "upgrade"
        ) {
            continue
        }
        headers.add(lower, value)
    }
    return headers
}

/**
 * HEAD 响应允许携带 Content-Length > 0 且无响应体，重写 isContentAlwaysEmpty 防止解码器挂起。
 */
internal class LoadHttpResponseDecoder(
    private val isHeadMethod: Boolean,
) : HttpResponseDecoder(
    MAX_INITIAL_LINE_LENGTH,
    MAX_HEADER_SIZE,
    MAX_CHUNK_SIZE,
    false,
) {
    override fun isContentAlwaysEmpty(msg: HttpMessage): Boolean {
        return isHeadMethod || super.isContentAlwaysEmpty(msg)
    }
}

private fun buildRawHttp11Bytes(
    method: HttpMethod,
    pathAndQuery: String,
    headers: List<Pair<String, String>>,
    bodyBytes: ByteArray,
): ByteArray {
    val head = buildString(256) {
        append(method.name)
        append(' ')
        append(pathAndQuery)
        append(" HTTP/1.1\r\n")
        for ((name, value) in headers) {
            append(name)
            append(": ")
            append(value)
            append("\r\n")
        }
        append("\r\n")
    }
    val headBytes = head.toByteArray(Charsets.US_ASCII)
    if (bodyBytes.isEmpty()) return headBytes

    val out = ByteArrayOutputStream(headBytes.size + bodyBytes.size)
    out.write(headBytes)
    out.write(bodyBytes)
    return out.toByteArray()
}

private fun String.asciiLowercase(): String = buildString(length) {
    for (ch in this@asciiLowercase) {
        append(if (ch in 'A'..'Z') (ch.code + 32).toChar() else ch)
    }
}
