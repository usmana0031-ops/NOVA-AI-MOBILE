package com.novaai.studio

import java.net.URI
import java.net.URL

/** Validates provider endpoints before credentials are attached to requests. */
internal object AiEndpoint {
    fun chatCompletions(baseUrl: String): URL = endpoint(baseUrl, "chat/completions")
    fun models(baseUrl: String): URL = endpoint(baseUrl, "models")
    fun imageGenerations(baseUrl: String): URL = endpoint(baseUrl, "images/generations")
    fun imageEdits(baseUrl: String): URL = endpoint(baseUrl, "images/edits")

    private fun endpoint(raw: String, suffix: String): URL {
        require(raw.isNotBlank()) { "Enter your AI provider HTTPS base URL." }
        val trimmed = raw.trim()
        require(trimmed.length <= 2048) { "Provider URL is too long." }
        val uri = try { URI(trimmed) } catch (_: Exception) {
            throw IllegalArgumentException("Provider URL is invalid.")
        }
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "For security, AI provider connections must use HTTPS."
        }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Provider URL must contain a valid host and must not include credentials, query parameters or fragments."
        }
        require(uri.port == -1 || uri.port in 1..65535) { "Provider URL port is invalid." }

        // Inspect the decoded path as well as the raw URI so encoded traversal
        // segments (for example %2e%2e or encoded slashes) cannot bypass checks.
        val path = (uri.path ?: "").trimEnd('/')
        require(!path.contains('\\') && path.none { it.code < 0x20 }) {
            "Provider URL path contains unsupported characters."
        }
        require(path.split('/').none { it == "." || it == ".." }) {
            "Provider URL path traversal is not allowed."
        }

        val endpointPath = when {
            path.endsWith("/chat/completions") && suffix == "chat/completions" -> path
            path.endsWith("/models") && suffix == "models" -> path
            path.endsWith("/$suffix") && (suffix == "images/generations" || suffix == "images/edits") -> path
            (path.endsWith("/images/generations") || path.endsWith("/images/edits")) &&
                (suffix == "images/generations" || suffix == "images/edits") ->
                path.substringBefore("/images/") + "/$suffix"
            path.endsWith("/chat/completions") -> path.removeSuffix("chat/completions") + "models"
            path.endsWith("/models") -> path.removeSuffix("models") + "chat/completions"
            else -> "$path/$suffix"
        }.replace(Regex("/{2,}"), "/")
        val authority = uri.host + if (uri.port == -1) "" else ":" + uri.port
        return try { URI("https", authority, endpointPath.ifBlank { "/$suffix" }, null, null).toURL() }
        catch (_: Exception) { throw IllegalArgumentException("Could not construct a safe provider endpoint.") }
    }
}
