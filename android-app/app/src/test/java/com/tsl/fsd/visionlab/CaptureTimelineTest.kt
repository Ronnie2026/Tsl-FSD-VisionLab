package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.recorder.CaptureTimeline
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureTimelineTest {
    @Test
    fun durationAnchorsUseSmallestObservedOffsetAndRetainSpread() {
        val timeline = CaptureTimeline(1_000_000_000L)
        timeline.recordStart(1_100_000_000L)
        timeline.recordProgress(2_250_000_000L, 1_000_000_000L)
        timeline.recordProgress(3_500_000_000L, 2_000_000_000L)
        timeline.recordProgress(4_200_000_000L, 3_000_000_000L)

        assertEquals("camerax_recorded_duration", timeline.method)
        assertEquals(1_200_000_000L, timeline.videoZeroNs)
        assertEquals(300_000_000L, timeline.anchorSpreadNs)
        assertEquals(3, timeline.anchorCount)
        assertEquals(1.8, timeline.videoSeconds(3_000_000_000L, 4_000_000_000L), 0.000001)
    }

    @Test
    fun shortCaptureFallsBackToStartAndMarksStayInsideVideo() {
        val timeline = CaptureTimeline(1_000_000_000L)
        assertEquals("recording_request", timeline.method)
        timeline.recordStart(1_200_000_000L)
        timeline.recordProgress(1_200_000_000L, 0L)

        assertEquals("camerax_start_callback", timeline.method)
        assertEquals(0.0, timeline.videoSeconds(1_000_000_000L, 500_000_000L), 0.000001)
        assertEquals(0.5, timeline.videoSeconds(9_000_000_000L, 500_000_000L), 0.000001)
    }
}
