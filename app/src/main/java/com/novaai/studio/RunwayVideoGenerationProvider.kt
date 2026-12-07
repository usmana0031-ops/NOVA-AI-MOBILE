package com.novaai.studio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Real text-to-video adapter for the official Runway API.
 *
 * The API key is supplied by the caller and must come from the encrypted
 * credential store. Generation is chargeable: the UI must obtain explicit
 * per-request approval before calling submit().
 */
internal class RunwayVideoGenerationProvider(
    private val apiKey: String,
    private val modelId: String = DEFAULT_MODEL
) : VideoGenerationProvider {
    override val providerId: String = PROVIDER_ID

    init {
        require(apiKey.isNotBlank()) { "Add a Runway API key before using this provider." }
        require(modelId in SUPPORTED_MODELS) { "Select a supported Runway text-to-video model." }
    }

    override suspend fun submit(request: VideoGenerationRequest): VideoProviderSnapshot =
        withContext(Dispatchers.IO) {
            require(request.referenceImageUrls.isEmpty()) {
                "This first Runway adapter supports text-to-video only. Image references will not be silently ignored."
            }
            require(request.modelId == modelId) { "The selected model does not match this Runway provider instance." }
            require(request.durationSeconds in 5..10 && request.durationSeconds % 5 == 0) {
                "Runway Gen-4.5 supports 5- or 10-second clips in this editor."
            }
            val payload = RunwayVideoApiCodec.textToVideoPayload(request)
            val response = requestJson("POST", TEXT_TO_VIDEO_PATH, payload)
            val remoteId = JSONObject(response).optString("id").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Runway accepted no task id. The generation status is unknown; do not retry automatically.")
            VideoProviderSnapshot(remoteId, VideoProviderSnapshot.State.QUEUED)
        }

    override suspend fun refresh(remoteJobId: String): VideoProviderSnapshot =
        withContext(Dispatchers.IO) {
            require(remoteJobId.isNotBlank()) { "Runway task id is required." }
            val response = requestJson("GET", "$TASK_PATH/${encodePathSegment(remoteJobId)}")
            RunwayVideoApiCodec.snapshot(response)
        }

    override suspend fun cancel(remoteJobId: String): VideoProviderSnapshot =
        withContext(Dispatchers.IO) {
            require(remoteJobId.isNotBlank()) { "Runway task id is required." }
            val response = requestJson("DELETE", "$TASK_PATH/${encodePathSegment(remoteJobId)}")
            // DELETE may return an empty body; confirm cancellation with a fresh task read.
            if (response.isBlank()) {
                val refreshed = requestJson("GET", "$TASK_PATH/${encodePathSegment(remoteJobId)}")
                RunwayVideoApiCodec.snapshot(refreshed)
            } else {
                RunwayVideoApiCodec.snapshot(response)
            }
        }

    override suspend fun download(resultUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val output = ByteArrayOutputStream()
        downloadStream(resultUrl, output)
        output.toByteArray()
    }

    /** Streams the MP4 directly to storage so large clips do not need to fit in phone RAM. */
    override suspend fun downloadTo(resultUrl: String, destination: java.io.OutputStream): Long =
        withContext(Dispatchers.IO) { downloadStream(resultUrl, destination) }

    private fun downloadStream(resultUrl: String, destination: java.io.OutputStream): Long {
        val url = URL(resultUrl)
        require(url.protocol.equals("https", ignoreCase = true) && !url.host.isNullOrBlank()) {
            "Runway video downloads must use HTTPS."
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = DOWNLOAD_TIMEOUT_MS
            instanceFollowRedirects = false
            setRequestProperty("Accept", "video/mp4,video/*")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText().take(300) }.orEmpty()
                throw IllegalStateException("Video download failed ($status): $detail")
            }
            val type = connection.contentType?.substringBefore(';')?.trim()?.lowercase()
            require(type == null || type.startsWith("video/") || type == "application/octet-stream") {
                "The provider result is not a video file."
            }
            val length = connection.contentLengthLong
            require(length <= MAX_VIDEO_BYTES) { "Generated video exceeds the 200 MB download limit." }
            connection.inputStream.use { input ->
                val header = ByteArray(12)
                var headerRead = 0
                while (headerRead < header.size) {
                    val count = input.read(header, headerRead, header.size - headerRead)
                    if (count < 0) break
                    headerRead += count
                }
                require(headerRead == 12 && header[4] == 'f'.code.toByte() &&
                    header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()) {
                    "Downloaded result is not a valid MP4 video."
                }
                destination.write(header)
                var total = header.size.toLong()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_VIDEO_BYTES) { "Generated video exceeds the 200 MB download limit." }
                    destination.write(buffer, 0, count)
                }
                destination.flush()
                return total
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun requestJson(method: String, path: String, body: JSONObject? = null): String {
        val connection = (URL(API_BASE + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = API_TIMEOUT_MS
            doInput = true
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("X-Runway-Version", API_VERSION)
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { readBounded(it, MAX_API_RESPONSE_CHARS) }.orEmpty()
            if (status !in 200..299) {
                val detail = runCatching {
                    val json = JSONObject(response)
                    json.optJSONObject("error")?.optString("message")
                        ?: json.optString("message").takeIf { it.isNotBlank() }
                }.getOrNull()
                throw IllegalStateException("Runway API error ($status): ${detail ?: response.take(300).ifBlank { "No details returned." }}")
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun readBounded(reader: java.io.BufferedReader, limit: Int): String {
        val output = StringBuilder()
        val buffer = CharArray(8192)
        while (true) {
            val count = reader.read(buffer)
            if (count < 0) break
            require(output.length + count <= limit) { "Runway API response exceeded the safety limit." }
            output.append(buffer, 0, count)
        }
        return output.toString()
    }

    private fun encodePathSegment(value: String): String {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "Runway task id contains unsupported characters." }
        return value
    }

    companion object {
        const val PROVIDER_ID = "runway"
        const val DEFAULT_MODEL = "gen4.5"
        const val API_BASE = "https://api.dev.runwayml.com"
        const val API_VERSION = "2024-11-06"
        const val TEXT_TO_VIDEO_PATH = "/v1/text_to_video"
        const val TASK_PATH = "/v1/tasks"
        const val MAX_VIDEO_BYTES = 200L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val API_TIMEOUT_MS = 60_000
        private const val DOWNLOAD_TIMEOUT_MS = 180_000
        private const val MAX_API_RESPONSE_CHARS = 1024 * 1024
        val SUPPORTED_MODELS = setOf(
            "gen4.5", "veo3.1", "veo3.1_fast", "kling3.0_standard",
            "kling3.0_pro", "seedance2_5", "seedance2_5_flash"
        )
    }
}

/** Pure request/response mapping so API contracts can be verified without network calls. */
internal object RunwayVideoApiCodec {
    fun textToVideoPayload(request: VideoGenerationRequest): JSONObject {
        require(request.modelId in RunwayVideoGenerationProvider.SUPPORTED_MODELS) {
            "Unsupported Runway model."
        }
        require(request.prompt.length <= 1_000) {
            "Runway text-to-video prompts must not exceed 1,000 characters."
        }
        require(request.referenceImageUrls.isEmpty()) {
            "Text-to-video payloads cannot contain reference images."
        }
        val ratio = when (request.aspectRatio) {
            "16:9" -> "1280:720"
            "9:16" -> "720:1280"
            "1:1" -> "960:960"
            else -> throw IllegalArgumentException("Unsupported Runway aspect ratio.")
        }
        return JSONObject()
            .put("model", request.modelId)
            .put("promptText", request.prompt)
            .put("ratio", ratio)
            .put("duration", request.durationSeconds)
    }

    fun snapshot(rawJson: String): VideoProviderSnapshot {
        val json = JSONObject(rawJson)
        val id = json.optString("id").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Runway task response did not contain an id.")
        val status = json.optString("status").uppercase()
        return when (status) {
            "PENDING", "THROTTLED" -> VideoProviderSnapshot(id, VideoProviderSnapshot.State.QUEUED)
            "RUNNING" -> VideoProviderSnapshot(id, VideoProviderSnapshot.State.PROCESSING)
            "SUCCEEDED" -> {
                val output = json.optJSONArray("output")
                val url = output?.optString(0)?.takeIf { it.startsWith("https://") }
                    ?: throw IllegalStateException("Runway completed the task but returned no HTTPS video URL.")
                VideoProviderSnapshot(id, VideoProviderSnapshot.State.SUCCEEDED, 100, url)
            }
            "FAILED" -> VideoProviderSnapshot(
                id, VideoProviderSnapshot.State.FAILED,
                errorMessage = json.optString("failure").takeIf { it.isNotBlank() }
                    ?: json.optString("error").takeIf { it.isNotBlank() }
                    ?: "Runway reported that video generation failed."
            )
            "CANCELLED", "CANCELED" -> VideoProviderSnapshot(id, VideoProviderSnapshot.State.CANCELLED)
            "CANCELLING", "CANCELING" -> VideoProviderSnapshot(id, VideoProviderSnapshot.State.CANCELLING)
            else -> throw IllegalStateException("Runway returned an unknown task status: ${status.ifBlank { "missing" }}")
        }
    }
}
