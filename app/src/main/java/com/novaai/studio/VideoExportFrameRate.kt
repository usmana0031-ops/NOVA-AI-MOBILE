package com.novaai.studio

/**
 * Supported output frame-rate choices for scene-reel exports.
 * Unknown persisted values safely fall back to the standard 30 FPS preset.
 */
internal object VideoExportFrameRate {
    val SUPPORTED: List<Int> = listOf(24, 30, 60)

    fun normalize(value: Int): Int = value.takeIf { it in SUPPORTED } ?: 30
}
