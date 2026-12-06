package com.novaai.studio

import java.io.ByteArrayOutputStream

/** Bounded multipart/form-data encoder for a single reference image edit. */
internal object ImageEditMultipart {
    const val MAX_IMAGE_BYTES = 15 * 1024 * 1024

    fun build(boundary: String, model: String, prompt: String, size: String, imageBytes: ByteArray, mimeType: String, fileName: String): ByteArray {
        require(boundary.matches(Regex("[A-Za-z0-9_-]{8,70}"))) { "Invalid multipart boundary." }
        require(model.isNotBlank() && model.length <= 160) { "Image model is missing or too long." }
        require(prompt.isNotBlank() && prompt.length <= 12_000) { "Image edit prompt must contain 1–12,000 characters." }
        require(size in setOf("1024x1024", "1536x1024", "1024x1536")) { "Unsupported image size." }
        require(imageBytes.isNotEmpty() && imageBytes.size <= MAX_IMAGE_BYTES) { "Reference image is empty or exceeds the 15 MB safety limit." }
        require(mimeType in setOf("image/png", "image/jpeg", "image/webp")) { "Reference image must be PNG, JPEG or WebP." }
        val safeName = fileName.filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }.take(80).ifBlank { "character-reference" }
        val out = ByteArrayOutputStream(imageBytes.size + prompt.length + 1024)
        fun text(value: String) { out.write(value.toByteArray(Charsets.UTF_8)) }
        fun field(name: String, value: String) {
            text("--$boundary\r\n")
            text("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
            text(value)
            text("\r\n")
        }
        field("model", model)
        field("prompt", prompt)
        field("size", size)
        text("--$boundary\r\n")
        text("Content-Disposition: form-data; name=\"image[]\"; filename=\"$safeName\"\r\n")
        text("Content-Type: $mimeType\r\n\r\n")
        out.write(imageBytes)
        text("\r\n--$boundary--\r\n")
        return out.toByteArray()
    }
}
