package com.novaai.studio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import java.nio.ByteBuffer
import java.io.File
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

    @OptIn(UnstableApi::class)
    suspend fun exportSceneReel(
        context: Context,
        sceneMedia: List<Uri>,
        output: Uri,
        backgroundAudio: Uri? = null,
        imageDurationSeconds: Int = 5,
        openingTitle: String = "",
        endingTitle: String = "",
        titleDurationSeconds: Int = 3,
        voiceoverAudio: Uri? = null,
        sceneDurationsSeconds: List<Int> = emptyList(),
        sceneTransitions: List<String> = emptyList()
    ) {
        require(sceneMedia.isNotEmpty()) { "Assign gallery media to at least one scene first." }
        val titleFiles = mutableListOf<File>()
        val transitionFiles = mutableListOf<File>()
        fun titleMedia(text: String): EditedMediaItem {
            val file = File(context.cacheDir, "nova_title_${System.currentTimeMillis()}_${titleFiles.size}.png")
            val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.rgb(8, 11, 20))
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(25, 67, 92); style = Paint.Style.FILL }
            canvas.drawRoundRect(RectF(90f, 230f, 1190f, 490f), 42f, 42f, glow)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif", Typeface.BOLD); textSize = 66f }
            val words = text.trim().split(Regex("\\s+"))
            val lines = mutableListOf<String>()
            var line = ""
            words.forEach { word ->
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(candidate) > 1020f && line.isNotEmpty()) { lines += line; line = word } else line = candidate
            }
            if (line.isNotEmpty()) lines += line
            val visible = lines.take(3)
            val lineHeight = 82f
            val startY = 360f - (visible.size - 1) * lineHeight / 2f
            visible.forEachIndexed { index, value -> canvas.drawText(value, 640f, startY + index * lineHeight, paint) }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            titleFiles += file
            val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(titleDurationSeconds.coerceIn(2, 8) * 1000L).build()
            return EditedMediaItem.Builder(item).setFrameRate(30).setRemoveAudio(true).build()
        }
        val editedItems = mutableListOf<EditedMediaItem>()
        if (openingTitle.isNotBlank()) editedItems += titleMedia(openingTitle)
        sceneMedia.forEachIndexed { index, uri ->
            val mime = context.contentResolver.getType(uri).orEmpty()
            val duration = sceneDurationsSeconds.getOrNull(index)?.coerceIn(2, 20) ?: imageDurationSeconds.coerceIn(2, 20)
            val mediaItem = if (mime.startsWith("image/")) {
                MediaItem.Builder().setUri(uri).setImageDurationMs(duration * 1000L).build()
            } else {
                val retriever = MediaMetadataRetriever()
                val sourceDurationMs = try {
                    retriever.setDataSource(context, uri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } catch (_: Exception) { null } finally { retriever.release() }
                val clipEndMs = sourceDurationMs?.takeIf { it > 0L }?.let { minOf(it, duration * 1000L) } ?: duration * 1000L
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(0L)
                    .setEndPositionMs(clipEndMs)
                    .build()
                MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping).build()
            }
            editedItems += EditedMediaItem.Builder(mediaItem).setFrameRate(30).setRemoveAudio(true).build()
            val transition = sceneTransitions.getOrNull(index) ?: "Cut"
            val pauseMs = when (transition) {
                "Black pause 0.4s" -> 400L
                "Black pause 0.8s" -> 800L
                else -> 0L
            }
            if (pauseMs > 0L && index < sceneMedia.lastIndex) {
                val file = File(context.cacheDir, "nova_transition_${System.currentTimeMillis()}_${index}.png")
                val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(android.graphics.Color.BLACK)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                bitmap.recycle()
                transitionFiles += file
                val transitionItem = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(pauseMs).build()
                editedItems += EditedMediaItem.Builder(transitionItem).setFrameRate(30).setRemoveAudio(true).build()
            }
        }
        if (endingTitle.isNotBlank()) editedItems += titleMedia(endingTitle)
        val sequences = mutableListOf(
            EditedMediaItemSequence.Builder(editedItems).build()
        )
        if (backgroundAudio != null) {
            val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(backgroundAudio))
                .setRemoveVideo(true)
                .build()
            sequences += EditedMediaItemSequence.Builder(listOf(audioItem))
                .setIsLooping(true)
                .build()
        }
        if (voiceoverAudio != null) {
            val voiceItem = EditedMediaItem.Builder(MediaItem.fromUri(voiceoverAudio))
                .setRemoveVideo(true)
                .build()
            sequences += EditedMediaItemSequence.Builder(listOf(voiceItem)).build()
        }
        val composition = Composition.Builder(sequences).build()
        val tempFile = File(context.cacheDir, "nova_scene_reel_${System.currentTimeMillis()}.mp4")
        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                val transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (continuation.isActive) continuation.resumeWithException(exportException)
                        }
                    }).build()
                continuation.invokeOnCancellation { transformer.cancel() }
                try { transformer.start(composition, tempFile.absolutePath) }
                catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
            }
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(output, "w")?.use { destination ->
                    tempFile.inputStream().use { source -> source.copyTo(destination) }
                } ?: throw IllegalStateException("Could not open the selected MP4 destination.")
            }
        } finally {
            tempFile.delete()
            titleFiles.forEach { it.delete() }
            transitionFiles.forEach { it.delete() }
        }
    }

}
