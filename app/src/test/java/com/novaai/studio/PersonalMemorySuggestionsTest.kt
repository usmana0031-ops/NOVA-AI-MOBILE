package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonalMemorySuggestionsTest {
    @Test fun suggestsOnlyExplicitPreferenceStatementsFromUserMessages() {
        val history = listOf(
            AssistantMessage("user", "I prefer Roman Urdu responses."),
            AssistantMessage("assistant", "I will respond in Roman Urdu."),
            AssistantMessage("user", "Please write a Kotlin example."),
            AssistantMessage("user", "Mujhe simple aur free tools pasand hain.")
        )
        assertEquals(
            listOf("Mujhe simple aur free tools pasand hain.", "I prefer Roman Urdu responses."),
            PersonalMemorySuggestions.from(history, emptyList())
        )
    }

    @Test fun excludesSavedDuplicatesAndAssistantMessages() {
        val history = listOf(
            AssistantMessage("user", "I prefer concise answers."),
            AssistantMessage("assistant", "I prefer concise answers too.")
        )
        val saved = listOf(PersonalMemory("saved", "I prefer concise answers.", 10L))
        assertEquals(emptyList<String>(), PersonalMemorySuggestions.from(history, saved))
    }

    @Test fun limitsSuggestionCountAndIgnoresOversizedMessages() {
        val history = (1..8).map { AssistantMessage("user", "I prefer option number $it.") } +
            AssistantMessage("user", "I prefer " + "x".repeat(300))
        assertEquals(3, PersonalMemorySuggestions.from(history, emptyList(), 3).size)
    }
}
