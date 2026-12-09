package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ModelSelectionPolicyTest {
    @Test fun autoSelectPrefersKnownChatModelOverFirstEmbeddingModel() {
        assertEquals(
            "gpt-4o-mini",
            ModelSelectionPolicy.select(listOf("text-embedding-3-small", "gpt-4o-mini", "whisper-1"), true)
        )
    }

    @Test fun autoSelectSupportsNamespacedModelIds() {
        assertEquals(
            "provider/gpt-4.1-mini",
            ModelSelectionPolicy.select(listOf("provider/text-embedding-3", "provider/gpt-4.1-mini"), true)
        )
    }

    @Test fun autoSelectFallsBackToUnknownProviderChatModel() {
        assertEquals(
            "custom-chat-v2",
            ModelSelectionPolicy.select(listOf("custom-chat-v2", "custom-embedding-v1"), true)
        )
    }

    @Test fun manualSelectionPreservesProviderOrder() {
        assertEquals(
            "text-embedding-3-small",
            ModelSelectionPolicy.select(listOf("text-embedding-3-small", "gpt-4o-mini"), false)
        )
    }

    @Test fun rejectsEmptyModelList() {
        assertThrows(IllegalArgumentException::class.java) {
            ModelSelectionPolicy.select(emptyList(), true)
        }
    }

    @Test fun rejectsListsContainingOnlyClearlyNonChatModels() {
        assertThrows(IllegalArgumentException::class.java) {
            ModelSelectionPolicy.select(listOf("text-embedding-3-small", "whisper-1", "tts-1"), true)
        }
    }
}
