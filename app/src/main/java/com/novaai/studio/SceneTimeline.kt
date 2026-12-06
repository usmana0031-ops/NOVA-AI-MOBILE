package com.novaai.studio

/**
 * Pure timeline calculations shared by the editor and local JVM tests.
 */
internal object SceneTimeline {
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
}
