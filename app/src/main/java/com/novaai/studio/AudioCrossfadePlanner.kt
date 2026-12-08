package com.novaai.studio

/**
 * Adds clip-local fades for true handoffs between overlapping clips on the same
 * continuous audio track.
 *
 * A clip that is fully contained by another clip is treated as an overlay, not
 * as a replacement: fading the longer clip at its end would place the fade
 * outside the actual overlap. Sound effects are left untouched.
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

            ordered.forEachIndexed { index, outgoing ->
                ordered.drop(index + 1).forEach incomingLoop@{ incoming ->
                    if (incoming.timelineStartMs <= outgoing.timelineStartMs || incoming.timelineStartMs >= outgoing.timelineEndMs) return@incomingLoop
                    // Only crossfade when the incoming clip continues beyond the
                    // outgoing clip. A contained clip is an overlay, not a handoff.
                    if (incoming.timelineEndMs <= outgoing.timelineEndMs) return@incomingLoop

                    val overlapMs = outgoing.timelineEndMs - incoming.timelineStartMs
                    if (overlapMs > 0L) {
                        fadeOuts[outgoing.id] = maxOf(fadeOuts[outgoing.id] ?: outgoing.fadeOutMs, overlapMs)
                        fadeIns[incoming.id] = maxOf(fadeIns[incoming.id] ?: incoming.fadeInMs, overlapMs)
                    }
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
