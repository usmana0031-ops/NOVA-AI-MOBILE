package com.novaai.studio

import kotlin.math.roundToInt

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


    companion object {
        /** Creates a centered crop for a target aspect ratio. Dimensions must include rotation. */
        fun centeredForAspect(sourceWidth: Int, sourceHeight: Int, targetAspectRatio: Float): VideoCrop {
            require(sourceWidth > 0 && sourceHeight > 0) { "Source video dimensions must be positive." }
            require(targetAspectRatio.isFinite() && targetAspectRatio > 0f) { "Choose a valid output aspect ratio." }
            val sourceAspect = sourceWidth.toFloat() / sourceHeight.toFloat()
            return if (sourceAspect > targetAspectRatio) {
                val inset = ((1f - targetAspectRatio / sourceAspect) * 50f).roundToInt().coerceIn(0, 40)
                VideoCrop(inset, inset, 0, 0)
            } else {
                val inset = ((1f - sourceAspect / targetAspectRatio) * 50f).roundToInt().coerceIn(0, 40)
                VideoCrop(0, 0, inset, inset)
            }
        }
    }

    val left: Float get() = -1f + leftInsetPercent / 50f
    val right: Float get() = 1f - rightInsetPercent / 50f
    val top: Float get() = 1f - topInsetPercent / 50f
    val bottom: Float get() = -1f + bottomInsetPercent / 50f
}
