package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class SceneOrderTest {
    @Test fun movesSceneEarlierAndPreservesOtherOrder() {
        assertEquals(listOf("B", "C", "A", "D"), SceneOrder.move(listOf("A", "B", "C", "D"), 0, 2))
    }
    @Test fun movesSceneLaterAndPreservesOtherOrder() {
        assertEquals(listOf("A", "D", "B", "C"), SceneOrder.move(listOf("A", "B", "C", "D"), 3, 1))
    }
    @Test fun sameIndexReturnsEquivalentIndependentList() {
        val original = listOf("A", "B")
        val moved = SceneOrder.move(original, 1, 1)
        assertEquals(original, moved)
        assertNotSame(original, moved)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidSourceIndex() {
        SceneOrder.move(listOf("A"), -1, 0)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidDestinationIndex() {
        SceneOrder.move(listOf("A"), 0, 1)
    }
    @Test fun insertsDuplicateImmediatelyAfterSource() {
        assertEquals(listOf("A", "B-copy", "B", "C"), SceneOrder.insertAfter(listOf("A", "B", "C"), 0, "B-copy"))
    }
    @Test fun duplicateAtEndIsAppended() {
        assertEquals(listOf("A", "B", "C-copy"), SceneOrder.insertAfter(listOf("A", "B"), 1, "C-copy"))
    }
    @Test(expected = IllegalArgumentException::class) fun duplicateRejectsInvalidSourceIndex() {
        SceneOrder.insertAfter(listOf("A"), 2, "copy")
    }
    @Test(expected = IllegalArgumentException::class) fun duplicateHonorsTimelineLimit() {
        SceneOrder.insertAfter(listOf("A", "B"), 0, "copy", 2)
    }
}
