package com.novaai.studio

internal enum class AgentPermission { LOCAL_READ, PROJECT_EDIT, NETWORK_ACCESS, SHARE_OR_PUBLISH, DESTRUCTIVE_CHANGE, PAID_USAGE }
internal enum class AgentPlanStatus { AWAITING_OWNER_APPROVAL, APPROVED, RUNNING, PAUSED, COMPLETED, CANCELLED, FAILED }
internal enum class AgentStepStatus { WAITING, READY, RUNNING, SUCCEEDED, FAILED, SKIPPED }

internal data class AgentTool(
    val id: String,
    val requiredPermissions: Set<AgentPermission>,
    val requiresFreshOwnerApproval: Boolean = false,
    val reversible: Boolean = true
) {
    init { require(id.isNotBlank()) { "Tool id cannot be blank." } }
}

internal data class AgentTaskStep(
    val id: String,
    val title: String,
    val tool: AgentTool,
    val status: AgentStepStatus = AgentStepStatus.WAITING,
    val result: String? = null,
    val error: String? = null,
    val arguments: Map<String, String> = emptyMap()
) {
    init {
        require(id.isNotBlank()) { "Step id cannot be blank." }
        require(title.isNotBlank()) { "Step title cannot be blank." }
    }
}

internal data class AgentAuditEntry(val stepId: String?, val event: String, val detail: String)

internal data class AgentTaskPlan(
    val id: String,
    val request: String,
    val steps: List<AgentTaskStep>,
    val status: AgentPlanStatus = AgentPlanStatus.AWAITING_OWNER_APPROVAL,
    val grantedPermissions: Set<AgentPermission> = emptySet(),
    val individuallyApprovedSteps: Set<String> = emptySet(),
    val audit: List<AgentAuditEntry> = emptyList()
) {
    init {
        require(id.isNotBlank()) { "Plan id cannot be blank." }
        require(request.isNotBlank()) { "Task request cannot be blank." }
        require(steps.isNotEmpty()) { "A task plan must contain at least one step." }
        require(steps.map { it.id }.distinct().size == steps.size) { "Step ids must be unique." }
    }
    val requiredPermissions: Set<AgentPermission>
        get() = steps.flatMap { it.tool.requiredPermissions }.toSet()
}

internal sealed class AgentPolicyResult {
    data class Allowed(val plan: AgentTaskPlan) : AgentPolicyResult()
    data class Blocked(val reason: String) : AgentPolicyResult()
}

/** Deterministic policy/state layer. It never executes network, shell or Android actions itself. */
internal object AgentTaskEngine {
    fun createPlan(id: String, request: String, steps: List<AgentTaskStep>) = AgentTaskPlan(
        id = id,
        request = request,
        steps = steps,
        audit = listOf(AgentAuditEntry(null, "PLAN_CREATED", "Created ${steps.size} proposed step(s)."))
    )

    fun approvePlan(plan: AgentTaskPlan, grantedPermissions: Set<AgentPermission>): AgentPolicyResult {
        if (plan.status != AgentPlanStatus.AWAITING_OWNER_APPROVAL) return AgentPolicyResult.Blocked("Only a plan awaiting owner approval can be approved.")
        val missing = plan.requiredPermissions - grantedPermissions
        if (missing.isNotEmpty()) return AgentPolicyResult.Blocked("Owner permission missing: ${missing.joinToString()}")
        return AgentPolicyResult.Allowed(plan.copy(
            status = AgentPlanStatus.APPROVED,
            grantedPermissions = grantedPermissions,
            audit = plan.audit + AgentAuditEntry(null, "PLAN_APPROVED", "Owner approved the plan and granted its required permissions.")
        ))
    }

