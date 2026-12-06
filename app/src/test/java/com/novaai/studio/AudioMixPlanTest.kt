package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioMixPlanTest {
    private fun clip(
        id: String,
        track: TimelineTrack,
        start: Long,
        end: Long,
        gain: Float = 1f
    ) = TimelineClip(id, track, "content://audio/$id", start, 0L, end - start, gain = gain)

    @Test fun keepsMultipleAudioTracksAndTheirIndependentTiming() {
        val timeline = MultiTrackTimeline(listOf(
            clip("music-a", TimelineTrack.MUSIC, 0L, 8_000L, 0.2f),
            clip("music-b", TimelineTrack.MUSIC, 7_000L, 12_000L, 0.3f),
            clip("voice", TimelineTrack.VOICEOVER, 1_000L, 5_000L),
            clip("impact", TimelineTrack.SOUND_EFFECT, 4_000L, 4_800L),
            clip("video", TimelineTrack.VIDEO, 0L, 12_000L)
        ))
        val plan = AudioMixPlan.fromTimeline(timeline, 12_000L)
        assertEquals(4, plan.clips.size)
        assertEquals(listOf("music-a", "music-b"), plan.clipsOn(TimelineTrack.MUSIC).map { it.id })
        assertEquals(1_000L, plan.clipsOn(TimelineTrack.VOICEOVER).single().timelineStartMs)
        assertEquals(4_000L, plan.clipsOn(TimelineTrack.SOUND_EFFECT).single().timelineStartMs)
        assertEquals(0.2f, plan.clipsOn(TimelineTrack.MUSIC).first().gain)
    }

    @Test fun exportsMultipleSoundEffectsAtIndependentPositionsAndLevels() {
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(
            clip("impact", TimelineTrack.SOUND_EFFECT, 1_200L, 2_000L, 0.85f),
            clip("whoosh", TimelineTrack.SOUND_EFFECT, 3_500L, 4_100L, 0.55f),
            clip("ambience", TimelineTrack.SOUND_EFFECT, 3_800L, 6_000L, 0.25f)
        )), 6_000L)
        val effects = plan.clipsOn(TimelineTrack.SOUND_EFFECT)
        assertEquals(listOf("impact", "whoosh", "ambience"), effects.map { it.id })
        assertEquals(listOf(1_200L, 3_500L, 3_800L), effects.map { it.timelineStartMs })
        assertEquals(listOf(0.85f, 0.55f, 0.25f), effects.map { it.gain })
        assertTrue(plan.hasOverlap(TimelineTrack.SOUND_EFFECT))
    }

    @Test fun detectsOverlappingClipsOnSameTrack() {
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(
            clip("music-a", TimelineTrack.MUSIC, 0L, 5_000L),
            clip("music-b", TimelineTrack.MUSIC, 4_000L, 8_000L)
        )), 8_000L)
        assertTrue(plan.hasOverlap(TimelineTrack.MUSIC))
        assertFalse(plan.hasOverlap(TimelineTrack.VOICEOVER))
    }

    @Test fun adjacentClipsDoNotCountAsOverlap() {
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(
            clip("a", TimelineTrack.SOUND_EFFECT, 0L, 1_000L),
            clip("b", TimelineTrack.SOUND_EFFECT, 1_000L, 2_000L)
        )), 2_000L)
        assertFalse(plan.hasOverlap(TimelineTrack.SOUND_EFFECT))
    }

    @Test fun sortsClipsByTimelinePositionThenId() {
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(
            clip("later", TimelineTrack.MUSIC, 5_000L, 7_000L),
            clip("z", TimelineTrack.MUSIC, 1_000L, 2_000L),
            clip("a", TimelineTrack.MUSIC, 1_000L, 3_000L)
        )), 7_000L)
        assertEquals(listOf("a", "z", "later"), plan.clipsOn(TimelineTrack.MUSIC).map { it.id })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsClipBeyondExportDuration() {
        AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(
            clip("music", TimelineTrack.MUSIC, 0L, 6_000L)
        )), 5_000L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsVideoTrackQuery() {
        AudioMixPlan(1_000L, emptyList()).clipsOn(TimelineTrack.VIDEO)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidGain() {
        AudioMixClip("x", TimelineTrack.MUSIC, "content://audio/x", 0L, 1_000L,
            0L, 1_000L, 1f, Float.NaN)
    }

    @Test fun playbackSpeedChangesTimelineDurationWithoutChangingSourceRange() {
        val slowed = TimelineClip("slow", TimelineTrack.MUSIC, "content://audio/slow",
            2_000L, 1_000L, 5_000L, playbackSpeed = 0.5f)
        assertEquals(8_000L, slowed.durationMs)
        assertEquals(10_000L, slowed.timelineEndMs)
        assertEquals(4_000L, slowed.sourceEndMs - slowed.sourceStartMs)
    }

    @Test fun supportsTwoHundredPercentGainForAudioMixing() {
        val boosted = clip("boosted", TimelineTrack.SOUND_EFFECT, 0L, 1_000L, 2f)
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(boosted)), 1_000L)
        assertEquals(2f, plan.clips.single().gain)
    }

    @Test fun carriesIndependentPerClipFadeDurationsIntoExportPlan() {
        val timeline = MultiTrackTimeline(listOf(
            TimelineClip("music-fade", TimelineTrack.MUSIC, "content://audio/music", 0L, 0L, 8_000L,
                fadeInMs = 1_500L, fadeOutMs = 2_000L),
            TimelineClip("voice-fade", TimelineTrack.VOICEOVER, "content://audio/voice", 500L, 0L, 3_000L,
                fadeInMs = 250L, fadeOutMs = 400L)
        ))
        val plan = AudioMixPlan.fromTimeline(timeline, 8_000L)
        assertEquals(1_500L, plan.clips.first { it.id == "music-fade" }.fadeInMs)
        assertEquals(2_000L, plan.clips.first { it.id == "music-fade" }.fadeOutMs)
        assertEquals(250L, plan.clips.first { it.id == "voice-fade" }.fadeInMs)
        assertEquals(400L, plan.clips.first { it.id == "voice-fade" }.fadeOutMs)
    }

    @Test fun overlappingSoundEffectsKeepTheirOwnFadeEnvelopesWithoutAutoCrossfade() {
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(listOf(
            TimelineClip(
                "impact-a", TimelineTrack.SOUND_EFFECT, "content://audio/impact-a",
                1_000L, 0L, 2_000L, fadeInMs = 150L, fadeOutMs = 350L
            ),
            TimelineClip(
                "impact-b", TimelineTrack.SOUND_EFFECT, "content://audio/impact-b",
                2_500L, 0L, 1_500L, fadeInMs = 250L, fadeOutMs = 450L
            )
        )), 5_000L)
        val first = plan.clipsOn(TimelineTrack.SOUND_EFFECT).first()
        val second = plan.clipsOn(TimelineTrack.SOUND_EFFECT).last()
        assertEquals(150L, first.fadeInMs)
        assertEquals(350L, first.fadeOutMs)
        assertEquals(250L, second.fadeInMs)
        assertEquals(450L, second.fadeOutMs)
        assertTrue(plan.hasOverlap(TimelineTrack.SOUND_EFFECT))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeClipFadeDuration() {
        TimelineClip("bad-fade", TimelineTrack.MUSIC, "content://audio/bad", 0L, 0L, 1_000L, fadeInMs = -1L)
    }

    @Test fun emptyAudioMixIsValidForSilentExport() {
        val plan = AudioMixPlan.fromTimeline(MultiTrackTimeline(), 5_000L)
        assertTrue(plan.clips.isEmpty())
        assertEquals(5_000L, plan.durationMs)
    }
}
