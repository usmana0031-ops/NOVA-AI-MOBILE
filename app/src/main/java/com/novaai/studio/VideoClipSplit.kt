package com.novaai.studio

/** An exact source interval for one exported portion of a video clip. */
internal data class VideoClipSegment(
    val startMs: Long,
    val endMs: Long,
    val durationSeconds: Int
) {
    init {
        require(startMs >= 0L && endMs > startMs) { "Clip segment must have a positive time range." }
        require(durationSeconds in 2..20) { "Clip segment duration must be between 2 and 20 seconds." }
    }
}

/** Pure clip splitting rules so the editor and export pipeline share one definition. */
internal object VideoClipSplit {
    fun split(
        sourceDurationMs: Long,
        requestedDurationSeconds: Int,
        currentStartMs: Long = 0L,
        currentEndMs: Long? = null
    ): Pair<VideoClipSegment, VideoClipSegment> {
        require(sourceDurationMs > 0L) { "Could not read a valid source video duration." }
        require(requestedDurationSeconds in 4..20) { "A video clip needs at least 4 seconds to split into two editable parts." }
        require(currentStartMs >= 0L && currentStartMs < sourceDurationMs) { "Clip start is outside the source video." }
        currentEndMs?.let { require(it > currentStartMs) { "Clip end must be after its start." } }

        val requestedEnd = Math.addExact(currentStartMs, requestedDurationSeconds * 1_000L)
        val effectiveEnd = minOf(sourceDurationMs, currentEndMs ?: sourceDurationMs, requestedEnd)
        val availableMs = effectiveEnd - currentStartMs
        require(availableMs >= 4_000L) { "The selected video range must be at least 4 seconds long to split." }

        val firstSeconds = (availableMs / 2_000L).toInt().coerceIn(2, requestedDurationSeconds - 2)
        val splitAt = Math.addExact(currentStartMs, firstSeconds * 1_000L)
        val secondSeconds = ((effectiveEnd - splitAt + 999L) / 1_000L).toInt().coerceIn(2, 20)
        return VideoClipSegment(currentStartMs, splitAt, firstSeconds) to
            VideoClipSegment(splitAt, effectiveEnd, secondSeconds)
    }

    /** Splits dialogue near its midpoint without dropping words. */
    fun splitDialogue(dialogue: String): Pair<String, String> {
        if (dialogue.isBlank()) return "" to ""
        val boundaries = dialogue.indices.filter { dialogue[it].isWhitespace() }
        if (boundaries.isEmpty()) return dialogue.trim() to ""
        val midpoint = dialogue.length / 2
        val splitAt = boundaries.minByOrNull { kotlin.math.abs(it - midpoint) } ?: midpoint
        return dialogue.substring(0, splitAt).trim() to dialogue.substring(splitAt).trim()
    }
}
