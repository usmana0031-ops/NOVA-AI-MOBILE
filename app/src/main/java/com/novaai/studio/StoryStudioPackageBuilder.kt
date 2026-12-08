package com.novaai.studio

/** A complete local hand-off package prepared from one approved story brief. */
internal data class StoryStudioPackage(
    val scenes: List<StorySceneDraft>,
    val characterBible: String,
    val voiceover: VoiceoverScript,
    val sceneImagePrompts: List<String>
)

/**
 * Builds editable scenes and reusable production assets together so Story Studio,
 * Voice Studio and scene-image generation start from the same source brief.
 *
 * This is local planning only: it does not claim to generate images, video or audio.
 */
internal object StoryStudioPackageBuilder {
    fun build(
        storyBrief: String,
        sceneCount: Int,
        heroName: String,
        heroDescription: String,
        visualStyle: String = "cinematic, high-detail, consistent storyboard film still"
    ): StoryStudioPackage {
        val story = storyBrief.trim()
        require(story.isNotBlank()) { "Enter a story brief before preparing a Story Studio package." }
        require(story.length <= 24_000) { "Story brief is too long." }
        require(sceneCount in 1..60) { "Scene count must be between 1 and 60." }
        require(heroName.length <= 80) { "Character name is too long." }
        require(heroDescription.length <= 1_000) { "Character description is too long." }

        val bible = CharacterContinuity.build(heroName, heroDescription)
        val scenes = StoryPlanner.create(story, sceneCount, bible)
        val voiceover = VoiceoverPlanner.buildScript(
            scenes.mapIndexed { index, scene ->
                VoiceoverScene(index + 1, scene.title, scene.dialogue, 5)
            }
        )
        val prompts = scenes.map { scene ->
            MediaPromptPlanner.sceneImage(
                heroName, heroDescription, scene.title, scene.visual, scene.action, visualStyle
            )
        }
        return StoryStudioPackage(scenes, bible, voiceover, prompts)
    }
}