    fun approveSensitiveStep(plan: AgentTaskPlan, stepId: String): AgentPolicyResult {
        if (plan.status !in setOf(AgentPlanStatus.APPROVED, AgentPlanStatus.RUNNING, AgentPlanStatus.PAUSED)) return AgentPolicyResult.Blocked("Approve the task plan before approving an individual action.")
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return AgentPolicyResult.Blocked("Unknown task step.")
        if (!step.tool.requiresFreshOwnerApproval) return AgentPolicyResult.Blocked("This step does not require a separate approval.")
        if (step.status != AgentStepStatus.WAITING && step.status != AgentStepStatus.READY) return AgentPolicyResult.Blocked("This step is no longer awaiting execution.")
        return AgentPolicyResult.Allowed(plan.copy(
            individuallyApprovedSteps = plan.individuallyApprovedSteps + stepId,
            audit = plan.audit + AgentAuditEntry(stepId, "ACTION_APPROVED", "Owner explicitly approved this sensitive action.")
        ))
    }

    /** Authorizes exactly one next step; the caller must then invoke its registered tool. */
    fun authorizeNextStep(plan: AgentTaskPlan): AgentPolicyResult {
        if (plan.status !in setOf(AgentPlanStatus.APPROVED, AgentPlanStatus.RUNNING)) return AgentPolicyResult.Blocked("Task plan is not approved or is paused/cancelled.")
        if (plan.steps.any { it.status == AgentStepStatus.RUNNING }) return AgentPolicyResult.Blocked("A task step is already running.")
        val next = plan.steps.firstOrNull { it.status == AgentStepStatus.WAITING || it.status == AgentStepStatus.READY }
            ?: return AgentPolicyResult.Blocked("No pending task steps remain.")
        val missing = next.tool.requiredPermissions - plan.grantedPermissions
        if (missing.isNotEmpty()) return AgentPolicyResult.Blocked("Permission revoked or missing for step ${next.id}: ${missing.joinToString()}")
        if (next.tool.requiresFreshOwnerApproval && next.id !in plan.individuallyApprovedSteps) return AgentPolicyResult.Blocked("This action needs your separate approval before it can run.")
        return AgentPolicyResult.Allowed(plan.copy(
            status = AgentPlanStatus.RUNNING,
            steps = plan.steps.map { if (it.id == next.id) it.copy(status = AgentStepStatus.RUNNING) else it },
            audit = plan.audit + AgentAuditEntry(next.id, "STEP_STARTED", "Authorized tool: ${next.tool.id}")
        ))
    }

    fun completeStep(plan: AgentTaskPlan, stepId: String, confirmedResult: String): AgentPolicyResult {
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return AgentPolicyResult.Blocked("Unknown task step.")
        if (plan.status != AgentPlanStatus.RUNNING || step.status != AgentStepStatus.RUNNING) return AgentPolicyResult.Blocked("Only a running step can be marked successful.")
        if (confirmedResult.isBlank()) return AgentPolicyResult.Blocked("A tool must return a non-empty success result before completion is recorded.")
        val steps = plan.steps.map { if (it.id == stepId) it.copy(status = AgentStepStatus.SUCCEEDED, result = confirmedResult, error = null) else it }
        val done = steps.all { it.status == AgentStepStatus.SUCCEEDED || it.status == AgentStepStatus.SKIPPED }
        return AgentPolicyResult.Allowed(plan.copy(
            steps = steps,
            status = if (done) AgentPlanStatus.COMPLETED else AgentPlanStatus.APPROVED,
            audit = plan.audit + AgentAuditEntry(stepId, "STEP_SUCCEEDED", confirmedResult.take(500))
        ))
    }

    fun failStep(plan: AgentTaskPlan, stepId: String, reason: String): AgentPolicyResult {
        val step = plan.steps.firstOrNull { it.id == stepId } ?: return AgentPolicyResult.Blocked("Unknown task step.")
        if (plan.status != AgentPlanStatus.RUNNING || step.status != AgentStepStatus.RUNNING) return AgentPolicyResult.Blocked("Only a running step can be marked failed.")
        val safeReason = reason.ifBlank { "Tool failed without a diagnostic message." }.take(500)
        return AgentPolicyResult.Allowed(plan.copy(
            steps = plan.steps.map { if (it.id == stepId) it.copy(status = AgentStepStatus.FAILED, error = safeReason) else it },
            status = AgentPlanStatus.FAILED,
            audit = plan.audit + AgentAuditEntry(stepId, "STEP_FAILED", safeReason)
        ))
    }

