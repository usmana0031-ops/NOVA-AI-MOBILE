package com.novaai.studio

import org.junit.Assert.*
import org.junit.Test

class StoryStudioPackageBuilderTest {
    @Test fun buildsScenesCharacterBibleVoiceoverAndImagePromptsFromOneBrief() {
        val result = StoryStudioPackageBuilder.build(
            storyBrief = "A young pilot discovers a signal beneath an abandoned city.",
            sceneCount = 6,
            heroName = "Ari",
            heroDescription = "Young adult pilot with a dark flight jacket and silver scarf."
        )

        assertEquals(6, result.scenes.size)
        assertTrue(result.characterBible.contains("Ari"))
        assertTrue(result.characterBible.contains("Keep the same face"))
        assertEquals(6, result.sceneImagePrompts.size)
        assertTrue(result.sceneImagePrompts.all { it.contains("cinematic storyboard frame") })
        assertTrue(result.voiceover.text.contains("SCENE 1:"))
        assertTrue(result.voiceover.wordCount > 0)
        assertTrue(result.voiceover.durationSeconds > 0)
    }

    @Test fun oneScenePackageStillHasUsableProductionAssets() {
        val result = StoryStudioPackageBuilder.build(
            storyBrief = "A courier returns a lost letter.",
            sceneCount = 1,
            heroName = "",
            heroDescription = ""
        )

        assertEquals(1, result.scenes.size)
        assertEquals(1, result.sceneImagePrompts.size)
        assertTrue(result.voiceover.text.isNotBlank())
        assertTrue(result.characterBible.isEmpty())
    }

    @Test fun rejectsBlankBriefAndInvalidSceneCount() {
        assertTrue(runCatching {
            StoryStudioPackageBuilder.build(" ", 3, "Ari", "Pilot")
        }.isFailure)
        assertTrue(runCatching {
            StoryStudioPackageBuilder.build("A story", 0, "Ari", "Pilot")
        }.isFailure)
        assertTrue(runCatching {
            StoryStudioPackageBuilder.build("A story", 61, "Ari", "Pilot")
        }.isFailure)
    }
}
