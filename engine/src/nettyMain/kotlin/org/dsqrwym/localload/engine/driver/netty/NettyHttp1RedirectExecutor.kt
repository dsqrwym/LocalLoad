package org.dsqrwym.localload.engine.driver.netty

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInitializer
import io.netty.channel.EventLoop
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.socket.SocketChannel
import io.netty.handler.codec.http.HttpContent
import io.netty.handler.codec.http.HttpContentDecompressor
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpObject
import io.netty.handler.codec.http.HttpResponse
import io.netty.handler.codec.http.LastHttpContent
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslHandshakeCompletionEvent
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.ParsedUrl
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.driver.MetricsSink
import java.util.concurrent.atomic.AtomicBoolean

internal fun isHttpRedirectStatus(statusCode: Int): Boolean =
    statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308

internal fun resolveHttpRedirectUrl(base: ParsedUrl, location: String): ParsedUrl? {
    val trimmed = location.trim()
    if (trimmed.isEmpty()) return null
    return if (
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        SpecValidator.parseUrlOrNull(trimmed)
    } else {
        val path = if (trimmed.startsWith('/')) trimmed else "/$trimmed"
        base.copy(pathAndQuery = path.substringBefore('#').ifEmpty { "/" })
    }
}

/**
 * HTTP/1.1 重定向跟随执行器（仅在启用 followRedirects 且收到 3xx 时进入，不污染主请求热路径）。
 */
