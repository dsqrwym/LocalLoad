package org.dsqrwym.localload.engine.driver.netty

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
