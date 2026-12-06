package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class CharacterVoicePlannerTest {
    @Test fun parsesSpeakersAndKeepsSceneOrder() {
        val lines = CharacterVoicePlanner.build("SCENE 1: Opening\nNarrator: A quiet city.\nHero: Who is there?\nSCENE 2: Reply\nVillain: You know me.", emptyMap())
        assertEquals(listOf("Narrator", "Hero", "Villain"), lines.map { it.speaker })
        assertEquals(listOf(1, 1, 2), lines.map { it.sceneNumber })
        assertEquals("Who is there?", lines[1].text)
    }
    @Test fun appliesCaseInsensitiveCharacterVoiceAndDefaultFallback() {
        val lines = CharacterVoicePlanner.build("hero: Hello.\nVillain: Welcome.\nAn unlabelled narration.", mapOf("Hero" to "voice_hero"), "voice_default")
        assertEquals("voice_hero", lines[0].voiceName)
        assertEquals("voice_default", lines[1].voiceName)
        assertEquals("Narrator", lines[2].speaker)
        assertEquals("voice_default", lines[2].voiceName)
    }
    @Test fun ignoresBlankLinesAndInvalidAssignments() {
        val lines = CharacterVoicePlanner.build("SCENE 3: Test\n\nHero: Ready?\n", mapOf(" " to "bad", "Hero" to " "), null)
        assertEquals(1, lines.size)
        assertEquals(3, lines.single().sceneNumber)
        assertEquals(null, lines.single().voiceName)
    }
    @Test fun preservesColonInsideDialogue() {
        val line = CharacterVoicePlanner.build("Hero: Wait: look behind you.", emptyMap()).single()
        assertEquals("Wait: look behind you.", line.text)
    }
}
