package com.novaai.studio

import org.json.JSONObject

/** Strict parser for model-proposed tasks. Unknown tools and malformed arguments fail closed. */
internal object AgentTaskPlanParser {
    fun parse(
        response: String,
        originalRequest: String,
        planId: String,
        registry: AgentToolRegistry
    ): AgentTaskPlan {
        require(originalRequest.isNotBlank()) { "Original task request cannot be blank." }
        require(planId.isNotBlank()) { "Plan id cannot be blank." }
        val jsonText = response.trim()
            .removePrefix("```json").removePrefix("```")
            .removeSuffix("```").trim()
        require(jsonText.length in 2..32_000) { "Task planner response is empty or too large." }
        val root = JSONObject(jsonText)
        require(root.optInt("version", -1) == 1) { "Unsupported task-plan version." }
        val stepsJson = root.optJSONArray("steps")
            ?: throw IllegalArgumentException("Task plan must contain a steps array.")
        require(stepsJson.length() in 1..8) { "A task plan must contain between 1 and 8 steps." }

        val steps = (0 until stepsJson.length()).map { index ->
            val item = stepsJson.optJSONObject(index)
                ?: throw IllegalArgumentException("Task step ${index + 1} must be an object.")
            val id = item.optString("id").trim()
            val title = item.optString("title").trim()
            val toolId = item.optString("tool_id").trim()
            require(id.matches(Regex("[A-Za-z0-9_-]{1,48}"))) { "Task step ${index + 1} has an invalid id." }
            require(title.isNotBlank() && title.length <= 160) { "Task step ${index + 1} has an invalid title." }
            val tool = registry.find(toolId)
                ?: throw IllegalArgumentException("NOVA proposed an unavailable action: '$toolId'. No action was executed.")
            val argsJson = item.optJSONObject("arguments")
                ?: throw IllegalArgumentException("Task step '$id' must contain an arguments object.")
            val args = buildMap {
                val keys = argsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = argsJson.opt(key)
                    require(value is String || value is Number || value is Boolean) {
                        "Argument '$key' must be a simple text or number value."
                    }
                    put(key, value.toString())
                }
            }
            tool.validate(args)
            AgentTaskStep(id = id, title = title, tool = tool.policy, arguments = args)
        }
        require(steps.map { it.id }.distinct().size == steps.size) { "Task step ids must be unique." }
        return AgentTaskEngine.createPlan(planId, originalRequest, steps)
    }
}
