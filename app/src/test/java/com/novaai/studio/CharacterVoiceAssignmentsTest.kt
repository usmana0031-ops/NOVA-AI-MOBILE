package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterVoiceAssignmentsTest {
    @Test fun roundTripsSpeakerAndVoiceNames() {
        val input = linkedMapOf("Hero" to "en-US-x-sfg#male_1", "Dr. A" to "voice.with:punctuation")
        assertEquals(input, CharacterVoiceAssignments.decode(CharacterVoiceAssignments.encode(input)))
    }

    @Test fun emptyAndBlankAssignmentsAreOmitted() {
        val encoded = CharacterVoiceAssignments.encode(mapOf(" " to "voice", "Hero" to "", "Villain" to "voice-b"))
        assertEquals(mapOf("Villain" to "voice-b"), CharacterVoiceAssignments.decode(encoded))
    }

    @Test fun malformedRowsDoNotDiscardValidRows() {
        val valid = CharacterVoiceAssignments.encode(mapOf("Hero" to "voice-a"))
        assertEquals(mapOf("Hero" to "voice-a"), CharacterVoiceAssignments.decode("broken-row\n$valid\n%%% .bad"))
    }

    @Test fun nullAndBlankStorageDecodeToEmptyMap() {
        assertTrue(CharacterVoiceAssignments.decode(null).isEmpty())
        assertTrue(CharacterVoiceAssignments.decode("  ").isEmpty())
    }
}
