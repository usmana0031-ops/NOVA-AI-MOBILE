package com.novaai.studio

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiClient {
    fun generateStory(baseUrl: String, model: String, apiKey: String, prompt: String): String {
        val endpoint = baseUrl.trim().trimEnd('/') +
            if (baseUrl.trim().endsWith("/chat/completions")) "" else "/chat/completions"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val body = JSONObject().apply {
                put("model", model)
                put("temperature", 0.8)
                put("messages", org.json.JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content",
                        "You are NOVA AI, a professional film story writer and director. Create an original cinematic story plan in the user's language. Include a title, genre, logline, character list, and exactly 5 detailed scenes. For every scene include visual direction, camera framing/movement, action, lighting, sound/music, and natural dialogue. Keep character details consistent. Do not claim video has been generated."))
                    put(JSONObject().put("role", "user").put("content", prompt))
                })
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader().use { it.readText() }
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
}
