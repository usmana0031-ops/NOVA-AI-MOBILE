package com.novaai.studio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal object AudioWaveformExtractor {
    suspend fun extract(context: Context, uri: Uri, barCount: Int = 96): FloatArray =
        withContext(Dispatchers.IO) {
            require(barCount in 16..512) { "Waveform bar count must be between 16 and 512." }
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                var audioFormat: MediaFormat? = null
                var audioTrack = -1
                for (index in 0 until extractor.trackCount) {
                    val candidate = extractor.getTrackFormat(index)
                    val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioFormat = candidate
                        audioTrack = index
                        break
                    }
                }
                val format = requireNotNull(audioFormat) { "No supported audio track was found." }
                val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else 0L
                require(durationUs > 0L) { "The selected audio file has no readable duration." }
                extractor.selectTrack(audioTrack)
                val codec = MediaCodec.createDecoderByType(mime)
                decoder = codec
                codec.configure(format, null, null, 0)
                codec.start()

                val peaks = FloatArray(barCount)
                val outputInfo = MediaCodec.BufferInfo()
                var inputEnded = false
                var outputEnded = false
                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                require(sampleRate > 0 && channels > 0) { "The audio format is invalid." }
                var pcmEncoding = 2
                var decodedFrames = 0L
                var idleLoops = 0

                while (!outputEnded && idleLoops < 20_000) {
                    var madeProgress = false
                    if (!inputEnded) {
                        val inputIndex = codec.dequeueInputBuffer(10_000)
                        if (inputIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputIndex)
                            requireNotNull(inputBuffer).clear()
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnded = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inputIndex, 0, size, pts, extractor.sampleFlags)
                                extractor.advance()
                            }
                            madeProgress = true
                        }
                    }

                    val outputIndex = codec.dequeueOutputBuffer(outputInfo, 10_000)
                    when {
                        outputIndex >= 0 -> {
                            val outputBuffer = codec.getOutputBuffer(outputIndex)
                            if (outputBuffer != null && outputInfo.size > 0) {
                                val pcm = outputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                                pcm.position(outputInfo.offset)
                                pcm.limit(outputInfo.offset + outputInfo.size)
                                val bytesPerSample = if (pcmEncoding == 4) 4 else 2
                                val frameBytes = bytesPerSample * channels
                                val frames = pcm.remaining() / frameBytes
                                for (frame in 0 until frames) {
                                    var framePeak = 0f
                                    repeat(channels) {
                                        val value = if (pcmEncoding == 4) {
                                            abs(pcm.float)
                                        } else {
                                            abs(pcm.short.toInt() / 32768f)
                                        }
                                        framePeak = max(framePeak, value)
                                    }
                                    val timeUs = outputInfo.presentationTimeUs +
                                        frame * 1_000_000L / sampleRate
                                    val bucket = min(barCount - 1,
                                        (timeUs.coerceAtLeast(0L).toDouble() / durationUs * barCount).toInt())
                                    peaks[bucket] = max(peaks[bucket], framePeak.coerceIn(0f, 1f))
                                    decodedFrames++
                                }
                            }
                            outputEnded = outputInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                            madeProgress = true
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val decodedFormat = codec.outputFormat
                            sampleRate = decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmEncoding = if (decodedFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                decodedFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else 2
                            madeProgress = true
                        }
                    }
                    if (madeProgress) idleLoops = 0 else idleLoops++
                }
                check(outputEnded) { "Audio decoding timed out before the waveform was complete." }
                check(decodedFrames > 0L) { "No audio samples could be decoded from this file." }
                val maximum = peaks.maxOrNull() ?: 0f
                if (maximum > 0f) peaks.indices.forEach { peaks[it] = (peaks[it] / maximum).coerceIn(0f, 1f) }
                peaks
            } finally {
                try { decoder?.stop() } catch (_: Exception) { }
                decoder?.release()
                extractor.release()
            }
        }
}

/** Pure helper used by tests and for compact waveform previews. */
internal fun downsampleWaveformPeaks(samples: FloatArray, targetBars: Int): FloatArray {
    require(targetBars > 0) { "Target bar count must be positive." }
    if (samples.isEmpty()) return FloatArray(targetBars)
    if (targetBars >= samples.size) {
        return FloatArray(targetBars) { index ->
            if (index < samples.size) abs(samples[index]).coerceIn(0f, 1f) else 0f
        }
    }
    return FloatArray(targetBars) { bar ->
        val start = bar * samples.size / targetBars
        val end = (bar + 1) * samples.size / targetBars
        if (start >= end) 0f else {
            var peak = 0f
            for (index in start until end) peak = max(peak, abs(samples[index]).coerceIn(0f, 1f))
            peak
        }
    }
}
