package org.dsqrwym.localload.engine.driver.netty

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.codec.CorruptedFrameException
import io.netty.handler.codec.DecoderException
import io.netty.handler.timeout.ReadTimeoutException
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.ClosedChannelException
import java.nio.channels.UnresolvedAddressException
import java.util.Locale
import java.util.concurrent.CompletionException
import java.util.concurrent.ExecutionException
import javax.net.ssl.SSLException

internal fun mapNettyError(cause: Throwable): RequestErrorKind {
    var current: Throwable? = cause
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        if (current is CompletionException || current is ExecutionException) {
            current = current.cause
            depth++
            continue
        }
        when (current) {
            is ConnectTimeoutException -> return RequestErrorKind.CONNECT_TIMEOUT
            is ReadTimeoutException -> return RequestErrorKind.REQUEST_TIMEOUT
            is SocketTimeoutException -> return RequestErrorKind.REQUEST_TIMEOUT
            is ConnectException -> return RequestErrorKind.CONNECTION_REFUSED
            is SSLException -> return RequestErrorKind.TLS_ERROR
            is UnknownHostException, is UnresolvedAddressException -> return RequestErrorKind.DNS_ERROR
            is DecoderException, is CorruptedFrameException -> return RequestErrorKind.PROTOCOL_ERROR
            is ClosedChannelException -> return RequestErrorKind.CONNECTION_RESET
            is IOException -> {
                val message = current.message?.lowercase(Locale.ROOT)
                if (
                    message != null && (
                        "reset" in message ||
                            "broken pipe" in message ||
                            "aborted" in message
                        )
                ) {
                    return RequestErrorKind.CONNECTION_RESET
                }
            }
        }
        current = current.cause
        depth++
    }
    return RequestErrorKind.OTHER
}

private const val MAX_CAUSE_DEPTH = 8
