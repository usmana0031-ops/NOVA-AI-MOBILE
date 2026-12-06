package com.novaai.studio

import org.junit.Assert.*
import org.junit.Test

class EditHistoryTest {
    @Test fun undoAndRedoRestoreSnapshots() {
        val history = EditHistory<Int>().record(1).record(2)
        val undo = history.undo(3)!!
        assertEquals(2, undo.first)
        val redo = undo.second.redo(2)!!
        assertEquals(3, redo.first)
    }

    @Test fun newEditClearsRedoBranch() {
        val history = EditHistory<Int>().record(1)
        val afterUndo = history.undo(2)!!.second
        val branched = afterUndo.record(9)
        assertTrue(branched.redo.isEmpty())
    }

    @Test fun historyIsBounded() {
        val history = (1..60).fold(EditHistory<Int>()) { state, value -> state.record(value) }
        assertEquals(50, history.undo.size)
        assertEquals(11, history.undo.first())
    }

    @Test fun emptyHistoryCannotUndoOrRedo() {
        val history = EditHistory<Int>()
        assertNull(history.undo(1))
        assertNull(history.redo(1))
    }
}
