package org.dsqrwym.localload.engine.driver.netty

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFutureListener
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
import io.netty.handler.codec.http.HttpUtil
import io.netty.handler.codec.http.LastHttpContent
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslHandshakeCompletionEvent
import io.netty.util.ReferenceCountUtil
import io.netty.util.concurrent.ScheduledFuture
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HTTP_DEFAULT_PORT
import org.dsqrwym.localload.engine.config.HTTPS_DEFAULT_PORT
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.MAX_TCP_PORT
import org.dsqrwym.localload.engine.config.MIN_TCP_PORT
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND
import org.dsqrwym.localload.engine.config.ParsedUrl
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.driver.MetricsSink
import org.dsqrwym.localload.engine.driver.StopSignal
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 协调 TotalRequests 预算与 Warmup 状态；Warmup 期间不扣减正式请求配额。
 */
internal class RequestBudget(
    totalRequestsLimit: Long?,
    initialWarmupActive: Boolean,
) {
    private val warmupActive = AtomicBoolean(initialWarmupActive)
    private val remaining = totalRequestsLimit?.let { AtomicLong(it) }

    val isWarmupActive: Boolean
        get() = warmupActive.get()

    fun endWarmup() {
        warmupActive.set(false)
    }

    fun hasRemaining(): Boolean {
        val rem = remaining ?: return true
        return warmupActive.get() || rem.get() > 0L
    }

    /**
     * 尝试申请一个发送配额。
     * 返回值为 true 表示允许发送；Pair/Boolean 不分配对象，warmup 判定通过 isWarmupActive 单独读取。
     */
    fun tryAcquire(): Boolean {
        if (warmupActive.get()) return true
        val rem = remaining ?: return true
        while (true) {
            val current = rem.get()
            if (current <= 0L) return false
            if (rem.compareAndSet(current, current - 1L)) return true
        }
    }
}

/**
 * 单连接绑定单 EventLoop 的无锁 HTTP/1.1 状态机。
 * 除 dispatchOpenLoop / shutdown / start 通过 eventLoop 投递外，所有可变字段仅在该 EventLoop 线程内读写。
 */
