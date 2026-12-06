package com.novaai.studio

internal data class VideoRotation(val degrees: Float) {
    init {
        require(degrees.isFinite()) { "Rotation must be a finite angle." }
        require(degrees == 0f || degrees == 90f || degrees == 180f || degrees == 270f) {
            "Choose 0, 90, 180 or 270 degrees."
        }
    }
}
