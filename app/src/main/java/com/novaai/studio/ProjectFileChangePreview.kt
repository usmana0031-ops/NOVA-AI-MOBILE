package com.novaai.studio

import java.security.MessageDigest

/**
 * A proposed edit is inert data until the owner explicitly applies it.
 * Applying is limited to an existing safe file in the imported Code Lab map.
 */
internal data class ProjectFileChangePreview(
    val path: String,
    val originalSha256: String,
    val originalContent: String,
    val proposedContent: String,
    val summary: String
) {
    companion object {
        const val MAX_CONTENT_CHARS = 24_000
        const val MAX_SUMMARY_CHARS = 500

        private val allowedExtensions = setOf(
            "kt", "kts", "java", "xml", "gradle", "properties", "toml",
            "json", "md", "txt", "yml", "yaml", "pro"
        )
        private val blockedSegments = setOf(
            ".git", ".gradle", ".idea", "build", "secrets", "credentials"
        )

        fun prepare(
            files: Map<String, String>,
            path: String,
            proposedContent: String,
            summary: String
        ): ProjectFileChangePreview {
            val safePath = validatePath(path)
            require(safePath in files) { "Only an existing imported workspace file can be edited." }
            require(proposedContent.length <= MAX_CONTENT_CHARS) {
                "Proposed content exceeds the $MAX_CONTENT_CHARS-character limit."
            }
            require(summary.isNotBlank() && summary.length <= MAX_SUMMARY_CHARS) {
                "A short change summary is required."
            }
            val original = files.getValue(safePath)
            require(original.length <= MAX_CONTENT_CHARS) {
                "Original file exceeds the safe edit limit."
            }
            return ProjectFileChangePreview(
                path = safePath,
                originalSha256 = sha256(original),
                originalContent = original,
                proposedContent = proposedContent,
                summary = summary.trim()
            )
        }

        fun apply(
            files: Map<String, String>,
            preview: ProjectFileChangePreview
        ): Map<String, String> {
            val safePath = validatePath(preview.path)
            require(safePath in files) { "The target file is no longer in the imported workspace." }
            val current = files.getValue(safePath)
            require(sha256(current) == preview.originalSha256) {
                "The original file changed after preview. Create a new preview before applying."
            }
            require(preview.proposedContent.length <= MAX_CONTENT_CHARS) {
                "Proposed content exceeds the safe edit limit."
            }
            return files.toMutableMap().apply { put(safePath, preview.proposedContent) }
        }

        fun previewText(preview: ProjectFileChangePreview): String =
            "FILE: ${preview.path}\nCHANGE: ${preview.summary}\n\nCURRENT CONTENT:\n${preview.originalContent}\n\nPROPOSED CONTENT:\n${preview.proposedContent}"

        private fun validatePath(raw: String): String {
            val path = raw.trim().replace('\\\\', '/')
            require(path.isNotBlank() && path.length <= 180) { "A valid relative project path is required." }
            val parts = path.split('/')
            require(!path.startsWith('/') && !path.matches(Regex("^[A-Za-z]:.*")) &&
                parts.none { it.isBlank() || it == "." || it == ".." }) {
                "Absolute paths and path traversal are not allowed."
            }
            val name = parts.last().lowercase()
            require(parts.none { it.lowercase() in blockedSegments }) { "Build and private folders cannot be edited." }
            require(name !in setOf("local.properties", "gradle.properties", ".env", ".env.local", "keystore.properties")) {
                "Credential and local configuration files cannot be edited."
            }
            require(!name.contains("secret") && !name.contains("credential") && !name.contains("token")) {
                "Sensitive files cannot be edited."
            }
            require(name.substringAfterLast('.', "") in allowedExtensions) {
                "This file type is not supported for AI-assisted edits."
            }
            return path
        }

        private fun sha256(value: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
