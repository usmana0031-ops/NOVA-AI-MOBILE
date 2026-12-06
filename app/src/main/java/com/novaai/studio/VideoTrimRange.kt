package com.novaai.studio

internal data class VideoTrimRange(val startMs: Long, val endMs: Long) {
    init {
        require(startMs >= 0L) { "Trim start cannot be negative." }
        require(endMs > startMs) { "Trim end must be after trim start." }
        require(endMs <= MAX_DURATION_MS) { "Trim range cannot exceed 24 hours." }
    }

    fun requireWithinDuration(durationMs: Long): VideoTrimRange {
        require(durationMs > 0L) { "The selected video duration could not be determined." }
        require(endMs <= durationMs) {
            "Trim end (${endMs / 1000}s) exceeds the source video duration (${durationMs / 1000}s)."
        }
        return this
    }

    companion object {
        private const val MAX_DURATION_MS = 24L * 60L * 60L * 1000L

        fun fromSeconds(start: String, end: String): VideoTrimRange {
            val startSeconds = start.toLongOrNull() ?: throw IllegalArgumentException("Enter a valid trim start time.")
            val endSeconds = end.toLongOrNull() ?: throw IllegalArgumentException("Enter a valid trim end time.")
            val startMs = try { Math.multiplyExact(startSeconds, 1000L) } catch (_: ArithmeticException) {
                throw IllegalArgumentException("Trim start is too large.")
            }
            val endMs = try { Math.multiplyExact(endSeconds, 1000L) } catch (_: ArithmeticException) {
                throw IllegalArgumentException("Trim end is too large.")
            }
            return VideoTrimRange(startMs, endMs)
        }
    }
}
