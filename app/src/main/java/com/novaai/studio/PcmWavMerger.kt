package com.novaai.studio

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile

/** Streams Android TTS PCM16 WAV utterances into one WAV without loading audio into memory. */
internal object PcmWavMerger {
    private data class PcmFormat(
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val blockAlign: Int,
        val byteRate: Long
    )
    private data class Segment(val file: File, val format: PcmFormat, val dataOffset: Long, val dataSize: Long)

    fun merge(inputs: List<File>, output: File) {
        require(inputs.isNotEmpty()) { "At least one speech segment is required." }
        val segments = inputs.map(::inspect)
        val format = segments.first().format
        require(segments.all { it.format == format }) {
            "The installed TTS engine produced incompatible audio formats. Choose compatible installed voices and try again."
        }
        val dataSize = segments.sumOf { it.dataSize }
        require(dataSize <= Int.MAX_VALUE - 36L) { "The combined voice-over is too large for a standard WAV file." }
        FileOutputStream(output).use { target ->
            target.write(wavHeader(format, dataSize))
            val buffer = ByteArray(64 * 1024)
            segments.forEach { segment ->
                FileInputStream(segment.file).use { source ->
                    skipFully(source, segment.dataOffset)
                    var remaining = segment.dataSize
                    while (remaining > 0) {
                        val count = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        require(count > 0) { "A TTS WAV segment ended before its audio data was complete." }
                        target.write(buffer, 0, count)
                        remaining -= count
                    }
                }
            }
        }
    }

    private fun inspect(file: File): Segment = RandomAccessFile(file, "r").use { input ->
        require(input.length() >= 44 && readAscii(input, 4) == "RIFF") { "The TTS engine did not create a valid WAV segment." }
        readUInt32(input) // RIFF size
        require(readAscii(input, 4) == "WAVE") { "The TTS output is not a WAV file." }
        var offset = 12L
        var format: PcmFormat? = null
        var dataOffset: Long? = null
        var dataSize: Long? = null
        while (offset + 8 <= input.length()) {
            input.seek(offset)
            val id = readAscii(input, 4)
            val size = readUInt32(input)
            val start = offset + 8
            require(size <= input.length() - start) { "A TTS WAV segment is truncated." }
            when (id) {
                "fmt " -> {
                    require(size >= 16) { "Unsupported TTS WAV format header." }
                    input.seek(start)
                    val audioFormat = readUInt16(input)
                    val channels = readUInt16(input)
                    val sampleRate = readUInt32(input)
                    val byteRate = readUInt32(input)
                    val blockAlign = readUInt16(input)
                    val bits = readUInt16(input)
                    require(audioFormat == 1 && channels > 0 && sampleRate in 1..Int.MAX_VALUE.toLong() &&
                        blockAlign > 0 && bits == 16 && byteRate > 0) {
                        "Only PCM 16-bit Android TTS WAV output is supported for combined voice tracks."
                    }
                    format = PcmFormat(channels, sampleRate.toInt(), bits, blockAlign, byteRate)
                }
                "data" -> {
                    dataOffset = start
                    dataSize = size
                }
            }
            offset = start + size + (size and 1L)
        }
        val parsedFormat = format ?: throw IllegalArgumentException("The TTS WAV segment has no format header.")
        val parsedOffset = dataOffset ?: throw IllegalArgumentException("The TTS WAV segment has no audio data.")
        val parsedSize = dataSize ?: 0L
        require(parsedSize % parsedFormat.blockAlign == 0L) { "The TTS WAV segment ends mid-sample." }
        Segment(file, parsedFormat, parsedOffset, parsedSize)
    }

    private fun wavHeader(format: PcmFormat, dataSize: Long): ByteArray {
        val header = ByteArray(44)
        putAscii(header, 0, "RIFF")
        put32(header, 4, 36L + dataSize)
        putAscii(header, 8, "WAVE")
        putAscii(header, 12, "fmt ")
        put32(header, 16, 16)
        put16(header, 20, 1)
        put16(header, 22, format.channels)
        put32(header, 24, format.sampleRate.toLong())
        put32(header, 28, format.byteRate)
        put16(header, 32, format.blockAlign)
        put16(header, 34, format.bitsPerSample)
        putAscii(header, 36, "data")
        put32(header, 40, dataSize)
        return header
    }

    private fun skipFully(input: FileInputStream, amount: Long) {
        var remaining = amount
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) throw IllegalArgumentException("Could not seek to TTS audio data.")
                remaining -= 1
            } else remaining -= skipped
        }
    }
    private fun readAscii(input: RandomAccessFile, length: Int): String {
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return String(bytes, Charsets.US_ASCII)
    }
    private fun readUInt16(input: RandomAccessFile): Int = input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
    private fun readUInt32(input: RandomAccessFile): Long =
        input.readUnsignedByte().toLong() or
            (input.readUnsignedByte().toLong() shl 8) or
            (input.readUnsignedByte().toLong() shl 16) or
            (input.readUnsignedByte().toLong() shl 24)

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
