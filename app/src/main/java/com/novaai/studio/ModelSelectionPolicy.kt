package com.novaai.studio

/**
 * Deterministic model ordering for OpenAI-compatible chat providers.
 *
 * The models endpoint does not describe capabilities consistently, so this policy
 * prefers known chat-capable families and avoids model names that clearly identify
 * non-chat tasks. Unknown provider-specific models remain eligible as a fallback.
 */
internal object ModelSelectionPolicy {
    private val preferred = listOf(
        "gpt-4o-mini",
        "gpt-4.1-mini",
        "gpt-4o",
        "gpt-4.1",
        "gpt-4",
        "gpt-3.5-turbo"
    )

    private val nonChatMarkers = listOf(
        "embedding", "embed-", "text-embedding", "whisper", "tts",
        "speech", "transcription", "moderation", "rerank", "reranker",
        "dall-e", "image", "vision-generation"
    )

    fun select(ids: List<String>, autoSelect: Boolean): String {
        val candidates = ids.map(String::trim).filter(String::isNotEmpty).distinct()
        require(candidates.isNotEmpty()) { "No models were returned by this provider." }
        if (!autoSelect) return candidates.first()

        val chatCandidates = candidates.filterNot { id ->
            val normalized = id.lowercase()
            nonChatMarkers.any(normalized::contains)
        }
        require(chatCandidates.isNotEmpty()) {
            "Provider returned models, but none look suitable for chat. Select a chat-capable model manually."
        }

        preferred.forEach { preferredId ->
            chatCandidates.firstOrNull { id ->
                id.equals(preferredId, ignoreCase = true) ||
                    id.endsWith("/$preferredId", ignoreCase = true)
            }?.let { return it }
        }
        return chatCandidates.first()
    }
}
