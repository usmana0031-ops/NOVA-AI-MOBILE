package com.novaai.studio

/**
 * Bounded, immutable undo/redo history for editor state snapshots.
 * Keeping snapshots immutable prevents later edits from corrupting prior states.
 */
internal data class EditHistory<T>(
    val undo: List<T> = emptyList(),
    val redo: List<T> = emptyList(),
    val limit: Int = 50
) {
    init { require(limit in 1..200) { "History limit must be between 1 and 200." } }

    fun record(current: T): EditHistory<T> =
        copy(undo = (undo + current).takeLast(limit), redo = emptyList())

    fun undo(current: T): Pair<T, EditHistory<T>>? {
        val previous = undo.lastOrNull() ?: return null
        return previous to copy(undo = undo.dropLast(1), redo = (redo + current).takeLast(limit))
    }

    fun redo(current: T): Pair<T, EditHistory<T>>? {
        val next = redo.lastOrNull() ?: return null
        return next to copy(undo = (undo + current).takeLast(limit), redo = redo.dropLast(1))
    }
}
