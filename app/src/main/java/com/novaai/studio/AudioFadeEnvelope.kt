package com.novaai.studio

/**
 * Linear, sample-time based fade envelope used by offline audio export.
 * Values are clamped so malformed UI/project settings cannot amplify audio.
 */
internal data class AudioFadeEnvelope(
    val durationMs: Long,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
) {
    init {
        require(durationMs > 0L) { "Audio duration must be positive." }
        require(fadeInMs >= 0L && fadeOutMs >= 0L) { "Fade durations cannot be negative." }
    }

    fun gainAt(timeMs: Long): Float {
        val time = timeMs.coerceIn(0L, durationMs)
        val fadeInGain = if (fadeInMs == 0L) 1f else (time.toFloat() / fadeInMs.coerceAtMost(durationMs)).coerceIn(0f, 1f)
        val remainingMs = durationMs - time
        val fadeOutGain = if (fadeOutMs == 0L) 1f else (remainingMs.toFloat() / fadeOutMs.coerceAtMost(durationMs)).coerceIn(0f, 1f)
        return minOf(fadeInGain, fadeOutGain)
    }

    companion object {
        fun fromSeconds(durationMs: Long, fadeInSeconds: Float, fadeOutSeconds: Float): AudioFadeEnvelope {
            require(fadeInSeconds.isFinite() && fadeOutSeconds.isFinite())
            require(fadeInSeconds >= 0f && fadeOutSeconds >= 0f)
            return AudioFadeEnvelope(
                durationMs = durationMs,
                fadeInMs = (fadeInSeconds * 1000f).toLong().coerceAtMost(durationMs),
                fadeOutMs = (fadeOutSeconds * 1000f).toLong().coerceAtMost(durationMs)
            )
        }
    }
}
