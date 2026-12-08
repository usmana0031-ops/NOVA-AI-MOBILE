package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioCrossfadePlannerTest {
    private fun clip(
        id: String,
        track: TimelineTrack,
        startMs: Long,
        endMs: Long,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L
    ) = AudioMixClip(
        id = id,
        track = track,
        sourceUri = "content://audio/$id",
        timelineStartMs = startMs,
        timelineEndMs = endMs,
        sourceStartMs = 0L,
        sourceEndMs = endMs - startMs,
        playbackSpeed = 1f,
        gain = 1f,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs
    )

    @Test fun overlappingMusicClipsReceiveMatchingCrossfadeDurations() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("music-a", TimelineTrack.MUSIC, 0L, 5_000L),
            clip("music-b", TimelineTrack.MUSIC, 3_800L, 8_000L)
        ))
        assertEquals(1_200L, result.first { it.id == "music-a" }.fadeOutMs)
        assertEquals(1_200L, result.first { it.id == "music-b" }.fadeInMs)
    }

    @Test fun overlappingVoiceoverClipsCrossfadeButSoundEffectsDoNot() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("voice-a", TimelineTrack.VOICEOVER, 0L, 3_000L),
            clip("voice-b", TimelineTrack.VOICEOVER, 2_500L, 5_000L),
            clip("hit-a", TimelineTrack.SOUND_EFFECT, 0L, 3_000L),
            clip("hit-b", TimelineTrack.SOUND_EFFECT, 2_500L, 5_000L)
        ))
        assertEquals(500L, result.first { it.id == "voice-a" }.fadeOutMs)
        assertEquals(500L, result.first { it.id == "voice-b" }.fadeInMs)
        assertEquals(0L, result.first { it.id == "hit-a" }.fadeOutMs)
        assertEquals(0L, result.first { it.id == "hit-b" }.fadeInMs)
    }

    @Test fun preservesLongerManuallyConfiguredFades() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("a", TimelineTrack.MUSIC, 0L, 5_000L, fadeOutMs = 2_000L),
            clip("b", TimelineTrack.MUSIC, 4_000L, 8_000L, fadeInMs = 1_500L)
        ))
        assertEquals(2_000L, result.first { it.id == "a" }.fadeOutMs)
        assertEquals(1_500L, result.first { it.id == "b" }.fadeInMs)
    }

    @Test fun adjacentClipsDoNotReceiveAutomaticCrossfades() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("a", TimelineTrack.MUSIC, 0L, 5_000L),
            clip("b", TimelineTrack.MUSIC, 5_000L, 8_000L)
        ))
        assertEquals(0L, result.first { it.id == "a" }.fadeOutMs)
        assertEquals(0L, result.first { it.id == "b" }.fadeInMs)
    }

    @Test fun crossfadeDurationsAreClampedToClipDuration() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("short-a", TimelineTrack.MUSIC, 0L, 1_000L),
            clip("long-b", TimelineTrack.MUSIC, 100L, 3_000L)
        ))
        assertEquals(900L, result.first { it.id == "short-a" }.fadeOutMs)
        assertEquals(900L, result.first { it.id == "long-b" }.fadeInMs)
    }

    @Test fun containedOverlayDoesNotFadeOutTheLongerBackgroundClip() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("background", TimelineTrack.MUSIC, 0L, 10_000L),
            clip("overlay", TimelineTrack.MUSIC, 4_000L, 6_000L)
        ))
        assertEquals(0L, result.first { it.id == "background" }.fadeOutMs)
        assertEquals(0L, result.first { it.id == "overlay" }.fadeInMs)
    }

    @Test fun laterHandoffIsFoundEvenWhenAnEarlierOverlayIsNested() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("background", TimelineTrack.MUSIC, 0L, 10_000L),
            clip("overlay", TimelineTrack.MUSIC, 2_000L, 3_000L),
            clip("replacement", TimelineTrack.MUSIC, 7_000L, 12_000L)
        ))
        assertEquals(3_000L, result.first { it.id == "background" }.fadeOutMs)
        assertEquals(3_000L, result.first { it.id == "replacement" }.fadeInMs)
        assertEquals(0L, result.first { it.id == "overlay" }.fadeInMs)
        assertEquals(0L, result.first { it.id == "overlay" }.fadeOutMs)
    }

    @Test fun sameStartClipsDoNotCreateAnArtificialCrossfade() {
        val result = AudioCrossfadePlanner.apply(listOf(
            clip("a", TimelineTrack.VOICEOVER, 1_000L, 5_000L),
            clip("b", TimelineTrack.VOICEOVER, 1_000L, 7_000L)
        ))
        assertEquals(0L, result.first { it.id == "a" }.fadeOutMs)
        assertEquals(0L, result.first { it.id == "b" }.fadeInMs)
    }
}
