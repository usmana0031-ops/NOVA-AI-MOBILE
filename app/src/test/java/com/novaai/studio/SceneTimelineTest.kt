package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTimelineTest {
    @Test
    fun imageUsesRequestedDuration() {
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(true, 5_000L, 2_000L))
    }

    @Test
    fun videoUsesShorterSourceDuration() {
        assertEquals(2_500L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, 2_500L))
    }

    @Test
    fun videoIsCappedAtRequestedDuration() {
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, 8_000L))
    }

    @Test
    fun missingOrInvalidVideoMetadataFallsBackToRequestedDuration() {
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, null))
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, 0L))
        assertEquals(5_000L, SceneTimeline.resolveSceneDurationMs(false, 5_000L, -1L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveRequestedDuration() {
        SceneTimeline.resolveSceneDurationMs(false, 0L, 1_000L)
    }

    @Test
    fun totalDurationIncludesAllSceneDurations() {
        assertEquals(8_000L, SceneTimeline.calculateTotalDurationMs(listOf(3_000L, 5_000L), emptyList()))
    }

    @Test
    fun totalDurationIncludesOpeningAndEndingTitles() {
        assertEquals(
            14_000L,
            SceneTimeline.calculateTotalDurationMs(
                sceneDurationsMs = listOf(4_000L, 4_000L),
                transitions = emptyList(),
                openingTitleDurationMs = 3_000L,
                endingTitleDurationMs = 3_000L
            )
        )
    }

    @Test
    fun totalDurationAddsBlackPausesOnlyBetweenScenes() {
        assertEquals(
            9_200L,
            SceneTimeline.calculateTotalDurationMs(
                sceneDurationsMs = listOf(3_000L, 3_000L, 2_000L),
                transitions = listOf("Black pause 0.4s", "Black pause 0.8s", "Black pause 0.8s")
            )
        )
    }

    @Test
    fun unknownTransitionsDoNotAddTime() {
        assertEquals(
            6_000L,
            SceneTimeline.calculateTotalDurationMs(
                sceneDurationsMs = listOf(3_000L, 3_000L),
                transitions = listOf("Cross dissolve")
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptySceneTimeline() {
        SceneTimeline.calculateTotalDurationMs(emptyList(), emptyList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveSceneDuration() {
        SceneTimeline.calculateTotalDurationMs(listOf(1_000L, 0L), emptyList())
    }
}


class StoryPlannerTest {
    @Test
    fun createsRequestedNumberOfScenesWithinLimits() {
        assertEquals(1, StoryPlanner.create("A lost signal", 1).size)
        assertEquals(20, StoryPlanner.create("A lost signal", 20).size)
        assertEquals(100, StoryPlanner.create("A lost signal", 120).size)
    }

    @Test
    fun fiveScenePlanUsesDistinctDramaticStages() {
        val scenes = StoryPlanner.create("A hidden city", 5)
        assertEquals(5, scenes.map { it.title }.distinct().size)
        assertTrue(scenes.first().title.contains("ORDINARY WORLD"))
        assertTrue(scenes.last().title.contains("NEW NORMAL"))
    }

    @Test
    fun twelveScenePlanCoversFullDramaticProgression() {
        val scenes = StoryPlanner.create("A hidden city", 12)
        assertTrue(scenes[6].title.contains("MIDPOINT REVEAL"))
        assertTrue(scenes[8].title.contains("LOWEST POINT"))
        assertTrue(scenes[10].title.contains("CLIMAX"))
        assertTrue(scenes[11].title.contains("NEW NORMAL"))
    }

    @Test
    fun sceneDescriptionsIncludeIdeaAndContinuityGuidance() {
        val scenes = StoryPlanner.create("A moonlit train", 3)
        assertTrue(scenes.all { it.visual.contains("A moonlit train") })
        assertTrue(scenes.all { it.visual.contains("character appearance") })
        assertTrue(scenes.first().action.contains("Scene 2"))
    }

    @Test
    fun blankIdeaUsesSafeDefaultAndSceneCountIsClamped() {
        assertEquals(1, StoryPlanner.create("   ", 0).size)
        assertTrue(StoryPlanner.create("", 0).first().visual.contains("an unexpected adventure"))
    }
}


class CharacterContinuityTest {
    @Test
    fun buildsStableCharacterIdentityInstructions() {
        val result = CharacterContinuity.build("Ethan", "25-year-old man, short dark hair, navy jacket")
        assertTrue(result.contains("Character: Ethan"))
        assertTrue(result.contains("short dark hair"))
        assertTrue(result.contains("Do not redesign"))
    }

    @Test
    fun blankProfileDoesNotAddCharacterLock() {
        assertEquals("", CharacterContinuity.build("", "appearance"))
        assertEquals("", CharacterContinuity.build("Ethan", "  "))
    }

    @Test
    fun profileWhitespaceAndLengthAreNormalized() {
        val result = CharacterContinuity.build("  Ethan   Vale ", "  short   dark hair  ")
        assertTrue(result.contains("Character: Ethan Vale"))
        assertTrue(result.contains("short dark hair"))
    }
}


class CinematicShotDirectionTest {
    @Test
    fun rotatesThroughSixDistinctShotTypes() {
        val shots = (0 until 6).map { StoryPlanner.shotDirectionFor(it) }
        assertEquals(6, shots.distinct().size)
        assertTrue(shots[0].contains("wide establishing"))
        assertTrue(shots[2].contains("facial close-up"))
        assertTrue(shots[3].contains("over-the-shoulder"))
        assertTrue(shots[4].contains("tracking shot"))
    }

    @Test
    fun shotPatternRepeatsAfterSixScenes() {
        assertEquals(StoryPlanner.shotDirectionFor(0), StoryPlanner.shotDirectionFor(6))
        assertEquals(StoryPlanner.shotDirectionFor(2), StoryPlanner.shotDirectionFor(8))
    }

    @Test
    fun everyGeneratedSceneIncludesShotDesign() {
        val scenes = StoryPlanner.create("A mysterious signal", 18)
        assertTrue(scenes.all { it.visual.contains("SHOT DESIGN:") })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeShotIndex() {
        StoryPlanner.shotDirectionFor(-1)
    }
}


class SceneContinuityHandoffTest {
    @Test
    fun firstSceneEstablishesContinuityLedger() {
        val note = StoryPlanner.continuityHandoffFor(0, 4)
        assertTrue(note.contains("continuity ledger"))
        assertTrue(note.contains("key props"))
    }

    @Test
    fun middleSceneCarriesForwardPhysicalAndSpatialState() {
        val note = StoryPlanner.continuityHandoffFor(1, 4)
        assertTrue(note.contains("previous scene"))
        assertTrue(note.contains("injuries"))
        assertTrue(note.contains("screen direction"))
    }

    @Test
    fun finalScenePaysOffEarlierStoryElements() {
        val note = StoryPlanner.continuityHandoffFor(3, 4)
        assertTrue(note.contains("Pay off"))
        assertTrue(note.contains("consequences"))
    }

    @Test
    fun standaloneSceneGetsSelfContainedContinuityGuidance() {
        assertTrue(StoryPlanner.continuityHandoffFor(0, 1).contains("standalone scene"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeContinuityIndex() {
        StoryPlanner.continuityHandoffFor(-1, 2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIndexOutsideStory() {
        StoryPlanner.continuityHandoffFor(2, 2)
    }
}


class StructuredCameraShotTest {
    @Test
    fun everyCameraShotHasProductionFields() {
        (0 until 6).forEach { index ->
            val shot = StoryPlanner.cameraShotFor(index)
            assertTrue(shot.framing.isNotBlank())
            assertTrue(shot.lens.isNotBlank())
            assertTrue(shot.movement.isNotBlank())
            assertTrue(shot.composition.isNotBlank())
            assertTrue(shot.storyPurpose.isNotBlank())
        }
    }

    @Test
    fun sixShotPatternUsesDistinctFocalLengthsAndFraming() {
        val shots = (0 until 6).map { StoryPlanner.cameraShotFor(it) }
        assertEquals(6, shots.map { it.framing }.distinct().size)
        assertEquals(6, shots.map { it.lens }.distinct().size)
    }

    @Test
    fun shotPromptIncludesLensAndStoryPurpose() {
        val prompt = StoryPlanner.shotDirectionFor(0)
        assertTrue(prompt.contains("24mm"))
        assertTrue(prompt.contains("STORY PURPOSE"))
    }

    @Test
    fun shotPlanCyclesDeterministically() {
        assertEquals(StoryPlanner.cameraShotFor(1), StoryPlanner.cameraShotFor(7))
    }
}
