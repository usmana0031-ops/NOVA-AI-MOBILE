package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectFileChangePreviewTest {
    @Test
    fun prepareDoesNotMutateWorkspaceAndApplyChangesOnlyTargetFile() {
        val original = mapOf(
            "app/src/MainActivity.kt" to "fun main() = Unit",
            "README.md" to "project notes"
        )
        val preview = ProjectFileChangePreview.prepare(
            original,
            "app/src/MainActivity.kt",
            "fun main() = println(\"NOVA\")",
            "Add a visible startup message"
        )
        assertEquals("fun main() = Unit", original.getValue("app/src/MainActivity.kt"))
        val updated = ProjectFileChangePreview.apply(original, preview)
        assertEquals("fun main() = println(\"NOVA\")", updated.getValue("app/src/MainActivity.kt"))
        assertEquals("project notes", updated.getValue("README.md"))
        assertEquals("fun main() = Unit", original.getValue("app/src/MainActivity.kt"))
    }

    @Test
    fun applyRejectsStalePreviewWhenOriginalFileChanged() {
        val preview = ProjectFileChangePreview.prepare(
            mapOf("app/src/MainActivity.kt" to "old"),
            "app/src/MainActivity.kt",
            "new",
            "Replace content"
        )
        val changedWorkspace = mapOf("app/src/MainActivity.kt" to "edited elsewhere")
        assertTrue(runCatching { ProjectFileChangePreview.apply(changedWorkspace, preview) }.isFailure)
    }

    @Test
    fun blocksPathTraversalAbsolutePathsAndCredentialFiles() {
        val files = mapOf(
            "app/src/MainActivity.kt" to "original",
            "local.properties" to "sdk.dir=/private",
            "app/src/token-config.kt" to "private"
        )
        val invalid = listOf(
            "../MainActivity.kt",
            "/etc/passwd",
            "C:/Windows/win.ini",
            "local.properties",
            "app/src/token-config.kt",
            "app/build/generated.kt"
        )
        invalid.forEach { path ->
            assertTrue("Expected blocked path: $path", runCatching {
                ProjectFileChangePreview.prepare(files, path, "replacement", "test")
            }.isFailure)
        }
    }

    @Test
    fun rejectsNewFilesAndOversizedProposals() {
        val files = mapOf("app/src/MainActivity.kt" to "original")
        assertTrue(runCatching {
            ProjectFileChangePreview.prepare(files, "app/src/NewFile.kt", "new", "Create file")
        }.isFailure)
        assertTrue(runCatching {
            ProjectFileChangePreview.prepare(
                files,
                "app/src/MainActivity.kt",
                "x".repeat(ProjectFileChangePreview.MAX_CONTENT_CHARS + 1),
                "Too large"
            )
        }.isFailure)
    }

    @Test
    fun previewContainsTargetSummaryAndProposedContent() {
        val preview = ProjectFileChangePreview.prepare(
            mapOf("app/src/MainActivity.kt" to "old"),
            "app/src/MainActivity.kt",
            "new content",
            "Update main screen"
        )
        val text = ProjectFileChangePreview.previewText(preview)
        assertTrue(text.contains("app/src/MainActivity.kt"))
        assertTrue(text.contains("Update main screen"))
        assertTrue(text.contains("CURRENT CONTENT:"))
        assertTrue(text.contains("old"))
        assertTrue(text.contains("PROPOSED CONTENT:"))
        assertTrue(text.contains("new content"))
    }
}
