package com.novaai.studio

/**
 * Timeline-aware automatic music ducking.
 *
 * Voice-over windows are expressed in export-timeline milliseconds. The music
 * gain ramps down before speech, stays reduced while speech is active, then
 * smoothly returns after the final spoken frame.
 */
internal class AudioDuckingEnvelope(
    voiceoverWindows: List<Pair<Long, Long>>,
    duckGain: Float = 0.35f,
    val attackMs: Long = 120L,
    val releaseMs: Long = 280L
) {
    private val windows: List<Pair<Long, Long>>
    private val reducedGain = duckGain.coerceIn(0f, 1f)

    init {
        require(duckGain.isFinite() && duckGain in 0f..1f) { "Ducking gain must be between 0 and 100 percent." }
        require(attackMs >= 0L && releaseMs >= 0L) { "Ducking attack and release cannot be negative." }
        require(voiceoverWindows.all { it.first >= 0L && it.second > it.first }) {
            "Voice-over timeline windows must be positive and ordered."
        }
        val sorted = voiceoverWindows.sortedBy { it.first }
        val merged = mutableListOf<Pair<Long, Long>>()
        sorted.forEach { window ->
            val previous = merged.lastOrNull()
            if (previous != null && window.first <= previous.second) {
                merged[merged.lastIndex] = previous.first to maxOf(previous.second, window.second)
            } else {
                merged += window
            }
        }
        windows = merged
    }

    fun gainAt(timelineTimeMs: Long): Float {
        if (windows.isEmpty()) return 1f
        val time = timelineTimeMs.coerceAtLeast(0L)
        return windows.minOf { (start, end) ->
            when {
                time < start -> {
                    if (attackMs == 0L || time <= start - attackMs) 1f
                    else {
                        val progress = (time - (start - attackMs)).toFloat() / attackMs.toFloat()
                        1f + (reducedGain - 1f) * progress.coerceIn(0f, 1f)
                    }
                }
                time <= end -> reducedGain
                releaseMs == 0L || time >= end + releaseMs -> 1f
                else -> {
                    val progress = (time - end).toFloat() / releaseMs.toFloat()
                    reducedGain + (1f - reducedGain) * progress.coerceIn(0f, 1f)
                }
            }
        }
    }
}
