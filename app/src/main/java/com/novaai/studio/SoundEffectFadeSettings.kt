package com.novaai.studio

/**
 * Safe, duration-aware fade settings for persisted sound-effect clips.
 * Old projects naturally decode to zero fades; corrupt or oversized values are bounded.
 */
internal data class SoundEffectFadeSettings(
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L
) {
    fun normalized(durationMs: Long): SoundEffectFadeSettings {
        val safeDuration = durationMs.coerceAtLeast(0L)
        return SoundEffectFadeSettings(
            fadeInMs = fadeInMs.coerceIn(0L, safeDuration),
            fadeOutMs = fadeOutMs.coerceIn(0L, safeDuration)
        )
    }

    companion object {
        fun fromRaw(fadeInMs: Long, fadeOutMs: Long, durationMs: Long): SoundEffectFadeSettings =
            SoundEffectFadeSettings(fadeInMs, fadeOutMs).normalized(durationMs)
    }
}
