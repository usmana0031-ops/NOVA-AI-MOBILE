package com.novaai.studio

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiClient {
    fun generateStory(baseUrl: String, model: String, apiKey: String, prompt: String, sceneCount: Int = 20): String {
        val endpoint = AiEndpoint.chatCompletions(baseUrl).toString()
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val body = JSONObject().apply {
                put("model", model)
                put("temperature", 0.8)
                put("messages", org.json.JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content",
                        "You are NOVA AI, a professional film story writer and director. Create an original cinematic story plan in the user's language. Include a title, genre, logline, character list, and exactly $sceneCount detailed scenes. For every scene include continuity notes, visual direction, shot size and camera movement, character action, location, lighting, sound/music direction, and natural dialogue with speaker names. Every scene must advance the plot with distinct events and never repeat or cycle story beats. Keep character details consistent. Do not claim video has been generated."))
                    put(JSONObject().put("role", "user").put("content", prompt))
                })
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?: throw IllegalStateException("AI provider returned an empty response ($status).")
            val response = stream.bufferedReader().use { readBoundedText(it, if (status in 200..299) 8 * 1024 * 1024 else 64 * 1024) }
            if (status !in 200..299) {
                val detail = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException("AI server error ($status): ${detail?.takeIf { it.isNotBlank() } ?: response.take(300)}")
            }
            val content = JSONObject(response).optJSONArray("choices")
                ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                ?.takeIf { it.isNotBlank() }
            return content ?: throw IllegalStateException("AI response did not contain story text.")
        } finally {
            connection.disconnect()
        }
    }
    fun assistantReply(baseUrl: String, model: String, apiKey: String, prompt: String, history: List<AssistantMessage> = emptyList()): String {
        require(prompt.isNotBlank()) { "Enter a task for NOVA first." }
        val endpoint = AiEndpoint.chatCompletions(baseUrl).toString()
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val body = JSONObject().apply {
                put("model", model)
                put("temperature", 0.35)
                put("messages", org.json.JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content",
                        "You are NOVA, the user's personal AI software and productivity assistant. Respond in the user's language. For software requests, provide a complete, coherent implementation with file paths, all required source files, dependencies, build steps, tests and known limitations. When multiple files are needed, output every file exactly as <<<FILE: relative/path>>> followed by its complete contents and then <<<END_FILE>>>; repeat for each file, use safe relative paths, and put setup/build instructions in README.md using the same markers. For debugging, identify the likely cause and give a precise patch. Never claim you executed, tested, installed, or deployed code unless a tool actually did so. Ask for explicit approval before any paid service, external account action, installation, deletion, or irreversible operation. This mobile assistant can currently generate and export text/code, but cannot execute arbitrary code or control other apps."))
                    history.takeLast(24).forEach { message ->
                        if (message.role == "user" || message.role == "assistant") {
                            put(JSONObject().put("role", message.role).put("content", message.content))
                        }
                    }
                    put(JSONObject().put("role", "user").put("content", prompt))
                })
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?: throw IllegalStateException("AI provider returned an empty response ($status).")
            val response = stream.bufferedReader().use { readBoundedText(it, if (status in 200..299) 4 * 1024 * 1024 else 64 * 1024) }
            if (status !in 200..299) throw IllegalStateException("AI server error ($status): $response")
            return JSONObject(response).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                ?.optString("content")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Assistant response was empty.")
        } finally { connection.disconnect() }
    }

    fun discoverModel(baseUrl: String, apiKey: String, autoSelect: Boolean): String {
        val endpoint = AiEndpoint.models(baseUrl).toString()
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val status = connection.responseCode
            val stream = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?: throw IllegalStateException("AI provider returned an empty response ($status).")
            val response = stream.bufferedReader().use { readBoundedText(it, if (status in 200..299) 1024 * 1024 else 64 * 1024) }
            if (status !in 200..299) throw IllegalStateException("Model discovery failed ($status): ${response.take(220)}")
            val data = JSONObject(response).optJSONArray("data")
                ?: throw IllegalStateException("Provider did not return a compatible model list.")
            val ids = (0 until data.length()).mapNotNull { data.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }
            if (ids.isEmpty()) throw IllegalStateException("No models were returned by this provider.")
            if (!autoSelect) return ids.first()
            val preferred = listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-4o", "gpt-4.1", "gpt-4")
            return preferred.firstNotNullOfOrNull { choice -> ids.firstOrNull { it.equals(choice, ignoreCase = true) || it.endsWith("/$choice", ignoreCase = true) } } ?: ids.first()
        } finally {
            connection.disconnect()
        }
    }

}
