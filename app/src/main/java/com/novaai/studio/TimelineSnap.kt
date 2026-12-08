package com.novaai.studio

/**
 * Deterministic timeline snapping for clip placement.
 *
 * Candidate order is stable: grid, playhead, then clip boundaries. The closest
 * candidate within the configured tolerance wins; otherwise the raw position
 * is retained. All positions are milliseconds from project start.
 */
internal object TimelineSnap {
    fun snap(
        positionMs: Long,
        timeline: MultiTrackTimeline,
        gridIntervalMs: Long = 500L,
        thresholdMs: Long = 120L,
        playheadMs: Long? = null
    ): Long {
        require(positionMs >= 0L) { "Timeline position cannot be negative." }
        require(gridIntervalMs > 0L) { "Grid interval must be positive." }
        require(thresholdMs >= 0L) { "Snap threshold cannot be negative." }
        require(playheadMs == null || playheadMs >= 0L) { "Playhead position cannot be negative." }

        var best = positionMs
        var bestDistance = Long.MAX_VALUE

        fun consider(candidate: Long) {
            if (candidate < 0L) return
            val distance = if (candidate >= positionMs) candidate - positionMs else positionMs - candidate
            if (distance <= thresholdMs && distance < bestDistance) {
                best = candidate
                bestDistance = distance
            }
        }

        val lowerGrid = (positionMs / gridIntervalMs) * gridIntervalMs
        consider(lowerGrid)
        if (lowerGrid <= Long.MAX_VALUE - gridIntervalMs) consider(lowerGrid + gridIntervalMs)
        playheadMs?.let(::consider)
        timeline.clips.forEach { clip ->
            consider(clip.timelineStartMs)
            consider(clip.timelineEndMs)
        }
        return best
    }
}
