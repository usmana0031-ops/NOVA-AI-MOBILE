package com.novaai.studio

import org.json.JSONArray

/** Bounded, on-device history for owner-reviewed Personal AI tasks. */
internal object AgentTaskHistoryStore {
    const val MAX_TASKS = 12
    private const val MAX_SERIALIZED_CHARS = 128_000

    fun encode(tasks: List<AgentTaskPlan>): String {
        val bounded = tasks.takeLast(MAX_TASKS)
        val array = JSONArray()
        bounded.forEach { array.put(AgentTaskPlanStore.encode(it)) }
        return array.toString().also {
            require(it.length <= MAX_SERIALIZED_CHARS) { "Task history is too large to save." }
        }
    }

    fun decode(raw: String?, registry: AgentToolRegistry): List<AgentTaskPlan> {
        if (raw.isNullOrBlank() || raw.length > MAX_SERIALIZED_CHARS) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until minOf(array.length(), MAX_TASKS)).mapNotNull { index ->
                AgentTaskPlanStore.decode(array.optString(index), registry)
            }
        }.getOrDefault(emptyList())
    }

    /** Moves the latest snapshot to the end while preserving other task records. */
    fun upsert(tasks: List<AgentTaskPlan>, plan: AgentTaskPlan): List<AgentTaskPlan> {
        val updated = tasks.filterNot { it.id == plan.id } + plan
        var bounded = updated.takeLast(MAX_TASKS)
        while (bounded.isNotEmpty() && runCatching { encode(bounded) }.isFailure) {
            bounded = bounded.drop(1)
        }
        return bounded
    }
}
