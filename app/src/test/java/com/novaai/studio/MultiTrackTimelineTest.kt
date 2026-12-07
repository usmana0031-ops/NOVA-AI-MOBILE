package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiTrackTimelineTest {
    private fun video(id: String = "v1") = TimelineClip(
        id = id, track = TimelineTrack.VIDEO, sourceUri = "content://media/video",
        timelineStartMs = 1_000L, sourceStartMs = 2_000L, sourceEndMs = 12_000L
    )

    @Test fun addsAndSortsIndependentTracks() {
        val timeline = MultiTrackTimeline()
            .add(video())
            .add(TimelineClip("music", TimelineTrack.MUSIC, "content://audio/music",
                0L, 0L, 20_000L, gain = 0.25f))
        assertEquals(20_000L, timeline.durationMs)
        assertEquals("music", timeline.clipsOn(TimelineTrack.MUSIC).single().id)
        assertEquals(2, timeline.clips.size)
    }

    @Test fun independentVideoOverlayTracksCanOverlapTheMainVideo() {
        val main = video()
        val topOverlay = TimelineClip("overlay-top", TimelineTrack.VIDEO_OVERLAY_1,
            "content://media/overlay-top", 2_000L, 0L, 5_000L)
        val bottomOverlay = TimelineClip("overlay-bottom", TimelineTrack.VIDEO_OVERLAY_2,
            "content://media/overlay-bottom", 3_000L, 1_000L, 4_000L)
        val timeline = MultiTrackTimeline().add(main).add(topOverlay).add(bottomOverlay)
        assertEquals(11_000L, timeline.durationMs)
        assertEquals("overlay-top", timeline.clipsOn(TimelineTrack.VIDEO_OVERLAY_1).single().id)
        assertEquals("overlay-bottom", timeline.clipsOn(TimelineTrack.VIDEO_OVERLAY_2).single().id)
        assertEquals(3, timeline.clips.size)
    }

    @Test fun overlayLayoutPropertiesArePreservedAndValidated() {
        val clip = TimelineClip(
            "overlay-layout", TimelineTrack.VIDEO_OVERLAY_1, "content://media/overlay",
            0L, 0L, 4_000L, overlayScale = 0.52f, overlayAnchorX = -0.45f, overlayAnchorY = -0.30f
        )
        assertEquals(0.52f, clip.overlayScale)
        assertEquals(-0.45f, clip.overlayAnchorX)
        assertEquals(-0.30f, clip.overlayAnchorY)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverlayScaleOutsideSupportedRange() {
        video().copy(track = TimelineTrack.VIDEO_OVERLAY_1, overlayScale = 0.9f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverlayHorizontalPositionOutsideSupportedRange() {
        video().copy(track = TimelineTrack.VIDEO_OVERLAY_1, overlayAnchorX = 1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverlayVerticalPositionOutsideSupportedRange() {
        video().copy(track = TimelineTrack.VIDEO_OVERLAY_1, overlayAnchorY = -1f)
    }

    @Test fun splitPreservesSourceContinuityAndTimelinePosition() {
        val split = MultiTrackTimeline(listOf(video())).split("v1", 6_000L, "v1-right")
        val left = split.clips.first { it.id == "v1" }
        val right = split.clips.first { it.id == "v1-right" }
        assertEquals(7_000L, left.sourceEndMs)
        assertEquals(7_000L, right.sourceStartMs)
        assertEquals(6_000L, right.timelineStartMs)
        assertEquals(5_000L, left.durationMs)
        assertEquals(5_000L, right.durationMs)
    }

    @Test fun moveTrimSpeedAndGainAreImmutableEdits() {
        val original = MultiTrackTimeline(listOf(video()))
        val edited = original.move("v1", 0L)
            .trimSource("v1", 3_000L, 9_000L)
            .setSpeed("v1", 2f)
            .setGain("v1", 0.5f)
        assertEquals(1_000L, original.clips.single().timelineStartMs)
        assertEquals(0L, edited.clips.single().timelineStartMs)
        assertEquals(3_000L, edited.clips.single().sourceStartMs)
        assertEquals(3_000L, edited.clips.single().durationMs)
        assertEquals(0.5f, edited.clips.single().gain)
    }

    @Test fun fractionalPlaybackSpeedRoundsDurationUpToPreserveFinalFrame() {
        val clip = video().copy(sourceStartMs = 0L, sourceEndMs = 1_001L, playbackSpeed = 1.5f)
        assertEquals(668L, clip.durationMs)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsTimelineEndOverflow() {
        video().copy(timelineStartMs = Long.MAX_VALUE - 1L, sourceStartMs = 0L, sourceEndMs = 10L)
    }

    @Test fun removingClipLeavesOtherTracksUntouched() {
        val timeline = MultiTrackTimeline(listOf(video(), TimelineClip(
            "voice", TimelineTrack.VOICEOVER, "content://audio/voice", 500L, 0L, 4_000L
        )))
        val remaining = timeline.remove("v1")
        assertEquals(1, remaining.clips.size)
        assertTrue(remaining.clips.single().track == TimelineTrack.VOICEOVER)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateClipIds() {
        MultiTrackTimeline(listOf(video(), video()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsSplitOutsideClip() {
        MultiTrackTimeline(listOf(video())).split("v1", 1_000L, "right")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSpeed() {
        video().copy(playbackSpeed = 9f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidGain() {
        video().copy(gain = Float.NaN)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeFadeDurations() {
        video().copy(fadeOutMs = -10L)
    }
}
