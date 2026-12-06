package com.novaai.studio

/**
 * Adds clip-local fades where two clips on the same continuous audio track overlap.
 *
 * This makes overlapping music/voice clips crossfade during preview/export using
 * the existing per-clip AudioFadeEnvelope. Sound effects are left untouched so
 * short impact sounds do not unexpectedly fade away.
 */
internal object AudioCrossfadePlanner {
    fun apply(clips: List<AudioMixClip>): List<AudioMixClip> {
        val fadeIns = mutableMapOf<String, Long>()
        val fadeOuts = mutableMapOf<String, Long>()

        listOf(TimelineTrack.MUSIC, TimelineTrack.VOICEOVER).forEach { track ->
            val ordered = clips.asSequence()
                .filter { it.track == track }
                .sortedWith(compareBy<AudioMixClip> { it.timelineStartMs }.thenBy { it.id })
                .toList()

            ordered.zipWithNext().forEach { (outgoing, incoming) ->
                val overlapMs = minOf(outgoing.timelineEndMs, incoming.timelineEndMs) -
                    incoming.timelineStartMs
                if (overlapMs > 0L) {
                    fadeOuts[outgoing.id] = maxOf(fadeOuts[outgoing.id] ?: outgoing.fadeOutMs, overlapMs)
                    fadeIns[incoming.id] = maxOf(fadeIns[incoming.id] ?: incoming.fadeInMs, overlapMs)
                }
            }
        }

        return clips.map { clip ->
            clip.copy(
                fadeInMs = (fadeIns[clip.id] ?: clip.fadeInMs).coerceAtMost(clip.durationMs),
                fadeOutMs = (fadeOuts[clip.id] ?: clip.fadeOutMs).coerceAtMost(clip.durationMs)
            )
        }
    }
}
