package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioFadeEnvelopeTest {
    @Test fun noFadesKeepUnityGain() {
        val envelope = AudioFadeEnvelope(10_000L)
        assertEquals(1f, envelope.gainAt(0L), 0.0001f)
        assertEquals(1f, envelope.gainAt(5_000L), 0.0001f)
        assertEquals(1f, envelope.gainAt(10_000L), 0.0001f)
    }

    @Test fun fadeInRampsLinearly() {
        val envelope = AudioFadeEnvelope(10_000L, fadeInMs = 2_000L)
        assertEquals(0f, envelope.gainAt(0L), 0.0001f)
        assertEquals(0.5f, envelope.gainAt(1_000L), 0.0001f)
        assertEquals(1f, envelope.gainAt(2_000L), 0.0001f)
    }

    @Test fun fadeOutRampsLinearly() {
        val envelope = AudioFadeEnvelope(10_000L, fadeOutMs = 2_000L)
        assertEquals(1f, envelope.gainAt(8_000L), 0.0001f)
        assertEquals(0.5f, envelope.gainAt(9_000L), 0.0001f)
        assertEquals(0f, envelope.gainAt(10_000L), 0.0001f)
    }

    @Test fun overlappingFadesUseQuieterEnvelope() {
        val envelope = AudioFadeEnvelope(4_000L, fadeInMs = 3_000L, fadeOutMs = 3_000L)
        assertEquals(2f / 3f, envelope.gainAt(2_000L), 0.0001f)
    }

    @Test fun valuesOutsideTimelineAreClamped() {
        val envelope = AudioFadeEnvelope(1_000L, fadeInMs = 500L, fadeOutMs = 500L)
        assertEquals(0f, envelope.gainAt(-100L), 0.0001f)
        assertEquals(0f, envelope.gainAt(2_000L), 0.0001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroDuration() {
        AudioFadeEnvelope(0L)
    }
}
