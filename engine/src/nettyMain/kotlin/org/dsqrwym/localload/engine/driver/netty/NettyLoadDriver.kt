package org.dsqrwym.localload.engine.driver.netty

import io.netty.bootstrap.Bootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.PooledByteBufAllocator
import io.netty.channel.ChannelOption
import io.netty.channel.EventLoop
import io.netty.util.ReferenceCountUtil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.NS_PER_MILLISECOND
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.driver.MetricsSink
import org.dsqrwym.localload.engine.driver.StopSignal
import org.dsqrwym.localload.engine.rate.toExpectedIntervalNs
import org.dsqrwym.localload.engine.rate.toSchedule
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport

internal class NettyLoadDriver(
    private val transport: NettyTransportConfig,
) {
    suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        val maxConnections = when (val mode = spec.spec.mode) {
            is LoadMode.ClosedLoop -> mode.concurrency
            is LoadMode.OpenLoop -> mode.maxConcurrency
        }
        val requestedIoThreads = spec.spec.http.ioThreads
        val workerThreads = (if (requestedIoThreads > 0) {
            requestedIoThreads
        } else {
            Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        }).coerceIn(1, maxConnections)

        val useHttp2Path = spec.spec.http.version == HttpVersion.HTTP_2 ||
            (spec.spec.http.version == HttpVersion.AUTO && spec.url.isTls)

        val eventLoopGroup = transport.createEventLoopGroup(workerThreads)
        val requestTemplate: ByteBuf = spec.encodeHttp11Request().allocateRequestTemplate()
        val http2Headers = if (useHttp2Path) spec.toHttp2Headers() else null
        val bodyTemplate: ByteBuf? = if (useHttp2Path) spec.bodyBytes.allocateBodyTemplate() else null
        val sslContext = if (spec.url.isTls) {
            transport.createSslContext(spec.spec.http.allowInsecureTls, spec.spec.http.version)
        } else {
            null
        }

        val totalRequestsLimit = (spec.spec.stopCondition as? StopCondition.TotalRequests)?.count
        val hasWarmup = spec.spec.warmupMs > 0L
        val budget = RequestBudget(
            totalRequestsLimit = totalRequestsLimit,
            initialWarmupActive = hasWarmup,
        )

        val baseBootstrap = Bootstrap()
            .channel(transport.channelClass)
            .option(ChannelOption.TCP_NODELAY, true)
            .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
            .option(
                ChannelOption.CONNECT_TIMEOUT_MILLIS,
                spec.spec.http.connectTimeoutMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )

        val remainingSlots = AtomicInteger(maxConnections)
        val allSlotsDone = CompletableDeferred<Unit>()
        val idleSlots = ConcurrentLinkedQueue<ManagedSlot>()

        val eventLoops = ArrayList<EventLoop>(workerThreads)
        repeat(workerThreads) {
            eventLoops.add(eventLoopGroup.next())
        }

        val isOpenLoop = spec.spec.mode is LoadMode.OpenLoop
        val wireCounter = WireByteCountingHandler(sink)
        val slots = ArrayList<ManagedSlot>(maxConnections)
        for (idx in 0 until maxConnections) {
            val eventLoop = eventLoops[idx % workerThreads]
            val slot: ManagedSlot = if (useHttp2Path) {
                NettyHttp2ConnectionSlot(
                    eventLoop = eventLoop,
                    bootstrap = baseBootstrap,
                    spec = spec,
                    http2Headers = http2Headers!!,
                    bodyTemplate = bodyTemplate,
                    http1RequestTemplate = requestTemplate,
                    sslContext = sslContext,
                    wireCounter = wireCounter,
                    sink = sink,
                    stopSignal = stopSignal,
                    budget = budget,
                    isOpenLoop = isOpenLoop,
                    onIdle = { idle -> idleSlots.offer(idle) },
                    onSlotFinished = {
                        if (remainingSlots.decrementAndGet() == 0) {
                            allSlotsDone.complete(Unit)
                        }
                    },
                )
            } else {
                NettyConnectionSlot(
                    eventLoop = eventLoop,
                    bootstrap = baseBootstrap,
                    spec = spec,
                    requestTemplate = requestTemplate,
                    sslContext = sslContext,
                    transport = transport,
                    wireCounter = wireCounter,
                    sink = sink,
                    stopSignal = stopSignal,
                    budget = budget,
                    isOpenLoop = isOpenLoop,
                    onIdle = { idle -> idleSlots.offer(idle) },
                    onSlotFinished = {
                        if (remainingSlots.decrementAndGet() == 0) {
                            allSlotsDone.complete(Unit)
                        }
                    },
                )
            }
            slots.add(slot)
        }

        val measurementStartNs = AtomicLong(if (hasWarmup) 0L else System.nanoTime())
        val warmupFuture = if (hasWarmup) {
            eventLoops[0].schedule(
                {
                    if (!stopSignal.isStopped) {
                        measurementStartNs.set(System.nanoTime())
                        budget.endWarmup()
                        onWarmupFinished()
                    }
                },
                spec.spec.warmupMs,
                TimeUnit.MILLISECONDS,
            )
        } else {
            null
        }

        var pacerThread: Thread? = null
        try {
            if (!hasWarmup && !stopSignal.isStopped) {
                measurementStartNs.set(System.nanoTime())
                onWarmupFinished()
            }

            for (slot in slots) {
                slot.start()
            }

            if (spec.spec.mode is LoadMode.OpenLoop) {
                val schedule = spec.spec.mode.rate.toSchedule()
                val pacer = Thread(
                    {
                        var phaseStartNs = System.nanoTime()
                        var wasWarmup = budget.isWarmupActive
                        var nextSendNs = phaseStartNs

                        while (!stopSignal.isStopped && !allSlotsDone.isCompleted) {
                            val isWarmupNow = budget.isWarmupActive
                            if (wasWarmup && !isWarmupNow) {
                                wasWarmup = false
                                val mStart = measurementStartNs.get()
                                phaseStartNs = if (mStart > 0L) mStart else System.nanoTime()
                                nextSendNs = phaseStartNs
                            }

                            val elapsedMs = (System.nanoTime() - phaseStartNs) / NS_PER_MILLISECOND
                            val rps = schedule.rpsAt(elapsedMs)
                            if (rps <= 0.0) {
                                if (!isWarmupNow && schedule.isExhaustedAt(elapsedMs)) {
                                    for (s in slots) {
                                        s.finishWhenIdle()
                                    }
                                    break
                                }
                                LockSupport.parkNanos(NS_PER_MILLISECOND)
                                nextSendNs = System.nanoTime()
                                continue
                            }

                            val intervalNs = rps.toExpectedIntervalNs()
                            val nowNs = System.nanoTime()
                            val waitNs = nextSendNs - nowNs
                            if (waitNs > 0L) {
                                LockSupport.parkNanos(waitNs.coerceAtMost(MAX_PACER_PARK_NS))
                                continue
                            }

                            val slot = idleSlots.poll()
                            if (slot == null) {
                                if (!budget.hasRemaining()) {
                                    for (s in slots) {
                                        s.finishWhenIdle()
                                    }
                                    break
                                }
                                LockSupport.parkNanos(OPEN_LOOP_IDLE_PARK_NS)
                                continue
                            }

                            if (!budget.tryAcquire()) {
                                for (s in slots) {
                                    s.finishWhenIdle()
                                }
                                break
                            }

                            slot.dispatchOpenLoop(
                                expectedIntervalNs = if (isWarmupNow) 0L else intervalNs,
                                startedDuringWarmup = isWarmupNow,
                            )
                            nextSendNs += intervalNs
                        }
                    },
                    "localload-pacer",
                )
                pacer.isDaemon = true
                pacerThread = pacer
                pacer.start()
            }

            coroutineScope {
                val stopAwaitJob = launch {
                    stopSignal.awaitStop()
                    pacerThread?.let { LockSupport.unpark(it) }
                }
                try {
                    select {
                        allSlotsDone.onAwait { }
                        stopAwaitJob.onJoin { }
                    }
                } finally {
                    stopAwaitJob.cancel()
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                stopSignal.requestStop()
                warmupFuture?.cancel(false)
                pacerThread?.let {
                    LockSupport.unpark(it)
                    it.join(1_000L)
                }
                for (slot in slots) {
                    slot.shutdown()
                }
                allSlotsDone.join()
                eventLoopGroup.shutdownGracefully(
                    SHUTDOWN_QUIET_PERIOD_SEC,
                    SHUTDOWN_TIMEOUT_SEC,
                    TimeUnit.SECONDS,
                ).syncUninterruptibly()
                ReferenceCountUtil.safeRelease(requestTemplate)
                ReferenceCountUtil.safeRelease(bodyTemplate)
            }
        }
    }
}

private const val MAX_PACER_PARK_NS = 5_000_000L
