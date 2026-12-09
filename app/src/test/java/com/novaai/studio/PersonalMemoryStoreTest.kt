package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalMemoryStoreTest {
    @Test fun savesAndNormalizesExplicitMemory() {
        val saved = PersonalMemoryStore.add(emptyList(), "  Prefers   concise Roman Urdu replies. ", "m1", 10L)
        assertEquals("Prefers concise Roman Urdu replies.", saved.single().content)
    }

    @Test fun roundTripsAndKeepsUniqueIds() {
        val memories = listOf(
            PersonalMemory("m1", "Uses Android phone", 10L),
            PersonalMemory("m2", "Prefers offline-first apps", 20L)
        )
        assertEquals(memories, PersonalMemoryStore.decode(PersonalMemoryStore.encode(memories)))
    }

    @Test fun rejectsBlankOversizedAndDuplicateMemories() {
        assertTrue(runCatching { PersonalMemoryStore.add(emptyList(), "  ", "m1", 1L) }.isFailure)
        assertTrue(runCatching { PersonalMemoryStore.add(emptyList(), "x".repeat(601), "m1", 1L) }.isFailure)
        val saved = PersonalMemoryStore.add(emptyList(), "One", "m1", 1L)
        assertTrue(runCatching { PersonalMemoryStore.add(saved, "Two", "m1", 2L) }.isFailure)
    }

    @Test fun updatesSelectedMemoryWithoutChangingItsIdentityOrCreationTime() {
        val original = PersonalMemory("a", "Old preference", 123L)
        val other = PersonalMemory("b", "Another preference", 456L)
        val updated = PersonalMemoryStore.update(listOf(original, other), "a", "  New   preference ")
        assertEquals(PersonalMemory("a", "New preference", 123L), updated.first())
        assertEquals(other, updated.last())
    }

    @Test fun rejectsDuplicateAndMissingMemoryUpdates() {
        val memories = listOf(PersonalMemory("a", "First", 1L), PersonalMemory("b", "Second", 2L))
        assertTrue(runCatching { PersonalMemoryStore.update(memories, "a", "Second") }.isFailure)
        assertTrue(runCatching { PersonalMemoryStore.update(memories, "missing", "Third") }.isFailure)
        assertTrue(runCatching { PersonalMemoryStore.update(memories, "a", "  ") }.isFailure)
    }

    @Test fun removesOnlySelectedMemory() {
        val memories = listOf(PersonalMemory("a", "A", 1L), PersonalMemory("b", "B", 2L))
        assertEquals(listOf(memories.first()), PersonalMemoryStore.remove(memories, "b"))
    }

    @Test fun boundsStoredEntriesAndContext() {
        val memories = (1..45).map { PersonalMemory("m$it", "Preference $it", it.toLong()) }
        val decoded = PersonalMemoryStore.decode(PersonalMemoryStore.encode(memories))
        assertEquals(PersonalMemoryStore.MAX_ENTRIES, decoded.size)
        assertTrue(PersonalMemoryStore.context(decoded).length <= PersonalMemoryStore.MAX_CONTEXT_CHARS)
    }

    @Test fun searchesPersonalMemoriesByAnyTerm() {
        val memories = listOf(PersonalMemory("a", "Uses Android phone", 1L), PersonalMemory("b", "Likes offline editing", 2L))
        assertEquals(listOf(memories.first()), PersonalMemoryStore.search(memories, "android device"))
        assertEquals(2, PersonalMemoryStore.search(memories, "").size)
    }

    @Test fun ranksMemoriesByNumberOfRelevantTerms() {
        val memories = listOf(
            PersonalMemory("a", "Prefers offline-first Android apps", 100L),
            PersonalMemory("b", "Uses Android phone", 200L),
            PersonalMemory("c", "Likes cinematic video editing", 300L)
        )
        val ranked = PersonalMemoryStore.search(memories, "offline Android")
        assertEquals(listOf("a", "b"), ranked.map { it.id })
    }

    @Test fun queryContextPrefersRelevantMemoriesAndBoundsFallback() {
        val memories = (1..15).map { index ->
            PersonalMemory(
                "m$index",
                if (index == 2) "Prefers offline AI tools" else "General preference $index",
                index.toLong()
            )
        }
        val relevant = PersonalMemoryStore.context(memories, "offline AI")
        assertTrue(relevant.contains("Prefers offline AI tools"))
        assertTrue(!relevant.contains("General preference 15"))
        val fallback = PersonalMemoryStore.context(memories, "unmatched query terms")
        assertTrue(fallback.contains("General preference 15"))
        assertTrue(!fallback.lines().contains("General preference 1"))
    }

    @Test fun ignoresCorruptSerializedData() {
        assertTrue(PersonalMemoryStore.decode("not-json").isEmpty())
    }
}
