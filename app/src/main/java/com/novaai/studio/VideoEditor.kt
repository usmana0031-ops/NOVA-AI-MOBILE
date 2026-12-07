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
import androidx.media3.common.C
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Effects
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.Crop
import androidx.media3.common.util.Size
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private class GainAudioProcessor(
    private val gain: Float,
    private val envelope: AudioFadeEnvelope,
    private val timelineOffsetMs: Long = 0L,
    private val ducking: AudioDuckingEnvelope? = null
) : BaseAudioProcessor() {
    private var processedFrames = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if ((inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) &&
            inputAudioFormat.sampleRate > 0 && inputAudioFormat.channelCount > 0
        ) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = if (encoding == C.ENCODING_PCM_16BIT) 2 else 4
        val channels = inputAudioFormat.channelCount
        val frameBytes = bytesPerSample * channels
        val source = inputBuffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val outputBuffer = replaceOutputBuffer(source.remaining()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        while (source.remaining() >= frameBytes) {
            val timeMs = processedFrames * 1000L / inputAudioFormat.sampleRate
            val timelineTimeMs = timelineOffsetMs + timeMs
            val frameGain = gain.coerceIn(0f, 2f) * envelope.gainAt(timeMs) *
                (ducking?.gainAt(timelineTimeMs) ?: 1f)
            repeat(channels) {
                when (encoding) {
                    C.ENCODING_PCM_16BIT -> {
                        val sample = source.short.toInt()
                        outputBuffer.putShort((sample * frameGain).toInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                    }
                    C.ENCODING_PCM_FLOAT -> outputBuffer.putFloat((source.float * frameGain).coerceIn(-1f, 1f))
                }
            }
            processedFrames++
        }
        outputBuffer.flip()
    }
}

private class SceneSubtitleOverlay(dialogue: String, durationMs: Long, private val subtitleFontSizePx: Int, private val subtitleBottomPaddingPx: Int) : BitmapOverlay() {
    private data class Cue(val startUs: Long, val endUs: Long, val lines: List<String>)
    private val cues: List<Cue>
    private var bitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private var lastCueIndex = Int.MIN_VALUE

    init {
        val fontSize = subtitleFontSizePx.coerceIn(18, 32).toFloat()
        val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSize
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        fun splitLongWord(word: String): List<String> {
            if (measurePaint.measureText(word) <= 570f) return listOf(word)
            val parts = mutableListOf<String>()
            var part = ""
            word.forEach { character ->
                val candidate = part + character
                if (part.isNotEmpty() && measurePaint.measureText(candidate) > 570f) {
                    parts += part
                    part = character.toString()
                } else part = candidate
            }
            if (part.isNotEmpty()) parts += part
            return parts
        }
        val pages = mutableListOf<List<String>>()
        dialogue.lines().map { it.trim() }.filter { it.isNotBlank() }.forEach { dialogueLine ->
            val wrapped = mutableListOf<String>()
            var current = ""
            dialogueLine.split(Regex("\\s+")).flatMap(::splitLongWord).forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (measurePaint.measureText(candidate) > 570f && current.isNotEmpty()) {
                    wrapped += current
                    current = word
                } else current = candidate
            }
            if (current.isNotEmpty()) wrapped += current
            wrapped.chunked(2).forEach { page -> pages += page }
        }
        val safeDurationUs = durationMs.coerceAtLeast(1L) * 1000L
        cues = pages.mapIndexed { index, page ->
            Cue(safeDurationUs * index / pages.size.coerceAtLeast(1),
                safeDurationUs * (index + 1) / pages.size.coerceAtLeast(1), page)
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val frame = bitmap ?: Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).also {
            bitmap = it
            canvas = Canvas(it)
        }
        val cueIndex = cues.indexOfFirst { presentationTimeUs >= it.startUs && presentationTimeUs < it.endUs }
        if (cueIndex != lastCueIndex) {
            val drawingCanvas = canvas ?: Canvas(frame).also { canvas = it }
            drawingCanvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            if (cueIndex >= 0) {
                val lines = cues[cueIndex].lines
                val fontSize = subtitleFontSizePx.coerceIn(18, 32).toFloat()
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    textSize = fontSize
                    setShadowLayer(2f, 0f, 1f, android.graphics.Color.BLACK)
                }
                val lineHeight = fontSize + 7f
                val bandHeight = lines.size * lineHeight + 24f
                val bottom = 350f - subtitleBottomPaddingPx.coerceIn(8, 56).toFloat()
                val top = bottom - bandHeight
                val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(205, 5, 9, 18)
                }
                drawingCanvas.drawRoundRect(RectF(20f, top, 620f, bottom), 14f, 14f, background)
                val firstY = top + 31f
                lines.forEachIndexed { index, value ->
                    drawingCanvas.drawText(value, 320f, firstY + index * lineHeight, paint)
                }
            }
            lastCueIndex = cueIndex
        }
        return frame
    }

    override fun release() {
        bitmap?.recycle()
        bitmap = null
        canvas = null
        lastCueIndex = Int.MIN_VALUE
        super.release()
    }
}

