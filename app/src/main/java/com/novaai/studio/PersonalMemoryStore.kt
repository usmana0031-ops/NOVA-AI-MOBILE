package com.novaai.studio

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class PersonalMemory(
    val id: String,
    val content: String,
    val createdAt: Long
) {
    init {
        require(id.isNotBlank())
        require(content.isNotBlank() && content.length <= PersonalMemoryStore.MAX_ENTRY_CHARS)
    }
}

/**
 * Explicit, user-controlled personal context stored locally on the device.
 * This store never infers memories from chat and never stores provider credentials.
 */
internal object PersonalMemoryStore {
    const val MAX_ENTRIES = 40
    const val MAX_ENTRY_CHARS = 600
    const val MAX_CONTEXT_CHARS = 8_000

    fun add(
        current: List<PersonalMemory>,
        content: String,
        id: String,
        createdAt: Long
    ): List<PersonalMemory> {
        val normalized = content.trim().replace(Regex("\\s+"), " ")
        require(normalized.isNotBlank()) { "Write a memory before saving." }
        require(normalized.length <= MAX_ENTRY_CHARS) { "Memory must be $MAX_ENTRY_CHARS characters or fewer." }
        require(current.none { it.id == id }) { "Memory id already exists." }
        return (current + PersonalMemory(id, normalized, createdAt)).takeLast(MAX_ENTRIES)
    }

    fun update(current: List<PersonalMemory>, id: String, content: String): List<PersonalMemory> {
        val normalized = content.trim().replace(Regex("\\s+"), " ")
        require(normalized.isNotBlank()) { "Write a memory before saving." }
        require(normalized.length <= MAX_ENTRY_CHARS) { "Memory must be $MAX_ENTRY_CHARS characters or fewer." }
        require(current.any { it.id == id }) { "Memory no longer exists." }
        require(current.none { it.id != id && it.content.equals(normalized, ignoreCase = true) }) {
            "An identical memory is already saved."
        }
        return current.map { memory ->
            if (memory.id == id) memory.copy(content = normalized) else memory
        }
    }

    fun remove(current: List<PersonalMemory>, id: String): List<PersonalMemory> =
        current.filterNot { it.id == id }

    fun encode(memories: List<PersonalMemory>): String {
        val array = JSONArray()
        memories.takeLast(MAX_ENTRIES).forEach { memory ->
            array.put(JSONObject()
                .put("id", memory.id)
                .put("content", memory.content)
                .put("created_at", memory.createdAt))
        }
        return array.toString()
    }

    fun decode(raw: String?): List<PersonalMemory> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val content = item.optString("content").trim()
                    .takeIf { it.isNotBlank() && it.length <= MAX_ENTRY_CHARS } ?: return@mapNotNull null
                PersonalMemory(id, content, item.optLong("created_at"))
            }.distinctBy { it.id }.takeLast(MAX_ENTRIES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun context(memories: List<PersonalMemory>): String {
        if (memories.isEmpty()) return ""
        val lines = mutableListOf<String>()
        var remaining = MAX_CONTEXT_CHARS
        memories.takeLast(MAX_ENTRIES).asReversed().forEachIndexed { index, memory ->
            val line = "- ${memory.content}"
            val cost = line.length + 1
            if (cost <= remaining) {
                lines.add(line)
                remaining -= cost
            }
        }
        return lines.asReversed().joinToString("\n")
    }

    private val searchStopWords = setOf(
        "a", "an", "and", "are", "about", "do", "did", "for", "from", "how",
        "i", "in", "is", "it", "me", "my", "of", "on", "or", "please", "say",
        "tell", "that", "the", "this", "to", "was", "what", "when", "where",
        "with", "you", "your", "meri", "mera", "mere", "mujhe", "mein", "main",
        "ka", "ke", "ki", "ko", "hai", "ho", "tha", "thi", "aur", "par", "se"
    )

    private fun searchTerms(value: String): List<String> =
        Regex("[\\p{L}\\p{N}]{2,}")
            .findAll(value.lowercase(Locale.ROOT))
            .map { it.value }
            .filter { it !in searchStopWords }
            .distinct()
            .toList()

    /** Returns relevant memories first, with recency used only as a tie-breaker. */
    fun search(memories: List<PersonalMemory>, query: String): List<PersonalMemory> {
        val terms = searchTerms(query)
        if (terms.isEmpty()) return memories.sortedByDescending { it.createdAt }
        return memories.mapNotNull { memory ->
            val contentTerms = searchTerms(memory.content).toSet()
            val matched = terms.count { it in contentTerms }
            if (matched == 0) null else {
                val phraseBonus = if (memory.content.contains(query.trim(), ignoreCase = true)) 3 else 0
                memory to (matched * 10 + phraseBonus)
            }
        }.sortedWith(
            compareByDescending<Pair<PersonalMemory, Int>> { it.second }
                .thenByDescending { it.first.createdAt }
        ).map { it.first }
    }

    /** Selects query-relevant memories for the assistant prompt instead of blindly sending all entries. */
    fun context(memories: List<PersonalMemory>, query: String): String {
        val relevant = search(memories, query)
        val selected = if (relevant.isNotEmpty()) relevant.take(12)
            else memories.sortedByDescending { it.createdAt }.take(8)
        return context(selected)
    }
}
