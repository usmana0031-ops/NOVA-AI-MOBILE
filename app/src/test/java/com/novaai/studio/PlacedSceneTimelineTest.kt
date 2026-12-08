package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacedSceneTimelineTest {
    @Test fun requestedGapIsReflectedInAbsoluteClipPositions() {
        val slots = PlacedSceneTimeline.buildSceneSlots(
            listOf(2_000L, 3_000L), emptyList(), 1_000L, listOf(null, 5_000L)
        )
        assertEquals(1_000L, slots[0].startMs)
        assertEquals(3_000L, slots[0].endMs)
        assertEquals(5_000L, slots[1].startMs)
        assertEquals(9_000L, PlacedSceneTimeline.calculateTotalDurationMs(slots, 1_000L))
    }

    @Test fun placementBeforePreviousClipEndIsClampedToSafeSequentialStart() {
        val slots = PlacedSceneTimeline.buildSceneSlots(
            listOf(2_000L, 2_000L), emptyList(), 0L, listOf(0L, 500L)
        )
        assertEquals(2_000L, slots[1].startMs)
    }

    @Test fun placementIncludesTransitionPauseInMinimumNextStart() {
        val slots = PlacedSceneTimeline.buildSceneSlots(
            listOf(2_000L, 2_000L), listOf("Black pause 0.4s"), 0L, listOf(null, 2_100L)
        )
        assertEquals(2_400L, slots[1].startMs)
    }

    @Test fun defaultPlacementPreservesExistingSequentialReelTiming() {
        val slots = PlacedSceneTimeline.buildSceneSlots(
            listOf(2_000L, 3_000L), listOf("Black pause 0.4s"), 1_000L
        )
        assertEquals(1_000L, slots[0].startMs)
        assertEquals(3_400L, slots[1].startMs)
        assertEquals(6_400L, PlacedSceneTimeline.calculateTotalDurationMs(slots))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPlacementListWithWrongSize() {
        PlacedSceneTimeline.buildSceneSlots(listOf(1_000L, 2_000L), emptyList(), requestedStartsMs = listOf(0L))
    }
}
