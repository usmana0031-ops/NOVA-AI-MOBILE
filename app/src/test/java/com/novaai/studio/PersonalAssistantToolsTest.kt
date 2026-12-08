package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalAssistantToolsTest {
    @Test fun memoryToolRequiresOwnerApprovalBeforeLocalWrite() {
        var stored = ""
        val registry = AgentToolRegistry.personalAssistant(
            onCreateScenes = { _, _, _, _ -> "unused" },
            onSaveMemory = { content -> stored = content; "saved" }
        )
        val tool = registry.find("save_personal_memory")!!
        val plan = AgentTaskEngine.createPlan(
            "memory-plan",
            "Remember my preference",
            listOf(AgentTaskStep(
                "save-memory",
                "Save preference",
                tool.policy,
                arguments = mapOf("content" to "Prefers offline-first apps")
            ))
        )
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        val blocked = AgentTaskEngine.authorizeNextStep(approved.plan)
        assertTrue(blocked is AgentPolicyResult.Blocked)
        assertEquals("", stored)

        val stepApproved = AgentTaskEngine.approveSensitiveStep(approved.plan, "save-memory") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(stepApproved.plan) as AgentPolicyResult.Allowed
        val result = registry.executeAuthorized(running.plan, "save-memory")
        assertEquals("saved", result)
        assertEquals("Prefers offline-first apps", stored)
    }

    @Test fun memoryToolRejectsOversizedContent() {
        val registry = AgentToolRegistry.personalAssistant({ _, _, _, _ -> "unused" }, { "saved" })
        val tool = registry.find("save_personal_memory")!!
        assertTrue(runCatching {
            tool.validate(mapOf("content" to "x".repeat(PersonalMemoryStore.MAX_ENTRY_CHARS + 1)))
        }.isFailure)
    }
}
