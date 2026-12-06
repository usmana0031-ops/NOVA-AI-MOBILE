package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioDuckingEnvelopeTest {
    @Test fun musicDucksDuringVoiceoverAndReturnsAfterRelease() {
        val envelope = AudioDuckingEnvelope(listOf(1_000L to 2_000L))
        assertEquals(1f, envelope.gainAt(800L), 0.001f)
        assertEquals(0.675f, envelope.gainAt(940L), 0.001f)
        assertEquals(0.35f, envelope.gainAt(1_000L), 0.001f)
        assertEquals(0.35f, envelope.gainAt(1_500L), 0.001f)
        assertEquals(0.675f, envelope.gainAt(2_140L), 0.001f)
        assertEquals(1f, envelope.gainAt(2_280L), 0.001f)
    }

    @Test fun overlappingVoiceoversAreMergedWithoutVolumePumping() {
        val envelope = AudioDuckingEnvelope(listOf(1_000L to 1_800L, 1_700L to 2_500L))
        assertEquals(0.35f, envelope.gainAt(1_900L), 0.001f)
        assertEquals(0.35f, envelope.gainAt(2_500L), 0.001f)
        assertEquals(1f, envelope.gainAt(2_780L), 0.001f)
    }

    @Test fun emptyVoiceoverLeavesMusicUnchanged() {
        val envelope = AudioDuckingEnvelope(emptyList())
        assertEquals(1f, envelope.gainAt(10_000L), 0.001f)
    }

    @Test fun customDuckingLevelIsClampedByValidation() {
        val envelope = AudioDuckingEnvelope(listOf(0L to 1_000L), duckGain = 0.2f)
        assertEquals(0.2f, envelope.gainAt(500L), 0.001f)
        assertThrows(IllegalArgumentException::class.java) {
            AudioDuckingEnvelope(listOf(0L to 1_000L), duckGain = 1.5f)
        }
    }

    @Test fun invalidVoiceoverWindowIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            AudioDuckingEnvelope(listOf(500L to 500L))
        }
    }
}
