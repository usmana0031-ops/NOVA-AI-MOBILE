package com.novaai.studio

/** Validated source-time range operations for a scene clip. */
internal data class SceneSourceRange(val startMs: Long, val endMs: Long) {
    init {
        require(startMs >= 0L) { "Source start cannot be negative." }
        require(endMs > startMs) { "Source end must be after source start." }
    }

    val durationMs: Long get() = endMs - startMs
}

internal object SceneSourceTrim {
    const val DEFAULT_STEP_MS = 500L
    const val MIN_CLIP_DURATION_MS = 1_000L

    fun trimStart(range: SceneSourceRange, amountMs: Long = DEFAULT_STEP_MS): SceneSourceRange {
        require(amountMs > 0L) { "Trim amount must be positive." }
        require(range.durationMs - amountMs >= MIN_CLIP_DURATION_MS) {
            "A scene must retain at least one second after trimming."
        }
        return SceneSourceRange(Math.addExact(range.startMs, amountMs), range.endMs)
    }

    fun trimEnd(range: SceneSourceRange, amountMs: Long = DEFAULT_STEP_MS): SceneSourceRange {
        require(amountMs > 0L) { "Trim amount must be positive." }
        require(range.durationMs - amountMs >= MIN_CLIP_DURATION_MS) {
            "A scene must retain at least one second after trimming."
        }
        return SceneSourceRange(range.startMs, Math.subtractExact(range.endMs, amountMs))
    }
}
