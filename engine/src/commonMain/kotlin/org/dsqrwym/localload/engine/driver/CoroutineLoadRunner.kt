package org.dsqrwym.localload.engine.driver

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.MS_PER_SECOND
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.rate.expectedIntervalNsForRps
import org.dsqrwym.localload.engine.rate.toSchedule
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.TimeSource

internal data class SingleRequestOutcome(
    val statusCode: Int,
    val bodyBytesRead: Long,
    val errorKind: RequestErrorKind? = null,
)

/**
 * 供 iOS (NSURLSession) 与 Web (fetch) 等异步回调驱动复用的公共协程调度器。
 * 统一处理 Warmup 精确隔离、TotalRequests 预算、Closed-Loop/Open-Loop 与协调遗漏修正。
 */
@OptIn(ExperimentalAtomicApi::class)
internal object CoroutineLoadRunner {
    private const val OPEN_LOOP_TICK_MS = 1L

    suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
        sendOnce: suspend () -> SingleRequestOutcome,
    ) = coroutineScope {
        val totalRequestsLimit = (spec.spec.stopCondition as? StopCondition.TotalRequests)?.count
        val hasWarmup = spec.spec.warmupMs > 0L
        val warmupActive = AtomicBoolean(hasWarmup)
        val remainingBudget = totalRequestsLimit?.let { AtomicLong(it) }

        fun tryAcquireBudget(): Boolean {
            if (warmupActive.load()) return true
            val rem = remainingBudget ?: return true
            while (true) {
                val current = rem.load()
                if (current <= 0L) return false
                if (rem.compareAndSet(expectedValue = current, newValue = current - 1L)) {
                    return true
                }
            }
        }

        val phaseStartRef = TimeSource.Monotonic.markNow()
        var measurementMark = if (hasWarmup) null else phaseStartRef

        val warmupJob: Job? = if (hasWarmup) {
            launch {
                val stopWatcher = launch {
                    stopSignal.awaitStop()
                }
                val timer = launch {
                    delay(spec.spec.warmupMs)
                    if (!stopSignal.isStopped && warmupActive.compareAndSet(expectedValue = true, newValue = false)) {
                        measurementMark = TimeSource.Monotonic.markNow()
                        onWarmupFinished()
                    }
                }
                try {
                    stopWatcher.join()
                } finally {
                    timer.cancel()
                    stopWatcher.cancel()
                }
            }
        } else {
            null
        }

        suspend fun runOne(expectedIntervalNs: Long, startedDuringWarmup: Boolean) {
            val startMark = TimeSource.Monotonic.markNow()
            val outcome = try {
                sendOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                SingleRequestOutcome(statusCode = 0, bodyBytesRead = 0L, errorKind = RequestErrorKind.OTHER)
            }
            if (startedDuringWarmup) return
            val latencyNs = startMark.elapsedNow().inWholeNanoseconds.coerceAtLeast(0L)
            val err = outcome.errorKind
            if (err != null) {
                sink.onError(latencyNs, err, expectedIntervalNs)
            } else {
                sink.onSuccess(latencyNs, outcome.statusCode, outcome.bodyBytesRead, expectedIntervalNs)
            }
        }

        if (!hasWarmup && !stopSignal.isStopped) {
            measurementMark = TimeSource.Monotonic.markNow()
            onWarmupFinished()
        }

        val runnerJob: Job = when (val mode = spec.spec.mode) {
            is LoadMode.ClosedLoop -> launch {
                val workers = ArrayList<Job>(mode.concurrency)
                repeat(mode.concurrency) {
                    val worker = launch {
                        while (isActive && !stopSignal.isStopped) {
                            val isWarmup = warmupActive.load()
                            if (!tryAcquireBudget()) break
                            runOne(expectedIntervalNs = 0L, startedDuringWarmup = isWarmup)
                        }
                    }
                    workers.add(worker)
                }
                val stopCanceller = launch(start = CoroutineStart.UNDISPATCHED) {
                    stopSignal.awaitStop()
                    for (worker in workers) {
                        worker.cancel()
                    }
                }
                try {
                    workers.joinAll()
                } finally {
                    stopCanceller.cancel()
                }
            }

            is LoadMode.OpenLoop -> launch {
                val schedule = mode.rate.toSchedule()
                val semaphore = Semaphore(mode.maxConcurrency)
                val activeRequests = mutableSetOf<Job>()
                var budgetAccum = 0.0
                var lastElapsedMs = 0L
                var wasWarmup = warmupActive.load()

                val stopCanceller = launch(start = CoroutineStart.UNDISPATCHED) {
                    stopSignal.awaitStop()
                    for (job in activeRequests.toList()) {
                        job.cancel()
                    }
                }

                try {
                    while (isActive && !stopSignal.isStopped) {
                        val isWarmupNow = warmupActive.load()
                        if (wasWarmup && !isWarmupNow) {
                            wasWarmup = false
                            lastElapsedMs = 0L
                            budgetAccum = 0.0
                        }
                        val mark = measurementMark ?: phaseStartRef
                        val nowMs = mark.elapsedNow().inWholeMilliseconds
                        val dtMs = (nowMs - lastElapsedMs).coerceAtLeast(1L)
                        val rps = schedule.rpsAt(nowMs)
                        budgetAccum += rps * (dtMs.toDouble() / MS_PER_SECOND.toDouble())
                        lastElapsedMs = nowMs

                        var budgetExhausted = false
                        while (budgetAccum >= 1.0 && !stopSignal.isStopped && isActive) {
                            if (!semaphore.tryAcquire()) {
                                // At maxConcurrency saturation; drop backlog tick to avoid unbounded memory growth.
                                budgetAccum = budgetAccum.coerceAtMost(1.0)
                                break
                            }
                            if (!tryAcquireBudget()) {
                                semaphore.release()
                                budgetExhausted = true
                                break
                            }
                            budgetAccum -= 1.0
                            val expectedIntervalNs = if (isWarmupNow) 0L else expectedIntervalNsForRps(rps)
                            val reqJob = launch {
                                try {
                                    runOne(expectedIntervalNs = expectedIntervalNs, startedDuringWarmup = isWarmupNow)
                                } finally {
                                    semaphore.release()
                                }
                            }
                            activeRequests.add(reqJob)
                            reqJob.invokeOnCompletion { activeRequests.remove(reqJob) }
                        }

                        if (budgetExhausted) break
                        delay(OPEN_LOOP_TICK_MS)
                    }
                    activeRequests.toList().joinAll()
                } finally {
                    stopCanceller.cancel()
                }
            }
        }

        try {
            runnerJob.join()
        } finally {
            stopSignal.requestStop()
            warmupJob?.cancel()
            runnerJob.cancel()
        }
    }
}

private val FETCH_FORBIDDEN_EXACT_HEADERS: Set<String> = setOf(
    "accept-charset",
    "accept-encoding",
    "access-control-request-headers",
    "access-control-request-method",
    "connection",
    "content-length",
    "cookie",
    "cookie2",
    "date",
    "dnt",
    "expect",
    "host",
    "keep-alive",
    "origin",
    "referer",
    "set-cookie",
    "te",
    "trailer",
    "transfer-encoding",
    "upgrade",
    "via",
)

/**
 * 依 Fetch 规范过滤浏览器禁止脚本设置的请求头（大小写无关）。
 */
internal fun filterFetchForbiddenHeaders(headers: List<Pair<String, String>>): List<Pair<String, String>> {
    return headers.filter { (name, _) ->
        val lower = buildString(name.length) {
            for (ch in name) {
                append(if (ch in 'A'..'Z') (ch.code + 32).toChar() else ch)
            }
        }
        lower !in FETCH_FORBIDDEN_EXACT_HEADERS &&
            !lower.startsWith("proxy-") &&
            !lower.startsWith("sec-")
    }
}
