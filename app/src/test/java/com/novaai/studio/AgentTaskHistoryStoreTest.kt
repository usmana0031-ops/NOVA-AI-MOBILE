package com.novaai.studio

import org.junit.Assert.*
import org.junit.Test

class AgentTaskHistoryStoreTest {
    private val registry = AgentToolRegistry.personalAssistant(
        onCreateScenes = { _, _, _, _ -> "ok" },
        onSaveMemory = { "ok" }
    )

    private fun plan(id: String) = AgentTaskEngine.createPlan(
        id,
        "Create story $id",
        listOf(
            AgentTaskStep(
                id = "step-$id",
                title = "Create scenes",
                tool = registry.find("story_to_scenes")!!.policy,
                arguments = mapOf("story" to "A short story", "scene_count" to "3")
            )
        )
    )

    @Test fun historyRoundTripsAndKeepsRecentTasks() {
        val history = (1..15).fold(emptyList<AgentTaskPlan>()) { current, index ->
            AgentTaskHistoryStore.upsert(current, plan("task-$index"))
        }
        assertEquals(AgentTaskHistoryStore.MAX_TASKS, history.size)
        assertEquals("task-15", history.last().id)
        val decoded = AgentTaskHistoryStore.decode(AgentTaskHistoryStore.encode(history), registry)
        assertEquals(history.map { it.id }, decoded.map { it.id })
        assertEquals("Create story task-15", decoded.last().request)
    }

    @Test fun upsertReplacesSnapshotWithoutDuplicatingTask() {
        val first = plan("same")
        val approved = (AgentTaskEngine.approvePlan(first, setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed).plan
        val history = AgentTaskHistoryStore.upsert(listOf(first), approved)
        assertEquals(1, history.size)
        assertEquals(AgentPlanStatus.APPROVED, history.single().status)
    }

    @Test fun corruptOrOversizedHistoryFailsClosed() {
        assertTrue(AgentTaskHistoryStore.decode("not-json", registry).isEmpty())
        assertTrue(AgentTaskHistoryStore.decode("x".repeat(128_001), registry).isEmpty())
    }
}
