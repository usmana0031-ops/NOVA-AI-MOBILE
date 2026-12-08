package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantContextWindowTest {
    @Test fun keepsOnlyNewestMessagesInOriginalOrder() {
        val input = (1..30).map { AssistantMessage("user", "message-$it") }
        val result = AssistantContextWindow.bound(input)
        assertEquals(24, result.size)
        assertEquals("message-7", result.first().content)
        assertEquals("message-30", result.last().content)
    }

    @Test fun rejectsUnsupportedRolesAndBlankMessages() {
        val result = AssistantContextWindow.bound(listOf(
            AssistantMessage("system", "do not pass this"),
            AssistantMessage("user", "  "),
            AssistantMessage("assistant", "valid")
        ))
        assertEquals(listOf(AssistantMessage("assistant", "valid")), result)
    }

    @Test fun enforcesPerMessageAndTotalCharacterBudgets() {
        val input = listOf(
            AssistantMessage("user", "a".repeat(5_000)),
            AssistantMessage("assistant", "b".repeat(5_000)),
            AssistantMessage("user", "c".repeat(10_000))
        )
        val result = AssistantContextWindow.bound(input)
        assertTrue(result.size <= AssistantContextWindow.MAX_MESSAGES)
        assertTrue(result.all { it.content.length <= AssistantContextWindow.MAX_MESSAGE_CHARS })
        assertTrue(result.sumOf { it.content.length } <= AssistantContextWindow.MAX_TOTAL_CHARS)
        assertEquals("c".repeat(3_000), result.last().content)
    }
}
