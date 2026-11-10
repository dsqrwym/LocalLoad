package org.dsqrwym.localload.engine

import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.rate.expectedIntervalNsForRps
import org.dsqrwym.localload.engine.rate.toSchedule
import kotlin.test.Test
import kotlin.test.assertEquals

class RateScheduleTest {
    @Test
    fun constantScheduleAlwaysReturnsConfiguredRps() {
        val schedule = RateSpec.Constant(rps = 250.0).toSchedule()
        assertEquals(250.0, schedule.rpsAt(0L))
        assertEquals(250.0, schedule.rpsAt(10_000L))
    }

    @Test
    fun rampScheduleInterpolatesAndClampsAtTarget() {
        val schedule = RateSpec.Ramp(startRps = 100.0, targetRps = 500.0, rampUpMs = 4_000L).toSchedule()
        assertEquals(100.0, schedule.rpsAt(0L))
        assertEquals(200.0, schedule.rpsAt(1_000L))
        assertEquals(300.0, schedule.rpsAt(2_000L))
        assertEquals(500.0, schedule.rpsAt(4_000L))
        assertEquals(500.0, schedule.rpsAt(9_000L))
    }

    @Test
    fun stepScheduleSortsPointsAndHoldsLatestStep() {
        val schedule = RateSpec.Step(
            steps = listOf(
                RateSpec.StepPoint(atMs = 5_000L, rps = 300.0),
                RateSpec.StepPoint(atMs = 1_000L, rps = 100.0),
                RateSpec.StepPoint(atMs = 3_000L, rps = 200.0),
            )
        ).toSchedule()
        assertEquals(0.0, schedule.rpsAt(500L))
        assertEquals(100.0, schedule.rpsAt(1_000L))
        assertEquals(100.0, schedule.rpsAt(2_999L))
        assertEquals(200.0, schedule.rpsAt(3_000L))
        assertEquals(300.0, schedule.rpsAt(8_000L))
    }

    @Test
    fun compositeScheduleMatchesSegmentsAndReturnsZeroOutside() {
        val schedule = RateSpec.Composite(
            segments = listOf(
                RateSpec.Segment(fromMs = 0L, toMs = 2_000L, rps = 50.0),
                RateSpec.Segment(fromMs = 3_000L, toMs = 5_000L, rps = 150.0),
            )
        ).toSchedule()
        assertEquals(50.0, schedule.rpsAt(1_999L))
        assertEquals(0.0, schedule.rpsAt(2_000L))
        assertEquals(150.0, schedule.rpsAt(3_000L))
        assertEquals(0.0, schedule.rpsAt(5_000L))
    }

    @Test
    fun expectedIntervalNsComputesFromRps() {
        assertEquals(1_000_000L, expectedIntervalNsForRps(1_000.0))
        assertEquals(10_000_000L, expectedIntervalNsForRps(100.0))
        assertEquals(0L, expectedIntervalNsForRps(0.0))
    }
}
