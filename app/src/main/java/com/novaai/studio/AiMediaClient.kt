package com.novaai.studio

import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** OpenAI-compatible image transport. Caller must obtain explicit user consent before paid requests. */
internal object AiMediaClient {
    fun generateImage(baseUrl: String, model: String, apiKey: String, prompt: String, size: String = "1024x1024"): ByteArray {
        validateCommon(model, apiKey, prompt, size)
        val body = JSONObject().put("model", model).put("prompt", prompt).put("size", size).put("n", 1).toString().toByteArray(Charsets.UTF_8)
        return execute(AiEndpoint.imageGenerations(baseUrl), apiKey, "application/json", body)
    }

    /** Sends a user-approved local image to a provider's OpenAI-compatible /images/edits endpoint. */
    fun generateImageWithReference(
        baseUrl: String, model: String, apiKey: String, prompt: String,
        imageBytes: ByteArray, mimeType: String, fileName: String, size: String = "1024x1024"
    ): ByteArray {
        validateCommon(model, apiKey, prompt, size)
        val boundary = "NOVA_AI_${System.nanoTime().toString(16)}"
        val body = ImageEditMultipart.build(boundary, model, prompt, size, imageBytes, mimeType, fileName)
        return execute(AiEndpoint.imageEdits(baseUrl), apiKey, "multipart/form-data; boundary=$boundary", body)
    }

    private fun validateCommon(model: String, apiKey: String, prompt: String, size: String) {
        require(model.isNotBlank()) { "Select an image-generation model supported by your provider." }
        require(apiKey.isNotBlank()) { "Add your provider API key before generating media." }
        require(prompt.isNotBlank() && prompt.length <= 12_000) { "Image prompt must contain 1–12,000 characters." }
        require(size in setOf("1024x1024", "1536x1024", "1024x1536")) { "Choose a supported image size." }
    }

    private fun execute(url: URL, apiKey: String, contentType: String, body: ByteArray): ByteArray {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 180_000
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setFixedLengthStreamingMode(body.size)
        }
        try {
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { readBounded(it, 24 * 1024 * 1024) }
                ?: throw IllegalStateException("Image provider returned an empty response ($status).")
            if (status !in 200..299) {
                val detail = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                throw IllegalStateException("Image request failed ($status): ${detail?.takeIf { it.isNotBlank() } ?: response.take(300)}")
            }
            val encoded = JSONObject(response).optJSONArray("data")?.optJSONObject(0)?.optString("b64_json")?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Provider did not return base64 image data. This endpoint requires b64_json support.")
            val bytes = try { Base64.decode(encoded, Base64.DEFAULT) } catch (_: Exception) {
                throw IllegalStateException("Provider returned invalid base64 image data.")
            }
            require(bytes.size in 1..20 * 1024 * 1024) { "Generated image is empty or exceeds the 20 MB safety limit." }
            require(bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4e.toByte() && bytes[3] == 0x47.toByte()) {
                "Provider response was not a PNG image."
            }
            return bytes
        } finally { connection.disconnect() }
    }

    private fun readBounded(reader: java.io.BufferedReader, limit: Int): String {
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            require(output.length + count <= limit) { "Image provider response exceeded the safety limit." }
            output.append(buffer, 0, count)
        }
        return output.toString()
    }
}
