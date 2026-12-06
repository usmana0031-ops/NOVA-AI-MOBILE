package com.novaai.studio

/** Creates a bounded, repeatable prompt for one scene image without claiming reference-image conditioning. */
internal object MediaPromptPlanner {
    fun characterReference(name: String, description: String, userDirection: String): String {
        val cleanName = clean(name, 60)
        val cleanDescription = clean(description, 900)
        val direction = clean(userDirection, 2_000)
        require(cleanName.isNotBlank()) { "Enter a character name before generating an image." }
        require(cleanDescription.isNotBlank()) { "Add the character's appearance before generating an image." }
        require(direction.isNotBlank()) { "Describe the image you want to generate." }
        return buildString {
            append("Create one polished, original character reference image. Character identity: ")
            append(cleanName).append(". Fixed appearance and personality: ")
            append(cleanDescription).append(". ")
            append("Preserve the described face, age range, hairstyle, body proportions, skin tone, clothing, ")
            append("accessories and color palette. Do not add text, watermarks, logos, extra limbs or duplicate people. ")
            append("Show the character clearly with readable silhouette, coherent anatomy, detailed materials and intentional lighting. ")
            append("User art direction: ").append(direction)
        }.take(5_000)
    }

    fun sceneImage(
        characterName: String,
        characterDescription: String,
        sceneTitle: String,
        sceneVisual: String,
        sceneAction: String,
        visualStyle: String
    ): String {
        val name = clean(characterName, 60)
        val description = clean(characterDescription, 900)
        val title = clean(sceneTitle, 160)
        val visual = clean(sceneVisual, 1_200)
        val action = clean(sceneAction, 800)
        val style = clean(visualStyle, 240)
        require(title.isNotBlank() && visual.isNotBlank()) { "Choose a scene with visual details first." }
        return buildString {
            append("Create a cinematic storyboard frame for scene: ").append(title).append(". ")
            if (name.isNotBlank() && description.isNotBlank()) {
                append("Character continuity: ").append(name).append(" must retain this exact described appearance: ")
                append(description).append(". ")
            }
            append("Scene visual: ").append(visual).append(" ")
            if (action.isNotBlank()) append("Visible moment/action: ").append(action).append(" ")
            if (style.isNotBlank()) append("Visual style: ").append(style).append(". ")
            append("Use a single coherent frame, clear subject hierarchy, readable composition, consistent anatomy, ")
            append("intentional lighting and cinematic depth. No captions, text, watermark or logo.")
        }.take(5_000)
    }

    private fun clean(value: String, limit: Int): String =
        value.trim().replace(Regex("\\s+"), " ").take(limit)
}
