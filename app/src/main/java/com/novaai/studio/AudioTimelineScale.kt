package com.novaai.studio

import kotlin.math.roundToLong

/**
 * Shared, deterministic coordinate math for the audio editor timeline.
 * Keeping this logic outside Compose makes zoom/drag/trim behavior testable.
 */
internal object AudioTimelineScale {
    fun positionToTime(positionPx: Float, widthPx: Float, durationMs: Long): Long {
        if (durationMs <= 0L || !positionPx.isFinite() || !widthPx.isFinite() || widthPx <= 0f) return 0L
        val fraction = (positionPx / widthPx).coerceIn(0f, 1f)
        return (fraction * durationMs.toDouble()).roundToLong().coerceIn(0L, durationMs)
    }

    fun pixelsToTimelineDelta(deltaPx: Float, widthPx: Float, durationMs: Long): Long {
        if (durationMs <= 0L || !deltaPx.isFinite() || !widthPx.isFinite() || widthPx <= 0f) return 0L
        return (deltaPx.toDouble() / widthPx.toDouble() * durationMs).roundToLong()
    }

    fun pixelsToSourceDelta(
        deltaPx: Float,
        widthPx: Float,
        durationMs: Long,
        playbackSpeed: Float
    ): Long {
        if (!playbackSpeed.isFinite() || playbackSpeed <= 0f) return 0L
        return (pixelsToTimelineDelta(deltaPx, widthPx, durationMs) * playbackSpeed).roundToLong()
    }

    fun snapTime(timeMs: Long, intervalMs: Long): Long {
        if (intervalMs <= 1L) return timeMs.coerceAtLeast(0L)
        val nonNegative = timeMs.coerceAtLeast(0L)
        val quotient = nonNegative / intervalMs
        val remainder = nonNegative % intervalMs
        val rounded = if (remainder * 2L >= intervalMs) quotient + 1L else quotient
        return rounded * intervalMs
    }
}
