package com.novaai.studio

/**
 * Read-only access to the already imported Code Lab workspace.
 * It never touches arbitrary device paths, executes code, or writes project files.
 */
internal object ProjectWorkspaceTools {
    const val MAX_FILE_CHARS = 24_000

    private val allowedExtensions = setOf(
        "kt", "kts", "java", "xml", "gradle", "properties", "toml",
        "json", "md", "txt", "yml", "yaml", "pro", "gitignore"
    )
    private val blockedNames = setOf(
        "local.properties", "gradle.properties", ".env", ".env.local",
        "keystore.properties"
    )
    private val blockedSegments = setOf(
        ".git", ".gradle", ".idea", "build", "secrets", "credentials"
    )

    fun listFiles(files: Map<String, String>): String {
        require(files.isNotEmpty()) { "No project workspace is loaded. Import a project ZIP in Code Lab first." }
        val safe = files.keys.filter(::isSafeProjectPath).sorted()
        require(safe.isNotEmpty()) { "The workspace has no readable source or documentation files." }
        return safe.take(100).joinToString("\n")
    }

    fun readTextFile(files: Map<String, String>, requestedPath: String): String {
        val path = normalizeAndValidatePath(requestedPath)
        require(isSafeProjectPath(path)) { "This file type or path is blocked from Personal AI reading." }
        val content = files[path] ?: throw IllegalArgumentException("File not found in the imported Code Lab workspace: " + path)
        require(content.length <= MAX_FILE_CHARS) {
            "File exceeds the " + MAX_FILE_CHARS + "-character read limit. Select a smaller file."
        }
        return "FILE: " + path + "\nREAD-ONLY CONTENT:\n" + content
    }

    private fun normalizeAndValidatePath(raw: String): String {
        val path = raw.trim().replace('\\\\', '/')
        require(path.isNotBlank() && path.length <= 180) { "A valid relative project file path is required." }
        val parts = path.split('/')
        require(!path.startsWith('/') && !path.matches(Regex("^[A-Za-z]:.*")) &&
            parts.none { it.isBlank() || it == "." || it == ".." }) {
            "Absolute paths and path traversal are not allowed."
        }
        return path
    }

    private fun isSafeProjectPath(raw: String): Boolean {
        val path = runCatching { normalizeAndValidatePath(raw) }.getOrNull() ?: return false
        val parts = path.split('/')
        if (parts.any { it.lowercase() in blockedSegments }) return false
        val name = parts.last().lowercase()
        if (name in blockedNames || blockedNames.any { name.contains(it) }) return false
        if (name.contains("secret") || name.contains("credential") || name.contains("token")) return false
        val extension = name.substringAfterLast('.', "")
        return extension in allowedExtensions
    }
}
