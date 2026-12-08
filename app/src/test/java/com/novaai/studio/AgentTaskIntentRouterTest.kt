package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskIntentRouterTest {
    private fun registry() = AgentToolRegistry.personalAssistant(
        onCreateScenes = { _, _, _, _ -> "created" },
        onSaveMemory = { "saved" },
        onReadProjectFile = { "read: $it" },
        onAnalyzeProject = { "project report" },
        onProposeProjectEdit = { path, _, _ -> "preview: $path" }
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
    fun negatedEnglishMemoryRequestEnablesNoTools() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "I don't want you to save my API key",
            registry()
        )
        assertTrue(allowed.isEmpty())
    }

    @Test
    fun negatedRomanUrduStoryRequestEnablesNoTools() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Story ke scenes mat banao",
            registry()
        )
        assertTrue(allowed.isEmpty())
    }

    @Test
    fun harmlessConstraintDoesNotBlockPositiveStoryIntent() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Create a scene without background music",
            registry()
        )
        assertEquals(setOf("story_to_scenes"), allowed)
    }

    @Test
    fun unrelatedNegatedClauseDoesNotBlockPositiveAction() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "I don't like background music, create a scene",
            registry()
        )
        assertEquals(setOf("story_to_scenes"), allowed)
    }

    @Test
    fun negationAfterCommaDoesNotCancelEarlierPositiveAction() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Create a scene, don't save my API key",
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
    fun explicitProjectFileEditEnablesOnlyPreviewTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Please fix this project file app/src/MainActivity.kt",
            registry()
        )
        assertEquals(setOf("propose_project_file_edit"), allowed)
    }


    @Test
    fun romanUrduProjectEditEnablesOnlyPreviewTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Is project file ko theek karo",
            registry()
        )
        assertEquals(setOf("propose_project_file_edit"), allowed)
    }

    @Test
    fun projectFileMentionWithoutEditIntentDoesNotEnablePreviewTool() {
        val allowed = AgentTaskIntentRouter.allowedToolIds(
            "Here is my project file app/src/MainActivity.kt",
            registry()
        )
        assertTrue("propose_project_file_edit" !in allowed)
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
