package com.novaai.studio

/**
 * A scene's absolute position in the assembled reel timeline.
 */
internal data class SceneTimelineSlot(
    val sceneIndex: Int,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = endMs - startMs
}

/**
 * Pure timeline calculations shared by the editor and local JVM tests.
 */
internal object SceneTimeline {
    /**
     * Builds absolute scene positions, accounting for an optional opening title
     * and supported pauses between scenes. The ending title is intentionally
     * outside scene slots and can be added to the final reel duration separately.
     */
    fun buildSceneSlots(
        sceneDurationsMs: List<Long>,
        transitions: List<String>,
        openingTitleDurationMs: Long = 0L
    ): List<SceneTimelineSlot> {
        require(sceneDurationsMs.isNotEmpty()) { "At least one scene is required." }
        require(sceneDurationsMs.all { it > 0L }) { "Scene durations must be positive." }
        require(openingTitleDurationMs >= 0L) { "Opening title duration cannot be negative." }
        var cursor = openingTitleDurationMs
        return sceneDurationsMs.mapIndexed { index, duration ->
            val start = cursor
            val end = Math.addExact(start, duration)
            cursor = end
            if (index < sceneDurationsMs.lastIndex) {
                cursor = Math.addExact(cursor, transitionPauseDurationMs(transitions.getOrNull(index).orEmpty()))
            }
            SceneTimelineSlot(index, start, end)
        }
    }

    /**
     * Resolves the duration used by a scene and its subtitle/audio timeline.
     * Images always use the requested duration. Videos use the smaller positive
     * source duration when metadata is available, otherwise the requested duration.
     */
    fun resolveSceneDurationMs(
        isImage: Boolean,
        requestedDurationMs: Long,
        sourceDurationMs: Long?
    ): Long {
        require(requestedDurationMs > 0L) { "Requested scene duration must be positive." }
        if (isImage) return requestedDurationMs
        return sourceDurationMs
            ?.takeIf { it > 0L }
            ?.coerceAtMost(requestedDurationMs)
            ?: requestedDurationMs
    }

    /**
     * Formats a non-negative timeline duration for compact editor previews.
     * Rounds partial seconds up so the displayed runtime never understates the export.
     */
    fun formatDuration(milliseconds: Long): String {
        require(milliseconds >= 0L) { "Duration cannot be negative." }
        val totalSeconds = milliseconds / 1_000L + if (milliseconds % 1_000L == 0L) 0L else 1L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) "%02d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(totalSeconds / 60L, seconds)
    }

    /** Duration of the supported visual pause transitions. */
    fun transitionPauseDurationMs(transition: String): Long = when (transition) {
        "Black pause 0.4s" -> 400L
        "Black pause 0.8s" -> 800L
        else -> 0L
    }

    /**
     * Calculates the complete reel duration from resolved scene durations,
     * optional title cards, and pauses inserted only between scenes.
     */
    fun calculateTotalDurationMs(
        sceneDurationsMs: List<Long>,
        transitions: List<String>,
        openingTitleDurationMs: Long = 0L,
        endingTitleDurationMs: Long = 0L
    ): Long {
        require(sceneDurationsMs.isNotEmpty()) { "At least one scene is required." }
        require(sceneDurationsMs.all { it > 0L }) { "Scene durations must be positive." }
        require(openingTitleDurationMs >= 0L && endingTitleDurationMs >= 0L) {
            "Title durations cannot be negative."
        }
        var total = Math.addExact(openingTitleDurationMs, endingTitleDurationMs)
        sceneDurationsMs.forEachIndexed { index, duration ->
            total = Math.addExact(total, duration)
            if (index < sceneDurationsMs.lastIndex) {
                total = Math.addExact(total, transitionPauseDurationMs(transitions.getOrNull(index).orEmpty()))
            }
        }
        return total
    }
}
