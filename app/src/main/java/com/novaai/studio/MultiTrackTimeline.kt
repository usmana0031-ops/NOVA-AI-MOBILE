package com.novaai.studio

/**
 * Immutable multi-track timeline domain model.
 *
 * UI and Media3 export adapters can share these validated clip ranges. Timeline
 * positions are milliseconds from project start; source ranges are milliseconds
 * in the original media. Audio tracks may overlap for mixing.
 */
internal enum class TimelineTrack { VIDEO, VIDEO_OVERLAY_1, VIDEO_OVERLAY_2, MUSIC, VOICEOVER, SOUND_EFFECT }

internal data class TimelineClip(
    val id: String,
    val track: TimelineTrack,
    val sourceUri: String,
    val timelineStartMs: Long,
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val playbackSpeed: Float = 1f,
    val gain: Float = 1f,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val overlayScale: Float = 0.34f,
    val overlayAnchorX: Float = 0.90f,
    val overlayAnchorY: Float = 0.86f
) {
    init {
        require(id.isNotBlank()) { "Clip id is required." }
        require(sourceUri.isNotBlank()) { "Clip media source is required." }
        require(timelineStartMs >= 0L) { "Timeline position cannot be negative." }
        require(sourceStartMs >= 0L && sourceEndMs > sourceStartMs) { "Clip source range is invalid." }
        require(playbackSpeed.isFinite() && playbackSpeed in 0.25f..4f) { "Clip speed must be between 0.25x and 4x." }
        require(gain.isFinite() && gain in 0f..2f) { "Clip gain must be between 0 and 200 percent." }
        require(fadeInMs >= 0L && fadeOutMs >= 0L) { "Clip fade durations cannot be negative." }
        require(overlayScale.isFinite() && overlayScale in 0.15f..0.60f) { "Overlay size must be between 15 and 60 percent." }
        require(overlayAnchorX.isFinite() && overlayAnchorX in -0.90f..0.90f) { "Overlay horizontal position is invalid." }
        require(overlayAnchorY.isFinite() && overlayAnchorY in -0.90f..0.90f) { "Overlay vertical position is invalid." }
        require(durationMs <= Long.MAX_VALUE - timelineStartMs) { "Clip end exceeds the supported timeline range." }
    }

    val durationMs: Long
        get() = kotlin.math.ceil((sourceEndMs - sourceStartMs).toDouble() / playbackSpeed.toDouble()).toLong().coerceAtLeast(1L)

    val timelineEndMs: Long
        get() = Math.addExact(timelineStartMs, durationMs)
}

internal data class MultiTrackTimeline(val clips: List<TimelineClip> = emptyList()) {
    init {
        require(clips.size <= MAX_CLIPS) { "Timeline cannot contain more than $MAX_CLIPS clips." }
        require(clips.map { it.id }.toSet().size == clips.size) { "Clip ids must be unique." }
    }

    val durationMs: Long get() = clips.maxOfOrNull { it.timelineEndMs } ?: 0L

    fun add(clip: TimelineClip): MultiTrackTimeline {
        require(clips.size < MAX_CLIPS) { "Timeline clip limit reached." }
        require(clips.none { it.id == clip.id }) { "A clip with this id already exists." }
        return copy(clips = clips + clip)
    }

    fun move(clipId: String, newStartMs: Long): MultiTrackTimeline {
        require(newStartMs >= 0L) { "Timeline position cannot be negative." }
        return update(clipId) { it.copy(timelineStartMs = newStartMs) }
    }

    fun trimSource(clipId: String, newSourceStartMs: Long, newSourceEndMs: Long): MultiTrackTimeline =
        update(clipId) { it.copy(sourceStartMs = newSourceStartMs, sourceEndMs = newSourceEndMs) }

    fun setSpeed(clipId: String, speed: Float): MultiTrackTimeline =
        update(clipId) { it.copy(playbackSpeed = speed) }

    fun setGain(clipId: String, gain: Float): MultiTrackTimeline =
        update(clipId) { it.copy(gain = gain) }

    fun remove(clipId: String): MultiTrackTimeline {
        require(clips.any { it.id == clipId }) { "Clip was not found." }
        return copy(clips = clips.filterNot { it.id == clipId })
    }

    /**
     * Splits at a timeline-relative position. The right-hand clip gets a caller
     * supplied unique id and retains the original source-time continuity.
     */
    fun split(clipId: String, splitTimelineMs: Long, rightClipId: String): MultiTrackTimeline {
        val clip = clips.firstOrNull { it.id == clipId }
            ?: throw IllegalArgumentException("Clip was not found.")
        require(rightClipId.isNotBlank() && clips.none { it.id == rightClipId }) {
            "A new unique id is required for the second clip."
        }
        val offset = splitTimelineMs - clip.timelineStartMs
        require(offset > 0L && offset < clip.durationMs) { "Split point must be inside the clip." }
        val sourceSplit = clip.sourceStartMs + (offset * clip.playbackSpeed).toLong()
        require(sourceSplit > clip.sourceStartMs && sourceSplit < clip.sourceEndMs) {
            "Split point does not create two valid source ranges."
        }
        val left = clip.copy(sourceEndMs = sourceSplit)
        val right = clip.copy(
            id = rightClipId,
            timelineStartMs = splitTimelineMs,
            sourceStartMs = sourceSplit
        )
        return copy(clips = clips.map { if (it.id == clipId) left else it } + right)
    }

    fun clipsOn(track: TimelineTrack): List<TimelineClip> =
        clips.filter { it.track == track }.sortedWith(compareBy<TimelineClip> { it.timelineStartMs }.thenBy { it.id })

    private inline fun update(clipId: String, transform: (TimelineClip) -> TimelineClip): MultiTrackTimeline {
        require(clips.any { it.id == clipId }) { "Clip was not found." }
        return copy(clips = clips.map { if (it.id == clipId) transform(it) else it })
    }

    companion object { const val MAX_CLIPS = 200 }
}
