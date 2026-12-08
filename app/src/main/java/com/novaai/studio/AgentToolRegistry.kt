package com.novaai.studio

/**
 * Allowlist of actions NOVA can actually invoke.
 *
 * Model output is never treated as executable code: it can only select a registered id
 * and provide bounded string arguments for that exact handler.
 */
internal class AgentToolRegistry private constructor(
    private val tools: Map<String, RegisteredAgentTool>
) {
    data class RegisteredAgentTool(
        val policy: AgentTool,
        val description: String,
        val requiredArguments: Set<String>,
        val optionalArguments: Set<String> = emptySet(),
        val handler: (Map<String, String>) -> String
    ) {
        init {
            require(description.isNotBlank())
            require(requiredArguments.intersect(optionalArguments).isEmpty())
        }

        fun validate(arguments: Map<String, String>) {
            val unknown = arguments.keys - requiredArguments - optionalArguments
            require(unknown.isEmpty()) { "Unsupported argument(s): ${unknown.joinToString()}" }
            val missing = requiredArguments - arguments.keys
            require(missing.isEmpty()) { "Missing argument(s): ${missing.joinToString()}" }
            arguments.forEach { (key, value) ->
                require(key.isNotBlank() && value.length <= 24_000) { "Argument '$key' is invalid or too large." }
            }
            if (policy.id == "save_personal_memory") {
                val content = arguments["content"].orEmpty().trim()
                require(content.isNotBlank() && content.length <= PersonalMemoryStore.MAX_ENTRY_CHARS) {
                    "Memory content must be between 1 and ${PersonalMemoryStore.MAX_ENTRY_CHARS} characters."
                }
            }
            if (policy.id == "read_project_file" || policy.id == "propose_project_file_edit") {
                require(arguments["path"].orEmpty().isNotBlank() && arguments.getValue("path").length <= 180) {
                    "A valid project-relative file path is required."
                }
            }
            if (policy.id == "propose_project_file_edit") {
                require(arguments.getValue("content").length <= ProjectFileChangePreview.MAX_CONTENT_CHARS) {
                    "Proposed content exceeds the safe edit limit."
                }
                require(arguments.getValue("summary").isNotBlank() &&
                    arguments.getValue("summary").length <= ProjectFileChangePreview.MAX_SUMMARY_CHARS) {
                    "A short change summary is required."
                }
            }
        }
    }

    fun toolIds(): Set<String> = tools.keys

    /**
     * Deterministic, read-only description of the actions actually registered in this app.
     * This is guidance for the model only; AgentTaskPlanParser and executeAuthorized remain
     * the enforcement boundary.
     */
    fun promptCatalog(allowedToolIds: Set<String> = tools.keys): String {
        require(allowedToolIds.all { it in tools }) { "The planner catalog requested an unregistered action." }
        return tools.values
        .filter { it.policy.id in allowedToolIds }
        .sortedBy { it.policy.id }
        .joinToString("\n") { tool ->
            buildString {
                append("- ").append(tool.policy.id).append(": ").append(tool.description)
                append("\n  Required arguments: ")
                    .append(tool.requiredArguments.sorted().joinToString().ifBlank { "none" })
                append("\n  Optional arguments: ")
                    .append(tool.optionalArguments.sorted().joinToString().ifBlank { "none" })
                append("\n  Required permissions: ")
                    .append(tool.policy.requiredPermissions.map { it.name }.sorted().joinToString().ifBlank { "none" })
                append("\n  Separate owner approval: ").append(tool.policy.requiresFreshOwnerApproval)
            }
        }.ifBlank { "No actions are currently registered." }
    }

    fun find(toolId: String): RegisteredAgentTool? = tools[toolId]

    /** Executes only a step already marked RUNNING by AgentTaskEngine. */
    fun executeAuthorized(plan: AgentTaskPlan, stepId: String): String {
        require(plan.status == AgentPlanStatus.RUNNING) { "Task plan has not authorized execution." }
        val step = plan.steps.firstOrNull { it.id == stepId }
            ?: throw IllegalArgumentException("Unknown task step.")
        require(step.status == AgentStepStatus.RUNNING) { "Task step has not been authorized." }
        require(plan.grantedPermissions.containsAll(step.tool.requiredPermissions)) {
            "Required permission is missing or was revoked."
        }
        if (step.tool.requiresFreshOwnerApproval) {
            require(stepId in plan.individuallyApprovedSteps) { "This action has not received separate owner approval." }
        }
        val registered = tools[step.tool.id]
            ?: throw IllegalArgumentException("Tool is not registered: ${step.tool.id}")
        require(registered.policy == step.tool) { "Task tool policy does not match the registered tool." }
        registered.validate(step.arguments)
        return registered.handler(step.arguments).also {
            require(it.isNotBlank()) { "Registered tool returned an empty result." }
        }
    }

    companion object {
        fun create(vararg registeredTools: RegisteredAgentTool): AgentToolRegistry {
            val duplicate = registeredTools.groupBy { it.policy.id }.filterValues { it.size > 1 }.keys
            require(duplicate.isEmpty()) { "Duplicate tool id(s): ${duplicate.joinToString()}" }
            return AgentToolRegistry(registeredTools.associateBy { it.policy.id })
        }

        /**
         * The only currently wired agent action: create editable Story Studio scenes.
         * The host app supplies the real scene-edit callback.
         */
        fun storyStudio(onCreateScenes: (story: String, sceneCount: Int, heroName: String, heroDescription: String) -> String) =
            create(RegisteredAgentTool(
                policy = AgentTool(
                    id = "story_to_scenes",
                    requiredPermissions = setOf(AgentPermission.PROJECT_EDIT),
                    requiresFreshOwnerApproval = true,
                    reversible = true
                ),
                description = "Convert an approved story brief into editable local Story Studio scenes.",
                requiredArguments = setOf("story", "scene_count"),
                optionalArguments = setOf("hero_name", "hero_description"),
                handler = { args ->
                    val count = args.getValue("scene_count").toIntOrNull()
                        ?: throw IllegalArgumentException("scene_count must be a whole number.")
                    require(count in 1..60) { "scene_count must be between 1 and 60." }
                    val story = args.getValue("story").trim()
                    require(story.isNotBlank()) { "Story cannot be blank." }
                    onCreateScenes(
                        story,
                        count,
                        args["hero_name"].orEmpty().take(80),
                        args["hero_description"].orEmpty().take(1_000)
                    )
                }
            ))

        /** Owner-approved local tools available to NOVA Personal AI. */
        fun personalAssistant(
            onCreateScenes: (story: String, sceneCount: Int, heroName: String, heroDescription: String) -> String,
            onSaveMemory: (content: String) -> String,
            onReadProjectFile: (path: String) -> String = { _ ->
                throw IllegalStateException("Project reading is not connected to this workspace.")
            },
            onAnalyzeProject: () -> String = {
                throw IllegalStateException("Project analysis is not connected to this workspace.")
            },
            onProposeProjectEdit: (path: String, content: String, summary: String) -> String = { _, _, _ ->
                throw IllegalStateException("Project edit preview is not connected to this workspace.")
            }
        ): AgentToolRegistry = create(
            RegisteredAgentTool(
                policy = AgentTool(
                    id = "story_to_scenes",
                    requiredPermissions = setOf(AgentPermission.PROJECT_EDIT),
                    requiresFreshOwnerApproval = true,
                    reversible = true
                ),
                description = "Create editable local Story Studio scenes from a story brief.",
                requiredArguments = setOf("story", "scene_count"),
                optionalArguments = setOf("hero_name", "hero_description"),
                handler = { args ->
                    val count = args.getValue("scene_count").toIntOrNull()
                        ?: throw IllegalArgumentException("scene_count must be a whole number.")
                    require(count in 1..60) { "scene_count must be between 1 and 60." }
                    val story = args.getValue("story").trim()
                    require(story.isNotBlank()) { "Story cannot be blank." }
                    onCreateScenes(story, count, args["hero_name"].orEmpty().take(80), args["hero_description"].orEmpty().take(1_000))
                }
            ),
            RegisteredAgentTool(
                policy = AgentTool(
                    id = "save_personal_memory",
                    requiredPermissions = setOf(AgentPermission.PROJECT_EDIT),
                    requiresFreshOwnerApproval = true,
                    reversible = true
                ),
                description = "Save a short user-requested preference or fact to NOVA's on-device personal memory.",
                requiredArguments = setOf("content"),
                handler = { args ->
                    val content = args.getValue("content").trim()
                    require(content.isNotBlank() && content.length <= PersonalMemoryStore.MAX_ENTRY_CHARS) {
                        "Memory content must be between 1 and ${PersonalMemoryStore.MAX_ENTRY_CHARS} characters."
                    }
                    onSaveMemory(content)
                }
            ),
            RegisteredAgentTool(
                policy = AgentTool(
                    id = "read_project_file",
                    requiredPermissions = setOf(AgentPermission.LOCAL_READ),
                    requiresFreshOwnerApproval = true,
                    reversible = true
                ),
                description = "Read one bounded, non-sensitive text file from the already imported NOVA Code Lab workspace. Read-only; never accesses arbitrary device paths.",
                requiredArguments = setOf("path"),
                handler = { args -> onReadProjectFile(args.getValue("path")) }
            ),
            RegisteredAgentTool(
                policy = AgentTool(
                    id = "analyze_project",
                    requiredPermissions = setOf(AgentPermission.LOCAL_READ),
                    requiresFreshOwnerApproval = true,
                    reversible = true
                ),
                description = "Run NOVA's read-only Android project structure and source diagnostics on the imported Code Lab workspace.",
                requiredArguments = emptySet(),
                handler = { onAnalyzeProject() }
            ),
            RegisteredAgentTool(
                policy = AgentTool(
                    id = "propose_project_file_edit",
                    requiredPermissions = setOf(AgentPermission.LOCAL_READ),
                    requiresFreshOwnerApproval = true,
                    reversible = true
                ),
                description = "Prepare a preview-only replacement for one existing safe file in the imported Code Lab workspace. This stages a preview and NEVER applies or saves the edit.",
                requiredArguments = setOf("path", "content", "summary"),
                handler = { args ->
                    onProposeProjectEdit(args.getValue("path"), args.getValue("content"), args.getValue("summary"))
                }
            )
        )
    }
}