internal class NettyHttp1RedirectExecutor(
    private val eventLoop: EventLoop,
    private val bootstrap: Bootstrap,
    private val spec: PreparedRequestSpec,
    private val defaultSslContext: SslContext?,
    private val transport: NettyTransportConfig,
    private val wireCounter: WireByteCountingHandler,
    private val sink: MetricsSink,
    private val compressionEnabled: Boolean,
    private val isStopping: () -> Boolean,
    private val onFinished: () -> Unit,
) {
    fun execute(
        targetUrl: ParsedUrl,
        method: HttpMethod,
        bodyBytes: ByteArray,
        originStartNs: Long,
        expectedIntervalNs: Long,
        startedDuringWarmup: Boolean,
        hopsRemaining: Int,
        previousChannel: Channel,
        closePreviousChannel: Boolean,
        onResume: () -> Unit,
    ) {
        val rawBytes = encodeHttp11RedirectRequest(
            method = method,
            hostHeader = targetUrl.hostHeader,
            pathAndQuery = targetUrl.pathAndQuery,
            spec = spec,
            bodyBytes = bodyBytes,
        )
        val redirectSsl = if (targetUrl.isTls) {
            defaultSslContext ?: transport.createSslContext(spec.spec.http.allowInsecureTls, HttpVersion.HTTP_1_1)
        } else {
            null
        }
        val redirectCompleted = AtomicBoolean(false)

        fun finishRedirect() {
            if (!redirectCompleted.compareAndSet(false, true)) return
            if (closePreviousChannel && previousChannel.isOpen) {
                previousChannel.close()
            } else if (!isStopping()) {
                onResume()
            } else {
                onFinished()
            }
        }

        val redirectBootstrap = bootstrap.clone(eventLoop)
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val pipeline = ch.pipeline()
                    if (redirectSsl != null) {
                        pipeline.addLast(redirectSsl.newHandler(ch.alloc(), targetUrl.host, targetUrl.port))
                    }
                    pipeline.addLast(wireCounter)
                    pipeline.addLast(LoadHttpResponseDecoder(method == HttpMethod.HEAD))
                    if (compressionEnabled) {
                        pipeline.addLast(HttpContentDecompressor(0))
                    }
                    pipeline.addLast(object : SimpleChannelInboundHandler<HttpObject>() {
                        private var rStatus = 0
                        private var rBytes = 0L
                        private var rLocation: String? = null
                        private var rHandled = false

                        override fun channelActive(ctx: ChannelHandlerContext) {
                            val buf = Unpooled.wrappedBuffer(rawBytes)
                            ctx.writeAndFlush(buf).addListener { wf ->
                                if (!wf.isSuccess) {
                                    if (!rHandled && !startedDuringWarmup) {
                                        rHandled = true
                                        sink.onError(
                                            System.nanoTime() - originStartNs,
                                            mapNettyError(wf.cause() ?: IllegalStateException("Redirect write failed")),
                                            expectedIntervalNs,
                                        )
                                    }
                                    ctx.close()
                                }
                            }
                        }

                        override fun channelRead0(ctx: ChannelHandlerContext, msg: HttpObject) {
                            if (msg is HttpResponse) {
                                rStatus = msg.status().code()
                                rBytes = 0L
                                rLocation = if (isHttpRedirectStatus(rStatus)) {
                                    msg.headers().get(HttpHeaderNames.LOCATION)
                                } else {
                                    null
                                }
                            }
                            if (msg is HttpContent) {
                                rBytes += msg.content().readableBytes()
                            }
                            if (msg is LastHttpContent && !rHandled) {
                                rHandled = true
                                val nextLocation = rLocation
                                ctx.close()
                                if (nextLocation != null && hopsRemaining > 0) {
                                    val nextUrl = resolveHttpRedirectUrl(targetUrl, nextLocation)
                                    if (nextUrl != null) {
                                        val nextMethod =
                                            if (rStatus == 307 || rStatus == 308) method else HttpMethod.GET
                                        val nextBody = if (nextMethod == method) bodyBytes else ByteArray(0)
                                        execute(
                                            targetUrl = nextUrl,
                                            method = nextMethod,
                                            bodyBytes = nextBody,
                                            originStartNs = originStartNs,
                                            expectedIntervalNs = expectedIntervalNs,
                                            startedDuringWarmup = startedDuringWarmup,
                                            hopsRemaining = hopsRemaining - 1,
                                            previousChannel = previousChannel,
                                            closePreviousChannel = closePreviousChannel,
                                            onResume = onResume,
                                        )
                                        return
                                    }
                                }
                                if (!startedDuringWarmup) {
                                    sink.onSuccess(
                                        latencyNs = System.nanoTime() - originStartNs,
                                        statusCode = rStatus,
                                        bodyBytesRead = rBytes,
                                        expectedIntervalNs = expectedIntervalNs,
                                    )
                                }
                                finishRedirect()
                            }
                        }

                        override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
                            if (evt is SslHandshakeCompletionEvent && !evt.isSuccess) {
                                if (!rHandled) {
                                    rHandled = true
                                    if (!startedDuringWarmup) {
                                        sink.onError(
                                            System.nanoTime() - originStartNs,
                                            mapNettyError(evt.cause()),
                                            expectedIntervalNs,
                                        )
                                    }
                                }
                                ctx.close()
                                return
                            }
                            ctx.fireUserEventTriggered(evt)
                        }

                        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                            if (!rHandled) {
                                rHandled = true
                                if (!startedDuringWarmup) {
                                    sink.onError(
                                        System.nanoTime() - originStartNs,
                                        mapNettyError(cause),
                                        expectedIntervalNs,
                                    )
                                }
                            }
                            ctx.close()
                        }

                        override fun channelInactive(ctx: ChannelHandlerContext) {
                            if (!rHandled) {
                                rHandled = true
                                if (!startedDuringWarmup) {
                                    sink.onError(
                                        System.nanoTime() - originStartNs,
                                        RequestErrorKind.CONNECTION_RESET,
                                        expectedIntervalNs,
                                    )
                                }
                            }
                            finishRedirect()
                        }
                    })
                }
            })

        redirectBootstrap.connect(targetUrl.host, targetUrl.port).addListener { future ->
            if (!future.isSuccess) {
                if (!startedDuringWarmup) {
                    sink.onError(
                        System.nanoTime() - originStartNs,
                        mapNettyError(future.cause() ?: IllegalStateException("Redirect connect failed")),
                        expectedIntervalNs,
                    )
                }
                finishRedirect()
            }
        }
    }
}
