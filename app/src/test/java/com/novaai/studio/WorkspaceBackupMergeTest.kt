package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceBackupMergeTest {
    private data class Record(val id: Long, val value: String)

    @Test
    fun importedRecordWinsOnIdCollision() {
        val result = WorkspaceBackupMerge.mergeById(
            listOf(Record(1, "restored")),
            listOf(Record(1, "current"), Record(2, "keep")),
            Record::id
        )
        assertEquals(listOf(Record(1, "restored"), Record(2, "keep")), result)
    }

    @Test
    fun retainsCurrentRecordsMissingFromBackup() {
        val result = WorkspaceBackupMerge.mergeById(
            listOf(Record(1, "imported")),
            listOf(Record(2, "existing")),
            Record::id
        )
        assertEquals(listOf(1L, 2L), result.map { it.id })
    }

    @Test
    fun enforcesMaximumRecordCount() {
        val imported = (1L..150L).map { Record(it, "i") }
        val current = (151L..250L).map { Record(it, "c") }
        val result = WorkspaceBackupMerge.mergeById(imported, current, Record::id, limit = 200)
        assertEquals(200, result.size)
        assertEquals(200L, result.last().id)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveIds() {
        WorkspaceBackupMerge.mergeById(listOf(Record(0, "bad")), emptyList(), Record::id)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveLimit() {
        WorkspaceBackupMerge.mergeById(emptyList<Record>(), emptyList(), Record::id, limit = 0)
    }
}
