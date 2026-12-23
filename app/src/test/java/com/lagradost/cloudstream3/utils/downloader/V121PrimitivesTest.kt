package com.lagradost.cloudstream3.utils.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class V121PrimitivesTest {
    @Test
    fun speedMeterUsesOnlyTheSlidingWindow() {
        val meter = SpeedMeter(windowMs = 10_000)
        meter.add(SpeedSample(0, 0))
        meter.add(SpeedSample(5_000, 5_000))
        assertEquals(500.0, meter.add(SpeedSample(15_000, 10_000)), 0.1)
    }

    @Test
    fun progressMathClampsPercentAndComputesCeilingEta() {
        assertEquals(25, ProgressMath.percent(25, 100))
        assertEquals(100, ProgressMath.percent(150, 100))
        assertEquals(0, ProgressMath.percent(50, 0))
        assertEquals(3L, ProgressMath.etaSeconds(0, 10, 4.0))
        assertNull(ProgressMath.etaSeconds(0, 10, 0.0))
        assertEquals("1h 1m 1s", ProgressMath.formatEta(3661))
        assertEquals("", ProgressMath.formatEta(null))
    }

    @Test
    fun advancingBytesLeaveQueuedState() {
        assertEquals(
            DownloadProgressState.DOWNLOADING,
            DownloadStateMapper.map(DownloadProgressState.QUEUED, 0, 1, 100),
        )
        assertEquals(
            DownloadProgressState.COMPLETED,
            DownloadStateMapper.map(DownloadProgressState.DOWNLOADING, 99, 100, 100),
        )
        assertEquals(
            DownloadProgressState.QUEUED,
            DownloadStateMapper.map(DownloadProgressState.QUEUED, 0, 0, 100),
        )
    }

    @Test
    fun stallPolicyWaitsAtFifteenSecondsThenReconnectsAndBacksOff() {
        val policy = StallPolicy()
        assertEquals(StallAction.WAIT, policy.decide(14_999, 0, 0).action)
        assertEquals(StallAction.RECONNECT_RANGE, policy.decide(15_000, 0, 0).action)
        assertEquals(1_000L, policy.decide(15_000, 0, 0).retryDelayMs)
        assertEquals(StallAction.RETRY, policy.decide(15_000, 0, 1).action)
        assertEquals(2_000L, policy.decide(15_000, 0, 1).retryDelayMs)
        assertEquals(4_000L, policy.decide(15_000, 0, 2).retryDelayMs)
        assertEquals(StallAction.FAILED, policy.decide(15_000, 0, 3).action)
    }
}
