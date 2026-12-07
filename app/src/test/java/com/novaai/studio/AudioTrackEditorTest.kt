package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioTrackEditorTest {
    private fun timeline() = MultiTrackTimeline(listOf(
        TimelineClip("music-a", TimelineTrack.MUSIC, "content://music/a", 0L, 0L, 10_000L, gain = 0.4f),
        TimelineClip("voice-a", TimelineTrack.VOICEOVER, "content://voice/a", 2_000L, 0L, 6_000L),
        TimelineClip("sfx-a", TimelineTrack.SOUND_EFFECT, "content://sfx/a", 4_000L, 0L, 1_000L)
    ))

    @Test fun movesClipWithoutChangingSourceRange() {
        val changed = AudioTrackEditor.move(timeline(), "voice-a", 3_500L)
        val clip = changed.clips.single { it.id == "voice-a" }
        assertEquals(3_500L, clip.timelineStartMs)
        assertEquals(6_000L, clip.sourceEndMs)
    }

    @Test fun trimsSourceRangeWithoutMovingTimelinePosition() {
        val changed = AudioTrackEditor.trim(timeline(), "music-a", 1_500L, 8_500L)
        val clip = changed.clips.single { it.id == "music-a" }
        assertEquals(0L, clip.timelineStartMs)
        assertEquals(1_500L, clip.sourceStartMs)
        assertEquals(8_500L, clip.sourceEndMs)
    }

    @Test fun adjustsGainIndependently() {
        val changed = AudioTrackEditor.gain(timeline(), "sfx-a", 1.75f)
        assertEquals(1.75f, changed.clips.single { it.id == "sfx-a" }.gain)
    }

    @Test fun splitsClipIntoTwoContinuousSourceRanges() {
        val changed = AudioTrackEditor.split(timeline(), "music-a", 4_000L, "music-b")
        assertEquals(2, changed.clipsOn(TimelineTrack.MUSIC).size)
        assertEquals(4_000L, changed.clips.single { it.id == "music-a" }.sourceEndMs)
        assertEquals(4_000L, changed.clips.single { it.id == "music-b" }.sourceStartMs)
    }

    @Test fun duplicatesClipImmediatelyAfterItAndPreservesProperties() {
        val source = timeline().clips.single { it.id == "music-a" }.copy(
            playbackSpeed = 1.5f, fadeInMs = 300L, fadeOutMs = 500L
        )
        val changed = AudioTrackEditor.duplicate(timeline().copy(
            clips = timeline().clips.map { if (it.id == source.id) source else it }
        ), "music-a", "music-copy")
        val copy = changed.clips.single { it.id == "music-copy" }
        assertEquals(source.timelineEndMs, copy.timelineStartMs)
        assertEquals(source.track, copy.track)
        assertEquals(source.sourceUri, copy.sourceUri)
        assertEquals(source.sourceStartMs, copy.sourceStartMs)
        assertEquals(source.sourceEndMs, copy.sourceEndMs)
        assertEquals(source.playbackSpeed, copy.playbackSpeed)
        assertEquals(source.gain, copy.gain)
        assertEquals(source.fadeInMs, copy.fadeInMs)
        assertEquals(source.fadeOutMs, copy.fadeOutMs)
    }

    @Test fun duplicateRejectsExistingId() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackEditor.duplicate(timeline(), "music-a", "voice-a")
        }
    }

    @Test fun duplicateRejectsWhenClipLimitReached() {
        val full = MultiTrackTimeline((0 until MultiTrackTimeline.MAX_CLIPS).map { index ->
            TimelineClip("clip-$index", TimelineTrack.MUSIC, "content://music/$index", 0L, 0L, 1_000L)
        })
        assertThrows(IllegalArgumentException::class.java) {
            AudioTrackEditor.duplicate(full, "clip-0", "clip-copy")
        }
    }

    @Test fun removesOnlySelectedClip() {
        val changed = AudioTrackEditor.remove(timeline(), "sfx-a")
        assertFalse(changed.clips.any { it.id == "sfx-a" })
        assertEquals(2, changed.clips.size)
    }

    @Test fun listsClipsByTrackAndTimelinePosition() {
        val changed = AudioTrackEditor.move(timeline(), "music-a", 5_000L)
        val tracks = AudioTrackEditor.clips(changed, TimelineTrack.MUSIC)
        assertEquals(listOf("music-a"), tracks.map { it.id })
        assertTrue(tracks.all { it.track == TimelineTrack.MUSIC })
    }
}
