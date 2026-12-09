package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskPlanParserTest {
    private fun registry() = AgentToolRegistry.personalAssistant(
        onCreateScenes = { _, _, _, _ -> "created" },
        onSaveMemory = { "saved" }
    )

    @Test
    fun emptyProposalReturnsUnsupportedInsteadOfParserFailure() {
        val result = AgentTaskPlanParser.parseProposal(
            """{"version":1,"steps":[]}""",
            "Open an unrelated external app",
            "unsupported-plan",
            registry()
        )

        assertTrue(result is AgentTaskProposalResult.Unsupported)
        assertTrue((result as AgentTaskProposalResult.Unsupported).reason.contains("No action was executed"))
    }

    @Test
    fun registeredToolProposalReturnsReviewablePlan() {
        val result = AgentTaskPlanParser.parseProposal(
            """{"version":1,"steps":[{"id":"create-scenes","title":"Create scenes","tool_id":"story_to_scenes","arguments":{"story":"A short original story","scene_count":"8"}}]}""",
            "Create story scenes",
            "supported-plan",
            registry()
        )

        assertTrue(result is AgentTaskProposalResult.Ready)
        assertEquals("story_to_scenes", (result as AgentTaskProposalResult.Ready).plan.steps.single().tool.id)
    }

    @Test
    fun unknownToolStillFailsClosed() {
        val result = runCatching {
            AgentTaskPlanParser.parseProposal(
                """{"version":1,"steps":[{"id":"bad","title":"Run command","tool_id":"shell_exec","arguments":{}}]}""",
                "Run a shell command",
                "unknown-tool-plan",
                registry()
            )
        }

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("unavailable action"))
    }

    @Test
    fun plannerCatalogContainsOnlyRegisteredToolsAndTheirArgumentContracts() {
        val registry = registry()
        val catalog = registry.promptCatalog()

        assertTrue(catalog.contains("story_to_scenes"))
        assertTrue(catalog.contains("save_personal_memory"))
        assertTrue(catalog.contains("Required arguments: content"))
        assertTrue(!catalog.contains("shell_exec"))
        assertEquals(
            setOf("story_to_scenes", "save_personal_memory", "read_project_file", "analyze_project", "propose_project_file_edit"),
            registry.toolIds()
        )
    }

    @Test
    fun rejectsActionThatDoesNotMatchLocallyDetectedIntent() {
        val registry = registry()
        val result = runCatching {
            AgentTaskPlanParser.parseProposal(
                """{"version":1,"steps":[{"id":"create-scenes","title":"Create scenes","tool_id":"story_to_scenes","arguments":{"story":"A short story","scene_count":"4"}}]}""",
                "Remember my preference for offline-first apps",
                "mismatched-intent",
                registry,
                setOf("save_personal_memory")
            )
        }

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("does not match"))
    }
}
