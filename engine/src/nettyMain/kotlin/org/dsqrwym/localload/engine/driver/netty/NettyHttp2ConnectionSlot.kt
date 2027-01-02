package org.dsqrwym.localload.engine.driver.netty

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.ByteBuf
import io.netty.channel.Channel
import io.netty.channel.ChannelFuture
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelInitializer
import io.netty.channel.EventLoop
import io.netty.channel.socket.SocketChannel
import io.netty.handler.codec.http2.DefaultHttp2Connection
import io.netty.handler.codec.http2.DelegatingDecompressorFrameListener
import io.netty.handler.codec.http2.Http2ConnectionHandler
import io.netty.handler.codec.http2.Http2ConnectionHandlerBuilder
import io.netty.handler.codec.http2.Http2Error
import io.netty.handler.codec.http2.Http2EventAdapter
import io.netty.handler.codec.http2.Http2Headers
import io.netty.handler.codec.http2.Http2Settings
import io.netty.handler.ssl.ApplicationProtocolNames
import io.netty.handler.ssl.ApplicationProtocolNegotiationHandler
import io.netty.handler.ssl.SslContext
import io.netty.util.collection.IntObjectHashMap
import io.netty.util.concurrent.ScheduledFuture
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.driver.MetricsSink
import org.dsqrwym.localload.engine.driver.StopSignal
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

/**
 * EventLoop 绑定的无锁 HTTP/2 多路复用连接槽（避免 Http2MultiplexHandler 的每流子 Channel 分配）。
 * 在 TLS + AUTO 模式下，若 ALPN 协商为 HTTP/1.1 则在同一连接上透明委托 [NettyAlpnHttp1Fallback]。
 */
