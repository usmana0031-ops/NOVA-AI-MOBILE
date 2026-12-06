package com.novaai.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AiEndpointTest {
    @Test fun appendsChatEndpointToProviderBase() {
        assertEquals("https://example.com/v1/chat/completions", AiEndpoint.chatCompletions("https://example.com/v1").toString())
    }
    @Test fun preservesAlreadyCompleteChatEndpoint() {
        assertEquals("https://example.com/v1/chat/completions", AiEndpoint.chatCompletions("https://example.com/v1/chat/completions").toString())
    }
    @Test fun derivesImageGenerationEndpointFromVersionedBase() {
        assertEquals("https://example.com/v1/images/generations", AiEndpoint.imageGenerations("https://example.com/v1").toString())
    }
    @Test fun preservesImageEndpointFromVersionedBase() {
        assertEquals("https://example.com/v1/images/generations", AiEndpoint.imageGenerations("https://example.com/v1/images/generations").toString())
    }

    @Test fun derivesImageEditsEndpointFromVersionedBase() {
        assertEquals("https://example.com/v1/images/edits", AiEndpoint.imageEdits("https://example.com/v1").toString())
    }
    @Test fun switchesBetweenImageGenerationAndEditEndpoints() {
        assertEquals("https://example.com/v1/images/edits", AiEndpoint.imageEdits("https://example.com/v1/images/generations").toString())
        assertEquals("https://example.com/v1/images/generations", AiEndpoint.imageGenerations("https://example.com/v1/images/edits").toString())
    }
    @Test fun derivesModelsEndpointFromVersionedBase() {
        assertEquals("https://example.com/v1/models", AiEndpoint.models("https://example.com/v1").toString())
    }
    @Test fun switchesBetweenKnownEndpointPaths() {
        assertEquals("https://example.com/v1/models", AiEndpoint.models("https://example.com/v1/chat/completions").toString())
        assertEquals("https://example.com/v1/chat/completions", AiEndpoint.chatCompletions("https://example.com/v1/models").toString())
    }
    @Test fun rejectsMalformedUrlContainingSpaces() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/my provider") }
    }
    @Test fun rejectsPlainHttp() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("http://example.com/v1") }
    }
    @Test fun rejectsEmbeddedCredentials() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://user:pass@example.com/v1") }
    }
    @Test fun rejectsQueryAndFragment() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1?token=x") }
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1#section") }
    }
    @Test fun rejectsPathTraversal() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1/../private") }
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1/%2e%2e/private") }
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1/%2e%2e%2fprivate") }
    }
    @Test fun rejectsBackslashAndControlCharactersInPath() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1\\\\private") }
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https://example.com/v1/%0a/private") }
    }
    @Test fun rejectsMissingHostAndBlankInput() {
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("") }
        assertThrows(IllegalArgumentException::class.java) { AiEndpoint.chatCompletions("https:///v1") }
    }
}
