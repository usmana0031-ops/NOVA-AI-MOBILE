package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectTimelineFactoryTest {
    @Test fun mapsSceneSlotsAndAudioLayersToSharedTimeline() {
        val slots = SceneTimeline.buildSceneSlots(
            sceneDurationsMs = listOf(5_000L, 4_000L),
            transitions = listOf("Black pause 0.4s"),
            openingTitleDurationMs = 2_000L
        )
        val timeline = ProjectTimelineFactory.build(
            scenes = listOf(ProjectTimelineScene("content://scene/1", 1_000L), ProjectTimelineScene("content://scene/2")),
            sceneSlots = slots,
            musicUri = "content://audio/music",
            voiceoverUri = "content://audio/voice",
            durationMs = 11_400L,
            musicGain = 0.2f,
            voiceoverGain = 0.9f
        )
        assertEquals(4, timeline.clips.size)
        assertEquals(2, timeline.clipsOn(TimelineTrack.VIDEO).size)
        assertEquals(2_000L, timeline.clipsOn(TimelineTrack.VIDEO)[0].timelineStartMs)
        assertEquals(1_000L, timeline.clipsOn(TimelineTrack.VIDEO)[0].sourceStartMs)
        assertEquals(7_400L, timeline.clipsOn(TimelineTrack.VIDEO)[1].timelineStartMs)
        assertEquals(0.2f, timeline.clipsOn(TimelineTrack.MUSIC).single().gain)
        assertEquals(0.9f, timeline.clipsOn(TimelineTrack.VOICEOVER).single().gain)
        assertEquals(11_400L, timeline.durationMs)
    }

    @Test fun noAudioCreatesOnlyVideoClips() {
        val slots = SceneTimeline.buildSceneSlots(listOf(3_000L), emptyList())
        val timeline = ProjectTimelineFactory.build(
            listOf(ProjectTimelineScene("content://scene/1")), slots, null, null, 3_000L
        )
        assertEquals(1, timeline.clips.size)
        assertEquals(0, timeline.clipsOn(TimelineTrack.MUSIC).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMismatchedSceneAndSlotCounts() {
        ProjectTimelineFactory.build(
            listOf(ProjectTimelineScene("content://scene/1")), emptyList(), null, null, 0L
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfOrderSceneSlotIndices() {
        val slots = listOf(SceneTimelineSlot(1, 0L, 1_000L))
        ProjectTimelineFactory.build(
            listOf(ProjectTimelineScene("content://scene/1")), slots, null, null, 1_000L
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAudioOnlyReelWithoutVideoScenes() {
        ProjectTimelineFactory.build(emptyList(), emptyList(), "content://audio/music", null, 1_000L)
    }
}
