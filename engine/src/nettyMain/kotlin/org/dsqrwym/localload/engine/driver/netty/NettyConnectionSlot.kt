package org.dsqrwym.localload.engine.driver.netty

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.*
import io.netty.channel.socket.SocketChannel
import io.netty.handler.codec.http.*
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslHandshakeCompletionEvent
import io.netty.util.concurrent.ScheduledFuture
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.*
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.driver.MetricsSink
import org.dsqrwym.localload.engine.driver.StopSignal
import java.util.concurrent.TimeUnit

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
    private val keepAliveEnabled = spec.spec.http.keepAlive
    private val pipelineCapacity = if (keepAliveEnabled) spec.spec.http.pipeliningFactor else 1
    private val requestTimeoutNs = spec.spec.http.requestTimeoutMs * NS_PER_MILLISECOND
    private val isHeadMethod = spec.spec.method == HttpMethod.HEAD
    private val followRedirects = spec.spec.http.followRedirects
    private val compressionEnabled = spec.spec.http.compression

    // 原始数组环形缓冲，避免热路径装箱或对象分配。
    private val requestTemplateLength = requestTemplate.readableBytes()
    // Cleartext sockets reuse unreleasable ByteBuf slices per pipeline slot (zero wrapper allocation or leak-detector churn).
    // TLS keeps retainedDuplicate() because SslHandler may release/copy asynchronously during encryption.
    private val cleartextRequestViews: Array<ByteBuf>? = if (sslContext == null) {
        Array(pipelineCapacity) {
            Unpooled.unreleasableBuffer(requestTemplate.slice(requestTemplate.readerIndex(), requestTemplateLength))
        }
    } else {
        null
    }
    private val startNsRing = LongArray(pipelineCapacity)
    private val expectedIntervalNsRing = LongArray(pipelineCapacity)
    private val startedDuringWarmupRing = BooleanArray(pipelineCapacity)
    private var ringHead = 0
    private var ringTail = 0
    private var inFlightCount = 0
    private var redirectsInFlight = 0
    private val totalInFlight: Int
        get() = inFlightCount + redirectsInFlight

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

    private var redirectExecutor: NettyHttp1RedirectExecutor? = null

    private fun getOrCreateRedirectExecutor(): NettyHttp1RedirectExecutor {
        return redirectExecutor ?: NettyHttp1RedirectExecutor(
            eventLoop = eventLoop,
            bootstrap = bootstrap,
            spec = spec,
            defaultSslContext = sslContext,
            transport = transport,
            wireCounter = wireCounter,
            sink = sink,
            compressionEnabled = compressionEnabled,
            requestTimeoutNs = requestTimeoutNs,
            isStopping = { shuttingDown || stopSignal.isStopped },
        ).also { redirectExecutor = it }
    }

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
            redirectExecutor?.shutdownAll()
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
            if (totalInFlight == 0 && !pendingOpenLoopDispatch) {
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
        if (!pendingOpenLoopDispatch && !budget.hasRemaining()) {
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
                        pipeline.addLast(HttpContentDecompressor(0))
                    }
                    pipeline.addLast(SlotResponseHandler())
                }
            })

        channelBootstrap.connect(spec.url.host, spec.url.port).addListener { future ->
            connectInProgress = false
            if (shuttingDown || stopSignal.isStopped) {
                if (future.isSuccess) {
                    (future as ChannelFuture).channel().close()
                }
                markFinished()
                return@addListener
            }

            if (!future.isSuccess) {
                val cause = future.cause() ?: IllegalStateException("Connect failed")
                val errorKind = cause.toNettyErrorKind()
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
                    scheduleOpenLoopIdleAfterBackoff()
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
            } else if (budget.hasRemaining()) {
                markIdle()
            } else {
                channel.close()
                markFinished()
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
                if (totalInFlight == 0) {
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
        val slotIndex = ringTail
        startNsRing[slotIndex] = nowNs
        expectedIntervalNsRing[slotIndex] = expectedIntervalNs
        startedDuringWarmupRing[slotIndex] = startedDuringWarmup
        ringTail = (slotIndex + 1) % pipelineCapacity
        inFlightCount++

        if (timeoutFuture == null) {
            armTimeoutWatchdog(requestTimeoutNs)
        }

        // voidPromise avoids per-request promise/listener allocations; write errors route to exceptionCaught.
        val views = cleartextRequestViews
        val outbound = if (views != null) {
            views[slotIndex].also { it.setIndex(0, requestTemplateLength) }
        } else {
            requestTemplate.retainedDuplicate()
        }
        channel.write(outbound, channel.voidPromise())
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
            currentLocation = if (followRedirects && currentStatusCode.isHttpRedirectStatus()) {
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
                val targetUrl = resolveHttpRedirectUrl(spec.url, location)
                if (targetUrl != null) {
                    val redirectMethod =
                        if (statusCode == 307 || statusCode == 308) spec.spec.method else HttpMethod.GET
                    val redirectBody = if (redirectMethod == spec.spec.method) spec.bodyBytes else ByteArray(0)
                    redirectsInFlight++
                    if (shouldClose) {
                        ctx.close()
                    }
                    getOrCreateRedirectExecutor().execute(
                        targetUrl = targetUrl,
                        method = redirectMethod,
                        bodyBytes = redirectBody,
                        originStartNs = startNs,
                        expectedIntervalNs = expectedIntervalNs,
                        startedDuringWarmup = startedDuringWarmup,
                        hopsRemaining = MAX_REDIRECTS - 1,
                        onComplete = {
                            redirectsInFlight--
                            if (shuttingDown || stopSignal.isStopped) {
                                if (totalInFlight == 0) markFinished()
                            } else if (isOpenLoop) {
                                if (totalInFlight == 0 && !pendingOpenLoopDispatch) {
                                    if (budget.hasRemaining()) {
                                        markIdle()
                                    } else {
                                        activeChannel?.close()
                                        markFinished()
                                    }
                                }
                            } else {
                                val ch = activeChannel
                                if (!shouldClose && ch != null && ch.isActive) {
                                    fillPipeline(ch)
                                    flushIfNeeded(ch)
                                } else if (budget.hasRemaining()) {
                                    scheduleReconnect(withBackoff = false)
                                } else if (totalInFlight == 0) {
                                    markFinished()
                                }
                            }
                        },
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
                if (totalInFlight == 0 && !shuttingDown && !stopSignal.isStopped) {
                    if (budget.hasRemaining()) {
                        markIdle()
                    } else {
                        ctx.close()
                        markFinished()
                    }
                }
            } else {
                fillPipeline(ctx.channel())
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
        if (pendingOpenLoopDispatch) {
            val pendingWarmup = pendingStartedDuringWarmup
            val pendingExpected = pendingExpectedIntervalNs
            pendingOpenLoopDispatch = false
            pendingExpectedIntervalNs = 0L
            pendingStartedDuringWarmup = false
            if (!shuttingDown && !stopSignal.isStopped && !pendingWarmup && !budget.isWarmupActive) {
                sink.onError(0L, RequestErrorKind.CONNECTION_RESET, pendingExpected)
            }
        }
        if (shuttingDown || stopSignal.isStopped) {
            if (redirectsInFlight == 0) {
                markFinished()
            }
        } else if (redirectsInFlight > 0) {
            // Wait for in-flight redirect onComplete to resume or finish the slot.
        } else if (!budget.hasRemaining()) {
            markFinished()
        } else if (isOpenLoop) {
            markIdle()
        } else {
            scheduleReconnect(withBackoff = false)
        }
    }

    private fun onException(ctx: ChannelHandlerContext, cause: Throwable) {
        if (inFlightCount > 0 && !shuttingDown && !stopSignal.isStopped) {
            failInFlight(cause.toNettyErrorKind())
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
        if (shuttingDown || finished || stopSignal.isStopped || !budget.hasRemaining()) {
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

    private fun scheduleOpenLoopIdleAfterBackoff() {
        if (shuttingDown || finished || stopSignal.isStopped || !budget.hasRemaining()) {
            markFinished()
            return
        }
        reconnectFuture?.cancel(false)
        reconnectFuture = eventLoop.schedule(
            {
                reconnectFuture = null
                if (shuttingDown || finished || stopSignal.isStopped || !budget.hasRemaining()) {
                    markFinished()
                } else {
                    markIdle()
                }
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
                    failInFlight(evt.cause().toNettyErrorKind())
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
}
