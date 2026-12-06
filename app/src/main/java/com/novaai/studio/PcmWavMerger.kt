package com.novaai.studio

import java.io.File
import java.io.FileOutputStream

/** Merges Android TTS PCM16 WAV utterances without decoding or re-encoding audio. */
internal object PcmWavMerger {
    private data class PcmFormat(
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val blockAlign: Int,
        val byteRate: Int
    )

    fun merge(inputs: List<File>, output: File) {
        require(inputs.isNotEmpty()) { "At least one speech segment is required." }
        val segments = inputs.map(::readPcmWav)
        val format = segments.first().first
        require(segments.all { it.first == format }) {
            "The installed TTS engine produced incompatible audio formats. Choose one voice engine and try again."
        }
        val audioBytes = segments.sumOf { it.second.size }
        require(audioBytes <= Int.MAX_VALUE - 44) { "The combined voice-over is too large." }
        FileOutputStream(output).use { stream ->
            stream.write(wavHeader(format, audioBytes))
            segments.forEach { (_, data) -> stream.write(data) }
        }
    }

    private fun readPcmWav(file: File): Pair<PcmFormat, ByteArray> {
        val bytes = file.readBytes()
        require(bytes.size >= 44 && ascii(bytes, 0, 4) == "RIFF" && ascii(bytes, 8, 4) == "WAVE") {
            "The TTS engine did not create a valid WAV segment."
        }
        var offset = 12
        var format: PcmFormat? = null
        var audio: ByteArray? = null
        while (offset + 8 <= bytes.size) {
            val id = ascii(bytes, offset, 4)
            val size = uint32(bytes, offset + 4)
            val start = offset + 8
            require(size <= bytes.size - start) { "A TTS WAV segment is truncated." }
            when (id) {
                "fmt " -> {
                    require(size >= 16) { "Unsupported TTS WAV format header." }
                    val audioFormat = uint16(bytes, start)
                    val channels = uint16(bytes, start + 2)
                    val sampleRate = uint32(bytes, start + 4)
                    val byteRate = uint32(bytes, start + 8)
                    val blockAlign = uint16(bytes, start + 12)
                    val bits = uint16(bytes, start + 14)
                    require(audioFormat == 1 && channels > 0 && sampleRate > 0 && bits == 16) {
                        "Only PCM 16-bit Android TTS WAV output is supported for combined voice tracks."
                    }
                    format = PcmFormat(channels, sampleRate, bits, blockAlign, byteRate)
                }
                "data" -> audio = bytes.copyOfRange(start, start + size.toInt())
            }
            offset = start + size.toInt() + (size.toInt() and 1)
        }
        val parsedFormat = format ?: throw IllegalArgumentException("The TTS WAV segment has no format header.")
        val parsedAudio = audio ?: throw IllegalArgumentException("The TTS WAV segment has no audio data.")
        require(parsedAudio.size % parsedFormat.blockAlign == 0) { "The TTS WAV segment ends mid-sample." }
        return parsedFormat to parsedAudio
    }

    private fun wavHeader(format: PcmFormat, dataSize: Int): ByteArray {
        val header = ByteArray(44)
        putAscii(header, 0, "RIFF")
        put32(header, 4, 36L + dataSize)
        putAscii(header, 8, "WAVE")
        putAscii(header, 12, "fmt ")
        put32(header, 16, 16)
        put16(header, 20, 1)
        put16(header, 22, format.channels)
        put32(header, 24, format.sampleRate.toLong())
        put32(header, 28, format.byteRate.toLong())
        put16(header, 32, format.blockAlign)
        put16(header, 34, format.bitsPerSample)
        putAscii(header, 36, "data")
        put32(header, 40, dataSize.toLong())
        return header
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int) = String(bytes, offset, length, Charsets.US_ASCII)
    private fun uint16(bytes: ByteArray, offset: Int) = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
    private fun uint32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xff) or
            ((bytes[offset + 1].toLong() and 0xff) shl 8) or
            ((bytes[offset + 2].toLong() and 0xff) shl 16) or
            ((bytes[offset + 3].toLong() and 0xff) shl 24)

    private fun putAscii(bytes: ByteArray, offset: Int, value: String) {
        value.toByteArray(Charsets.US_ASCII).copyInto(bytes, offset)
    }
    private fun put16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = value.toByte()
        bytes[offset + 1] = (value ushr 8).toByte()
    }
    private fun put32(bytes: ByteArray, offset: Int, value: Long) {
        repeat(4) { index -> bytes[offset + index] = (value ushr (8 * index)).toByte() }
    }
}
