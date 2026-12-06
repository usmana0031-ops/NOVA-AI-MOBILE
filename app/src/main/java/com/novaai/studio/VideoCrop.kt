package com.novaai.studio

internal data class VideoCrop(val insetPercent: Int) {
    init {
        require(insetPercent in 0..40) { "Crop inset must be between 0 and 40 percent." }
    }

    private val insetNdc: Float get() = insetPercent / 100f * 2f
    val left: Float get() = -1f + insetNdc
    val right: Float get() = 1f - insetNdc
    val bottom: Float get() = -1f + insetNdc
    val top: Float get() = 1f - insetNdc
}
