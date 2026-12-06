package com.novaai.studio

internal object AudioMixSettings {
    const val DEFAULT_MUSIC = 0.22f
    const val DEFAULT_VOICEOVER = 1f
    fun normalize(level: Float): Float = if (level.isNaN()) 0f else level.coerceIn(0f, 1f)
    fun fromPercent(percent: Int): Float = normalize(percent.coerceIn(0, 100) / 100f)
}
