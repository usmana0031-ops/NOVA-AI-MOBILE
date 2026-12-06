package com.novaai.studio

/**
 * Resolves a timeline audio clip against the actual source-file duration.
 * Background music spanning the full reel may loop; voice-over and sound
 * effects are clipped to available source media and never read past EOF.
 */
internal data class AudioSourceWindow(
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val loopToTimelineEnd: Boolean
) {
    init {
        require(sourceStartMs >= 0L && sourceEndMs > sourceStartMs)
    }

    companion object {
        fun resolve(
            clip: AudioMixClip,
            sourceDurationMs: Long,
            timelineDurationMs: Long
        ): AudioSourceWindow {
            require(sourceDurationMs > 0L) { "Audio source duration must be positive." }
            require(timelineDurationMs > 0L) { "Timeline duration must be positive." }
            require(clip.sourceStartMs < sourceDurationMs) {
                "Audio clip starts beyond its source file duration."
            }
            val safeEnd = minOf(clip.sourceEndMs, sourceDurationMs)
            require(safeEnd > clip.sourceStartMs) {
                "Audio clip has no playable source range."
            }
            val loopMusic = clip.track == TimelineTrack.MUSIC &&
                clip.timelineStartMs == 0L &&
                clip.timelineEndMs >= timelineDurationMs
            return AudioSourceWindow(clip.sourceStartMs, safeEnd, loopMusic)
        }
    }
}
