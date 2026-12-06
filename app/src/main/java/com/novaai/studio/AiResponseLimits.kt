package com.novaai.studio

internal fun readBoundedText(reader: java.io.Reader, maxChars: Int): String {
    require(maxChars > 0) { "Response size limit must be positive." }
    val result = StringBuilder(minOf(maxChars, 8192))
    val buffer = CharArray(8192)
    while (true) {
        val count = reader.read(buffer, 0, minOf(buffer.size, maxChars + 1 - result.length))
        if (count < 0) break
        if (result.length + count > maxChars) {
            throw IllegalStateException("AI provider response exceeds the safe size limit.")
        }
        result.append(buffer, 0, count)
    }
    return result.toString()
}
