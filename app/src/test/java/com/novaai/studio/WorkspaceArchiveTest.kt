package com.novaai.studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceArchiveTest {
    @Test fun acceptsOnlyNumberedMediaEntries() {
        assertTrue(WorkspaceArchive.isSafeMediaEntry("media/media-1.bin"))
        assertTrue(WorkspaceArchive.isSafeMediaEntry("media/media-150.bin"))
    }
    @Test fun rejectsTraversalAndUnexpectedPaths() {
        assertFalse(WorkspaceArchive.isSafeMediaEntry("../media/media-1.bin"))
        assertFalse(WorkspaceArchive.isSafeMediaEntry("media/../media-1.bin"))
        assertFalse(WorkspaceArchive.isSafeMediaEntry("manifest.json"))
        assertFalse(WorkspaceArchive.isSafeMediaEntry("media/sub/media-1.bin"))
        assertFalse(WorkspaceArchive.isSafeMediaEntry("media/media-9999.bin"))
    }
}
