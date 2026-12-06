package com.novaai.studio

internal data class VideoCrop(
    val leftInsetPercent: Int,
    val rightInsetPercent: Int,
    val topInsetPercent: Int,
    val bottomInsetPercent: Int
) {
    init {
        require(listOf(leftInsetPercent, rightInsetPercent, topInsetPercent, bottomInsetPercent).all { it in 0..40 }) {
            "Each crop edge must be between 0 and 40 percent."
        }
        require(leftInsetPercent + rightInsetPercent <= 80) { "Horizontal crop must leave at least 20 percent of the frame." }
        require(topInsetPercent + bottomInsetPercent <= 80) { "Vertical crop must leave at least 20 percent of the frame." }
    }

    val left: Float get() = -1f + leftInsetPercent / 50f
    val right: Float get() = 1f - rightInsetPercent / 50f
    val top: Float get() = 1f - topInsetPercent / 50f
    val bottom: Float get() = -1f + bottomInsetPercent / 50f
}
