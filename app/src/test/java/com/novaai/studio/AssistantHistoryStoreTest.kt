package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantHistoryStoreTest {
    @Test fun roundTripsOnlyBoundedConversationMessages() {
        val input = (1..30).map { AssistantMessage(if (it % 2 == 0) "assistant" else "user", "message-$it") }
        val restored = AssistantHistoryStore.decode(AssistantHistoryStore.encode(input))
        assertEquals(24, restored.size)
        assertEquals("message-7", restored.first().content)
        assertEquals("message-30", restored.last().content)
    }

    @Test fun decodeRejectsUnsupportedRolesAndBlankContent() {
        val raw = """[{"role":"system","content":"hidden"},{"role":"user","content":" "},{"role":"assistant","content":"valid"}]"""
        assertEquals(listOf(AssistantMessage("assistant", "valid")), AssistantHistoryStore.decode(raw))
    }

    @Test fun decodeFailsClosedForCorruptOrOversizedStorage() {
        assertTrue(AssistantHistoryStore.decode("{broken").isEmpty())
        assertTrue(AssistantHistoryStore.decode("x".repeat(AssistantHistoryStore.MAX_STORED_JSON_CHARS + 1)).isEmpty())
    }

    @Test fun encodeEnforcesPerMessageAndTotalBudgets() {
        val encoded = AssistantHistoryStore.encode(listOf(
            AssistantMessage("user", "a".repeat(8_000)),
            AssistantMessage("assistant", "b".repeat(8_000)),
            AssistantMessage("user", "c".repeat(8_000))
        ))
        val decoded = AssistantHistoryStore.decode(encoded)
        assertTrue(decoded.all { it.content.length <= AssistantContextWindow.MAX_MESSAGE_CHARS })
        assertTrue(decoded.sumOf { it.content.length } <= AssistantContextWindow.MAX_TOTAL_CHARS)
    }
}
