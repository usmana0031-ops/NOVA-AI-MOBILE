package com.novaai.studio

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmWavMergerTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun combinesPcmSamplesAndRewritesRiffLengths() {
        val first = temp.newFile("first.wav").apply { writeBytes(wav(16_000, byteArrayOf(1, 2))) }
        val second = temp.newFile("second.wav").apply { writeBytes(wav(16_000, byteArrayOf(3, 4, 5, 6))) }
        val output = temp.newFile("combined.wav")

        PcmWavMerger.merge(listOf(first, second), output)

        val bytes = output.readBytes()
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(42, read32(bytes, 4))
        assertEquals(6, read32(bytes, 40))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), bytes.copyOfRange(44, bytes.size))
    }

    @Test fun rejectsDifferentSampleRatesInsteadOfCreatingCorruptAudio() {
        val first = temp.newFile("a.wav").apply { writeBytes(wav(16_000, byteArrayOf(1, 2))) }
        val second = temp.newFile("b.wav").apply { writeBytes(wav(22_050, byteArrayOf(3, 4))) }

        assertThrows(IllegalArgumentException::class.java) {
            PcmWavMerger.merge(listOf(first, second), temp.newFile("bad.wav"))
        }
    }

    private fun wav(sampleRate: Int, data: ByteArray): ByteArray {
        val header = ByteArray(44)
        fun ascii(offset: Int, value: String) = value.toByteArray(Charsets.US_ASCII).copyInto(header, offset)
        fun put16(offset: Int, value: Int) {
            header[offset] = value.toByte()
            header[offset + 1] = (value ushr 8).toByte()
        }
        fun put32(offset: Int, value: Int) {
            repeat(4) { header[offset + it] = (value ushr (8 * it)).toByte() }
        }
        ascii(0, "RIFF"); put32(4, 36 + data.size); ascii(8, "WAVE")
        ascii(12, "fmt "); put32(16, 16); put16(20, 1); put16(22, 1)
        put32(24, sampleRate); put32(28, sampleRate * 2); put16(32, 2); put16(34, 16)
        ascii(36, "data"); put32(40, data.size)
        return header + data
    }

    private fun read32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
}
