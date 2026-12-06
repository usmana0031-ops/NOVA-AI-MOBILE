package com.novaai.studio

/** Duration-aware fade limits for trimmed and speed-adjusted music/voice clips. */
internal data class AudioLayerFadeSettings(
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
) {
    fun normalized(durationMs: Long): AudioLayerFadeSettings {
        val safeDuration = durationMs.coerceAtLeast(0L)
        return copy(
            fadeInMs = fadeInMs.coerceIn(0L, safeDuration),
            fadeOutMs = fadeOutMs.coerceIn(0L, safeDuration)
        )
    }

    companion object {
        fun timelineDurationMs(sourceStartMs: Long, sourceEndMs: Long, playbackSpeed: Float): Long {
            require(sourceStartMs >= 0L && sourceEndMs > sourceStartMs) {
                "Audio source range must be positive."
            }
            require(playbackSpeed.isFinite() && playbackSpeed in 0.25f..4f) {
                "Audio playback speed must be between 0.25x and 4x."
            }
            return kotlin.math.ceil(
                (sourceEndMs - sourceStartMs).toDouble() / playbackSpeed.toDouble()
            ).toLong().coerceAtLeast(1L)
        }

        fun fromRaw(fadeInMs: Long, fadeOutMs: Long, durationMs: Long) =
            AudioLayerFadeSettings(fadeInMs, fadeOutMs).normalized(durationMs)
    }
}
