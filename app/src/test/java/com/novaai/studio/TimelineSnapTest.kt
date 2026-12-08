package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineSnapTest {
    private fun timeline() = MultiTrackTimeline(listOf(
        TimelineClip("v1", TimelineTrack.VIDEO, "content://video", 1_000L, 0L, 2_000L),
        TimelineClip("music", TimelineTrack.MUSIC, "content://music", 4_000L, 0L, 1_000L)
    ))

    @Test fun snapsToNearestGridLineWithinTolerance() {
        assertEquals(1_000L, TimelineSnap.snap(1_075L, timeline()))
        assertEquals(1_500L, TimelineSnap.snap(1_430L, timeline()))
    }

    @Test fun snapsToClipEdgesAndPlayhead() {
        assertEquals(3_000L, TimelineSnap.snap(2_920L, timeline()))
        assertEquals(2_500L, TimelineSnap.snap(2_560L, timeline(), playheadMs = 2_500L))
    }

    @Test fun closestCandidateWinsAndOutOfRangeDoesNotSnap() {
        assertEquals(1_000L, TimelineSnap.snap(1_040L, timeline(), thresholdMs = 100L))
        assertEquals(1_260L, TimelineSnap.snap(1_260L, timeline(), thresholdMs = 100L))
    }

    @Test fun exactThresholdIsIncluded() {
        assertEquals(1_000L, TimelineSnap.snap(1_120L, timeline(), thresholdMs = 120L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidGrid() {
        TimelineSnap.snap(100L, timeline(), gridIntervalMs = 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativePosition() {
        TimelineSnap.snap(-1L, timeline())
    }

    @Test fun handlesPositionsNearLongMaximumWithoutOverflow() {
        val position = Long.MAX_VALUE - 10L
        assertEquals(position, TimelineSnap.snap(position, MultiTrackTimeline(), gridIntervalMs = 500L))
    }
}