internal class NettyConnectionSlot(
    val eventLoop: EventLoop,
    private val bootstrap: Bootstrap,
    private val spec: PreparedRequestSpec,
    private val requestTemplate: ByteBuf,
    private val sslContext: SslContext?,
    private val transport: NettyTransportConfig,
    private val wireCounter: WireByteCountingHandler,
    private val sink: MetricsSink,
    private val stopSignal: StopSignal,
    private val budget: RequestBudget,
    private val isOpenLoop: Boolean,
    private val onIdle: (ManagedSlot) -> Unit,
    private val onSlotFinished: () -> Unit,
) : ManagedSlot {
    private val pipelineCapacity = spec.spec.http.pipeliningFactor
    private val requestTimeoutNs = spec.spec.http.requestTimeoutMs * NS_PER_MILLISECOND
    private val isHeadMethod = spec.spec.method == HttpMethod.HEAD
    private val followRedirects = spec.spec.http.followRedirects
    private val keepAliveEnabled = spec.spec.http.keepAlive
    private val compressionEnabled = spec.spec.http.compression

    // 原始数组环形缓冲，避免热路径装箱或对象分配。
    private val startNsRing = LongArray(pipelineCapacity)
    private val expectedIntervalNsRing = LongArray(pipelineCapacity)
    private val startedDuringWarmupRing = BooleanArray(pipelineCapacity)
    private var ringHead = 0
    private var ringTail = 0
    private var inFlightCount = 0

    private var currentStatusCode = 0
    private var currentBytesRead = 0L
    private var currentLocation: String? = null
    private var closeAfterResponse = false

    private var activeChannel: Channel? = null
    private var connectInProgress = false
    private var pendingOpenLoopDispatch = false
    private var pendingExpectedIntervalNs = 0L
    private var pendingStartedDuringWarmup = false

    private var timeoutFuture: ScheduledFuture<*>? = null
    private var reconnectFuture: ScheduledFuture<*>? = null
    private var needsFlush = false
    private var shuttingDown = false
    private var finished = false
    private var isReportedIdle = false

    override fun start() {
        eventLoop.execute {
            if (shuttingDown || finished || stopSignal.isStopped) {
                markFinished()
                return@execute
            }
            connect()
        }
    }

    override fun dispatchOpenLoop(expectedIntervalNs: Long, startedDuringWarmup: Boolean) {
        eventLoop.execute {
            isReportedIdle = false
            if (shuttingDown || finished || stopSignal.isStopped) {
                markFinished()
                return@execute
            }
            val channel = activeChannel
            if (channel != null && channel.isActive) {
                writeSingleRequest(channel, expectedIntervalNs, startedDuringWarmup)
                flushIfNeeded(channel)
            } else {
                pendingOpenLoopDispatch = true
                pendingExpectedIntervalNs = expectedIntervalNs
                pendingStartedDuringWarmup = startedDuringWarmup
                if (!connectInProgress) {
                    connect()
                }
            }
        }
    }

    override fun shutdown() {
        eventLoop.execute {
            shuttingDown = true
            cancelTimers()
            val channel = activeChannel
            activeChannel = null
            if (channel != null && channel.isOpen) {
                channel.close()
            }
            markFinished()
        }
    }

    override fun finishWhenIdle() {
        eventLoop.execute {
            if (inFlightCount == 0 && !pendingOpenLoopDispatch) {
                shuttingDown = true
                cancelTimers()
                val channel = activeChannel
                activeChannel = null
                if (channel != null && channel.isOpen) {
                    channel.close()
                }
                markFinished()
            }
        }
    }

    private fun connect() {
        if (shuttingDown || finished || connectInProgress || stopSignal.isStopped) return
        if (!budget.hasRemaining()) {
            markFinished()
            return
        }
        connectInProgress = true
        val connectStartNs = System.nanoTime()

        val channelBootstrap = bootstrap.clone(eventLoop)
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val pipeline = ch.pipeline()
                    if (sslContext != null) {
                        pipeline.addLast(
                            sslContext.newHandler(ch.alloc(), spec.url.host, spec.url.port)
                        )
                    }
                    pipeline.addLast(wireCounter)
                    pipeline.addLast(LoadHttpResponseDecoder(isHeadMethod))
                    if (compressionEnabled) {
                        pipeline.addLast(HttpContentDecompressor())
                    }
                    pipeline.addLast(SlotResponseHandler())
                }
            })

        channelBootstrap.connect(spec.url.host, spec.url.port).addListener { future ->
            connectInProgress = false
            if (shuttingDown || stopSignal.isStopped) {
                if (future.isSuccess) {
                    (future as io.netty.channel.ChannelFuture).channel().close()
                }
                markFinished()
                return@addListener
            }

            if (!future.isSuccess) {
                val cause = future.cause() ?: IllegalStateException("Connect failed")
                val errorKind = mapNettyError(cause)
                val latencyNs = System.nanoTime() - connectStartNs
                val hadPendingOpenLoop = pendingOpenLoopDispatch
                val pendingWarmup = pendingStartedDuringWarmup
                val pendingExpected = pendingExpectedIntervalNs
                pendingOpenLoopDispatch = false
                pendingExpectedIntervalNs = 0L
                pendingStartedDuringWarmup = false

                if (isOpenLoop) {
                    if (hadPendingOpenLoop && !pendingWarmup && !budget.isWarmupActive) {
                        sink.onError(latencyNs, errorKind, pendingExpected)
                    }
                    scheduleReconnect(withBackoff = true)
                } else {
                    // Closed-loop acquires budget on connect failure so unreachable targets terminate deterministically.
                    val warmup = budget.isWarmupActive
                    if (!budget.tryAcquire()) {
                        markFinished()
                        return@addListener
                    }
                    if (!warmup) {
                        sink.onError(latencyNs, errorKind, 0L)
                    }
                    scheduleReconnect(withBackoff = true)
                }
            }
        }
    }

    private fun onChannelActive(channel: Channel) {
        if (shuttingDown || stopSignal.isStopped) {
            channel.close()
            markFinished()
            return
        }
        activeChannel = channel
        if (isOpenLoop) {
            if (pendingOpenLoopDispatch) {
                val expected = pendingExpectedIntervalNs
                val warmup = pendingStartedDuringWarmup
                pendingOpenLoopDispatch = false
                pendingExpectedIntervalNs = 0L
                pendingStartedDuringWarmup = false
                writeSingleRequest(channel, expected, warmup)
                flushIfNeeded(channel)
            } else {
                markIdle()
            }
        } else {
            fillPipeline(channel)
            flushIfNeeded(channel)
        }
    }

    private fun fillPipeline(channel: Channel) {
        while (!shuttingDown && !stopSignal.isStopped && channel.isActive && inFlightCount < pipelineCapacity) {
            val warmup = budget.isWarmupActive
            if (!budget.tryAcquire()) {
                if (inFlightCount == 0) {
                    channel.close()
                    markFinished()
                }
                return
            }
            writeSingleRequest(channel, expectedIntervalNs = 0L, startedDuringWarmup = warmup)
        }
    }

    private fun writeSingleRequest(
        channel: Channel,
        expectedIntervalNs: Long,
        startedDuringWarmup: Boolean,
    ) {
        val nowNs = System.nanoTime()
        startNsRing[ringTail] = nowNs
        expectedIntervalNsRing[ringTail] = expectedIntervalNs
        startedDuringWarmupRing[ringTail] = startedDuringWarmup
        ringTail = (ringTail + 1) % pipelineCapacity
        inFlightCount++

        if (timeoutFuture == null) {
            armTimeoutWatchdog(requestTimeoutNs)
        }

        // voidPromise avoids per-request promise/listener allocations; write errors route to exceptionCaught.
        channel.write(requestTemplate.retainedDuplicate(), channel.voidPromise())
        needsFlush = true
    }

    private fun onResponseObject(ctx: ChannelHandlerContext, msg: HttpObject) {
        if (msg is HttpResponse) {
            if (inFlightCount == 0) {
                ctx.close()
                return
            }
            currentStatusCode = msg.status().code()
            currentBytesRead = 0L
            currentLocation = if (followRedirects && isRedirectStatus(currentStatusCode)) {
                msg.headers().get(HttpHeaderNames.LOCATION)
            } else {
                null
            }
            closeAfterResponse = !keepAliveEnabled || !HttpUtil.isKeepAlive(msg)
        }

        if (msg is HttpContent) {
            currentBytesRead += msg.content().readableBytes()
        }

        if (msg is LastHttpContent) {
            if (inFlightCount == 0) {
                ctx.close()
                return
            }
            val startNs = startNsRing[ringHead]
            val expectedIntervalNs = expectedIntervalNsRing[ringHead]
            val startedDuringWarmup = startedDuringWarmupRing[ringHead]
            ringHead = (ringHead + 1) % pipelineCapacity
            inFlightCount--

            val statusCode = currentStatusCode
            val bytesRead = currentBytesRead
            val location = currentLocation
            val shouldClose = closeAfterResponse

            currentStatusCode = 0
            currentBytesRead = 0L
            currentLocation = null
            closeAfterResponse = false

            if (location != null && followRedirects && !shuttingDown && !stopSignal.isStopped) {
                val targetUrl = resolveRedirectUrl(spec.url, location)
                if (targetUrl != null) {
                    val redirectMethod = if (statusCode == 307 || statusCode == 308) spec.spec.method else HttpMethod.GET
                    val redirectBody = if (redirectMethod == spec.spec.method) spec.bodyBytes else ByteArray(0)
                    executeRedirect(
                        targetUrl = targetUrl,
                        method = redirectMethod,
                        bodyBytes = redirectBody,
                        originStartNs = startNs,
                        expectedIntervalNs = expectedIntervalNs,
                        startedDuringWarmup = startedDuringWarmup,
                        hopsRemaining = MAX_REDIRECTS - 1,
                        previousChannel = ctx.channel(),
                        closePreviousChannel = shouldClose,
                    )
                    return
                }
            }

            if (!startedDuringWarmup) {
                sink.onSuccess(
                    latencyNs = System.nanoTime() - startNs,
                    statusCode = statusCode,
                    bodyBytesRead = bytesRead,
                    expectedIntervalNs = expectedIntervalNs,
                )
            }

            if (shouldClose) {
                ctx.close()
            } else if (isOpenLoop) {
                if (inFlightCount == 0 && !shuttingDown && !stopSignal.isStopped) {
                    if (budget.hasRemaining()) {
                        markIdle()
                    } else {
                        markFinished()
                    }
                }
            } else {
                fillPipeline(ctx.channel())
            }
        }
    }

    private fun executeRedirect(
        targetUrl: ParsedUrl,
        method: HttpMethod,
        bodyBytes: ByteArray,
        originStartNs: Long,
        expectedIntervalNs: Long,
        startedDuringWarmup: Boolean,
        hopsRemaining: Int,
        previousChannel: Channel,
        closePreviousChannel: Boolean,
    ) {
        val rawBytes = encodeHttp11RedirectRequest(
            method = method,
            hostHeader = targetUrl.hostHeader,
            pathAndQuery = targetUrl.pathAndQuery,
            spec = spec,
            bodyBytes = bodyBytes,
        )
        val redirectSsl = if (targetUrl.isTls) {
            sslContext ?: transport.createSslContext(spec.spec.http.allowInsecureTls, HttpVersion.HTTP_1_1)
        } else {
            null
        }
        val redirectCompleted = AtomicBoolean(false)

        fun finishRedirect(resumeMain: () -> Unit) {
            if (!redirectCompleted.compareAndSet(false, true)) return
            if (closePreviousChannel && previousChannel.isOpen) {
                previousChannel.close()
            } else if (!shuttingDown && !stopSignal.isStopped) {
                resumeMain()
            } else {
                markFinished()
            }
        }

        val resume = {
            if (isOpenLoop) {
                if (budget.hasRemaining()) markIdle() else markFinished()
            } else if (previousChannel.isActive) {
                fillPipeline(previousChannel)
                flushIfNeeded(previousChannel)
            } else {
                scheduleReconnect(withBackoff = false)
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
                        pipeline.addLast(HttpContentDecompressor())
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
                                rLocation = if (isRedirectStatus(rStatus)) msg.headers().get(HttpHeaderNames.LOCATION) else null
                            }
                            if (msg is HttpContent) {
                                rBytes += msg.content().readableBytes()
                            }
                            if (msg is LastHttpContent && !rHandled) {
                                rHandled = true
                                val nextLocation = rLocation
                                ctx.close()
                                if (nextLocation != null && hopsRemaining > 0) {
                                    val nextUrl = resolveRedirectUrl(targetUrl, nextLocation)
                                    if (nextUrl != null) {
                                        val nextMethod = if (rStatus == 307 || rStatus == 308) method else HttpMethod.GET
                                        val nextBody = if (nextMethod == method) bodyBytes else ByteArray(0)
                                        executeRedirect(
                                            targetUrl = nextUrl,
                                            method = nextMethod,
                                            bodyBytes = nextBody,
                                            originStartNs = originStartNs,
                                            expectedIntervalNs = expectedIntervalNs,
                                            startedDuringWarmup = startedDuringWarmup,
                                            hopsRemaining = hopsRemaining - 1,
                                            previousChannel = previousChannel,
                                            closePreviousChannel = closePreviousChannel,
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
                                finishRedirect(resume)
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
                                    sink.onError(System.nanoTime() - originStartNs, mapNettyError(cause), expectedIntervalNs)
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
                            finishRedirect(resume)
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
                finishRedirect(resume)
            }
        }
    }

    private fun flushIfNeeded(channel: Channel) {
        if (needsFlush && channel.isActive) {
            needsFlush = false
            channel.flush()
        }
    }

    private fun onChannelInactive() {
        activeChannel = null
        needsFlush = false
        cancelTimeoutWatchdog()
        if (inFlightCount > 0 && !shuttingDown && !stopSignal.isStopped) {
            failInFlight(RequestErrorKind.CONNECTION_RESET)
        } else {
            clearRing()
        }
        if (shuttingDown || stopSignal.isStopped) {
            markFinished()
        } else if (budget.hasRemaining()) {
            scheduleReconnect(withBackoff = false)
        } else {
            markFinished()
        }
    }

    private fun onException(ctx: ChannelHandlerContext, cause: Throwable) {
        if (inFlightCount > 0 && !shuttingDown && !stopSignal.isStopped) {
            failInFlight(mapNettyError(cause))
        }
        ctx.close()
    }

    private fun failInFlight(errorKind: RequestErrorKind) {
        val nowNs = System.nanoTime()
        while (inFlightCount > 0) {
            val startNs = startNsRing[ringHead]
            val expected = expectedIntervalNsRing[ringHead]
            val warmup = startedDuringWarmupRing[ringHead]
            ringHead = (ringHead + 1) % pipelineCapacity
            inFlightCount--
            if (!warmup) {
                sink.onError(nowNs - startNs, errorKind, expected)
            }
        }
        currentStatusCode = 0
        currentBytesRead = 0L
        currentLocation = null
        closeAfterResponse = false
        cancelTimeoutWatchdog()
    }

    private fun clearRing() {
        ringHead = 0
        ringTail = 0
        inFlightCount = 0
        currentStatusCode = 0
        currentBytesRead = 0L
        currentLocation = null
        closeAfterResponse = false
    }

    private fun armTimeoutWatchdog(delayNs: Long) {
        timeoutFuture = eventLoop.schedule(
            {
                timeoutFuture = null
                if (shuttingDown || finished || stopSignal.isStopped) return@schedule
                val channel = activeChannel
                if (inFlightCount == 0) {
                    // Keep one idle watchdog alive on active keep-alive channels to avoid per-request task allocation.
                    if (channel != null && channel.isActive) {
                        armTimeoutWatchdog(requestTimeoutNs)
                    }
                    return@schedule
                }
                val nowNs = System.nanoTime()
                val elapsedNs = nowNs - startNsRing[ringHead]
                if (elapsedNs >= requestTimeoutNs) {
                    failExpiredInFlight(nowNs)
                    channel?.close()
                } else {
                    armTimeoutWatchdog((requestTimeoutNs - elapsedNs).coerceAtLeast(NS_PER_MILLISECOND))
                }
            },
            delayNs.coerceAtLeast(NS_PER_MILLISECOND),
            TimeUnit.NANOSECONDS,
        )
    }

    private fun failExpiredInFlight(nowNs: Long) {
        while (inFlightCount > 0) {
            val startNs = startNsRing[ringHead]
            val expected = expectedIntervalNsRing[ringHead]
            val warmup = startedDuringWarmupRing[ringHead]
            val elapsedNs = nowNs - startNs
            ringHead = (ringHead + 1) % pipelineCapacity
            inFlightCount--
            // Do not fabricate REQUEST_TIMEOUT errors for younger pipelined siblings aborted by head-of-line close.
            if (!warmup && elapsedNs >= requestTimeoutNs) {
                sink.onError(elapsedNs, RequestErrorKind.REQUEST_TIMEOUT, expected)
            }
        }
        currentStatusCode = 0
        currentBytesRead = 0L
        currentLocation = null
        closeAfterResponse = false
    }

    private fun cancelTimeoutWatchdog() {
        timeoutFuture?.cancel(false)
        timeoutFuture = null
    }

    private fun scheduleReconnect(withBackoff: Boolean) {
        if (shuttingDown || finished || stopSignal.isStopped) {
            markFinished()
            return
        }
        if (!budget.hasRemaining()) {
            markFinished()
            return
        }
        if (!withBackoff) {
            connect()
            return
        }
        reconnectFuture?.cancel(false)
        reconnectFuture = eventLoop.schedule(
            {
                reconnectFuture = null
                connect()
            },
            RECONNECT_BACKOFF_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun markIdle() {
        if (!isReportedIdle && !shuttingDown && !finished && !stopSignal.isStopped) {
            isReportedIdle = true
            onIdle(this)
        }
    }

    private fun cancelTimers() {
        cancelTimeoutWatchdog()
        reconnectFuture?.cancel(false)
        reconnectFuture = null
    }

    private fun markFinished() {
        if (finished) return
        finished = true
        cancelTimers()
        onSlotFinished()
    }

    private inner class SlotResponseHandler : SimpleChannelInboundHandler<HttpObject>() {
        override fun channelActive(ctx: ChannelHandlerContext) {
            onChannelActive(ctx.channel())
        }

        override fun channelRead0(ctx: ChannelHandlerContext, msg: HttpObject) {
            onResponseObject(ctx, msg)
        }

        override fun channelReadComplete(ctx: ChannelHandlerContext) {
            flushIfNeeded(ctx.channel())
            ctx.fireChannelReadComplete()
        }

        override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
            if (evt is SslHandshakeCompletionEvent && !evt.isSuccess) {
                if (inFlightCount > 0 && !shuttingDown && !stopSignal.isStopped) {
                    failInFlight(mapNettyError(evt.cause()))
                }
                ctx.close()
                return
            }
            ctx.fireUserEventTriggered(evt)
        }

        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
            onException(ctx, cause)
        }

        override fun channelInactive(ctx: ChannelHandlerContext) {
            onChannelInactive()
        }
    }

    private fun isRedirectStatus(statusCode: Int): Boolean =
        statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308

    private fun resolveRedirectUrl(base: ParsedUrl, location: String): ParsedUrl? {
        val trimmed = location.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            parseAbsoluteUrl(trimmed)
        } else {
            val path = if (trimmed.startsWith('/')) trimmed else "/$trimmed"
            base.copy(pathAndQuery = path.substringBefore('#').ifEmpty { "/" })
        }
    }

    private fun parseAbsoluteUrl(rawUrl: String): ParsedUrl? {
        val sep = rawUrl.indexOf("://")
        if (sep <= 0) return null
        val scheme = rawUrl.substring(0, sep).lowercase()
        val isTls = when (scheme) {
            "http" -> false
            "https" -> true
            else -> return null
        }
        val afterScheme = rawUrl.substring(sep + 3).substringBefore('#')
        val pathStart = afterScheme.indexOfAny(charArrayOf('/', '?'))
        val authority = if (pathStart >= 0) afterScheme.substring(0, pathStart) else afterScheme
        val path = if (pathStart >= 0) {
            val p = afterScheme.substring(pathStart)
            if (p.startsWith('?')) "/$p" else p
        } else {
            "/"
        }
        val defaultPort = if (isTls) HTTPS_DEFAULT_PORT else HTTP_DEFAULT_PORT
        val host: String
        val port: Int
        val hostHeader: String
        if (authority.startsWith('[')) {
            val close = authority.indexOf(']')
            if (close <= 1) return null
            val bracketed = authority.substring(0, close + 1)
            host = authority.substring(1, close)
            val rest = authority.substring(close + 1)
            port = if (rest.isEmpty()) defaultPort else rest.removePrefix(":").toIntOrNull() ?: return null
            hostHeader = if (port == defaultPort) bracketed else "$bracketed:$port"
        } else {
            val colon = authority.lastIndexOf(':')
            if (colon >= 0) {
                host = authority.substring(0, colon)
                port = authority.substring(colon + 1).toIntOrNull() ?: return null
                hostHeader = if (port == defaultPort) host else "$host:$port"
            } else {
                host = authority
                port = defaultPort
                hostHeader = host
            }
        }
        if (host.isEmpty() || port !in MIN_TCP_PORT..MAX_TCP_PORT) return null
        return ParsedUrl(scheme, isTls, host, port, hostHeader, path.ifEmpty { "/" })
    }
}
