package com.novaai.studio

/** Offline helpers for preparing narration from a scene plan. */
internal data class VoiceoverScene(val sceneNumber: Int, val title: String, val dialogue: String, val visualDurationSeconds: Int)
internal data class VoiceoverScript(val text: String, val wordCount: Int, val sceneCount: Int, val durationSeconds: Int)

internal object VoiceoverPlanner {
    /** Duration estimate uses 150 words/minute; actual Android TTS speed may differ. */
    fun buildScript(scenes: List<VoiceoverScene>): VoiceoverScript {
        require(scenes.all { it.sceneNumber > 0 }) { "Scene numbers must be positive." }
        require(scenes.all { it.visualDurationSeconds >= 0 }) { "Scene durations cannot be negative." }
        val sections = scenes.mapNotNull { scene ->
            val dialogue = scene.dialogue.trim()
            if (dialogue.isBlank()) null
            else "SCENE " + scene.sceneNumber + ": " + scene.title.trim().ifBlank { "Untitled scene" } + "\n" + dialogue
        }
        val text = sections.joinToString("\n\n")
        val estimate = estimate(text)
        return VoiceoverScript(text, estimate.wordCount, sections.size, estimate.durationSeconds)
    }

    fun speechText(text: String): String {
        return text.lineSequence()
            .filterNot { it.trimStart().matches(Regex("SCENE\\s+\\d+\\s*:.*", RegexOption.IGNORE_CASE)) }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
    fun estimate(text: String): VoiceoverScript {
        val spokenText = text.lineSequence().filterNot { it.startsWith("SCENE ") }.joinToString(" ")
        val words = spokenText.split(Regex("\\s+")).count { token -> token.any { it.isLetterOrDigit() } }
        if (words == 0) return VoiceoverScript("", 0, 0, 0)
        val seconds = kotlin.math.ceil(words * 60.0 / 150.0).toInt().coerceAtLeast(1)
        val sceneCount = Regex("(?m)^SCENE \\d+:").findAll(text).count()
        return VoiceoverScript(text, words, sceneCount, seconds)
    }
}
