package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskRecoveryTest {
    private fun plan(): AgentTaskPlan {
        val tool = AgentTool(
            id = "local_write",
            requiredPermissions = setOf(AgentPermission.PROJECT_EDIT),
            requiresFreshOwnerApproval = true
        )
        return AgentTaskEngine.createPlan(
            "recovery-plan",
            "Perform a local change",
            listOf(AgentTaskStep("step-1", "Write local data", tool, arguments = mapOf("value" to "test")))
        )
    }

    @Test fun interruptedRunningActionBecomesFailedAndIsNeverAutoRetried() {
        val approved = AgentTaskEngine.approvePlan(plan(), setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        val separatelyApproved = AgentTaskEngine.approveSensitiveStep(approved.plan, "step-1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(separatelyApproved.plan) as AgentPolicyResult.Allowed

        val recovered = AgentTaskRecovery.recoverAfterRestart(running.plan)

        assertEquals(AgentPlanStatus.FAILED, recovered.status)
        assertEquals(AgentStepStatus.FAILED, recovered.steps.single().status)
        assertTrue(recovered.steps.single().error!!.contains("did not retry"))
        assertFalse("step-1" in recovered.individuallyApprovedSteps)
        assertTrue(recovered.audit.any { it.event == "STEP_INTERRUPTED" })
        assertEquals(recovered, AgentTaskRecovery.recoverAfterRestart(recovered))
    }

    @Test fun pendingApprovedPlanKeepsWorkButExpiresSensitiveApproval() {
        val approved = AgentTaskEngine.approvePlan(plan(), setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        val separatelyApproved = AgentTaskEngine.approveSensitiveStep(approved.plan, "step-1") as AgentPolicyResult.Allowed

        val recovered = AgentTaskRecovery.recoverAfterRestart(separatelyApproved.plan)

        assertEquals(AgentPlanStatus.AWAITING_OWNER_APPROVAL, recovered.status)
        assertEquals(AgentStepStatus.WAITING, recovered.steps.single().status)
        assertTrue(recovered.individuallyApprovedSteps.isEmpty())
        assertTrue(recovered.audit.any { it.event == "OWNER_APPROVALS_RESET" })\n        assertTrue(recovered.audit.last().detail.contains("approve it again"))
    }

    @Test fun completedPlanIsNotChangedByRecovery() {
        val approved = AgentTaskEngine.approvePlan(plan(), setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        val sensitive = AgentTaskEngine.approveSensitiveStep(approved.plan, "step-1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(sensitive.plan) as AgentPolicyResult.Allowed
        val completed = AgentTaskEngine.completeStep(running.plan, "step-1", "done") as AgentPolicyResult.Allowed

        assertEquals(completed.plan, AgentTaskRecovery.recoverAfterRestart(completed.plan))
    }
}
