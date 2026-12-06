package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryPlannerRegressionTest {
    @Test fun createsRequestedSceneCountWithinSupportedBounds() {
        assertEquals(1, StoryPlanner.create("A lost astronaut", 1).size)
        assertEquals(20, StoryPlanner.create("A lost astronaut", 20).size)
        assertEquals(100, StoryPlanner.create("A lost astronaut", 140).size)
    }

    @Test fun createsACompleteDramaticArcForTwelveScenes() {
        val scenes = StoryPlanner.create("A city loses its memories", 12)
        assertTrue(scenes.first().title.contains("ORDINARY WORLD"))
        assertTrue(scenes[6].title.contains("MIDPOINT REVEAL"))
        assertTrue(scenes[8].title.contains("LOWEST POINT"))
        assertTrue(scenes[10].title.contains("CLIMAX"))
        assertTrue(scenes.last().title.contains("NEW NORMAL"))
    }

    @Test fun carriesCharacterContinuityIntoEveryScene() {
        val lock = "CHARACTER: Mira; short black hair; red coat; silver compass"
        val scenes = StoryPlanner.create("A mystery at sea", 8, lock)
        assertTrue(scenes.all { it.visual.contains("CHARACTER CONTINUITY LOCK: $lock") })
    }

    @Test fun everySceneHasCameraDirectionAndCauseAndEffectHandoff() {
        val scenes = StoryPlanner.create("A rescue mission", 20)
        assertTrue(scenes.all { it.visual.contains("SHOT DESIGN:") })
        assertTrue(scenes.first().action.contains("continuity ledger"))
        assertTrue(scenes.dropLast(1).all { it.action.contains("cause for Scene") })
        assertTrue(scenes.last().action.contains("satisfying payoff"))
    }

    @Test fun blankPromptFallsBackToUsablePremiseAndSingleSceneIsValid() {
        val scene = StoryPlanner.create("   ", 1).single()
        assertTrue(scene.visual.contains("an unexpected adventure"))
        assertFalse(scene.dialogue.isBlank())
        assertTrue(scene.action.contains("standalone scene"))
    }

    @Test fun cameraShotPlannerCyclesThroughSixDistinctShotTypes() {
        val shots = (0 until 6).map { StoryPlanner.cameraShotFor(it).framing }
        assertEquals(6, shots.toSet().size)
        assertEquals(shots[0], StoryPlanner.cameraShotFor(6).framing)
    }

    @Test fun longStoriesAreSplitIntoLabeledPartsAndPromptWhitespaceIsTrimmed() {
        val scenes = StoryPlanner.create("  A storm over the valley.  ", 24)
        assertTrue(scenes.first().visual.contains("A storm over the valley"))
        assertTrue(scenes[12].title.contains("PART 2"))
        assertTrue(scenes.last().title.contains("PART 2"))
    }
}
