package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioTimelineScaleTest {
    @Test fun mapsRulerPositionToTimelineTimeAndClampsEdges() {
        assertEquals(0L, AudioTimelineScale.positionToTime(-10f, 100f, 10_000L))
        assertEquals(5_000L, AudioTimelineScale.positionToTime(50f, 100f, 10_000L))
        assertEquals(10_000L, AudioTimelineScale.positionToTime(120f, 100f, 10_000L))
    }

    @Test fun invalidRulerGeometrySafelyReturnsZero() {
        assertEquals(0L, AudioTimelineScale.positionToTime(20f, 0f, 10_000L))
        assertEquals(0L, AudioTimelineScale.positionToTime(Float.NaN, 100f, 10_000L))
        assertEquals(0L, AudioTimelineScale.positionToTime(20f, 100f, 0L))
    }

    @Test fun convertsDragPixelsToTimelineDeltaInBothDirections() {
        assertEquals(2_500L, AudioTimelineScale.pixelsToTimelineDelta(25f, 100f, 10_000L))
        assertEquals(-2_500L, AudioTimelineScale.pixelsToTimelineDelta(-25f, 100f, 10_000L))
    }

    @Test fun trimDeltaAccountsForPlaybackSpeed() {
        assertEquals(5_000L, AudioTimelineScale.pixelsToSourceDelta(25f, 100f, 10_000L, 2f))
        assertEquals(1_250L, AudioTimelineScale.pixelsToSourceDelta(25f, 100f, 10_000L, 0.5f))
        assertEquals(0L, AudioTimelineScale.pixelsToSourceDelta(25f, 0f, 10_000L, 1f))
    }

    @Test fun snapsDragTimeToNearestGridInterval() {
        assertEquals(1_200L, AudioTimelineScale.snapTime(1_249L, 100L))
        assertEquals(1_300L, AudioTimelineScale.snapTime(1_250L, 100L))
        assertEquals(0L, AudioTimelineScale.snapTime(-50L, 100L))
        assertEquals(1_234L, AudioTimelineScale.snapTime(1_234L, 1L))
    }
}
