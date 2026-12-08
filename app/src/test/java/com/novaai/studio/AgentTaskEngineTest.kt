package com.novaai.studio

import org.junit.Assert.*
import org.junit.Test

class AgentTaskEngineTest {
    private val readTool = AgentTool("story.generate", setOf(AgentPermission.LOCAL_READ))
    private val paidTool = AgentTool("video.generate", setOf(AgentPermission.NETWORK_ACCESS, AgentPermission.PAID_USAGE), true, false)
    private fun plan() = AgentTaskEngine.createPlan("task-1", "Create a short film", listOf(
        AgentTaskStep("story", "Write screenplay", readTool),
        AgentTaskStep("video", "Generate video", paidTool)
    ))
    private fun approvedPlan(): AgentTaskPlan {
        val result = AgentTaskEngine.approvePlan(plan(), setOf(AgentPermission.LOCAL_READ, AgentPermission.NETWORK_ACCESS, AgentPermission.PAID_USAGE))
        assertTrue(result is AgentPolicyResult.Allowed)
        return (result as AgentPolicyResult.Allowed).plan
    }

    @Test fun planStartsWaitingForOwnerApproval() { assertEquals(AgentPlanStatus.AWAITING_OWNER_APPROVAL, plan().status) }
    @Test fun planCannotBeApprovedWithoutEveryRequiredPermission() {
        assertTrue(AgentTaskEngine.approvePlan(plan(), setOf(AgentPermission.LOCAL_READ)) is AgentPolicyResult.Blocked)
    }
    @Test fun normalStepCanRunAfterPlanApproval() {
        val result = AgentTaskEngine.authorizeNextStep(approvedPlan())
        assertTrue(result is AgentPolicyResult.Allowed)
        assertEquals(AgentStepStatus.RUNNING, (result as AgentPolicyResult.Allowed).plan.steps.first().status)
    }
    @Test fun paidStepNeedsSeparateFreshOwnerApproval() {
        var current = approvedPlan()
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.completeStep(current, "story", "Screenplay ready") as AgentPolicyResult.Allowed).plan
        val blocked = AgentTaskEngine.authorizeNextStep(current)
        assertTrue(blocked is AgentPolicyResult.Blocked)
        assertTrue((blocked as AgentPolicyResult.Blocked).reason.contains("separate approval"))
    }
    @Test fun approvedPaidStepCanRunAndRequiresConfirmedResult() {
        var current = approvedPlan()
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.completeStep(current, "story", "Screenplay ready") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.approveSensitiveStep(current, "video") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.completeStep(current, "video", "") is AgentPolicyResult.Blocked)
        current = (AgentTaskEngine.completeStep(current, "video", "Provider job completed") as AgentPolicyResult.Allowed).plan
        assertEquals(AgentPlanStatus.COMPLETED, current.status)
    }
    @Test fun runningStepCannotBeStartedTwice() {
        val running = (AgentTaskEngine.authorizeNextStep(approvedPlan()) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.authorizeNextStep(running) is AgentPolicyResult.Blocked)
    }
    @Test fun failedSensitiveStepNeedsNewApprovalWhenRetried() {
        var current = approvedPlan()
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.completeStep(current, "story", "Screenplay ready") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.approveSensitiveStep(current, "video") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.failStep(current, "video", "Provider timeout") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.retryFailedStep(current, "video") as AgentPolicyResult.Allowed).plan
        assertEquals(AgentPlanStatus.AWAITING_OWNER_APPROVAL, current.status)
        assertTrue(current.grantedPermissions.isEmpty())
        assertTrue(current.individuallyApprovedSteps.isEmpty())
        assertTrue(current.audit.any { it.event == "STEP_RETRY_REQUESTED" })
        assertTrue(AgentTaskEngine.authorizeNextStep(current) is AgentPolicyResult.Blocked)
        val reapproved = AgentTaskEngine.approvePlan(current, setOf(AgentPermission.LOCAL_READ, AgentPermission.NETWORK_ACCESS, AgentPermission.PAID_USAGE))
        assertTrue(reapproved is AgentPolicyResult.Allowed)
        var reviewedAgain = (reapproved as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.authorizeNextStep(reviewedAgain) is AgentPolicyResult.Blocked)
        reviewedAgain = (AgentTaskEngine.approveSensitiveStep(reviewedAgain, "video") as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.authorizeNextStep(reviewedAgain) is AgentPolicyResult.Allowed)
    }
    @Test fun ownerCanCancelAndPendingStepsAreSkipped() {
        val cancelled = AgentTaskEngine.cancel(approvedPlan())
        assertEquals(AgentPlanStatus.CANCELLED, cancelled.status)
        assertEquals(AgentStepStatus.SKIPPED, cancelled.steps.first().status)
    }
    @Test fun pauseAndResumeAreAuditedOnlyBetweenToolSteps() {
        val tool = AgentTool("local.plan", setOf(AgentPermission.LOCAL_READ))
        var current = AgentTaskEngine.createPlan("pause-test", "Prepare two steps", listOf(
            AgentTaskStep("one", "First step", tool),
            AgentTaskStep("two", "Second step", tool)
        ))
        current = (AgentTaskEngine.approvePlan(current, setOf(AgentPermission.LOCAL_READ)) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.pause(current) is AgentPolicyResult.Blocked)
        current = (AgentTaskEngine.completeStep(current, "one", "Done") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.pause(current) as AgentPolicyResult.Allowed).plan
        assertEquals(AgentPlanStatus.PAUSED, current.status)
        current = (AgentTaskEngine.resume(current) as AgentPolicyResult.Allowed).plan
        assertEquals(AgentPlanStatus.APPROVED, current.status)
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.completeStep(current, "two", "Done") as AgentPolicyResult.Allowed).plan
        assertEquals(AgentPlanStatus.COMPLETED, current.status)
        assertTrue(current.audit.any { it.event == "PLAN_PAUSED" })
        assertTrue(current.audit.any { it.event == "PLAN_RESUMED" })
    }
    @Test fun auditLogRecordsConfirmedSuccessAndOwnerActions() {
        var current = approvedPlan()
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.completeStep(current, "story", "Screenplay ready") as AgentPolicyResult.Allowed).plan
        assertTrue(current.audit.any { it.event == "PLAN_APPROVED" })
        assertTrue(current.audit.any { it.event == "STEP_STARTED" })
        assertTrue(current.audit.any { it.event == "STEP_SUCCEEDED" })
    }
    @Test fun pausedPlanCannotAuthorizeAnotherStepUntilResumed() {
        val tool = AgentTool("local.pause-test", setOf(AgentPermission.LOCAL_READ))
        var current = AgentTaskEngine.createPlan("paused", "Two local steps", listOf(
            AgentTaskStep("one", "First", tool),
            AgentTaskStep("two", "Second", tool)
        ))
        current = (AgentTaskEngine.approvePlan(current, setOf(AgentPermission.LOCAL_READ)) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.pause(current) is AgentPolicyResult.Blocked)
        current = (AgentTaskEngine.completeStep(current, "one", "Done") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.pause(current) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.authorizeNextStep(current) is AgentPolicyResult.Blocked)
        current = (AgentTaskEngine.resume(current) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.authorizeNextStep(current) is AgentPolicyResult.Allowed)
    }

    @Test fun ownerCanRevokePermissionAndBlockNextStep() {
        var current = approvedPlan()
        current = (AgentTaskEngine.authorizeNextStep(current) as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.completeStep(current, "story", "Screenplay ready") as AgentPolicyResult.Allowed).plan
        current = (AgentTaskEngine.updateGrantedPermissions(current, setOf(AgentPermission.LOCAL_READ)) as AgentPolicyResult.Allowed).plan
        assertTrue(AgentTaskEngine.authorizeNextStep(current) is AgentPolicyResult.Blocked)
    }

}