object VideoEditor {
    @OptIn(UnstableApi::class)
    internal suspend fun trimVideo(context: Context, input: Uri, output: Uri, startMs: Long, endMs: Long, rotationDegrees: Float = 0f, crop: VideoCrop = VideoCrop(0, 0, 0, 0), outputAspectRatio: Float? = null) {
        val range = VideoTrimRange(startMs, endMs)
        val rotation = VideoRotation(rotationDegrees)
        val mime = context.contentResolver.getType(input)?.lowercase()
        require(mime?.startsWith("video/") == true) { "Select a supported video file." }
        context.contentResolver.openAssetFileDescriptor(input, "r")?.use { }
            ?: throw IllegalStateException("Could not open the selected video.")
        val sourceDurationMs = MediaMetadataRetriever().run {
            try {
                setDataSource(context, input)
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } finally {
                release()
            }
        } ?: throw IllegalArgumentException("Could not read the source video duration. Try another video file.")
        range.requireWithinDuration(sourceDurationMs)
        val effectiveCrop = outputAspectRatio?.let { targetAspect ->
            val retriever = MediaMetadataRetriever()
            val dimensions = try {
                retriever.setDataSource(context, input)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                    ?: throw IllegalArgumentException("Could not read the source video width.")
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    ?: throw IllegalArgumentException("Could not read the source video height.")
                if (rotation.degrees == 90f || rotation.degrees == 270f) height to width else width to height
            } finally {
                retriever.release()
            }
            VideoCrop.centeredForAspect(dimensions.first, dimensions.second, targetAspect)
        } ?: crop

        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(range.startMs)
            .setEndPositionMs(range.endMs)
            .build()
        val rotationEffect = ScaleAndRotateTransformation.Builder()
            .setRotationDegrees(rotation.degrees)
            .build()
        val item = EditedMediaItem.Builder(
            MediaItem.Builder().setUri(input).setClippingConfiguration(clipping).build()
        ).setEffects(Effects(emptyList(), listOf(rotationEffect, Crop(effectiveCrop.left, effectiveCrop.right, effectiveCrop.bottom, effectiveCrop.top)))).build()
        val sequence = EditedMediaItemSequence.Builder(listOf(item)).build()
        val composition = Composition.Builder(listOf(sequence)).build()
        val tempFile = File.createTempFile("nova_trim_", ".mp4", context.cacheDir)
        tempFile.delete()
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
            currentCoroutineContext().ensureActive()
            check(tempFile.isFile && tempFile.length() > 0L) { "Video trim completed without producing an MP4." }
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val expected = tempFile.length()
                val copied = context.contentResolver.openOutputStream(output, "w")?.use { destination ->
                    tempFile.inputStream().use { source ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            destination.write(buffer, 0, count)
                            total += count
                        }
                        destination.flush()
                        total
                    }
                } ?: throw IllegalStateException("Could not open the MP4 destination.")
                check(copied == expected) { "MP4 copy was incomplete ($copied of $expected bytes)." }
            }
        } finally {
            tempFile.delete()
        }
    }

    @OptIn(UnstableApi::class)
    internal suspend fun exportSceneReel(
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
        sceneTransitions: List<String> = emptyList(),
        sceneDialogues: List<String> = emptyList(),
        burnInSubtitles: Boolean = true,
        subtitleFontSizePx: Int = 25,
        subtitleBottomPaddingPx: Int = 18,
        musicVolume: Float = 0.22f,
        voiceoverVolume: Float = 1f,
        exportFrameRate: Int = 30,
        sceneClipStartMs: List<Long> = emptyList(),
        sceneClipEndMs: List<Long?> = emptyList(),
        musicFadeInSeconds: Float = 1.2f,
        musicFadeOutSeconds: Float = 2f,
        voiceFadeInSeconds: Float = 0.15f,
        voiceFadeOutSeconds: Float = 0.35f,
        editorTimeline: MultiTrackTimeline? = null,
        automaticDuckingEnabled: Boolean = true,
        duckingGain: Float = 0.35f,
        duckingAttackMs: Long = 120L,
        duckingReleaseMs: Long = 280L,
        sceneTimelineStartsMs: List<Long?> = emptyList()
    ) {
        require(sceneMedia.isNotEmpty()) { "Assign gallery media to at least one scene first." }
        val timelineVideoClips = editorTimeline?.clipsOn(TimelineTrack.VIDEO)
        if (timelineVideoClips != null) {
            require(timelineVideoClips.size == sceneMedia.size) {
                "Editor timeline video clips do not match the selected scene media."
            }
            require(timelineVideoClips.all { it.track == TimelineTrack.VIDEO }) {
                "Editor timeline contains an invalid video track."
            }
        }
        val effectiveSceneStarts = timelineVideoClips?.map { it.sourceStartMs } ?: sceneClipStartMs
        val effectiveSceneEnds = timelineVideoClips?.map { it.sourceEndMs } ?: sceneClipEndMs
        val frameRate = VideoExportFrameRate.normalize(exportFrameRate)

        // Preflight selected sources before creating temporary assets or starting Transformer.
        fun verifyReadableSource(uri: Uri, label: String, allowedTypes: List<String>) {
            val mime = context.contentResolver.getType(uri)?.lowercase()
            require(mime != null && allowedTypes.any { mime.startsWith(it) }) {
                "$label has an unsupported or unknown media type. Please reselect a supported file."
            }
            val descriptor = context.contentResolver.openAssetFileDescriptor(uri, "r")
            requireNotNull(descriptor) { "$label could not be opened. Please reselect the file and try again." }
            descriptor.use { }
        }
        sceneMedia.forEachIndexed { index, uri ->
            verifyReadableSource(uri, "Scene ${index + 1}", listOf("image/", "video/"))
        }
        backgroundAudio?.let { verifyReadableSource(it, "Background audio", listOf("audio/")) }
        voiceoverAudio?.let { verifyReadableSource(it, "Voice-over", listOf("audio/")) }

        val titleFiles = mutableListOf<File>()
        val transitionFiles = mutableListOf<File>()
        val sceneTimelineDurationsMs = mutableListOf<Long>()
        fun titleMedia(text: String): EditedMediaItem {
            val titleDurationMs = titleDurationSeconds.coerceIn(2, 8) * 1000L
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
            titleFiles += file
            try {
                file.outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not create the title card image." }
                }
            } finally {
                bitmap.recycle()
            }
            val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(titleDurationMs).build()
            return EditedMediaItem.Builder(item).setFrameRate(frameRate).setRemoveAudio(true).build()
        }
        val editedItems = mutableListOf<EditedMediaItem>()
        var videoCursorMs = if (openingTitle.isNotBlank()) titleDurationSeconds.coerceIn(2, 8) * 1_000L else 0L
        fun blackGapMedia(durationMs: Long): EditedMediaItem {
            require(durationMs > 0L) { "Timeline gap must be positive." }
            val file = File(context.cacheDir, "nova_gap_${System.currentTimeMillis()}_${transitionFiles.size}.png")
            val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            try {
                Canvas(bitmap).drawColor(android.graphics.Color.BLACK)
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not create a timeline gap frame." } }
            } finally { bitmap.recycle() }
            transitionFiles += file
            val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(durationMs).build()
            return EditedMediaItem.Builder(item).setFrameRate(frameRate).setRemoveAudio(true).build()
        }
        if (openingTitle.isNotBlank()) editedItems += titleMedia(openingTitle)
        sceneMedia.forEachIndexed { index, uri ->
            val mime = context.contentResolver.getType(uri).orEmpty()
            val duration = sceneDurationsSeconds.getOrNull(index)?.coerceIn(2, 20) ?: imageDurationSeconds.coerceIn(2, 20)
            val isImage = mime.startsWith("image/")
            // Read video metadata once and reuse the same resolved duration for clipping and timeline math.
            val requestedDurationMs = duration * 1000L
            val sourceDurationMs = if (isImage) {
                null
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.takeIf { it > 0L }
                } catch (_: Exception) {
                    null
                } finally {
                    retriever.release()
                }
            }
            val clipStartMs = if (isImage) 0L else effectiveSceneStarts.getOrNull(index)?.coerceAtLeast(0L) ?: 0L
            val requestedClipEndMs = Math.addExact(clipStartMs, requestedDurationMs)
            val configuredClipEndMs = if (isImage) requestedClipEndMs
                else effectiveSceneEnds.getOrNull(index) ?: requestedClipEndMs
            val absoluteClipEndMs = if (isImage) requestedClipEndMs
                else minOf(configuredClipEndMs, requestedClipEndMs, sourceDurationMs ?: configuredClipEndMs)
            require(absoluteClipEndMs > clipStartMs) {
                "Scene ${index + 1} has an empty or out-of-range video clip segment."
            }
            val actualSceneDurationMs = if (isImage) requestedDurationMs else absoluteClipEndMs - clipStartMs
            val requestedTimelineStart = sceneTimelineStartsMs.getOrNull(index) ?: videoCursorMs
            val safeTimelineStart = maxOf(videoCursorMs, requestedTimelineStart)
            val placementGapMs = safeTimelineStart - videoCursorMs
            if (placementGapMs > 0L) {
                editedItems += blackGapMedia(placementGapMs)
                videoCursorMs = Math.addExact(videoCursorMs, placementGapMs)
            }
            val mediaItem = if (isImage) {
                MediaItem.Builder().setUri(uri).setImageDurationMs(actualSceneDurationMs).build()
            } else {
                val clipping = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clipStartMs)
                    .setEndPositionMs(absoluteClipEndMs)
                    .build()
                MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping).build()
            }
            sceneTimelineDurationsMs += actualSceneDurationMs
            val sceneBuilder = EditedMediaItem.Builder(mediaItem).setFrameRate(frameRate).setRemoveAudio(true)
            val dialogue = sceneDialogues.getOrNull(index).orEmpty()
            if (burnInSubtitles && dialogue.isNotBlank()) {
                val subtitleOverlay = SceneSubtitleOverlay(dialogue, actualSceneDurationMs, subtitleFontSizePx, subtitleBottomPaddingPx)
                sceneBuilder.setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(subtitleOverlay)))))
            }
            editedItems += sceneBuilder.build()
            videoCursorMs = Math.addExact(videoCursorMs, actualSceneDurationMs)
            val transition = sceneTransitions.getOrNull(index) ?: "Cut"
            val pauseMs = SceneTimeline.transitionPauseDurationMs(transition)
            if (pauseMs > 0L && index < sceneMedia.lastIndex) {
                val file = File(context.cacheDir, "nova_transition_${System.currentTimeMillis()}_${index}.png")
                val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(android.graphics.Color.BLACK)
                transitionFiles += file
                try {
                    file.outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Could not create the transition image." }
                    }
                } finally {
                    bitmap.recycle()
                }
                val transitionItem = MediaItem.Builder().setUri(Uri.fromFile(file)).setImageDurationMs(pauseMs).build()
                editedItems += EditedMediaItem.Builder(transitionItem).setFrameRate(frameRate).setRemoveAudio(true).build()
                videoCursorMs = Math.addExact(videoCursorMs, pauseMs)
            }
        }
        val titleDurationMs = titleDurationSeconds.coerceIn(2, 8) * 1000L
        val timelineDurationMs = Math.addExact(videoCursorMs, if (endingTitle.isNotBlank()) titleDurationMs else 0L)
        if (endingTitle.isNotBlank()) editedItems += titleMedia(endingTitle)
        require(timelineDurationMs > 0L) { "The scene reel has no usable timeline duration." }
        val audioClip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(0L)
            .setEndPositionMs(timelineDurationMs)
            .build()
        val sequences = mutableListOf(
            EditedMediaItemSequence.Builder(editedItems).build()
        )
        val overlayClips = editorTimeline?.clips
            ?.filter { it.track == TimelineTrack.VIDEO_OVERLAY_1 || it.track == TimelineTrack.VIDEO_OVERLAY_2 }
            ?.sortedWith(compareBy<TimelineClip> { it.track.ordinal }.thenBy { it.timelineStartMs }.thenBy { it.id })
            .orEmpty()
        overlayClips.forEachIndexed { index, clip ->
            val overlayUri = Uri.parse(clip.sourceUri)
            verifyReadableSource(overlayUri, "Video overlay ${index + 1}", listOf("video/"))
            val overlayDuration = MediaMetadataRetriever().run {
                try {
                    setDataSource(context, overlayUri)
                    extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally {
                    release()
                }
            } ?: throw IllegalArgumentException("Could not read video overlay ${index + 1} duration.")
            require(clip.sourceEndMs <= overlayDuration) {
                "Video overlay ${index + 1} source range exceeds the selected file duration."
            }
            require(clip.timelineEndMs <= timelineDurationMs) {
                "Video overlay ${index + 1} extends beyond the project duration."
            }
            val overlayRange = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(clip.sourceStartMs)
                .setEndPositionMs(clip.sourceEndMs)
                .build()
            val overlayItem = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(overlayUri).setClippingConfiguration(overlayRange).build()
            ).setFrameRate(frameRate).setRemoveAudio(true).build()
            val sequence = EditedMediaItemSequence.Builder(emptyList<EditedMediaItem>())
            if (clip.timelineStartMs > 0L) sequence.addGap(Math.multiplyExact(clip.timelineStartMs, 1_000L))
            sequence.addItem(overlayItem)
            val remainingMs = timelineDurationMs - clip.timelineEndMs
            if (remainingMs > 0L) sequence.addGap(Math.multiplyExact(remainingMs, 1_000L))
            sequences += sequence.build()
        }

        // Give every timeline audio clip its own sequence. Separate sequences may
        // overlap, while addGap keeps each clip at its exact timeline position.
        val audioMixPlan = editorTimeline?.let { AudioMixPlan.fromTimeline(it, timelineDurationMs) }
        val voiceoverWindows = audioMixPlan?.clipsOn(TimelineTrack.VOICEOVER)
            ?.map { it.timelineStartMs to it.timelineEndMs }
            .orEmpty()
            .ifEmpty { if (audioMixPlan?.clipsOn(TimelineTrack.VOICEOVER).isNullOrEmpty() && voiceoverAudio != null) listOf(0L to timelineDurationMs) else emptyList() }
        val musicDucking = if (automaticDuckingEnabled) AudioDuckingEnvelope(
            voiceoverWindows,
            duckGain = duckingGain.coerceIn(0f, 1f),
            attackMs = duckingAttackMs.coerceAtLeast(0L),
            releaseMs = duckingReleaseMs.coerceAtLeast(0L)
        ) else null
        audioMixPlan?.clips?.forEachIndexed { index, clip ->
            val sourceUri = Uri.parse(clip.sourceUri)
            verifyReadableSource(sourceUri, "Audio clip ${index + 1}", listOf("audio/"))
            val sourceDurationMs = MediaMetadataRetriever().run {
                try {
                    setDataSource(context, sourceUri)
                    extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally {
                    release()
                }
            } ?: throw IllegalArgumentException("Could not read the duration of audio clip ${index + 1}.")
            val sourceWindow = AudioSourceWindow.resolve(clip, sourceDurationMs, timelineDurationMs)
            val sourceRange = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(sourceWindow.sourceStartMs)
                .setEndPositionMs(sourceWindow.sourceEndMs)
                .build()
            val speedProvider = object : SpeedProvider {
                override fun getSpeed(presentationTimeUs: Long): Float = clip.playbackSpeed
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }
            @Suppress("DEPRECATION")
            val speedAudioProcessor = Effects.createExperimentalSpeedChangingEffect(speedProvider).first
            val envelope = AudioFadeEnvelope(
                durationMs = clip.durationMs,
                fadeInMs = clip.fadeInMs.coerceAtMost(clip.durationMs),
                fadeOutMs = clip.fadeOutMs.coerceAtMost(clip.durationMs)
            )
            val audioItem = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(sourceUri).setClippingConfiguration(sourceRange).build()
            ).setRemoveVideo(true)
                .setEffects(Effects(listOf(speedAudioProcessor, GainAudioProcessor(
                    clip.gain, envelope, clip.timelineStartMs,
                    if (clip.track == TimelineTrack.MUSIC) musicDucking else null
                )), emptyList()))
                .build()

            val audioSequence = EditedMediaItemSequence.Builder(emptyList<EditedMediaItem>())
            if (clip.timelineStartMs > 0L) audioSequence.addGap(Math.multiplyExact(clip.timelineStartMs, 1_000L))
            audioSequence.addItem(audioItem)
            val remainingMs = timelineDurationMs - clip.timelineEndMs
            if (remainingMs > 0L && !sourceWindow.loopToTimelineEnd) {
                audioSequence.addGap(Math.multiplyExact(remainingMs, 1_000L))
            }
            if (sourceWindow.loopToTimelineEnd) audioSequence.setIsLooping(true)
            sequences += audioSequence.build()
        }

        // Backwards-compatible single-file fallback for projects without clips
        // on the corresponding audio timeline track.
        val hasTimelineMusic = audioMixPlan?.clipsOn(TimelineTrack.MUSIC)?.isNotEmpty() == true
        val hasTimelineVoiceover = audioMixPlan?.clipsOn(TimelineTrack.VOICEOVER)?.isNotEmpty() == true
        if (!hasTimelineMusic && backgroundAudio != null) {
            val audioItem = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(backgroundAudio).setClippingConfiguration(audioClip).build()
            ).setRemoveVideo(true)
                .setEffects(Effects(listOf(GainAudioProcessor(
                    musicVolume.coerceIn(0f, 1f),
                    AudioFadeEnvelope.fromSeconds(timelineDurationMs, musicFadeInSeconds.coerceIn(0f, 8f), musicFadeOutSeconds.coerceIn(0f, 8f)),
                    0L, musicDucking
                )), emptyList()))
                .build()
            sequences += EditedMediaItemSequence.Builder(listOf(audioItem)).setIsLooping(true).build()
        }
        if (!hasTimelineVoiceover && voiceoverAudio != null) {
            val voiceItem = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(voiceoverAudio).setClippingConfiguration(audioClip).build()
            ).setRemoveVideo(true)
                .setEffects(Effects(listOf(GainAudioProcessor(voiceoverVolume.coerceIn(0f, 1f), AudioFadeEnvelope.fromSeconds(timelineDurationMs, voiceFadeInSeconds.coerceIn(0f, 5f), voiceFadeOutSeconds.coerceIn(0f, 5f)))), emptyList()))
                .build()
            sequences += EditedMediaItemSequence.Builder(listOf(voiceItem)).build()
        }
        val compositionBuilder = Composition.Builder(sequences)
        if (overlayClips.isNotEmpty()) {
            compositionBuilder.setVideoCompositorSettings(object : VideoCompositorSettings {
                override fun getOutputSize(inputSizes: List<Size>): Size =
                    inputSizes.firstOrNull() ?: Size(1280, 720)

                override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                    if (inputId == 0) return StaticOverlaySettings.Builder().build()
                    val clip = overlayClips.getOrNull(inputId - 1)
                        ?: return StaticOverlaySettings.Builder().build()
                    val timeMs = presentationTimeUs / 1_000L
                    val active = timeMs >= clip.timelineStartMs && timeMs < clip.timelineEndMs
                    val isTopTrack = clip.track == TimelineTrack.VIDEO_OVERLAY_1
                    return StaticOverlaySettings.Builder()
                        .setScale(clip.overlayScale, clip.overlayScale)
                        .setOverlayFrameAnchor(1f, 1f)
                        .setBackgroundFrameAnchor(clip.overlayAnchorX, if (isTopTrack) 0.86f else -0.86f)
                        .setAlphaScale(if (active) 1f else 0f)
                        .build()
                }
            })
        }
        val composition = compositionBuilder.build()
        val tempFile = File.createTempFile("nova_scene_reel_", ".mp4", context.cacheDir)
        // Media3 expects to create/write the destination itself.
        tempFile.delete()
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
            currentCoroutineContext().ensureActive()
            check(tempFile.isFile && tempFile.length() > 0L) {
                "Video export finished without producing an MP4 file."
            }
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val expectedBytes = tempFile.length()
                val copiedBytes = context.contentResolver.openOutputStream(output, "w")?.use { destination ->
                    tempFile.inputStream().use { source ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            destination.write(buffer, 0, count)
                            total += count
                        }
                        total
                    }.also { destination.flush() }
                } ?: throw IllegalStateException("Could not open the selected MP4 destination.")
                check(copiedBytes == expectedBytes) {
                    "MP4 copy was incomplete ($copiedBytes of $expectedBytes bytes). Please export again."
                }
            }
        } finally {
            tempFile.delete()
            titleFiles.forEach { it.delete() }
            transitionFiles.forEach { it.delete() }
        }
    }

}
