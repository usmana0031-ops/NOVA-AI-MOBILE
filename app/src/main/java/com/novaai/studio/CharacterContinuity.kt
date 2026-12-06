package com.novaai.studio

/**
 * Builds a reusable character bible for scene prompts. This is prompt guidance,
 * not visual identity verification; actual image consistency needs a visual model
 * that accepts reference images.
 */
internal object CharacterContinuity {
    fun build(name: String, description: String): String {
        val cleanName = name.trim().replace(Regex("\\s+"), " ").take(60)
        val cleanDescription = description.trim().replace(Regex("\\s+"), " ").take(900)
        if (cleanName.isBlank() || cleanDescription.isBlank()) return ""
        return "Character: $cleanName. Fixed identity and appearance: $cleanDescription. " +
            "Keep the same face, age range, hairstyle, body proportions, skin tone, signature clothing, " +
            "color palette, accessories and personality in every scene. Do not redesign, recast, age, " +
            "or randomly change this character. Only pose, expression and scene-appropriate movement may change."
    }
}
