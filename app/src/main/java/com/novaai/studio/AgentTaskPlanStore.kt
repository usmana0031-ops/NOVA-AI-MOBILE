package com.novaai.studio

import org.json.JSONArray
import org.json.JSONObject

/** Versioned, fail-closed persistence for owner-reviewed agent plans. */
internal object AgentTaskPlanStore {
    private const val VERSION = 1
    private const val MAX_SERIALIZED_CHARS = 64_000

    fun encode(plan: AgentTaskPlan): String {
        val root = JSONObject()
            .put("version", VERSION)
            .put("id", plan.id)
            .put("request", plan.request)
            .put("status", plan.status.name)
            .put("granted_permissions", JSONArray(plan.grantedPermissions.map { it.name }))
            .put("individually_approved_steps", JSONArray(plan.individuallyApprovedSteps))
        root.put("steps", JSONArray().apply {
            plan.steps.forEach { step ->
                put(JSONObject()
                    .put("id", step.id)
                    .put("title", step.title)
                    .put("tool_id", step.tool.id)
                    .put("status", step.status.name)
                    .put("result", step.result ?: JSONObject.NULL)
                    .put("error", step.error ?: JSONObject.NULL)
                    .put("arguments", JSONObject(step.arguments)))
            }
        })
        root.put("audit", JSONArray().apply {
            plan.audit.forEach { entry ->
                put(JSONObject()
                    .put("step_id", entry.stepId ?: JSONObject.NULL)
                    .put("event", entry.event)
                    .put("detail", entry.detail))
            }
        })
        return root.toString().also {
            require(it.length <= MAX_SERIALIZED_CHARS) { "Agent task plan is too large to save." }
        }
    }

    fun decode(raw: String?, registry: AgentToolRegistry): AgentTaskPlan? {
        if (raw.isNullOrBlank() || raw.length > MAX_SERIALIZED_CHARS) return null
        return runCatching {
            val root = JSONObject(raw)
            require(root.optInt("version", -1) == VERSION)
            val id = root.getString("id")
            val request = root.getString("request")
            val status = AgentPlanStatus.valueOf(root.getString("status"))
            val permissions = readNames(root.optJSONArray("granted_permissions"))
                .map { AgentPermission.valueOf(it) }.toSet()
            val approved = readNames(root.optJSONArray("individually_approved_steps")).toSet()
            val stepsJson = root.getJSONArray("steps")
            require(stepsJson.length() in 1..8)
            val steps = (0 until stepsJson.length()).map { index ->
                val item = stepsJson.getJSONObject(index)
                val toolId = item.getString("tool_id")
                val tool = registry.find(toolId)
                    ?: throw IllegalArgumentException("Saved task references unavailable tool '$toolId'.")
                val argsJson = item.getJSONObject("arguments")
                val args = buildMap {
                    val keys = argsJson.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, argsJson.getString(key))
                    }
                }
                tool.validate(args)
                AgentTaskStep(
                    id = item.getString("id"),
                    title = item.getString("title"),
                    tool = tool.policy,
                    status = AgentStepStatus.valueOf(item.getString("status")),
                    result = item.optString("result").takeIf { it.isNotBlank() && it != "null" },
                    error = item.optString("error").takeIf { it.isNotBlank() && it != "null" },
                    arguments = args
                )
            }
            require(steps.map { it.id }.distinct().size == steps.size)
            val auditJson = root.optJSONArray("audit") ?: JSONArray()
            require(auditJson.length() <= 256)
            val audit = (0 until auditJson.length()).map { index ->
                val item = auditJson.getJSONObject(index)
                AgentAuditEntry(
                    item.optString("step_id").takeIf { it.isNotBlank() && it != "null" },
                    item.getString("event").take(80),
                    item.getString("detail").take(500)
                )
            }
            require(approved.all { stepId -> steps.any { it.id == stepId && it.tool.requiresFreshOwnerApproval } })
            AgentTaskPlan(id, request, steps, status, permissions, approved, audit)
        }.getOrNull()
    }

    private fun readNames(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        require(array.length() <= 32)
        return (0 until array.length()).map { array.getString(it) }
    }
}
