package com.novaai.studio

/**
 * Validated audio-mix schedule derived from the editor timeline.
 *
 * This is the export-preparation boundary for overlapping music, voice-over and
 * sound-effect clips. It preserves clip timing/source ranges/gain instead of
 * silently collapsing a track to a single audio URI.
 */
internal data class AudioMixClip(
    val id: String,
    val track: TimelineTrack,
    val sourceUri: String,
    val timelineStartMs: Long,
    val timelineEndMs: Long,
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val playbackSpeed: Float,
    val gain: Float,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
) {
    init {
        require(track != TimelineTrack.VIDEO) { "Video clips cannot be part of an audio mix." }
        require(id.isNotBlank() && sourceUri.isNotBlank()) { "Audio clip identity and source are required." }
        require(timelineStartMs >= 0L && timelineEndMs > timelineStartMs) { "Audio clip timeline range is invalid." }
        require(sourceStartMs >= 0L && sourceEndMs > sourceStartMs) { "Audio clip source range is invalid." }
        require(playbackSpeed.isFinite() && playbackSpeed in 0.25f..4f) { "Audio playback speed is invalid." }
        require(gain.isFinite() && gain in 0f..2f) { "Audio gain must be between 0 and 200 percent." }
        require(fadeInMs >= 0L && fadeOutMs >= 0L) { "Audio fade durations cannot be negative." }
    }

    val durationMs: Long get() = timelineEndMs - timelineStartMs
}

internal data class AudioMixPlan(
    val durationMs: Long,
    val clips: List<AudioMixClip>
) {
    init {
        require(durationMs > 0L) { "Audio mix duration must be positive." }
        require(clips.size <= MultiTrackTimeline.MAX_CLIPS) { "Audio mix exceeds the supported clip limit." }
        require(clips.map { it.id }.distinct().size == clips.size) { "Audio mix clip ids must be unique." }
        require(clips.all { it.timelineEndMs <= durationMs }) { "An audio clip extends beyond the export duration." }
    }

    fun clipsOn(track: TimelineTrack): List<AudioMixClip> {
        require(track != TimelineTrack.VIDEO) { "Video is not an audio mix track." }
        return clips.filter { it.track == track }
            .sortedWith(compareBy<AudioMixClip> { it.timelineStartMs }.thenBy { it.id })
    }

    fun hasOverlap(track: TimelineTrack): Boolean {
        val ordered = clipsOn(track)
        return ordered.zipWithNext().any { (left, right) -> right.timelineStartMs < left.timelineEndMs }
    }

    companion object {
        fun fromTimeline(timeline: MultiTrackTimeline, durationMs: Long): AudioMixPlan {
            require(durationMs > 0L) { "Audio mix duration must be positive." }
            val audioClips = timeline.clips.filter { it.track != TimelineTrack.VIDEO }.map { clip ->
                AudioMixClip(
                    id = clip.id,
                    track = clip.track,
                    sourceUri = clip.sourceUri,
                    timelineStartMs = clip.timelineStartMs,
                    timelineEndMs = clip.timelineEndMs,
                    sourceStartMs = clip.sourceStartMs,
                    sourceEndMs = clip.sourceEndMs,
                    playbackSpeed = clip.playbackSpeed,
                    gain = clip.gain,
                    fadeInMs = clip.fadeInMs,
                    fadeOutMs = clip.fadeOutMs
                )
            }
            return AudioMixPlan(durationMs, AudioCrossfadePlanner.apply(audioClips))
        }
    }
}
