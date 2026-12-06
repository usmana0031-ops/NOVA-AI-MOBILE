package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class SceneTimelineTest {
    @Test
    fun imageUsesRequestedDuration() {
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(true, 5_000L, 2_000L))
    }

    @Test
    fun videoUsesShorterSourceDuration() {
        assertEquals(2_500L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, 2_500L))
    }

    @Test
    fun videoIsCappedAtRequestedDuration() {
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, 8_000L))
    }

    @Test
    fun missingOrInvalidVideoMetadataFallsBackToRequestedDuration() {
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, null))
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, 0L))
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, -1L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveRequestedDuration() {
        SceneTimeline.resolveSceneDurationMs(false, 0L, 1_000L)
    }
}
