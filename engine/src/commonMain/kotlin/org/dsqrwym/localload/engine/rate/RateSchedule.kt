package org.dsqrwym.localload.engine.rate

import org.dsqrwym.localload.engine.config.NS_PER_SECOND
import org.dsqrwym.localload.engine.config.RateSpec

internal interface RateSchedule {
    fun rpsAt(elapsedMs: Long): Double
    fun isExhaustedAt(elapsedMs: Long): Boolean = false
}

internal fun RateSpec.toSchedule(): RateSchedule = when (this) {
    is RateSpec.Constant -> ConstantRateSchedule(rps)
    is RateSpec.Ramp -> RampRateSchedule(startRps, targetRps, rampUpMs)
    is RateSpec.Step -> StepRateSchedule(steps.sortedBy { it.atMs })
    is RateSpec.Composite -> CompositeRateSchedule(segments)
}

internal fun Double.toExpectedIntervalNs(): Long {
    if (!isFinite() || this <= 0.0) return 0L
    return (NS_PER_SECOND / this).toLong().coerceAtLeast(1L)
}

private class ConstantRateSchedule(
    private val rps: Double,
) : RateSchedule {
    override fun rpsAt(elapsedMs: Long): Double = rps
}

private class RampRateSchedule(
    private val startRps: Double,
    private val targetRps: Double,
    private val rampUpMs: Long,
) : RateSchedule {
    override fun rpsAt(elapsedMs: Long): Double {
        if (elapsedMs <= 0L) return startRps
        if (elapsedMs >= rampUpMs) return targetRps
        val progress = elapsedMs.toDouble() / rampUpMs.toDouble()
        return startRps + (targetRps - startRps) * progress
    }
}

private class StepRateSchedule(
    private val sortedSteps: List<RateSpec.StepPoint>,
) : RateSchedule {
    private val lastStep = sortedSteps.lastOrNull()

    override fun rpsAt(elapsedMs: Long): Double {
        var current = 0.0
        for (step in sortedSteps) {
            if (step.atMs <= elapsedMs) {
                current = step.rps
            } else {
                break
            }
        }
        return current
    }

    override fun isExhaustedAt(elapsedMs: Long): Boolean =
        lastStep == null || (elapsedMs >= lastStep.atMs && lastStep.rps <= 0.0)
}

private class CompositeRateSchedule(
    private val segments: List<RateSpec.Segment>,
) : RateSchedule {
    private val maxToMs = segments.maxOfOrNull { it.toMs } ?: 0L

    override fun rpsAt(elapsedMs: Long): Double {
        for (segment in segments) {
            if (elapsedMs >= segment.fromMs && elapsedMs < segment.toMs) {
                return segment.rps
            }
        }
        return 0.0
    }

    override fun isExhaustedAt(elapsedMs: Long): Boolean = elapsedMs >= maxToMs
}
