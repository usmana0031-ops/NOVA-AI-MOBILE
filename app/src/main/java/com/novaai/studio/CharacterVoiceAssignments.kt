package com.novaai.studio

import java.util.Base64

/** Stable, delimiter-safe persistence for speaker-to-installed-TTS-voice selections. */
internal object CharacterVoiceAssignments {
    fun encode(assignments: Map<String, String>): String =
        assignments.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .sortedBy { it.key.lowercase() }
            .joinToString("\n") { (speaker, voice) ->
                "${token(speaker.trim())}.${token(voice.trim())}"
            }

    fun decode(stored: String?): Map<String, String> {
        if (stored.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        stored.lineSequence().forEach { line ->
            val separator = line.indexOf('.')
            if (separator <= 0 || separator == line.lastIndex) return@forEach
            try {
                val speaker = untoken(line.substring(0, separator))
                val voice = untoken(line.substring(separator + 1))
                if (speaker.isNotBlank() && voice.isNotBlank()) result[speaker] = voice
            } catch (_: IllegalArgumentException) {
                // Ignore a malformed preference row without losing valid assignments.
            }
        }
        return result
    }

    private fun token(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun untoken(value: String): String =
        String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
}
