package com.novaai.studio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.nio.ByteBuffer

object VideoEditor {
    fun trimVideo(context: Context, input: Uri, output: Uri, startMs: Long, endMs: Long) {
        require(startMs >= 0 && endMs > startMs) { "End time must be greater than start time." }
        val inputFd = context.contentResolver.openFileDescriptor(input, "r")
            ?: throw IllegalStateException("Could not open the selected video.")
        val outputFd = context.contentResolver.openFileDescriptor(output, "w")
            ?: throw IllegalStateException("Could not create the output file.")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            extractor.setDataSource(inputFd.fileDescriptor)
            muxer = MediaMuxer(outputFd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = IntArray(extractor.trackCount) { -1 }
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    trackMap[i] = muxer.addTrack(format)
                    extractor.selectTrack(i)
                }
            }
            if (trackMap.none { it >= 0 }) throw IllegalStateException("No supported audio or video track was found.")
            muxer.start()
            muxerStarted = true
            extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buffer = ByteBuffer.allocate(8 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var basePts = -1L
            val endUs = endMs * 1000L
            while (true) {
                val sourceTrack = extractor.sampleTrackIndex
                if (sourceTrack < 0) break
                val sampleTime = extractor.sampleTime
                if (sampleTime < 0 || sampleTime > endUs) break
                val destinationTrack = trackMap.getOrNull(sourceTrack) ?: -1
                if (destinationTrack >= 0) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    if (basePts < 0) basePts = sampleTime
                    info.set(0, size, (sampleTime - basePts).coerceAtLeast(0L), extractor.sampleFlags)
                    muxer.writeSampleData(destinationTrack, buffer, info)
                }
                extractor.advance()
            }
            if (basePts < 0) throw IllegalStateException("No video or audio samples were found in that time range.")
        } finally {
            if (muxerStarted) {
                try { muxer?.stop() } catch (_: Exception) { }
            }
            muxer?.release()
            extractor.release()
            inputFd.close()
            outputFd.close()
        }
    }
}
