package com.novaai.studio

/** Immutable scene ordering operations shared by the editor and tests. */
internal object SceneOrder {
    /** Moves one scene to a valid destination index without mutating the source list. */
    fun <T> move(items: List<T>, fromIndex: Int, toIndex: Int): List<T> {
        require(fromIndex in items.indices) { "Source scene index is outside the timeline." }
        require(toIndex in items.indices) { "Destination scene index is outside the timeline." }
        if (fromIndex == toIndex) return items.toList()
        val reordered = items.toMutableList()
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)
        return reordered
    }

    /** Inserts a caller-prepared duplicate immediately after a valid source scene. */
    fun <T> insertAfter(items: List<T>, sourceIndex: Int, duplicate: T, maxItems: Int = 100): List<T> {
        require(sourceIndex in items.indices) { "Source scene index is outside the timeline." }
        require(maxItems > 0 && items.size < maxItems) { "Timeline scene limit reached." }
        return items.toMutableList().apply { add(sourceIndex + 1, duplicate) }
    }
}
