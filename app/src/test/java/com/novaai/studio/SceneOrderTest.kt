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
}
