package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSourceWindowTest {
    private fun clip(
        track: TimelineTrack,
        startMs: Long = 0L,
        endMs: Long = 10_000L,
        sourceStartMs: Long = 0L,
        sourceEndMs: Long = 10_000L
    ) = AudioMixClip(
        id = "audio",
        track = track,
        sourceUri = "content://audio/source",
        timelineStartMs = startMs,
        timelineEndMs = endMs,
        sourceStartMs = sourceStartMs,
        sourceEndMs = sourceEndMs,
        playbackSpeed = 1f,
        gain = 1f
    )

    @Test fun shortBackgroundMusicIsClippedToSourceAndLoopsAcrossFullReel() {
        val window = AudioSourceWindow.resolve(
            clip(TimelineTrack.MUSIC), sourceDurationMs = 3_000L, timelineDurationMs = 10_000L
        )
        assertEquals(0L, window.sourceStartMs)
        assertEquals(3_000L, window.sourceEndMs)
        assertTrue(window.loopToTimelineEnd)
    }

    @Test fun voiceoverShorterThanReelIsSafelyClippedWithoutLooping() {
        val window = AudioSourceWindow.resolve(
            clip(TimelineTrack.VOICEOVER), sourceDurationMs = 4_000L, timelineDurationMs = 10_000L
        )
        assertEquals(4_000L, window.sourceEndMs)
        assertFalse(window.loopToTimelineEnd)
    }

    @Test fun soundEffectNeverLoopsEvenWhenItSpansFullTimeline() {
        val window = AudioSourceWindow.resolve(
            clip(TimelineTrack.SOUND_EFFECT), sourceDurationMs = 2_000L, timelineDurationMs = 10_000L
        )
        assertEquals(2_000L, window.sourceEndMs)
        assertFalse(window.loopToTimelineEnd)
    }

    @Test fun musicStartingLaterDoesNotLoopToReelEnd() {
        val window = AudioSourceWindow.resolve(
            clip(TimelineTrack.MUSIC, startMs = 2_000L, endMs = 10_000L),
            sourceDurationMs = 3_000L,
            timelineDurationMs = 10_000L
        )
        assertFalse(window.loopToTimelineEnd)
    }

    @Test fun soundEffectKeepsTrimmedSourceOffsetAndClampsAtSourceEnd() {
        val window = AudioSourceWindow.resolve(
            clip(
                TimelineTrack.SOUND_EFFECT,
                startMs = 4_000L,
                endMs = 6_000L,
                sourceStartMs = 1_500L,
                sourceEndMs = 5_000L
            ),
            sourceDurationMs = 2_200L,
            timelineDurationMs = 10_000L
        )
        assertEquals(1_500L, window.sourceStartMs)
        assertEquals(2_200L, window.sourceEndMs)
        assertFalse(window.loopToTimelineEnd)
    }

    @Test fun soundEffectDoesNotLoopWhenSourceIsLongerThanItsTimelineClip() {
        val window = AudioSourceWindow.resolve(
            clip(TimelineTrack.SOUND_EFFECT, startMs = 2_000L, endMs = 3_000L),
            sourceDurationMs = 20_000L,
            timelineDurationMs = 10_000L
        )
        assertEquals(10_000L, window.sourceEndMs)
        assertFalse(window.loopToTimelineEnd)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsClipStartingAfterSourceEnd() {
        AudioSourceWindow.resolve(
            clip(TimelineTrack.VOICEOVER, sourceStartMs = 5_000L, sourceEndMs = 8_000L),
            sourceDurationMs = 4_000L,
            timelineDurationMs = 10_000L
        )
    }
}
