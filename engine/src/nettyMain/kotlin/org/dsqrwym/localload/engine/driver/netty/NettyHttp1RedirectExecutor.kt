package org.dsqrwym.localload.engine.driver.netty

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFuture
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
import io.netty.util.concurrent.ScheduledFuture
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND
import org.dsqrwym.localload.engine.config.ParsedUrl
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.driver.MetricsSink
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal fun Int.isHttpRedirectStatus(): Boolean =
    this == 301 || this == 302 || this == 303 || this == 307 || this == 308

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
 * 所有状态均在绑定 EventLoop 线程上读写。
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
    private val requestTimeoutNs: Long,
    private val isStopping: () -> Boolean,
) {
    private val activeChannels = HashSet<Channel>()
    private val activeConnectFutures = HashSet<ChannelFuture>()
    private val activeTimeouts = HashSet<ScheduledFuture<*>>()

    fun shutdownAll() {
        for (timeout in activeTimeouts) {
            timeout.cancel(false)
        }
        activeTimeouts.clear()
        for (future in activeConnectFutures) {
            future.cancel(false)
        }
        activeConnectFutures.clear()
        val channels = activeChannels.toList()
        activeChannels.clear()
        for (channel in channels) {
            if (channel.isOpen) {
                channel.close()
            }
        }
    }

    fun execute(
        targetUrl: ParsedUrl,
        method: HttpMethod,
        bodyBytes: ByteArray,
        originStartNs: Long,
        expectedIntervalNs: Long,
        startedDuringWarmup: Boolean,
        hopsRemaining: Int,
        onComplete: () -> Unit,
    ) {
        val chainCompleted = AtomicBoolean(false)
        fun finishChain() {
            if (chainCompleted.compareAndSet(false, true)) {
                onComplete()
            }
        }

        executeHop(
            targetUrl = targetUrl,
            method = method,
            bodyBytes = bodyBytes,
            originStartNs = originStartNs,
            expectedIntervalNs = expectedIntervalNs,
            startedDuringWarmup = startedDuringWarmup,
            hopsRemaining = hopsRemaining,
            finishChain = ::finishChain,
        )
    }

    private fun executeHop(
        targetUrl: ParsedUrl,
        method: HttpMethod,
        bodyBytes: ByteArray,
        originStartNs: Long,
        expectedIntervalNs: Long,
        startedDuringWarmup: Boolean,
        hopsRemaining: Int,
        finishChain: () -> Unit,
    ) {
        if (isStopping()) {
            finishChain()
            return
        }
        val remainingNs = requestTimeoutNs - (System.nanoTime() - originStartNs)
        if (remainingNs <= 0L) {
            if (!startedDuringWarmup) {
                sink.onError(System.nanoTime() - originStartNs, RequestErrorKind.REQUEST_TIMEOUT, expectedIntervalNs)
            }
            finishChain()
            return
        }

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

        var currentChannel: Channel? = null
        var connectFuture: ChannelFuture? = null
        var hopHandled = false
        var hopTimeout: ScheduledFuture<*>? = null

        fun cancelHopTimeout() {
            val timeout = hopTimeout ?: return
            hopTimeout = null
            activeTimeouts.remove(timeout)
            timeout.cancel(false)
        }

        hopTimeout = eventLoop.schedule(
            {
                hopTimeout?.let { activeTimeouts.remove(it) }
                hopTimeout = null
                if (hopHandled) return@schedule
                hopHandled = true
                if (!isStopping() && !startedDuringWarmup) {
                    sink.onError(System.nanoTime() - originStartNs, RequestErrorKind.REQUEST_TIMEOUT, expectedIntervalNs)
                }
                connectFuture?.cancel(false)
                currentChannel?.let { ch ->
                    activeChannels.remove(ch)
                    if (ch.isOpen) ch.close()
                }
                finishChain()
            },
            remainingNs.coerceAtLeast(NS_PER_MILLISECOND),
            TimeUnit.NANOSECONDS,
        ).also { activeTimeouts.add(it) }

        val redirectBootstrap = bootstrap.clone(eventLoop)
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    if (hopHandled || isStopping()) {
                        ch.close()
                        return
                    }
                    currentChannel = ch
                    activeChannels.add(ch)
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

                        override fun channelActive(ctx: ChannelHandlerContext) {
                            if (hopHandled || isStopping()) {
                                ctx.close()
                                return
                            }
                            val buf = Unpooled.wrappedBuffer(rawBytes)
                            ctx.writeAndFlush(buf).addListener { wf ->
                                if (!wf.isSuccess) {
                                    cancelHopTimeout()
                                    if (!hopHandled) {
                                        hopHandled = true
                                        if (!isStopping() && !startedDuringWarmup) {
                                            sink.onError(
                                                System.nanoTime() - originStartNs,
                                                (wf.cause() ?: IllegalStateException("Redirect write failed")).toNettyErrorKind(),
                                                expectedIntervalNs,
                                            )
                                        }
                                    }
                                    ctx.close()
                                }
                            }
                        }

                        override fun channelRead0(ctx: ChannelHandlerContext, msg: HttpObject) {
                            if (msg is HttpResponse) {
                                rStatus = msg.status().code()
                                rBytes = 0L
                                rLocation = if (rStatus.isHttpRedirectStatus()) {
                                    msg.headers().get(HttpHeaderNames.LOCATION)
                                } else {
                                    null
                                }
                            }
                            if (msg is HttpContent) {
                                rBytes += msg.content().readableBytes()
                            }
                            if (msg is LastHttpContent && !hopHandled) {
                                hopHandled = true
                                cancelHopTimeout()
                                val nextLocation = rLocation
                                activeChannels.remove(ctx.channel())
                                ctx.close()
                                if (nextLocation != null && hopsRemaining > 0 && !isStopping()) {
                                    val nextUrl = resolveHttpRedirectUrl(targetUrl, nextLocation)
                                    if (nextUrl != null) {
                                        val nextMethod =
                                            if (rStatus == 307 || rStatus == 308) method else HttpMethod.GET
                                        val nextBody = if (nextMethod == method) bodyBytes else ByteArray(0)
                                        executeHop(
                                            targetUrl = nextUrl,
                                            method = nextMethod,
                                            bodyBytes = nextBody,
                                            originStartNs = originStartNs,
                                            expectedIntervalNs = expectedIntervalNs,
                                            startedDuringWarmup = startedDuringWarmup,
                                            hopsRemaining = hopsRemaining - 1,
                                            finishChain = finishChain,
                                        )
                                        return
                                    }
                                }
                                if (!isStopping() && !startedDuringWarmup) {
                                    sink.onSuccess(
                                        latencyNs = System.nanoTime() - originStartNs,
                                        statusCode = rStatus,
                                        bodyBytesRead = rBytes,
                                        expectedIntervalNs = expectedIntervalNs,
                                    )
                                }
                                finishChain()
                            }
                        }

                        override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
                            if (evt is SslHandshakeCompletionEvent && !evt.isSuccess) {
                                cancelHopTimeout()
                                if (!hopHandled) {
                                    hopHandled = true
                                    if (!isStopping() && !startedDuringWarmup) {
                                        sink.onError(
                                            System.nanoTime() - originStartNs,
                                            evt.cause().toNettyErrorKind(),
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
                            cancelHopTimeout()
                            if (!hopHandled) {
                                hopHandled = true
                                if (!isStopping() && !startedDuringWarmup) {
                                    sink.onError(
                                        System.nanoTime() - originStartNs,
                                        cause.toNettyErrorKind(),
                                        expectedIntervalNs,
                                    )
                                }
                            }
                            ctx.close()
                        }

                        override fun channelInactive(ctx: ChannelHandlerContext) {
                            activeChannels.remove(ctx.channel())
                            cancelHopTimeout()
                            if (!hopHandled) {
                                hopHandled = true
                                if (!isStopping() && !startedDuringWarmup) {
                                    sink.onError(
                                        System.nanoTime() - originStartNs,
                                        RequestErrorKind.CONNECTION_RESET,
                                        expectedIntervalNs,
                                    )
                                }
                                finishChain()
                            }
                        }
                    })
                }
            })

        val future = redirectBootstrap.connect(targetUrl.host, targetUrl.port)
        connectFuture = future
        activeConnectFutures.add(future)
        future.addListener { f ->
            activeConnectFutures.remove(future)
            if (!f.isSuccess) {
                cancelHopTimeout()
                if (!hopHandled) {
                    hopHandled = true
                    if (!isStopping() && !startedDuringWarmup) {
                        sink.onError(
                            System.nanoTime() - originStartNs,
                            (f.cause() ?: IllegalStateException("Redirect connect failed")).toNettyErrorKind(),
                            expectedIntervalNs,
                        )
                    }
                }
                finishChain()
            } else if (hopHandled || isStopping()) {
                (f as ChannelFuture).channel().close()
            }
        }
    }
}
