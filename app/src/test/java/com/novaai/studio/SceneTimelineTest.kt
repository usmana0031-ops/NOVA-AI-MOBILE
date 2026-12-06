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


    @Test
    fun formatsTimelineDurationAsMinutesAndSeconds() {
        assertEquals("00:00", SceneTimeline.formatDuration(0L))
        assertEquals("00:05", SceneTimeline.formatDuration(4_001L))
        assertEquals("01:05", SceneTimeline.formatDuration(65_000L))
    }

    @Test
    fun formatsLongTimelineDurationWithHours() {
        assertEquals("01:01:02", SceneTimeline.formatDuration(3_662_000L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeFormattedDuration() {
        SceneTimeline.formatDuration(-1L)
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


class VoiceoverPlannerTest {
    @Test
    fun buildsScriptInSceneOrderAndSkipsEmptyDialogue() {
        val script = VoiceoverPlanner.buildScript(
            listOf(
                VoiceoverScene(1, "Opening", "Narrator: The city is quiet.", 5),
                VoiceoverScene(2, "Empty beat", "  ", 4),
                VoiceoverScene(3, "Reveal", "Hero: I found the signal.", 6)
            )
        )
        assertTrue(script.text.indexOf("Opening") < script.text.indexOf("Reveal"))
        assertTrue(script.text.contains("The city is quiet."))
        assertTrue(!script.text.contains("Empty beat"))
        assertEquals(2, script.sceneCount)
    }

    @Test
    fun estimateUsesReadableWordCountAndPositiveDuration() {
        val estimate = VoiceoverPlanner.estimate("One two three four five six seven eight nine ten")
        assertEquals(10, estimate.wordCount)
        assertTrue(estimate.durationSeconds > 0)
    }

    @Test
    fun emptyScriptHasZeroDuration() {
        val estimate = VoiceoverPlanner.estimate("   ")
        assertEquals(0, estimate.wordCount)
        assertEquals(0, estimate.durationSeconds)
    }

    @Test
    fun scriptAddsScenePacingWithoutChangingDialogueWords() {
        val script = VoiceoverPlanner.buildScript(
            listOf(VoiceoverScene(1, "First", "Hello there.", 5), VoiceoverScene(2, "Second", "We made it.", 5))
        )
        assertTrue(script.text.contains("SCENE 1"))
        assertTrue(script.text.contains("SCENE 2"))
        assertEquals(5, script.wordCount)
        assertTrue(script.durationSeconds >= 2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSceneNumber() {
        VoiceoverPlanner.buildScript(listOf(VoiceoverScene(0, "Bad", "Text", 5)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeSceneDuration() {
        VoiceoverPlanner.buildScript(listOf(VoiceoverScene(1, "Bad", "Text", -1)))
    }
    @Test
    fun speechTextRemovesSceneLabelsButKeepsDialogueAndParagraphs() {
        val speech = VoiceoverPlanner.speechText("SCENE 1: Opening\nNarrator: The city is quiet.\n\nSCENE 2: Reveal\nHero: I found it.")
        assertTrue(!speech.contains("SCENE 1"))
        assertTrue(!speech.contains("SCENE 2"))
        assertTrue(speech.contains("Narrator: The city is quiet."))
        assertTrue(speech.contains("Hero: I found it."))
    }

    @Test
    fun speechTextTrimsEmptyInputAndExcessBlankLines() {
        assertEquals("", VoiceoverPlanner.speechText("  \n  "))
        assertEquals("First.\n\nSecond.", VoiceoverPlanner.speechText(" First.\n\n\n\nSecond. "))
    }

    @Test
    fun speechTextDoesNotRemoveOrdinarySceneDialogue() {
        assertEquals("The scene starts at sunrise.", VoiceoverPlanner.speechText("The scene starts at sunrise."))
    }}

class AudioMixSettingsTest {
    @Test fun clampsTrackLevelsToSupportedRange() {
        assertEquals(0f, AudioMixSettings.normalize(-0.5f))
        assertEquals(0.65f, AudioMixSettings.normalize(0.65f))
        assertEquals(1f, AudioMixSettings.normalize(1.5f))
    }
    @Test fun providesVoiceForwardDefaultMix() {
        assertEquals(0.22f, AudioMixSettings.DEFAULT_MUSIC, 0.0001f)
        assertEquals(1f, AudioMixSettings.DEFAULT_VOICEOVER, 0.0001f)
    }
    @Test fun convertsPercentToLinearGain() {
        assertEquals(0f, AudioMixSettings.fromPercent(0), 0.0001f)
        assertEquals(0.5f, AudioMixSettings.fromPercent(50), 0.0001f)
        assertEquals(1f, AudioMixSettings.fromPercent(100), 0.0001f)
    }
}
