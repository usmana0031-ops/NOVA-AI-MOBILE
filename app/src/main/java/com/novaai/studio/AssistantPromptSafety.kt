package com.novaai.studio

import org.json.JSONObject

/**
 * Encodes saved personal context as data so text stored as a preference cannot
 * masquerade as additional system instructions in the assistant prompt.
 */
internal object AssistantPromptSafety {
    fun quotePersonalContext(context: String): String =
        JSONObject.quote(context.take(PersonalMemoryStore.MAX_CONTEXT_CHARS))
}