internal class NettyHttp2ConnectionSlot(
    val eventLoop: EventLoop,
    private val bootstrap: Bootstrap,
    private val spec: PreparedRequestSpec,
    private val http2Headers: Http2Headers,
    private val bodyTemplate: ByteBuf?,
    private val http1RequestTemplate: ByteBuf,
    private val sslContext: SslContext?,
    private val wireCounter: WireByteCountingHandler,
    private val sink: MetricsSink,
    private val stopSignal: StopSignal,
    private val budget: RequestBudget,
    private val isOpenLoop: Boolean,
    private val onIdle: (ManagedSlot) -> Unit,
    private val onSlotFinished: () -> Unit,
) : ManagedSlot {
    private val desiredMaxStreams = spec.spec.http.pipeliningFactor.coerceAtLeast(1)
    private val requestTimeoutNs = spec.spec.http.requestTimeoutMs * NS_PER_MILLISECOND
    private val isHeadMethod = spec.spec.method == HttpMethod.HEAD
    private val compressionEnabled = spec.spec.http.compression
    private val keepAliveEnabled = spec.spec.http.keepAlive
    private val strictHttp2 = spec.spec.http.version == HttpVersion.HTTP_2

    private val activeStreams = IntObjectHashMap<H2StreamState>(desiredMaxStreams)
    private val statePool = ArrayDeque<H2StreamState>(desiredMaxStreams)
    private var serverMaxConcurrentStreams = DEFAULT_H2_MAX_CONCURRENT_STREAMS
    private var nextStreamId = 1
    private var goAwayReceived = false

    private var activeChannel: Channel? = null
    private var h2Handler: Http2ConnectionHandler? = null
    private var h2Ctx: ChannelHandlerContext? = null
    private var usingHttp1Fallback = false

    private var connectInProgress = false
    private var pendingOpenLoopDispatch = false
    private var pendingExpectedIntervalNs = 0L
    private var pendingStartedDuringWarmup = false
    private var needsFlush = false

    private var timeoutFuture: ScheduledFuture<*>? = null
    private var reconnectFuture: ScheduledFuture<*>? = null
    private var shuttingDown = false
    private var finished = false
    private var isReportedIdle = false

    private val h1Fallback = NettyAlpnHttp1Fallback(
        capacity = if (keepAliveEnabled) desiredMaxStreams else 1,
        keepAliveEnabled = keepAliveEnabled,
        isHeadMethod = isHeadMethod,
        compressionEnabled = compressionEnabled,
        requestTimeoutNs = requestTimeoutNs,
        http1RequestTemplate = http1RequestTemplate,
        wireCounter = wireCounter,
        sink = sink,
        budget = budget,
        isOpenLoop = isOpenLoop,
        isStopping = { shuttingDown || stopSignal.isStopped },
        consumePendingOpenLoop = {
            if (pendingOpenLoopDispatch) {
                val expected = pendingExpectedIntervalNs
                val warmup = pendingStartedDuringWarmup
                pendingOpenLoopDispatch = false
                pendingExpectedIntervalNs = 0L
                pendingStartedDuringWarmup = false
                expected to warmup
            } else {
                null
            }
        },
        onEnsureWatchdog = {
            if (timeoutFuture == null) {
                armTimeoutWatchdog(requestTimeoutNs)
            }
        },
        onCancelWatchdog = ::cancelTimeoutWatchdog,
        onRearmWatchdog = ::armTimeoutWatchdog,
        onMarkNeedsFlush = { needsFlush = true },
        onFlushIfNeeded = ::flushIfNeeded,
        onSetActiveChannel = { activeChannel = it },
        onMarkIdle = ::markIdle,
        onMarkFinished = ::markFinished,
        onChannelInactive = ::onChannelInactive,
    )

    private val effectiveMaxStreams: Int
        get() = minOf(desiredMaxStreams, serverMaxConcurrentStreams).coerceAtLeast(1)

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
            if (channel == null || !channel.isActive) {
                pendingOpenLoopDispatch = true
                pendingExpectedIntervalNs = expectedIntervalNs
                pendingStartedDuringWarmup = startedDuringWarmup
                if (!connectInProgress) {
                    connect()
                }
                return@execute
            }
            if (usingHttp1Fallback) {
                h1Fallback.writeRequest(channel, expectedIntervalNs, startedDuringWarmup)
                flushIfNeeded(channel)
            } else {
                val handler = h2Handler
                val ctx = h2Ctx
                if (handler != null && ctx != null && !goAwayReceived && activeStreams.size < effectiveMaxStreams) {
                    writeH2Stream(ctx, handler, expectedIntervalNs, startedDuringWarmup)
                    flushIfNeeded(channel)
                    if (activeStreams.size < effectiveMaxStreams && !goAwayReceived && budget.hasRemaining()) {
                        markIdle()
                    }
                } else {
                    pendingOpenLoopDispatch = true
                    pendingExpectedIntervalNs = expectedIntervalNs
                    pendingStartedDuringWarmup = startedDuringWarmup
                }
            }
        }
    }

    override fun finishWhenIdle() {
        eventLoop.execute {
            val totalInFlight = if (usingHttp1Fallback) h1Fallback.inFlight else activeStreams.size
            if (totalInFlight == 0 && !pendingOpenLoopDispatch) {
                shuttingDown = true
                cancelTimers()
                val channel = activeChannel
                activeChannel = null
                h2Handler = null
                h2Ctx = null
                if (channel != null && channel.isOpen) {
                    channel.close()
                }
                markFinished()
            }
        }
    }

    override fun shutdown() {
        eventLoop.execute {
            shuttingDown = true
            cancelTimers()
            val channel = activeChannel
            activeChannel = null
            h2Handler = null
            h2Ctx = null
            if (channel != null && channel.isOpen) {
                channel.close()
            }
            markFinished()
        }
    }

    private fun connect() {
        if (shuttingDown || finished || connectInProgress || stopSignal.isStopped) return
        if (!pendingOpenLoopDispatch && !budget.hasRemaining()) {
            markFinished()
            return
        }
        connectInProgress = true
        usingHttp1Fallback = false
        goAwayReceived = false
        nextStreamId = 1
        serverMaxConcurrentStreams = DEFAULT_H2_MAX_CONCURRENT_STREAMS
        val connectStartNs = System.nanoTime()

        val channelBootstrap = bootstrap.clone(eventLoop)
            .handler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val pipeline = ch.pipeline()
                    if (sslContext != null) {
                        pipeline.addLast(sslContext.newHandler(ch.alloc(), spec.url.host, spec.url.port))
                        pipeline.addLast(object : ApplicationProtocolNegotiationHandler(ApplicationProtocolNames.HTTP_1_1) {
                            override fun configurePipeline(ctx: ChannelHandlerContext, protocol: String) {
                                if (ApplicationProtocolNames.HTTP_2 == protocol) {
                                    installHttp2Pipeline(ctx.channel())
                                } else if (!strictHttp2 && ApplicationProtocolNames.HTTP_1_1 == protocol) {
                                    usingHttp1Fallback = true
                                    h1Fallback.installPipeline(ctx.channel())
                                } else {
                                    recordNegotiationFailure(ctx, connectStartNs, RequestErrorKind.PROTOCOL_ERROR)
                                }
                            }

                            override fun handshakeFailure(ctx: ChannelHandlerContext, cause: Throwable) {
                                recordNegotiationFailure(ctx, connectStartNs, cause.toNettyErrorKind())
                            }
                        })
                    } else {
                        // Cleartext h2c Prior Knowledge.
                        installHttp2Pipeline(ch)
                    }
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

    private fun recordNegotiationFailure(
        ctx: ChannelHandlerContext,
        connectStartNs: Long,
        errorKind: RequestErrorKind,
    ) {
        if (shuttingDown || stopSignal.isStopped) {
            pendingOpenLoopDispatch = false
            pendingExpectedIntervalNs = 0L
            pendingStartedDuringWarmup = false
            ctx.close()
            markFinished()
            return
        }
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
            ctx.close()
            scheduleOpenLoopIdleAfterBackoff()
            return
        }

        // Closed-loop acquires budget on TLS/ALPN failure so unreachable/mismatched servers terminate deterministically.
        val warmup = budget.isWarmupActive
        if (!budget.tryAcquire()) {
            ctx.close()
            markFinished()
            return
        }
        if (!warmup) {
            sink.onError(latencyNs, errorKind, 0L)
        }
        ctx.close()
        // No H2/H1 pipeline handler was installed yet, so channelInactive never reaches the slot;
        // reclaim the slot here or TotalRequests runs would hang after a TLS/ALPN failure.
        scheduleReconnect(withBackoff = true)
    }

    private fun installHttp2Pipeline(channel: Channel) {
        val connection = DefaultHttp2Connection(false)
        val rawListener = ClientFrameListener()
        val frameListener = if (compressionEnabled) {
            DelegatingDecompressorFrameListener(connection, rawListener, 0)
        } else {
            rawListener
        }
        val handler = Http2ConnectionHandlerBuilder()
            .connection(connection)
            .frameListener(frameListener)
            .initialSettings(Http2Settings().initialWindowSize(H2_INITIAL_WINDOW_SIZE))
            .gracefulShutdownTimeoutMillis(H2_GRACEFUL_SHUTDOWN_MS)
            .build()
        h2Handler = handler
        val pipeline = channel.pipeline()
        pipeline.addLast(wireCounter)
        pipeline.addLast(handler)
        pipeline.addLast(H2LifecycleHandler())
        if (channel.isActive) {
            onHttp2Ready(channel)
        }
    }

    private fun onHttp2Ready(channel: Channel) {
        if (shuttingDown || stopSignal.isStopped) {
            channel.close()
            markFinished()
            return
        }
        activeChannel = channel
        val ctx = h2Handler?.let { channel.pipeline().context(it) } ?: return
        h2Ctx = ctx
        if (isOpenLoop) {
            if (pendingOpenLoopDispatch) {
                val expected = pendingExpectedIntervalNs
                val warmup = pendingStartedDuringWarmup
                pendingOpenLoopDispatch = false
                pendingExpectedIntervalNs = 0L
                pendingStartedDuringWarmup = false
                writeH2Stream(ctx, h2Handler!!, expected, warmup)
                flushIfNeeded(channel)
            }
            if (activeStreams.isEmpty() && !budget.hasRemaining()) {
                channel.close()
                markFinished()
            } else if (activeStreams.size < effectiveMaxStreams && !goAwayReceived && budget.hasRemaining()) {
                markIdle()
            }
        } else {
            fillH2Streams(ctx)
            flushIfNeeded(channel)
        }
    }

    private fun fillH2Streams(ctx: ChannelHandlerContext) {
        val handler = h2Handler ?: return
        while (!shuttingDown && !stopSignal.isStopped && !goAwayReceived && activeStreams.size < effectiveMaxStreams) {
            if (nextStreamId > Int.MAX_VALUE - 2) {
                goAwayReceived = true
                if (activeStreams.isEmpty()) {
                    ctx.close()
                }
                return
            }
            val warmup = budget.isWarmupActive
            if (!budget.tryAcquire()) {
                if (activeStreams.isEmpty()) {
                    ctx.close()
                    markFinished()
                }
                return
            }
            writeH2Stream(ctx, handler, expectedIntervalNs = 0L, startedDuringWarmup = warmup)
        }
    }

    private fun writeH2Stream(
        ctx: ChannelHandlerContext,
        handler: Http2ConnectionHandler,
        expectedIntervalNs: Long,
        startedDuringWarmup: Boolean,
    ) {
        val streamId = nextStreamId
        nextStreamId += 2
        val state = acquireStreamState()
        state.startNs = System.nanoTime()
        state.expectedIntervalNs = expectedIntervalNs
        state.startedDuringWarmup = startedDuringWarmup
        state.statusCode = 0
        state.bytesRead = 0L
        activeStreams.put(streamId, state)

        if (timeoutFuture == null) {
            armTimeoutWatchdog(requestTimeoutNs)
        }

        val body = bodyTemplate
        val encoder = handler.encoder()
        encoder.writeHeaders(ctx, streamId, http2Headers, 0, body == null, ctx.voidPromise())
        if (body != null) {
            encoder.writeData(ctx, streamId, body.retainedDuplicate(), 0, true, ctx.voidPromise())
        }
        needsFlush = true
    }

    private fun completeH2Stream(ctx: ChannelHandlerContext, streamId: Int) {
        val state = activeStreams.remove(streamId) ?: return
        if (!state.startedDuringWarmup) {
            sink.onSuccess(
                latencyNs = System.nanoTime() - state.startNs,
                statusCode = state.statusCode,
                bodyBytesRead = state.bytesRead,
                expectedIntervalNs = state.expectedIntervalNs,
            )
        }
        releaseStreamState(state)
        afterH2StreamFinished(ctx)
    }

    private fun failH2Stream(ctx: ChannelHandlerContext, streamId: Int, errorKind: RequestErrorKind) {
        val state = activeStreams.remove(streamId) ?: return
        if (!state.startedDuringWarmup) {
            sink.onError(
                latencyNs = System.nanoTime() - state.startNs,
                errorKind = errorKind,
                expectedIntervalNs = state.expectedIntervalNs,
            )
        }
        releaseStreamState(state)
        afterH2StreamFinished(ctx)
    }

    private fun afterH2StreamFinished(ctx: ChannelHandlerContext) {
        if (
            isOpenLoop &&
            !shuttingDown &&
            !stopSignal.isStopped &&
            pendingOpenLoopDispatch &&
            !goAwayReceived &&
            activeStreams.size < effectiveMaxStreams
        ) {
            val expected = pendingExpectedIntervalNs
            val warmup = pendingStartedDuringWarmup
            pendingOpenLoopDispatch = false
            pendingExpectedIntervalNs = 0L
            pendingStartedDuringWarmup = false
            h2Handler?.let { handler ->
                writeH2Stream(ctx, handler, expected, warmup)
                flushIfNeeded(ctx.channel())
            }
        }
        if (goAwayReceived) {
            if (activeStreams.isEmpty()) {
                ctx.close()
            }
            return
        }
        if (isOpenLoop) {
            if (!shuttingDown && !stopSignal.isStopped) {
                if (budget.hasRemaining()) {
                    if (!pendingOpenLoopDispatch && activeStreams.size < effectiveMaxStreams) {
                        markIdle()
                    }
                } else if (activeStreams.isEmpty() && !pendingOpenLoopDispatch) {
                    ctx.close()
                    markFinished()
                }
            }
        } else {
            fillH2Streams(ctx)
        }
    }

    private fun failAllH2Streams(errorKind: RequestErrorKind) {
        val nowNs = System.nanoTime()
        val iter = activeStreams.entries().iterator()
        while (iter.hasNext()) {
            val state = iter.next().value()
            if (!state.startedDuringWarmup) {
                sink.onError(nowNs - state.startNs, errorKind, state.expectedIntervalNs)
            }
            releaseStreamState(state)
        }
        activeStreams.clear()
        cancelTimeoutWatchdog()
    }

    private fun onChannelInactive() {
        activeChannel = null
        h2Handler = null
        h2Ctx = null
        needsFlush = false
        cancelTimeoutWatchdog()
        if (!shuttingDown && !stopSignal.isStopped) {
            if (usingHttp1Fallback) {
                if (h1Fallback.inFlight > 0) h1Fallback.failAll(RequestErrorKind.CONNECTION_RESET)
            } else if (!activeStreams.isEmpty()) {
                failAllH2Streams(RequestErrorKind.CONNECTION_RESET)
            }
        } else {
            activeStreams.clear()
            h1Fallback.clear()
        }
        if (shuttingDown || stopSignal.isStopped) {
            pendingOpenLoopDispatch = false
            pendingExpectedIntervalNs = 0L
            pendingStartedDuringWarmup = false
            markFinished()
            return
        }
        if (pendingOpenLoopDispatch) {
            if (goAwayReceived) {
                // Keep the already-budgeted pending request and reconnect immediately after graceful GOAWAY.
                connect()
                return
            }
            val pendingWarmup = pendingStartedDuringWarmup
            val pendingExpected = pendingExpectedIntervalNs
            pendingOpenLoopDispatch = false
            pendingExpectedIntervalNs = 0L
            pendingStartedDuringWarmup = false
            if (!pendingWarmup && !budget.isWarmupActive) {
                sink.onError(0L, RequestErrorKind.CONNECTION_RESET, pendingExpected)
            }
            if (budget.hasRemaining()) {
                scheduleOpenLoopIdleAfterBackoff()
            } else {
                markFinished()
            }
            return
        }
        if (!budget.hasRemaining()) {
            markFinished()
        } else if (isOpenLoop) {
            if (goAwayReceived) {
                markIdle()
            } else {
                scheduleOpenLoopIdleAfterBackoff()
            }
        } else {
            scheduleReconnect(withBackoff = !goAwayReceived)
        }
    }

    private fun flushIfNeeded(channel: Channel) {
        if (needsFlush && channel.isActive) {
            needsFlush = false
            channel.flush()
        }
    }

    private fun armTimeoutWatchdog(delayNs: Long) {
        timeoutFuture = eventLoop.schedule(
            {
                timeoutFuture = null
                if (shuttingDown || finished || stopSignal.isStopped) return@schedule
                val channel = activeChannel
                val nowNs = System.nanoTime()
                if (usingHttp1Fallback) {
                    h1Fallback.checkTimeouts(nowNs, channel)
                    return@schedule
                }
                if (activeStreams.isEmpty()) {
                    if (channel != null && channel.isActive) {
                        armTimeoutWatchdog(requestTimeoutNs)
                    }
                    return@schedule
                }
                var oldestElapsedNs = 0L
                val iter = activeStreams.entries().iterator()
                var anyExpired = false
                while (iter.hasNext()) {
                    val elapsedNs = nowNs - iter.next().value().startNs
                    if (elapsedNs >= requestTimeoutNs) {
                        anyExpired = true
                        break
                    }
                    if (elapsedNs > oldestElapsedNs) {
                        oldestElapsedNs = elapsedNs
                    }
                }
                if (anyExpired) {
                    val releaseIter = activeStreams.entries().iterator()
                    while (releaseIter.hasNext()) {
                        val state = releaseIter.next().value()
                        val ageNs = nowNs - state.startNs
                        if (!state.startedDuringWarmup && ageNs >= requestTimeoutNs) {
                            sink.onError(ageNs, RequestErrorKind.REQUEST_TIMEOUT, state.expectedIntervalNs)
                        }
                        releaseStreamState(state)
                    }
                    activeStreams.clear()
                    channel?.close()
                } else {
                    armTimeoutWatchdog((requestTimeoutNs - oldestElapsedNs).coerceAtLeast(NS_PER_MILLISECOND))
                }
            },
            delayNs.coerceAtLeast(NS_PER_MILLISECOND),
            TimeUnit.NANOSECONDS,
        )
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

    private fun acquireStreamState(): H2StreamState = statePool.pollFirst() ?: H2StreamState()

    private fun releaseStreamState(state: H2StreamState) {
        if (statePool.size < desiredMaxStreams) {
            statePool.addLast(state)
        }
    }

    private inner class ClientFrameListener : Http2EventAdapter() {
        override fun onSettingsRead(ctx: ChannelHandlerContext, settings: Http2Settings) {
            settings.maxConcurrentStreams()?.let { max ->
                serverMaxConcurrentStreams = max.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                if (!isOpenLoop && activeChannel != null && !goAwayReceived) {
                    fillH2Streams(h2Ctx ?: ctx)
                } else if (isOpenLoop && activeStreams.size < effectiveMaxStreams && !goAwayReceived && budget.hasRemaining()) {
                    markIdle()
                }
            }
        }

        override fun onHeadersRead(
            ctx: ChannelHandlerContext,
            streamId: Int,
            headers: Http2Headers,
            streamDependency: Int,
            weight: Short,
            exclusive: Boolean,
            padding: Int,
            endStream: Boolean,
        ) {
            onHeadersRead(ctx, streamId, headers, padding, endStream)
        }

        override fun onHeadersRead(
            ctx: ChannelHandlerContext,
            streamId: Int,
            headers: Http2Headers,
            padding: Int,
            endStream: Boolean,
        ) {
            val state = activeStreams.get(streamId) ?: return
            val status = headers.status().parseHttpStatusCode()
            if (status in 100..199) {
                return // Informational headers; wait for final status.
            }
            state.statusCode = status
            if (endStream) {
                completeH2Stream(h2Ctx ?: ctx, streamId)
            }
        }

        override fun onDataRead(
            ctx: ChannelHandlerContext,
            streamId: Int,
            data: ByteBuf,
            padding: Int,
            endOfStream: Boolean,
        ): Int {
            val state = activeStreams.get(streamId)
            val consumed = data.readableBytes() + padding
            if (state != null) {
                state.bytesRead += data.readableBytes()
                if (endOfStream) {
                    completeH2Stream(h2Ctx ?: ctx, streamId)
                }
            }
            return consumed
        }

        override fun onRstStreamRead(ctx: ChannelHandlerContext, streamId: Int, errorCode: Long) {
            val errorKind = if (
                errorCode == Http2Error.CANCEL.code() || errorCode == Http2Error.REFUSED_STREAM.code()
            ) {
                RequestErrorKind.CONNECTION_RESET
            } else {
                RequestErrorKind.PROTOCOL_ERROR
            }
            failH2Stream(h2Ctx ?: ctx, streamId, errorKind)
        }

        override fun onGoAwayRead(
            ctx: ChannelHandlerContext,
            lastStreamId: Int,
            errorCode: Long,
            debugData: ByteBuf,
        ) {
            goAwayReceived = true
            val nowNs = System.nanoTime()
            val iter = activeStreams.entries().iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (entry.key() > lastStreamId) {
                    val state = entry.value()
                    if (!state.startedDuringWarmup) {
                        sink.onError(nowNs - state.startNs, RequestErrorKind.CONNECTION_RESET, state.expectedIntervalNs)
                    }
                    releaseStreamState(state)
                    iter.remove()
                }
            }
            if (activeStreams.isEmpty()) {
                cancelTimeoutWatchdog()
                ctx.close()
            }
        }
    }

    private inner class H2LifecycleHandler : ChannelInboundHandlerAdapter() {
        override fun channelActive(ctx: ChannelHandlerContext) {
            onHttp2Ready(ctx.channel())
            ctx.fireChannelActive()
        }

        override fun channelReadComplete(ctx: ChannelHandlerContext) {
            flushIfNeeded(ctx.channel())
            ctx.fireChannelReadComplete()
        }

        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
            if (!activeStreams.isEmpty() && !shuttingDown && !stopSignal.isStopped) {
                failAllH2Streams(cause.toNettyErrorKind())
            }
            ctx.close()
        }

        override fun channelInactive(ctx: ChannelHandlerContext) {
            onChannelInactive()
        }
    }

    private fun CharSequence?.parseHttpStatusCode(): Int {
        if (this == null || length < 3) return 0
        val d0 = this[0] - '0'
        val d1 = this[1] - '0'
        val d2 = this[2] - '0'
        if (d0 !in 0..9 || d1 !in 0..9 || d2 !in 0..9) return 0
        return d0 * 100 + d1 * 10 + d2
    }

    private class H2StreamState {
        var startNs: Long = 0L
        var expectedIntervalNs: Long = 0L
        var startedDuringWarmup: Boolean = false
        var statusCode: Int = 0
        var bytesRead: Long = 0L
    }
}

private const val DEFAULT_H2_MAX_CONCURRENT_STREAMS = 100
private const val H2_INITIAL_WINDOW_SIZE = 1_048_576
private const val H2_GRACEFUL_SHUTDOWN_MS = 2_000L
