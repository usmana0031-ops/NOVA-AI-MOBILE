package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class MediaPromptPlannerTest {
    @Test fun characterPromptLocksCoreAppearance() {
        val prompt = MediaPromptPlanner.characterReference("Ethan", "25-year-old man, short dark hair, blue jacket", "full body, neutral pose")
        assertTrue(prompt.contains("Ethan"))
        assertTrue(prompt.contains("short dark hair"))
        assertTrue(prompt.contains("blue jacket"))
        assertTrue(prompt.contains("no text") || prompt.contains("Do not add text"))
    }

    @Test fun whitespaceIsNormalizedAndInputsAreBounded() {
        val prompt = MediaPromptPlanner.characterReference("  Ethan  ", "  young   man  ", "  side   profile ")
        assertTrue(prompt.contains("Ethan"))
        assertTrue(prompt.contains("young man"))
        assertTrue(prompt.length <= 5_000)
    }

    @Test fun rejectsMissingCharacterNameDescriptionAndDirection() {
        assertThrows(IllegalArgumentException::class.java) { MediaPromptPlanner.characterReference("", "appearance", "front view") }
        assertThrows(IllegalArgumentException::class.java) { MediaPromptPlanner.characterReference("Ethan", "", "front view") }
        assertThrows(IllegalArgumentException::class.java) { MediaPromptPlanner.characterReference("Ethan", "appearance", " ") }
    }

    @Test fun scenePromptIncludesCharacterSceneAndStyle() {
        val prompt = MediaPromptPlanner.sceneImage(
            "Ethan", "short dark hair, blue jacket", "THE FIRST CHOICE",
            "A rainy city street at night", "He picks up a glowing clue", "realistic 3D cinematic"
        )
        assertTrue(prompt.contains("Ethan"))
        assertTrue(prompt.contains("rainy city street"))
        assertTrue(prompt.contains("glowing clue"))
        assertTrue(prompt.contains("realistic 3D cinematic"))
    }

    @Test fun scenePromptWorksWithoutOptionalCharacterOrAction() {
        val prompt = MediaPromptPlanner.sceneImage("", "", "Opening", "A sunrise over a quiet town", "", "")
        assertTrue(prompt.contains("sunrise"))
        assertTrue(prompt.contains("Opening"))
    }

    @Test fun scenePromptRejectsMissingVisualContent() {
        assertThrows(IllegalArgumentException::class.java) {
            MediaPromptPlanner.sceneImage("Ethan", "appearance", "Scene 1", " ", "", "cinematic")
        }
    }
}
