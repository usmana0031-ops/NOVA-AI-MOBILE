package com.novaai.studio

import org.junit.Assert.*
import org.junit.Test

class AgentToolRegistryTest {
    private fun registry(calls: MutableList<String> = mutableListOf()) =
        AgentToolRegistry.storyStudio { story, count, hero, description ->
            calls += "$story|$count|$hero|$description"
            "Created $count editable scenes."
        }

    @Test fun parsesOnlyRegisteredToolAndBoundedArguments() {
        val json = """{"version":1,"steps":[{"id":"step_1","title":"Create scenes","tool_id":"story_to_scenes","arguments":{"story":"A brave pilot","scene_count":12,"hero_name":"Ari"}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Make a story video", "plan-1", registry())
        assertEquals("story_to_scenes", plan.steps.single().tool.id)
        assertEquals("12", plan.steps.single().arguments["scene_count"])
        assertEquals("Ari", plan.steps.single().arguments["hero_name"])
        assertEquals(AgentPlanStatus.AWAITING_OWNER_APPROVAL, plan.status)
    }

    @Test fun rejectsUnknownModelProposedTool() {
        val json = """{"version":1,"steps":[{"id":"s1","title":"Run shell","tool_id":"shell_exec","arguments":{}}]}"""
        val error = runCatching {
            AgentTaskPlanParser.parse(json, "Do work", "p1", registry())
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("unavailable action"))
    }

    @Test fun rejectsUnexpectedArguments() {
        val json = """{"version":1,"steps":[{"id":"s1","title":"Create","tool_id":"story_to_scenes","arguments":{"story":"Hi","scene_count":"2","shell":"rm -rf"}}]}"""
        assertTrue(runCatching {
            AgentTaskPlanParser.parse(json, "Do work", "p1", registry())
        }.isFailure)
    }

    @Test fun rejectsOutOfRangeStepCountAtExecution() {
        val calls = mutableListOf<String>()
        val tools = registry(calls)
        val json = """{"version":1,"steps":[{"id":"s1","title":"Create","tool_id":"story_to_scenes","arguments":{"story":"Hi","scene_count":"61"}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Do work", "p1", tools)
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        val individuallyApproved = AgentTaskEngine.approveSensitiveStep(approved.plan, "s1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(individuallyApproved.plan) as AgentPolicyResult.Allowed
        assertTrue(runCatching { tools.executeAuthorized(running.plan, "s1") }.isFailure)
        assertTrue(calls.isEmpty())
    }

    @Test fun handlerCannotRunBeforeEngineAuthorization() {
        val calls = mutableListOf<String>()
        val tools = registry(calls)
        val json = """{"version":1,"steps":[{"id":"s1","title":"Create","tool_id":"story_to_scenes","arguments":{"story":"Hi","scene_count":"2"}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Do work", "p1", tools)
        assertTrue(runCatching { tools.executeAuthorized(plan, "s1") }.isFailure)
        assertTrue(calls.isEmpty())
    }

    @Test fun executesOnlyAfterPlanAndSensitiveActionApproval() {
        val calls = mutableListOf<String>()
        val tools = registry(calls)
        val json = """{"version":1,"steps":[{"id":"s1","title":"Create","tool_id":"story_to_scenes","arguments":{"story":"Hi","scene_count":"2","hero_name":"Mira"}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Do work", "p1", tools)
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.PROJECT_EDIT)) as AgentPolicyResult.Allowed
        assertTrue(AgentTaskEngine.authorizeNextStep(approved.plan) is AgentPolicyResult.Blocked)
        val sensitive = AgentTaskEngine.approveSensitiveStep(approved.plan, "s1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(sensitive.plan) as AgentPolicyResult.Allowed
        assertEquals("Created 2 editable scenes.", tools.executeAuthorized(running.plan, "s1"))
        assertEquals(listOf("Hi|2|Mira|"), calls)
    }


    @Test fun projectFileReadRequiresLocalReadPermissionAndFreshOwnerApproval() {
        val calls = mutableListOf<String>()
        val tools = AgentToolRegistry.personalAssistant(
            onCreateScenes = { _, _, _, _ -> "created" },
            onSaveMemory = { "saved" },
            onReadProjectFile = { path -> calls += path; "read $path" }
        )
        val json = """{"version":1,"steps":[{"id":"read1","title":"Read source","tool_id":"read_project_file","arguments":{"path":"app/src/MainActivity.kt"}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Read project file app/src/MainActivity.kt", "read-plan", tools)
        assertEquals(setOf(AgentPermission.LOCAL_READ), plan.requiredPermissions)
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.LOCAL_READ)) as AgentPolicyResult.Allowed
        assertTrue(AgentTaskEngine.authorizeNextStep(approved.plan) is AgentPolicyResult.Blocked)
        val sensitive = AgentTaskEngine.approveSensitiveStep(approved.plan, "read1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(sensitive.plan) as AgentPolicyResult.Allowed
        assertEquals("read app/src/MainActivity.kt", tools.executeAuthorized(running.plan, "read1"))
        assertEquals(listOf("app/src/MainActivity.kt"), calls)
    }


    @Test fun projectAnalysisUsesReadOnlyPermissionAndOwnerApproval() {
        val calls = mutableListOf<String>()
        val tools = AgentToolRegistry.personalAssistant(
            onCreateScenes = { _, _, _, _ -> "created" },
            onSaveMemory = { "saved" },
            onAnalyzeProject = { calls += "analyzed"; "Project audit completed." }
        )
        val json = """{"version":1,"steps":[{"id":"audit1","title":"Audit project","tool_id":"analyze_project","arguments":{}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Audit my Android project", "audit-plan", tools)
        assertEquals(setOf(AgentPermission.LOCAL_READ), plan.requiredPermissions)
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.LOCAL_READ)) as AgentPolicyResult.Allowed
        assertTrue(AgentTaskEngine.authorizeNextStep(approved.plan) is AgentPolicyResult.Blocked)
        val sensitive = AgentTaskEngine.approveSensitiveStep(approved.plan, "audit1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(sensitive.plan) as AgentPolicyResult.Allowed
        assertEquals("Project audit completed.", tools.executeAuthorized(running.plan, "audit1"))
        assertEquals(listOf("analyzed"), calls)
    }


    @Test fun projectFileEditActionOnlyStagesPreviewAfterOwnerApproval() {
        val staged = mutableListOf<String>()
        val tools = AgentToolRegistry.personalAssistant(
            onCreateScenes = { _, _, _, _ -> "created" },
            onSaveMemory = { "saved" },
            onProposeProjectEdit = { path, content, summary ->
                staged += "$path|$content|$summary"
                "Preview created for $path. Not applied."
            }
        )
        val json = """{"version":1,"steps":[{"id":"edit1","title":"Prepare file edit","tool_id":"propose_project_file_edit","arguments":{"path":"app/src/MainActivity.kt","content":"new source","summary":"Fix screen state"}}]}"""
        val plan = AgentTaskPlanParser.parse(json, "Fix this project file app/src/MainActivity.kt", "edit-plan", tools)
        assertEquals(setOf(AgentPermission.LOCAL_READ), plan.requiredPermissions)
        val approved = AgentTaskEngine.approvePlan(plan, setOf(AgentPermission.LOCAL_READ)) as AgentPolicyResult.Allowed
        assertTrue(AgentTaskEngine.authorizeNextStep(approved.plan) is AgentPolicyResult.Blocked)
        assertTrue(staged.isEmpty())
        val sensitive = AgentTaskEngine.approveSensitiveStep(approved.plan, "edit1") as AgentPolicyResult.Allowed
        val running = AgentTaskEngine.authorizeNextStep(sensitive.plan) as AgentPolicyResult.Allowed
        assertEquals("Preview created for app/src/MainActivity.kt. Not applied.", tools.executeAuthorized(running.plan, "edit1"))
        assertEquals(listOf("app/src/MainActivity.kt|new source|Fix screen state"), staged)
    }

    @Test fun rejectsInvalidPlanVersionAndExcessSteps() {
        assertTrue(runCatching {
            AgentTaskPlanParser.parse("""{"version":2,"steps":[]}""", "Do work", "p1", registry())
        }.isFailure)
        val many = (1..9).joinToString(",") { """{"id":"s$it","title":"x","tool_id":"story_to_scenes","arguments":{"story":"x","scene_count":"1"}}""" }
        assertTrue(runCatching {
            AgentTaskPlanParser.parse("""{"version":1,"steps":[$many]}""", "Do work", "p1", registry())
        }.isFailure)
    }

    @Test fun registryRechecksPermissionAndSeparateApprovalAtExecution() {
        val calls = mutableListOf<String>()
        val tools = registry(calls)
        val json = """{"version":1,"steps":[{"id":"s1","title":"Create","tool_id":"story_to_scenes","arguments":{"story":"Hi","scene_count":"2"}}]}"""
        val parsed = AgentTaskPlanParser.parse(json, "Do work", "p1", tools)
        val running = parsed.copy(
            status = AgentPlanStatus.RUNNING,
            steps = parsed.steps.map { it.copy(status = AgentStepStatus.RUNNING) }
        )
        assertTrue(runCatching { tools.executeAuthorized(running, "s1") }.isFailure)
        val permissionGranted = running.copy(grantedPermissions = setOf(AgentPermission.PROJECT_EDIT))
        assertTrue(runCatching { tools.executeAuthorized(permissionGranted, "s1") }.isFailure)
        assertTrue(calls.isEmpty())
    }
}
