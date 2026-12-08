package com.novaai.studio

/**
 * Finds possible preferences only in explicit user-authored messages.
 * Suggestions are never persisted automatically; the owner must tap Save.
 */
internal object PersonalMemorySuggestions {
    private val explicitPreference = Regex(
        """^\\s*(?:i\\s+(?:prefer|like|love|usually|always)|please\\s+always|from\\s+now\\s+on|i\\s+want\\s+nova\\s+to|mujhe\\s+.{2,}|main\\s+hamesha|hamesha\\s+.{2,}|ainda\\s+.{2,}|meri\\s+preference\\s+.{2,})""",
        RegexOption.IGNORE_CASE
    )

    fun from(history: List<AssistantMessage>, saved: List<PersonalMemory>, limit: Int = 5): List<String> {
        require(limit in 1..10)
        val existing = saved.map { it.content.trim().lowercase() }.toSet()
        return history.asReversed()
            .asSequence()
            .filter { it.role == "user" }
            .map { it.content.trim().replace(Regex("\\s+"), " ") }
            .filter { it.length in 8..PersonalMemoryStore.MAX_ENTRY_CHARS }
            .filter { explicitPreference.containsMatchIn(it) }
            .filter { it.lowercase() !in existing }
            .distinctBy { it.lowercase() }
            .take(limit)
            .toList()
    }
}
