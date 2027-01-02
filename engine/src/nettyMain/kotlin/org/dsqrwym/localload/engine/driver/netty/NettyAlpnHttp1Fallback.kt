package org.dsqrwym.localload.engine.driver.netty

import io.netty.buffer.ByteBuf
import io.netty.channel.Channel
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.handler.codec.http.HttpContent
import io.netty.handler.codec.http.HttpContentDecompressor
import io.netty.handler.codec.http.HttpObject
import io.netty.handler.codec.http.HttpResponse
import io.netty.handler.codec.http.HttpUtil
import io.netty.handler.codec.http.LastHttpContent
import io.netty.handler.ssl.SslHandshakeCompletionEvent
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND
import org.dsqrwym.localload.engine.driver.MetricsSink

/**
 * TLS + AUTO 模式下 ALPN 协商为 HTTP/1.1 时的单连接无锁回退状态机。
 */
internal class NettyAlpnHttp1Fallback(
    private val capacity: Int,
    private val keepAliveEnabled: Boolean,
    private val isHeadMethod: Boolean,
    private val compressionEnabled: Boolean,
    private val requestTimeoutNs: Long,
    private val http1RequestTemplate: ByteBuf,
    private val wireCounter: WireByteCountingHandler,
    private val sink: MetricsSink,
    private val budget: RequestBudget,
    private val isOpenLoop: Boolean,
    private val isStopping: () -> Boolean,
    private val consumePendingOpenLoop: () -> Pair<Long, Boolean>?,
    private val onEnsureWatchdog: () -> Unit,
    private val onCancelWatchdog: () -> Unit,
    private val onRearmWatchdog: (Long) -> Unit,
    private val onMarkNeedsFlush: (Channel) -> Unit,
    private val onFlushIfNeeded: (Channel) -> Unit,
    private val onSetActiveChannel: (Channel) -> Unit,
    private val onMarkIdle: () -> Unit,
    private val onMarkFinished: () -> Unit,
    private val onChannelInactive: () -> Unit,
) {
    private val startNsRing = LongArray(capacity)
    private val expectedRing = LongArray(capacity)
    private val warmupRing = BooleanArray(capacity)
    private var head = 0
    private var tail = 0
    var inFlight: Int = 0
        private set
    private var status = 0
    private var bytes = 0L
    private var closeAfter = false

    fun installPipeline(channel: Channel) {
        val pipeline = channel.pipeline()
        pipeline.addLast(wireCounter)
        pipeline.addLast(LoadHttpResponseDecoder(isHeadMethod))
        if (compressionEnabled) {
            pipeline.addLast(HttpContentDecompressor(0))
        }
        pipeline.addLast(FallbackHandler())
        if (channel.isActive) {
            onReady(channel)
        }
    }

    fun writeRequest(channel: Channel, expectedIntervalNs: Long, startedDuringWarmup: Boolean) {
        startNsRing[tail] = System.nanoTime()
        expectedRing[tail] = expectedIntervalNs
        warmupRing[tail] = startedDuringWarmup
        tail = (tail + 1) % capacity
        inFlight++
        onEnsureWatchdog()
        channel.write(http1RequestTemplate.retainedDuplicate(), channel.voidPromise())
        onMarkNeedsFlush(channel)
    }

    fun clear() {
        head = 0
        tail = 0
        inFlight = 0
        status = 0
        bytes = 0L
        closeAfter = false
    }

    fun failAll(errorKind: RequestErrorKind) {
        val nowNs = System.nanoTime()
        while (inFlight > 0) {
            val startNs = startNsRing[head]
            val expected = expectedRing[head]
            val warmup = warmupRing[head]
            head = (head + 1) % capacity
            inFlight--
            if (!warmup) {
                sink.onError(nowNs - startNs, errorKind, expected)
            }
        }
        onCancelWatchdog()
    }

    fun checkTimeouts(nowNs: Long, channel: Channel?) {
        if (inFlight == 0) {
            if (channel != null && channel.isActive) {
                onRearmWatchdog(requestTimeoutNs)
            }
            return
        }
        val elapsedNs = nowNs - startNsRing[head]
        if (elapsedNs >= requestTimeoutNs) {
            while (inFlight > 0) {
                val startNs = startNsRing[head]
                val expected = expectedRing[head]
                val warmup = warmupRing[head]
                val ageNs = nowNs - startNs
                head = (head + 1) % capacity
                inFlight--
                if (!warmup && ageNs >= requestTimeoutNs) {
                    sink.onError(ageNs, RequestErrorKind.REQUEST_TIMEOUT, expected)
                }
            }
            channel?.close()
        } else {
            onRearmWatchdog((requestTimeoutNs - elapsedNs).coerceAtLeast(NS_PER_MILLISECOND))
        }
    }

    private fun onReady(channel: Channel) {
        if (isStopping()) {
            channel.close()
            onMarkFinished()
            return
        }
        onSetActiveChannel(channel)
        if (isOpenLoop) {
            val pending = consumePendingOpenLoop()
            if (pending != null) {
                writeRequest(channel, pending.first, pending.second)
                onFlushIfNeeded(channel)
            } else if (budget.hasRemaining()) {
                onMarkIdle()
            } else {
                channel.close()
                onMarkFinished()
            }
        } else {
            fillPipeline(channel)
            onFlushIfNeeded(channel)
        }
    }

    private fun fillPipeline(channel: Channel) {
        while (!isStopping() && channel.isActive && inFlight < capacity) {
            val warmup = budget.isWarmupActive
            if (!budget.tryAcquire()) {
                if (inFlight == 0) {
                    channel.close()
                    onMarkFinished()
                }
                return
            }
            writeRequest(channel, expectedIntervalNs = 0L, startedDuringWarmup = warmup)
        }
    }

    private fun onResponse(ctx: ChannelHandlerContext, msg: HttpObject) {
        if (msg is HttpResponse) {
            if (inFlight == 0) {
                ctx.close()
                return
            }
            status = msg.status().code()
            bytes = 0L
            closeAfter = !keepAliveEnabled || !HttpUtil.isKeepAlive(msg)
        }
        if (msg is HttpContent) {
            bytes += msg.content().readableBytes()
        }
        if (msg is LastHttpContent) {
            if (inFlight == 0) {
                ctx.close()
                return
            }
            val startNs = startNsRing[head]
            val expected = expectedRing[head]
            val warmup = warmupRing[head]
            head = (head + 1) % capacity
            inFlight--
            val statusCode = status
            val bytesRead = bytes
            val shouldClose = closeAfter
            status = 0
            bytes = 0L
            closeAfter = false

            if (!warmup) {
                sink.onSuccess(System.nanoTime() - startNs, statusCode, bytesRead, expected)
            }
            if (shouldClose) {
                ctx.close()
            } else if (isOpenLoop) {
                if (inFlight == 0 && !isStopping()) {
                    if (budget.hasRemaining()) {
                        onMarkIdle()
                    } else {
                        ctx.close()
                        onMarkFinished()
                    }
                }
            } else {
                fillPipeline(ctx.channel())
            }
        }
    }

    private inner class FallbackHandler : SimpleChannelInboundHandler<HttpObject>() {
        override fun channelActive(ctx: ChannelHandlerContext) {
            onReady(ctx.channel())
        }

        override fun channelRead0(ctx: ChannelHandlerContext, msg: HttpObject) {
            onResponse(ctx, msg)
        }

        override fun channelReadComplete(ctx: ChannelHandlerContext) {
            onFlushIfNeeded(ctx.channel())
            ctx.fireChannelReadComplete()
        }

        override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
            if (evt is SslHandshakeCompletionEvent && !evt.isSuccess) {
                if (inFlight > 0 && !isStopping()) {
                    failAll(evt.cause().toNettyErrorKind())
                }
                ctx.close()
                return
            }
            ctx.fireUserEventTriggered(evt)
        }

        override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
            if (inFlight > 0 && !isStopping()) {
                failAll(cause.toNettyErrorKind())
            }
            ctx.close()
        }

        override fun channelInactive(ctx: ChannelHandlerContext) {
            onChannelInactive()
        }
    }
}