    fun retryFailedStep(plan: AgentTaskPlan, stepId: String): AgentPolicyResult {
        if (plan.status != AgentPlanStatus.FAILED) return AgentPolicyResult.Blocked("Only a failed plan can retry a failed step.")
        val failed = plan.steps.firstOrNull { it.id == stepId && it.status == AgentStepStatus.FAILED } ?: return AgentPolicyResult.Blocked("No failed step with that id exists.")
        return AgentPolicyResult.Allowed(plan.copy(
            steps = plan.steps.map { if (it.id == failed.id) it.copy(status = AgentStepStatus.WAITING, error = null, result = null) else it },
            status = AgentPlanStatus.AWAITING_OWNER_APPROVAL,
            grantedPermissions = emptySet(),
            individuallyApprovedSteps = emptySet(),
            audit = plan.audit + AgentAuditEntry(stepId, "STEP_RETRY_REQUESTED", "Step reset. All task permissions and sensitive approvals were cleared; owner must review and approve the retry again.")
        ))
    }

    fun cancel(plan: AgentTaskPlan, reason: String = "Stopped by owner"): AgentTaskPlan {
        if (plan.status == AgentPlanStatus.COMPLETED || plan.status == AgentPlanStatus.CANCELLED) return plan
        return plan.copy(
            status = AgentPlanStatus.CANCELLED,
            steps = plan.steps.map { if (it.status == AgentStepStatus.WAITING || it.status == AgentStepStatus.READY) it.copy(status = AgentStepStatus.SKIPPED) else it },
            audit = plan.audit + AgentAuditEntry(null, "PLAN_CANCELLED", reason.take(500))
        )
    }

    /** Owner can revoke permissions at any time; subsequent steps must re-pass policy. */
    fun updateGrantedPermissions(plan: AgentTaskPlan, grantedPermissions: Set<AgentPermission>): AgentPolicyResult {
        if (plan.status == AgentPlanStatus.COMPLETED || plan.status == AgentPlanStatus.CANCELLED) {
            return AgentPolicyResult.Blocked("Permissions cannot be changed on a finished task.")
        }
        return AgentPolicyResult.Allowed(plan.copy(
            grantedPermissions = grantedPermissions,
            individuallyApprovedSteps = plan.individuallyApprovedSteps.filterTo(mutableSetOf()) { stepId ->
                val step = plan.steps.firstOrNull { it.id == stepId }
                step != null && step.tool.requiredPermissions.all { it in grantedPermissions }
            },
            audit = plan.audit + AgentAuditEntry(null, "PERMISSIONS_UPDATED", "Owner updated task permissions.")
        ))
    }

    fun pause(plan: AgentTaskPlan): AgentPolicyResult {
        if (plan.status != AgentPlanStatus.RUNNING && plan.status != AgentPlanStatus.APPROVED) return AgentPolicyResult.Blocked("Only an active plan can be paused.")
        if (plan.steps.any { it.status == AgentStepStatus.RUNNING }) {
            return AgentPolicyResult.Blocked("Wait for the current tool to finish before pausing the plan.")
        }
        return AgentPolicyResult.Allowed(plan.copy(status = AgentPlanStatus.PAUSED, audit = plan.audit + AgentAuditEntry(null, "PLAN_PAUSED", "Execution paused by owner.")))
    }

    fun resume(plan: AgentTaskPlan): AgentPolicyResult {
        if (plan.status != AgentPlanStatus.PAUSED) return AgentPolicyResult.Blocked("Only a paused plan can be resumed.")
        return AgentPolicyResult.Allowed(plan.copy(status = AgentPlanStatus.APPROVED, audit = plan.audit + AgentAuditEntry(null, "PLAN_RESUMED", "Owner resumed the task.")))
    }
}
