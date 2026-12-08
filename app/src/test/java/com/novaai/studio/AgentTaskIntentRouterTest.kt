package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskIntentRouterTest {
    private fun registry() = AgentToolRegistry.personalAssistant(
        onCreateScenes = { _, _, _, _ -> "created" },
        onSaveMemory = { "saved" },
        onReadProjectFile = { "read: $it" },
        onAnalyzeProject = { "project report" }
    )

    @Test
    fun onlyExplicitMemoryRequestsEnableMemoryTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Please remember that I prefer offline-first apps",
            registry()
        )
        assertEquals(setOf("save_personal_memory"), allowed)
    }

    @Test
    fun romanUrduMemoryRequestIsRecognized() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Meri preference yaad rakhna ke apps offline hon",
            registry()
        )
        assertEquals(setOf("save_personal_memory"), allowed)
    }

    @Test
    fun explicitStorySceneRequestEnablesOnlyStoryTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Story ke scenes banao",
            registry()
        )
        assertEquals(setOf("story_to_scenes"), allowed)
    }

    @Test
    fun unrelatedRequestEnablesNoTools() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "What is the weather today?",
            registry()
        )
        assertTrue(allowed.isEmpty())
    }


    @Test
    fun explicitProjectFileReadEnablesOnlyReadTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Please read this project file app/src/MainActivity.kt",
            registry()
        )
        assertEquals(setOf("read_project_file"), allowed)
    }

    @Test
    fun projectFileMentionWithoutReadIntentDoesNotEnableReadTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "I have a project file",
            registry()
        )
        assertTrue(allowed.isEmpty())
    }


    @Test
    fun explicitProjectAuditEnablesOnlyProjectAnalysisTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Please audit my Android app",
            registry()
        )
        assertEquals(setOf("analyze_project"), allowed)
    }

    @Test
    fun requestCanExplicitlyAskForBothSupportedActions() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Remember my preference and create story scenes",
            registry()
        )
        assertEquals(setOf("save_personal_memory", "story_to_scenes"), allowed)
    }
}
