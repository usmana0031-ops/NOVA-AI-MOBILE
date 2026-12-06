package com.novaai.studio

internal data class VoiceoverUtterance(val sceneNumber: Int, val speaker: String, val text: String, val voiceName: String?)

internal object CharacterVoicePlanner {
    private val speakerLine = Regex("^\\s*([\\p{L}][\\p{L}0-9 _.'-]{0,39})\\s*:\\s*(.+?)\\s*$")

    fun build(script: String, voiceAssignments: Map<String, String>, defaultVoiceName: String? = null): List<VoiceoverUtterance> {
        val assignments = voiceAssignments.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .associate { it.key.trim().lowercase() to it.value.trim() }
        var sceneNumber = 1
        val result = mutableListOf<VoiceoverUtterance>()
        script.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isBlank()) return@forEach
            val scene = Regex("^SCENE\\s+(\\d+)\\s*:.*$", RegexOption.IGNORE_CASE).matchEntire(line)
            if (scene != null) {
                sceneNumber = scene.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: sceneNumber
                return@forEach
            }
            val match = speakerLine.matchEntire(line)
            val speaker = match?.groupValues?.get(1)?.trim() ?: "Narrator"
            val spoken = match?.groupValues?.get(2)?.trim() ?: line
            if (spoken.isNotBlank()) {
                val selected = assignments[speaker.lowercase()] ?: defaultVoiceName?.takeIf { it.isNotBlank() }?.trim()
                result += VoiceoverUtterance(sceneNumber, speaker, spoken, selected)
            }
        }
        return result
    }
}
