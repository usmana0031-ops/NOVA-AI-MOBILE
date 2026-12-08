package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskPlanStoreTest {
    private fun registry() = AgentToolRegistry.storyStudio { _, _, _, _ -> "created" }

    private fun samplePlan(): AgentTaskPlan {
        val tool = registry().find("story_to_scenes")!!.policy
        return AgentTaskEngine.createPlan(
            "plan-1",
            "Build a short story",
            listOf(AgentTaskStep(
                id = "scene-step",
                title = "Create editable scenes",
                tool = tool,
                arguments = mapOf("story" to "A hero saves a city", "scene_count" to "8")
            ))
        )
    }

    @Test fun roundTripsPlanAndOwnerApprovalState() {
        val registry = registry()
        val plan = samplePlan()
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        val sensitive = AgentTaskEngine.approveSensitiveStep(approved.plan, "scene-step") as AgentPolicyResult.Allowed
        val restored = AgentTaskPlanStore.decode(AgentTaskPlanStore.encode(sensitive.plan), registry)
        assertEquals(sensitive.plan, restored)
    }

    @Test fun rejectsUnknownToolInsteadOfRestoringExecutableAction() {
        val raw = AgentTaskPlanStore.encode(samplePlan()).replace("story_to_scenes", "unknown_tool")
        assertNull(AgentTaskPlanStore.decode(raw, registry()))
    }

    @Test fun rejectsCorruptOrUnsupportedData() {
        assertNull(AgentTaskPlanStore.decode("not-json", registry()))
        val raw = AgentTaskPlanStore.encode(samplePlan()).replace("\"version\":1", "\"version\":99")
        assertNull(AgentTaskPlanStore.decode(raw, registry()))
    }

    @Test fun preservesAuditAndArguments() {
        val plan = samplePlan()
        val restored = AgentTaskPlanStore.decode(AgentTaskPlanStore.encode(plan), registry())!!
        assertEquals(plan.audit, restored.audit)
        assertEquals(plan.steps.single().arguments, restored.steps.single().arguments)
        assertTrue(restored.status == AgentPlanStatus.AWAITING_OWNER_APPROVAL)
    }
}
