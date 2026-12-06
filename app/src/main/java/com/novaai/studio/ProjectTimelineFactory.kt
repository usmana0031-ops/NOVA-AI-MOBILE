package com.novaai.studio

/**
 * Converts the current scene reel and its audio layers into the shared editing
 * timeline model. This is the bridge used by the editor preview and export
 * preparation; source media remains owned by the project.
 */
internal object ProjectTimelineFactory {
    fun build(
        scenes: List<ProjectTimelineScene>,
        sceneSlots: List<SceneTimelineSlot>,
        musicUri: String?,
        voiceoverUri: String?,
        durationMs: Long,
        musicGain: Float = 1f,
        voiceoverGain: Float = 1f
    ): MultiTrackTimeline {
        require(scenes.size == sceneSlots.size) { "Every scene must have exactly one timeline slot." }
        require(durationMs >= 0L) { "Timeline duration cannot be negative." }
        if (scenes.isEmpty()) {
            require(durationMs == 0L) { "An empty video track cannot have a non-zero reel duration." }
            require(musicUri.isNullOrBlank() && voiceoverUri.isNullOrBlank()) {
                "Audio cannot be placed on a reel without a video duration."
            }
            return MultiTrackTimeline()
        }
        val clips = mutableListOf<TimelineClip>()
        scenes.forEachIndexed { index, scene ->
            require(scene.uri.isNotBlank()) { "Scene ${index + 1} has no media URI." }
            val slot = sceneSlots[index]
            require(slot.sceneIndex == index) { "Scene slots must be ordered and indexed from zero." }
            val sourceEnd = Math.addExact(scene.sourceStartMs, slot.durationMs)
            clips += TimelineClip(
                id = "scene-$index",
                track = TimelineTrack.VIDEO,
                sourceUri = scene.uri,
                timelineStartMs = slot.startMs,
                sourceStartMs = scene.sourceStartMs,
                sourceEndMs = sourceEnd
            )
        }
        if (!musicUri.isNullOrBlank() && durationMs > 0L) {
            clips += TimelineClip("music", TimelineTrack.MUSIC, musicUri, 0L, 0L, durationMs, gain = musicGain)
        }
        if (!voiceoverUri.isNullOrBlank() && durationMs > 0L) {
            clips += TimelineClip("voiceover", TimelineTrack.VOICEOVER, voiceoverUri, 0L, 0L, durationMs, gain = voiceoverGain)
        }
        return MultiTrackTimeline(clips)
    }
}

internal data class ProjectTimelineScene(
    val uri: String,
    val sourceStartMs: Long = 0L
) {
    init {
        require(uri.isNotBlank()) { "Scene media URI is required." }
        require(sourceStartMs >= 0L) { "Source start cannot be negative." }
    }
}
