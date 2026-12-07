package com.novaai.studio

/**
 * Editing operations exposed to the audio-track UI.
 * All mutations return a new validated timeline and preserve clip identity.
 */
internal object AudioTrackEditor {
    fun move(timeline: MultiTrackTimeline, clipId: String, positionMs: Long) =
        timeline.move(clipId, positionMs)

    fun trim(timeline: MultiTrackTimeline, clipId: String, sourceInMs: Long, sourceOutMs: Long) =
        timeline.trimSource(clipId, sourceInMs, sourceOutMs)

    fun gain(timeline: MultiTrackTimeline, clipId: String, value: Float) =
        timeline.setGain(clipId, value)

    fun speed(timeline: MultiTrackTimeline, clipId: String, value: Float) =
        timeline.setSpeed(clipId, value)

    fun split(timeline: MultiTrackTimeline, clipId: String, atMs: Long, newId: String) =
        timeline.split(clipId, atMs, newId)

    /** Creates a property-preserving copy immediately after the source clip. */
    fun duplicate(timeline: MultiTrackTimeline, clipId: String, newId: String): MultiTrackTimeline {
        val source = timeline.clips.firstOrNull { it.id == clipId }
            ?: throw IllegalArgumentException("Clip was not found.")
        require(newId.isNotBlank() && timeline.clips.none { it.id == newId }) {
            "A new unique id is required for the duplicate."
        }
        val duplicateStart = source.timelineEndMs
        val duplicate = source.copy(id = newId, timelineStartMs = duplicateStart)
        return timeline.add(duplicate)
    }

    fun remove(timeline: MultiTrackTimeline, clipId: String) =
        timeline.remove(clipId)

    fun clips(timeline: MultiTrackTimeline, track: TimelineTrack) =
        timeline.clipsOn(track)
}
