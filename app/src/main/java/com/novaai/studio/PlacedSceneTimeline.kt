package com.novaai.studio

/**
 * Builds a sequential video track with explicit clip placements.
 * A requested start is treated as a minimum position: if it would overlap
 * the preceding clip or transition, the clip is pushed to the next safe frame.
 * Gaps are retained as black intervals in the exported reel.
 */
internal object PlacedSceneTimeline {
    fun buildSceneSlots(
        sceneDurationsMs: List<Long>,
        transitions: List<String>,
        openingTitleDurationMs: Long = 0L,
        requestedStartsMs: List<Long?> = emptyList()
    ): List<SceneTimelineSlot> {
        require(sceneDurationsMs.isNotEmpty()) { "At least one scene is required." }
        require(sceneDurationsMs.all { it > 0L }) { "Scene durations must be positive." }
        require(openingTitleDurationMs >= 0L) { "Opening title duration cannot be negative." }
        require(requestedStartsMs.isEmpty() || requestedStartsMs.size == sceneDurationsMs.size) {
            "Every scene placement must match the scene list."
        }
        var cursor = openingTitleDurationMs
        return sceneDurationsMs.mapIndexed { index, duration ->
            val requested = requestedStartsMs.getOrNull(index)
            val start = maxOf(cursor, requested ?: cursor)
            val end = Math.addExact(start, duration)
            cursor = end
            if (index < sceneDurationsMs.lastIndex) {
                cursor = Math.addExact(cursor, SceneTimeline.transitionPauseDurationMs(transitions.getOrNull(index).orEmpty()))
            }
            SceneTimelineSlot(index, start, end)
        }
    }

    fun calculateTotalDurationMs(slots: List<SceneTimelineSlot>, endingTitleDurationMs: Long = 0L): Long {
        require(slots.isNotEmpty()) { "At least one placed scene is required." }
        require(endingTitleDurationMs >= 0L) { "Ending title duration cannot be negative." }
        slots.forEachIndexed { index, slot ->
            require(slot.sceneIndex == index && slot.startMs >= 0L && slot.endMs > slot.startMs) {
                "Scene placement slots are invalid or out of order."
            }
            if (index > 0) require(slot.startMs >= slots[index - 1].endMs) {
                "Placed video clips cannot overlap on the primary video track."
            }
        }
        return Math.addExact(slots.last().endMs, endingTitleDurationMs)
    }
}
