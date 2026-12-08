package com.novaai.studio

import java.util.Locale

/**
 * Conservative local intent gate for sensitive Personal AI tools.
 * It does not try to understand arbitrary language; uncertain requests get no tool access.
 * The model can propose plans only from the tool ids explicitly allowed here.
 */
internal object AgentTaskIntentRouter {
    private val memoryIntent = Regex(
        """\b(remember|save|store|keep in mind|yaad rakh(?:o|na| lena)?|yaad rakh lo|note kar lo|mehfooz kar lo)\b""",
        RegexOption.IGNORE_CASE
    )
    private val createIntent = Regex(
        """\b(create|make|build|generate|prepare|banao|bnao|tayyar karo)\b""",
        RegexOption.IGNORE_CASE
    )
    private val storyTarget = Regex(
        """\b(scene|scenes|storyboard|story studio|kahani ke scenes)\b""",
        RegexOption.IGNORE_CASE
    )
    private val readIntent = Regex(
        """\b(read|open|inspect|review|analyze|analyse|summarize|show)\b""",
        RegexOption.IGNORE_CASE
    )
    private val projectFileTarget = Regex(
        """\b(project file|file|source code|code file|workspace file|project source)\b""",
        RegexOption.IGNORE_CASE
    )
    private val projectAnalysisIntent = Regex(
        """\b(analyze|analyse|audit|review|inspect|check)\b""",
        RegexOption.IGNORE_CASE
    )
    private val projectTarget = Regex(
        """\b(project|android app|repository|repo|workspace|codebase)\b""",
        RegexOption.IGNORE_CASE
    )
    private val editIntent = Regex(
        """\b(edit|modify|update|fix|change|refactor|improve|theek karo|sahi karo|tabdeel karo|badal do|edit kar do|update kar do)\b""",
        RegexOption.IGNORE_CASE
    )
    private val editTarget = Regex(
        """\b(project file|project ki file|file|source code|code file|workspace file)\b""",
        RegexOption.IGNORE_CASE
    )

    private val negationWords = setOf("not", "never", "no", "dont", "don't", "mat", "nahi", "nahin", "na")
    private val actionWords = setOf(
        "remember", "save", "store", "create", "make", "build", "generate", "prepare",
        "banao", "bnao", "yaad", "rakhna", "rakhna", "rakhlo"
    )

    /** Fail closed when a negation is close to an action verb, including Roman Urdu. */
    private fun hasNegatedAction(request: String, targetActions: Set<String>): Boolean {
        // Evaluate each clause and action independently. A negated action must not
        // cancel a different positive action elsewhere in the same request.
        return request.lowercase(Locale.ROOT)
            .split(Regex("[.!?;,\\n]+"))
            .any { clause ->
                val words = Regex("[\\p{L}\\p{N}’']+")
                    .findAll(clause)
                    .map { it.value }
                    .toList()
                words.indices.any { index ->
                    words[index] in targetActions &&
                        (maxOf(0, index - 4)..index)
                            .any { nearby -> words[nearby] in negationWords }
                }
            }
    }

    fun allowedToolIds(request: String, registry: AgentToolRegistry): Set<String> {
        if (request.isBlank()) return emptySet()
        val normalized = request.lowercase(Locale.ROOT)
        return buildSet {
            if (memoryIntent.containsMatchIn(normalized) && !hasNegatedAction(normalized, setOf("remember", "save", "store", "yaad", "rakhna", "rakhlo")) && registry.find("save_personal_memory") != null) {
                add("save_personal_memory")
            }
            if (createIntent.containsMatchIn(normalized) &&
                !hasNegatedAction(normalized, setOf("create", "make", "build", "generate", "prepare", "banao", "bnao")) &&
                storyTarget.containsMatchIn(normalized) &&
                registry.find("story_to_scenes") != null
            ) {
                add("story_to_scenes")
            }
            if (readIntent.containsMatchIn(normalized) &&
                !hasNegatedAction(normalized, setOf("read", "open", "inspect", "review", "analyze", "analyse", "summarize", "show")) &&
                projectFileTarget.containsMatchIn(normalized) &&
                registry.find("read_project_file") != null
            ) {
                add("read_project_file")
            }
            if (projectAnalysisIntent.containsMatchIn(normalized) &&
                !hasNegatedAction(normalized, setOf("analyze", "analyse", "audit", "review", "inspect", "check")) &&
                projectTarget.containsMatchIn(normalized) &&
                registry.find("analyze_project") != null
            ) {
                add("analyze_project")
            }
            if (editIntent.containsMatchIn(normalized) &&
                !hasNegatedAction(normalized, setOf("edit", "modify", "update", "fix", "change", "refactor", "improve", "theek", "sahi", "tabdeel", "badal")) &&
                editTarget.containsMatchIn(normalized) &&
                registry.find("propose_project_file_edit") != null
            ) {
                add("propose_project_file_edit")
            }
        }
    }

    fun unsupportedMessage(): String =
        "NOVA abhi is request ke liye koi matching approved action nahi rakhta. Koi action execute nahi hua."
}
