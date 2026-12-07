package com.novaai.studio

/**
 * Bounded, immutable undo/redo history for timeline edits.
 *
 * The current timeline is always available, undo restores the previous
 * snapshot, and a new edit after undo discards the redo branch. No media is
 * deleted by history operations; snapshots only describe timeline state.
 */
internal data class TimelineEditHistory private constructor(
    val current: MultiTrackTimeline,
    private val undoStack: List<MultiTrackTimeline>,
    private val redoStack: List<MultiTrackTimeline>,
    val limit: Int
) {
    init {
        require(limit in 1..MAX_HISTORY_LIMIT) { "History limit must be between 1 and $MAX_HISTORY_LIMIT." }
        require(undoStack.size <= limit && redoStack.size <= limit) { "History exceeds its configured limit." }
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    /** Record a completed edit. Re-recording an identical state is a no-op. */
    fun record(next: MultiTrackTimeline): TimelineEditHistory {
        if (next == current) return this
        return copy(
            current = next,
            undoStack = (undoStack + current).takeLast(limit),
            redoStack = emptyList()
        )
    }

    fun undo(): TimelineEditHistory {
        if (!canUndo) return this
        val previous = undoStack.last()
        return copy(
            current = previous,
            undoStack = undoStack.dropLast(1),
            redoStack = (redoStack + current).takeLast(limit)
        )
    }

    fun redo(): TimelineEditHistory {
        if (!canRedo) return this
        val next = redoStack.last()
        return copy(
            current = next,
            undoStack = (undoStack + current).takeLast(limit),
            redoStack = redoStack.dropLast(1)
        )
    }

    companion object {
        const val DEFAULT_HISTORY_LIMIT = 50
        const val MAX_HISTORY_LIMIT = 200

        fun start(
            initial: MultiTrackTimeline = MultiTrackTimeline(),
            limit: Int = DEFAULT_HISTORY_LIMIT
        ): TimelineEditHistory = TimelineEditHistory(
            current = initial,
            undoStack = emptyList(),
            redoStack = emptyList(),
            limit = limit
        )
    }
}
