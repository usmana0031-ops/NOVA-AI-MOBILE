package com.novaai.studio

/**
 * Bounds conversation context before it is sent to an AI provider.
 * Keeps the newest valid messages and preserves their chronological order.
 */
internal object AssistantContextWindow {
    const val MAX_MESSAGES = 24
    const val MAX_MESSAGE_CHARS = 3_000
    const val MAX_TOTAL_CHARS = 16_000

    fun bound(messages: List<AssistantMessage>): List<AssistantMessage> {
        var remaining = MAX_TOTAL_CHARS
        val selected = mutableListOf<AssistantMessage>()
        messages.asReversed().take(MAX_MESSAGES).forEach { message ->
            if (message.role !in setOf("user", "assistant") || message.content.isBlank() || remaining <= 0) {
                return@forEach
            }
            val content = message.content.trim().takeLast(MAX_MESSAGE_CHARS)
            if (content.isBlank()) return@forEach
            val accepted = content.takeLast(remaining)
            if (accepted.isNotBlank()) {
                selected += AssistantMessage(message.role, accepted)
                remaining -= accepted.length
            }
        }
        return selected.asReversed()
    }
}
