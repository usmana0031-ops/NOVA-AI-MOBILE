package com.novaai.studio

/**
 * Converts an in-flight plan into a reviewable state after process death.
 * A RUNNING tool is never replayed automatically because its side effect may
 * have completed immediately before the process was terminated.
 */
internal object AgentTaskRecovery {
    fun recoverAfterRestart(plan: AgentTaskPlan): AgentTaskPlan {
        val interrupted = plan.steps.filter { it.status == AgentStepStatus.RUNNING }
        if (interrupted.isNotEmpty()) {
            val reason = "Execution was interrupted by app restart. NOVA did not retry this action. Verify whether its local change occurred before creating a new task."
            return plan.copy(
                status = AgentPlanStatus.FAILED,
                steps = plan.steps.map { step ->
                    if (step.status == AgentStepStatus.RUNNING) {
                        step.copy(status = AgentStepStatus.FAILED, error = reason, result = null)
                    } else step
                },
                individuallyApprovedSteps = plan.individuallyApprovedSteps - interrupted.map { it.id }.toSet(),
                audit = plan.audit + interrupted.map {
                    AgentAuditEntry(it.id, "STEP_INTERRUPTED", reason)
                } + AgentAuditEntry(null, "RECOVERY_REQUIRED", "Interrupted actions require owner review; no automatic retry was performed.")
            )
        }

        // Fresh approvals are process-scoped. Require them again after a restart.
        if (plan.status == AgentPlanStatus.APPROVED) {
            return plan.copy(
                status = AgentPlanStatus.AWAITING_OWNER_APPROVAL,
                individuallyApprovedSteps = emptySet(),
                audit = plan.audit + AgentAuditEntry(null, "OWNER_APPROVALS_RESET", "Task approval expired after app restart. Review the saved action and approve it again to continue.")
            )
        }
        if (plan.individuallyApprovedSteps.isNotEmpty() &&
            plan.status !in setOf(AgentPlanStatus.COMPLETED, AgentPlanStatus.CANCELLED, AgentPlanStatus.FAILED)
        ) {
            return plan.copy(
                individuallyApprovedSteps = emptySet(),
                audit = plan.audit + AgentAuditEntry(null, "OWNER_APPROVALS_RESET", "Sensitive action approvals expired after app restart and must be granted again.")
            )
        }
        return plan
    }
}
