package com.novaai.studio

import org.json.JSONArray
import org.json.JSONObject

/**
 * Privacy-first local conversation history with strict storage and context limits.
 * Only user/assistant messages are retained; malformed or oversized archives fail closed.
 */
internal object AssistantHistoryStore {
    const val MAX_STORED_JSON_CHARS = 128_000

    fun encode(messages: List<AssistantMessage>): String {
        val array = JSONArray()
        AssistantContextWindow.bound(messages).forEach { message ->
            array.put(JSONObject()
                .put("role", message.role)
                .put("content", message.content))
        }
        return array.toString().take(MAX_STORED_JSON_CHARS)
    }

    fun decode(raw: String?): List<AssistantMessage> {
        if (raw.isNullOrBlank() || raw.length > MAX_STORED_JSON_CHARS) return emptyList()
        return try {
            val array = JSONArray(raw)
            val parsed = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val role = item.optString("role")
                val content = item.optString("content")
                if (role in setOf("user", "assistant") && content.isNotBlank()) {
                    AssistantMessage(role, content)
                } else null
            }
            AssistantContextWindow.bound(parsed)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
