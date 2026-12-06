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

    @Test
    fun totalDurationIncludesAllSceneDurations() {
        assertEquals(8_000L, SceneTimeline.calculateTotalDurationMs(listOf(3_000L, 5_000L), emptyList()))
    }

    @Test
    fun totalDurationIncludesOpeningAndEndingTitles() {
        assertEquals(
            14_000L,
            SceneTimeline.calculateTotalDurationMs(
                sceneDurationsMs = listOf(4_000L, 4_000L),
                transitions = emptyList(),
                openingTitleDurationMs = 3_000L,
                endingTitleDurationMs = 3_000L
            )
        )
    }

    @Test
    fun totalDurationAddsBlackPausesOnlyBetweenScenes() {
        assertEquals(
            9_200L,
            SceneTimeline.calculateTotalDurationMs(
                sceneDurationsMs = listOf(3_000L, 3_000L, 2_000L),
                transitions = listOf("Black pause 0.4s", "Black pause 0.8s", "Black pause 0.8s")
            )
        )
    }

    @Test
    fun unknownTransitionsDoNotAddTime() {
        assertEquals(
            6_000L,
            SceneTimeline.calculateTotalDurationMs(
                sceneDurationsMs = listOf(3_000L, 3_000L),
                transitions = listOf("Cross dissolve")
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptySceneTimeline() {
        SceneTimeline.calculateTotalDurationMs(emptyList(), emptyList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveSceneDuration() {
        SceneTimeline.calculateTotalDurationMs(listOf(1_000L, 0L), emptyList())
    }
}
