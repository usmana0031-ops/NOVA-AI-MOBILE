package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWorkspaceToolsTest {
    @Test
    fun readsOnlyRequestedSafeWorkspaceTextFile() {
        val result = ProjectWorkspaceTools.readTextFile(
            mapOf("app/src/MainActivity.kt" to "package sample"),
            "app/src/MainActivity.kt"
        )
        assertTrue(result.contains("FILE: app/src/MainActivity.kt"))
        assertTrue(result.contains("package sample"))
    }

    @Test
    fun rejectsPathTraversalAndAbsolutePaths() {
        val files = mapOf("app/src/MainActivity.kt" to "safe")
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "../secrets.txt") }.isFailure)
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "/etc/passwd") }.isFailure)
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "C:/Windows/win.ini") }.isFailure)
    }

    @Test
    fun blocksCredentialAndBuildFiles() {
        val files = mapOf(
            "local.properties" to "sdk.dir=/secret",
            "gradle.properties" to "password=secret",
            "app/build/output.txt" to "generated",
            "app/src/MainActivity.kt" to "safe"
        )
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "local.properties") }.isFailure)
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "gradle.properties") }.isFailure)
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "app/build/output.txt") }.isFailure)
        assertEquals("app/src/MainActivity.kt", ProjectWorkspaceTools.listFiles(files))
    }

    @Test
    fun rejectsOversizedFilesAndUnknownPaths() {
        val files = mapOf(
            "app/src/Large.kt" to "x".repeat(ProjectWorkspaceTools.MAX_FILE_CHARS + 1),
            "app/src/Small.kt" to "ok"
        )
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "app/src/Large.kt") }.isFailure)
        assertTrue(runCatching { ProjectWorkspaceTools.readTextFile(files, "missing.kt") }.isFailure)
    }

    @Test
    fun listsOnlySafeTextFilesInStableOrder() {
        val files = mapOf(
            "z/Last.kt" to "z",
            "a/First.kt" to "a",
            ".env" to "secret",
            "keystore.jks" to "secret"
        )
        assertEquals("a/First.kt\\nz/Last.kt", ProjectWorkspaceTools.listFiles(files))
    }
}
