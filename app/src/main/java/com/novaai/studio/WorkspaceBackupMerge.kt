package com.novaai.studio

/**
 * Deterministic, bounded workspace restore merge.
 * Imported records take precedence on ID collisions; current-only records are retained.
 */
internal object WorkspaceBackupMerge {
    const val MAX_RECORDS = 200

    fun <T> mergeById(imported: List<T>, current: List<T>, idOf: (T) -> Long, limit: Int = MAX_RECORDS): List<T> {
        require(limit > 0) { "Merge limit must be positive." }
        val merged = LinkedHashMap<Long, T>()
        (imported + current).forEach { item ->
            val id = idOf(item)
            require(id > 0L) { "Workspace record IDs must be positive." }
            if (!merged.containsKey(id) && merged.size < limit) merged[id] = item
        }
        return merged.values.toList()
    }
}
