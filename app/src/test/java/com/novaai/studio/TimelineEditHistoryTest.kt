package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineEditHistoryTest {
    private fun clip(id: String, start: Long = 0L) = TimelineClip(
        id = id, track = TimelineTrack.VIDEO, sourceUri = "content://video/$id",
        timelineStartMs = start, sourceStartMs = 0L, sourceEndMs = 1_000L
    )

    @Test fun undoAndRedoRestoreExactTimelineSnapshots() {
        val initial = MultiTrackTimeline().add(clip("one"))
        val moved = initial.move("one", 2_000L)
        val history = TimelineEditHistory.start(initial).record(moved)

        assertTrue(history.canUndo)
        assertEquals(moved, history.current)
        val undone = history.undo()
        assertEquals(initial, undone.current)
        assertTrue(undone.canRedo)
        assertEquals(moved, undone.redo().current)
    }

    @Test fun newEditAfterUndoClearsRedoBranch() {
        val initial = MultiTrackTimeline().add(clip("one"))
        val first = initial.move("one", 1_000L)
        val second = first.move("one", 2_000L)
        val branched = TimelineEditHistory.start(initial).record(first).record(second)
            .undo().record(initial.move("one", 500L))

        assertFalse(branched.canRedo)
        assertEquals(500L, branched.current.clips.single().timelineStartMs)
    }

    @Test fun identicalEditDoesNotCreateHistoryEntry() {
        val initial = MultiTrackTimeline().add(clip("one"))
        val history = TimelineEditHistory.start(initial).record(initial)
        assertSame(history, history.record(initial))
        assertFalse(history.canUndo)
    }

    @Test fun historyIsBoundedByConfiguredLimit() {
        val initial = MultiTrackTimeline().add(clip("one"))
        val history = (1L..5L).fold(TimelineEditHistory.start(initial, limit = 2)) { state, position ->
            state.record(state.current.move("one", position * 1_000L))
        }
        assertEquals(2, history.undoCount)
        assertEquals(5_000L, history.current.clips.single().timelineStartMs)
        assertEquals(3_000L, history.undo().undo().current.clips.single().timelineStartMs)
    }

    @Test fun undoAndRedoAtEndsAreSafeNoOps() {
        val history = TimelineEditHistory.start()
        assertSame(history, history.undo())
        assertSame(history, history.redo())
    }

    @Test fun undoThenRedoCanTraverseSeveralEdits() {
        val initial = MultiTrackTimeline().add(clip("one"))
        val history = TimelineEditHistory.start(initial)
            .record(initial.move("one", 100L))
            .record(initial.move("one", 200L))
            .record(initial.move("one", 300L))
        val restored = history.undo().undo().redo()
        assertEquals(200L, restored.current.clips.single().timelineStartMs)
        assertTrue(restored.canUndo)
        assertTrue(restored.canRedo)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroHistoryLimit() {
        TimelineEditHistory.start(limit = 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsExcessiveHistoryLimit() {
        TimelineEditHistory.start(limit = TimelineEditHistory.MAX_HISTORY_LIMIT + 1)
    }
}
