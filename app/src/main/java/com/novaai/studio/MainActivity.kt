package com.novaai.studio

import android.os.Bundle
import android.media.MediaMetadataRetriever
import android.Manifest
import android.app.Activity
import android.speech.RecognizerIntent
import android.net.Uri
import android.content.Intent
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipInputStream
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NovaAiApp() }
    }
}

private fun String.toAspectRatio(): Float? = when (this) {
    "9:16" -> 9f / 16f
    "16:9" -> 16f / 9f
    "1:1" -> 1f
    "4:5" -> 4f / 5f
    else -> null
}

private suspend fun importGeneratedVideoToGallery(
    context: android.content.Context,
    provider: VideoGenerationProvider,
    resultUrl: String,
    displayName: String
): Pair<Uri, Long> {
    require(resultUrl.startsWith("https://")) { "Generated video URL must use HTTPS." }
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NOVA AI/Generated")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
    }
    val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IllegalStateException("Could not create a Gallery video entry.")
    try {
        val copiedBytes = context.contentResolver.openOutputStream(uri)?.use { output ->
            provider.downloadTo(resultUrl, output)
        } ?: throw IllegalStateException("Could not open the Gallery video output.")
        require(copiedBytes > 0L) { "The generated video download was empty." }
        if (Build.VERSION.SDK_INT >= 29) {
            val ready = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, ready, null, null)
        }
        val retriever = MediaMetadataRetriever()
        val durationMs = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0L }
                ?: throw IllegalStateException("The saved MP4 duration could not be read.")
        } finally {
            retriever.release()
        }
        return uri to durationMs
    } catch (error: Exception) {
        context.contentResolver.delete(uri, null, null)
        throw error
    }
}

private fun sceneTimelineDurationMs(scene: ScenePlan): Long {
    val requested = scene.durationSeconds.coerceIn(2, 20) * 1_000L
    val end = scene.clipEndMs ?: Math.addExact(scene.clipStartMs, requested)
    return (end - scene.clipStartMs).coerceIn(1L, requested)
}

private data class SoundEffectClip(val id: String, val uri: String, val durationMs: Long, val startMs: Long = 0L, val gain: Float = 1f, val fadeInMs: Long = 0L, val fadeOutMs: Long = 0L)
private data class AudioEditorSnapshot(val audioLayersJson: String, val soundEffectsJson: String)
private data class VideoOverlayClip(val id: String, val uri: String, val durationMs: Long, val startMs: Long = 0L, val sourceStartMs: Long = 0L, val sourceEndMs: Long = durationMs, val track: TimelineTrack = TimelineTrack.VIDEO_OVERLAY_1, val scale: Float = 0.34f, val anchorX: Float = 0.90f, val anchorY: Float = 0.86f)
private data class AudioLayerClip(val id: String, val track: TimelineTrack, val uri: String, val durationMs: Long, val startMs: Long = 0L, val sourceStartMs: Long = 0L, val gain: Float = 1f, val sourceEndMs: Long = durationMs, val playbackSpeed: Float = 1f, val fadeInMs: Long = 0L, val fadeOutMs: Long = 0L)

private fun readVideoOverlays(raw: String?): List<VideoOverlayClip> = runCatching {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).mapNotNull { i ->
        val p = array.getJSONObject(i)
        val uri = p.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val duration = p.optLong("durationMs")
        val track = runCatching { TimelineTrack.valueOf(p.optString("track")) }.getOrNull()
        if (duration <= 0L || track !in listOf(TimelineTrack.VIDEO_OVERLAY_1, TimelineTrack.VIDEO_OVERLAY_2)) null
        else {
            val sourceStart = p.optLong("sourceStartMs").coerceIn(0L, duration - 1L)
            val sourceEnd = p.optLong("sourceEndMs", duration).coerceIn(sourceStart + 1L, duration)
            VideoOverlayClip(p.optString("id").ifBlank { "overlay_$i" }, uri, duration,
                p.optLong("startMs").coerceAtLeast(0L), sourceStart, sourceEnd, track!!,
                p.optDouble("scale", 0.34).toFloat().coerceIn(0.15f, 0.60f),
                p.optDouble("anchorX", 0.90).toFloat().coerceIn(-0.90f, 0.90f),
                p.optDouble("anchorY", if (track == TimelineTrack.VIDEO_OVERLAY_1) 0.86 else -0.86).toFloat().coerceIn(-0.90f, 0.90f))
        }
    }.take(40)
}.getOrDefault(emptyList())

private fun writeVideoOverlays(items: List<VideoOverlayClip>): String {
    val array = JSONArray()
    items.forEach { clip ->
        array.put(JSONObject().put("id", clip.id).put("uri", clip.uri).put("durationMs", clip.durationMs)
            .put("startMs", clip.startMs).put("sourceStartMs", clip.sourceStartMs)
            .put("sourceEndMs", clip.sourceEndMs).put("track", clip.track.name)
            .put("scale", clip.scale.toDouble()).put("anchorX", clip.anchorX.toDouble())
            .put("anchorY", clip.anchorY.toDouble()))
    }
    return array.toString()
}

private fun readAudioLayers(raw: String?): List<AudioLayerClip> = runCatching {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).mapNotNull { i ->
        val p = array.getJSONObject(i)
        val uri = p.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val duration = p.optLong("durationMs")
        val track = runCatching { TimelineTrack.valueOf(p.optString("track")) }.getOrNull()
        if (duration <= 0L || track !in listOf(TimelineTrack.MUSIC, TimelineTrack.VOICEOVER)) null else {
            val sourceStart = p.optLong("sourceStartMs").coerceIn(0L, duration - 1L)
            val sourceEnd = p.optLong("sourceEndMs", duration).coerceIn(sourceStart + 1L, duration)
            val speed = p.optDouble("playbackSpeed", 1.0).toFloat().coerceIn(0.25f, 4f)
            val playableMs = AudioLayerFadeSettings.timelineDurationMs(sourceStart, sourceEnd, speed)
            val fades = AudioLayerFadeSettings.fromRaw(p.optLong("fadeInMs"), p.optLong("fadeOutMs"), playableMs)
            AudioLayerClip(p.optString("id").ifBlank { "audio_$i" }, track!!, uri, duration, p.optLong("startMs").coerceAtLeast(0L), sourceStart, p.optDouble("gain", 1.0).toFloat().coerceIn(0f, 2f), sourceEnd, speed, fades.fadeInMs, fades.fadeOutMs)
        }
    }.take(MultiTrackTimeline.MAX_CLIPS)
}.getOrDefault(emptyList())

private fun writeAudioLayers(items: List<AudioLayerClip>): String {
    val array = JSONArray()
    items.forEach { p -> array.put(JSONObject().put("id", p.id).put("track", p.track.name).put("uri", p.uri).put("durationMs", p.durationMs).put("startMs", p.startMs).put("sourceStartMs", p.sourceStartMs).put("sourceEndMs", p.sourceEndMs).put("gain", p.gain.toDouble()).put("playbackSpeed", p.playbackSpeed.toDouble()).put("fadeInMs", p.fadeInMs).put("fadeOutMs", p.fadeOutMs)) }
    return array.toString()
}

private fun readSoundEffects(raw: String?): List<SoundEffectClip> = runCatching {
    val array = JSONArray(raw ?: "[]")
    (0 until array.length()).mapNotNull { i ->
        val p = array.getJSONObject(i)
        val uri = p.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val duration = p.optLong("durationMs")
        if (duration <= 0L) null else {
            val fades = SoundEffectFadeSettings.fromRaw(p.optLong("fadeInMs"), p.optLong("fadeOutMs"), duration)
            SoundEffectClip(p.optString("id").ifBlank { "sfx_$i" }, uri, duration, p.optLong("startMs").coerceAtLeast(0L), p.optDouble("gain", 1.0).toFloat().coerceIn(0f, 2f), fades.fadeInMs, fades.fadeOutMs)
        }
    }.take(MultiTrackTimeline.MAX_CLIPS)
}.getOrDefault(emptyList())

private fun writeSoundEffects(items: List<SoundEffectClip>): String {
    val array = JSONArray()
    items.forEach { p -> array.put(JSONObject().put("id", p.id).put("uri", p.uri).put("durationMs", p.durationMs).put("startMs", p.startMs).put("gain", p.gain.toDouble()).put("fadeInMs", p.fadeInMs).put("fadeOutMs", p.fadeOutMs)) }
    return array.toString()
}

private fun readVideoDurationMs(context: android.content.Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { it > 0L } ?: error("Video duration could not be read")
    } finally { retriever.release() }
}

private fun readAudioDurationMs(context: android.content.Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try { retriever.setDataSource(context, uri); retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0L } ?: error("Audio duration could not be read") } finally { retriever.release() }
}

private data class ScenePlan(val title: String, val visual: String, val action: String, val dialogue: String, val mediaUri: String? = null, val durationSeconds: Int = 5, val transitionAfter: String = "Cut", val clipStartMs: Long = 0L, val clipEndMs: Long? = null, val timelineStartMs: Long? = null)

private fun buildProjectExportTimeline(
    scenes: List<ScenePlan>,
    musicUri: Uri?,
    voiceoverUri: Uri?,
    openingTitle: String,
    endingTitle: String,
    titleDurationSeconds: Int,
    musicGain: Float,
    voiceoverGain: Float,
    audioLayers: List<AudioLayerClip> = emptyList(),
    soundEffects: List<SoundEffectClip> = emptyList(),
    videoOverlays: List<VideoOverlayClip> = emptyList()
): MultiTrackTimeline {
    if (scenes.isEmpty()) return MultiTrackTimeline()
    val durations = scenes.map(::sceneTimelineDurationMs)
    val titleDurationMs = titleDurationSeconds.coerceIn(2, 8) * 1_000L
    val openingMs = if (openingTitle.isNotBlank()) titleDurationMs else 0L
    val endingMs = if (endingTitle.isNotBlank()) titleDurationMs else 0L
    val transitions = scenes.map { it.transitionAfter }
    val slots = PlacedSceneTimeline.buildSceneSlots(durations, transitions, openingMs, scenes.map { it.timelineStartMs })
    val fullDuration = PlacedSceneTimeline.calculateTotalDurationMs(slots, endingMs)
    val base = ProjectTimelineFactory.build(
        scenes = scenes.map { ProjectTimelineScene(it.mediaUri.orEmpty(), it.clipStartMs) },
        sceneSlots = slots,
        musicUri = musicUri?.toString(),
        voiceoverUri = voiceoverUri?.toString(),
        durationMs = fullDuration,
        musicGain = musicGain,
        voiceoverGain = voiceoverGain
    )
    val withAudioLayers = audioLayers.fold(base) { timeline, clip ->
        val sourceStart = clip.sourceStartMs.coerceIn(0L, clip.durationMs - 1L)
        val start = clip.startMs.coerceIn(0L, (fullDuration - 1L).coerceAtLeast(0L))
        val sourceEnd = minOf(clip.sourceEndMs, sourceStart + ((fullDuration - start).coerceAtLeast(0L) * clip.playbackSpeed).toLong())
        if (fullDuration <= start || sourceEnd <= sourceStart) timeline else {
            val playableMs = AudioLayerFadeSettings.timelineDurationMs(sourceStart, sourceEnd, clip.playbackSpeed)
            val fades = AudioLayerFadeSettings.fromRaw(clip.fadeInMs, clip.fadeOutMs, minOf(playableMs, fullDuration - start))
            timeline.add(TimelineClip(clip.id, clip.track, clip.uri, start, sourceStart, sourceEnd, playbackSpeed = clip.playbackSpeed, gain = clip.gain, fadeInMs = fades.fadeInMs, fadeOutMs = fades.fadeOutMs))
        }
    }
    val withSoundEffects = soundEffects.fold(withAudioLayers) { timeline, effect ->
        val start = effect.startMs.coerceIn(0L, (fullDuration - 1L).coerceAtLeast(0L))
        val sourceEnd = minOf(effect.durationMs, (fullDuration - start).coerceAtLeast(0L))
        if (fullDuration <= start || sourceEnd <= 0L) timeline else
            timeline.add(TimelineClip(effect.id, TimelineTrack.SOUND_EFFECT, effect.uri, start, 0L, sourceEnd, gain = effect.gain, fadeInMs = effect.fadeInMs.coerceAtMost(sourceEnd), fadeOutMs = effect.fadeOutMs.coerceAtMost(sourceEnd)))
    }
    return videoOverlays.fold(withSoundEffects) { timeline, clip ->
        val start = clip.startMs.coerceAtLeast(0L)
        val sourceStart = clip.sourceStartMs.coerceIn(0L, clip.durationMs - 1L)
        val sourceEnd = clip.sourceEndMs.coerceIn(sourceStart + 1L, clip.durationMs)
        if (start >= fullDuration) timeline else {
            val cappedEnd = minOf(sourceEnd, sourceStart + (fullDuration - start))
            if (cappedEnd <= sourceStart) timeline else timeline.add(TimelineClip(clip.id, clip.track, clip.uri, start, sourceStart, cappedEnd, overlayScale = clip.scale, overlayAnchorX = clip.anchorX, overlayAnchorY = clip.anchorY))
        }
    }
}

private data class SavedProject(val id: Long, val name: String, val prompt: String, val scenes: List<ScenePlan>, val aiText: String, val selectedMedia: List<String> = emptyList(), val backgroundAudioUri: String? = null, val voiceoverAudioUri: String? = null, val openingTitle: String = "", val endingTitle: String = "", val titleDurationSeconds: Int = 3, val voiceText: String = "")
private data class BundleCheck(val files: Int, val errors: List<String>, val warnings: List<String>)

private fun extractAssistantFiles(response: String): Map<String, String> {
    val marker = Regex("(?s)<<<FILE:\\s*(.*?)>>>\\s*\\n(.*?)<<<END_FILE>>>")
    val files = linkedMapOf<String, String>()
    marker.findAll(response).forEach { match ->
        val rawPath = match.groupValues[1].trim().replace('\\', '/')
        val segments = rawPath.split('/')
        val safe = rawPath.isNotBlank() && !rawPath.startsWith("/") &&
            !rawPath.matches(Regex("^[A-Za-z]:.*")) && segments.none { it == ".." || it.isBlank() } &&
            rawPath.length <= 180
        require(safe) { "Unsafe project path rejected: $rawPath" }
        require(!files.containsKey(rawPath)) { "Duplicate project path: $rawPath" }
        files[rawPath] = match.groupValues[2].trimEnd() + "\n"
    }
    if (files.isEmpty() && response.isNotBlank()) files["README_NOVA_OUTPUT.txt"] = response
    return files
}

private fun checkAssistantBundle(response: String): BundleCheck {
    val marker = Regex("(?s)<<<FILE:\\s*(.*?)>>>\\s*\\n(.*?)<<<END_FILE>>>")
    val matches = marker.findAll(response).toList()
    val errors = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    val paths = mutableSetOf<String>()
    var totalBytes = 0L
    matches.forEachIndexed { index, match ->
        val path = match.groupValues[1].trim().replace('\\', '/')
        val content = match.groupValues[2]
        val segments = path.split('/')
        if (path.isBlank() || path.startsWith("/") || path.matches(Regex("^[A-Za-z]:.*")) ||
            segments.any { it.isBlank() || it == ".." } || path.length > 180) {
            errors += "File ${index + 1}: unsafe or invalid relative path."
        }
        if (!paths.add(path)) errors += "Duplicate path: $path"
        if (content.isBlank()) warnings += "Empty file: $path"
        totalBytes += content.toByteArray(Charsets.UTF_8).size
        if (Regex("(?m)\\b(TODO|FIXME|IMPLEMENT ME)\\b").containsMatchIn(content)) {
            warnings += "Placeholder marker found in $path."
        }
    }
    if (matches.size > 50) errors += "Project has more than 50 files; split it into smaller bundles."
    if (totalBytes > 2_000_000L) errors += "Project source exceeds the 2 MB export safety limit."
    if (matches.isEmpty() && response.isNotBlank()) warnings += "No file markers found; export will contain one README text file."
    if (matches.isEmpty() && response.isBlank()) errors += "There is no assistant response to export."
    if (matches.isNotEmpty() && !paths.any { it.substringAfterLast('/').equals("README.md", true) }) {
        warnings += "README.md is missing; ask NOVA to include setup and build instructions."
    }
    return BundleCheck(matches.size.coerceAtLeast(if (response.isNotBlank() && matches.isEmpty()) 1 else 0), errors.distinct(), warnings.distinct())
}



private fun readProjectZip(input: InputStream): Map<String, String> {
    val files = linkedMapOf<String, String>()
    var totalBytes = 0L
    ZipInputStream(input).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
            if (!entry.isDirectory) {
                val path = entry.name.replace('\\', '/')
                val parts = path.split('/')
                require(path.isNotBlank() && !path.startsWith("/") &&
                    !path.matches(Regex("^[A-Za-z]:.*")) &&
                    parts.none { it.isBlank() || it == "." || it == ".." } &&
                    path.length <= 180) { "Unsafe ZIP entry rejected: $path" }
                require(!files.containsKey(path)) { "Duplicate ZIP entry: $path" }
                require(files.size < 50) { "Project ZIP exceeds the 50-file limit." }
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    totalBytes += count
                    require(totalBytes <= 2_000_000L) { "Project ZIP expands beyond the 2 MB safety limit." }
                    output.write(buffer, 0, count)
                }
                val content = output.toByteArray().toString(Charsets.UTF_8)
                files[path] = content
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }
    }
    require(files.isNotEmpty()) { "The selected ZIP contains no files." }
    return files
}

private fun inspectAndroidProject(files: Map<String, String>): List<String> {
    val report = mutableListOf<String>()
    if (files.isEmpty()) return listOf("ERROR • No project files loaded. Open a multi-file Android project in NOVA Code Lab first.")
    val paths = files.keys.map { it.replace('\\', '/') }
    fun fileEnding(vararg names: String): String? = files.entries.firstOrNull { (path, _) -> names.any { path.equals(it, true) } }?.value
    val settings = fileEnding("settings.gradle", "settings.gradle.kts")
    val rootBuild = fileEnding("build.gradle", "build.gradle.kts")
    val appBuild = fileEnding("app/build.gradle", "app/build.gradle.kts")
    val manifest = fileEnding("app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")
    val kotlinFiles = files.filterKeys { it.endsWith(".kt", true) }
    val javaFiles = files.filterKeys { it.endsWith(".java", true) }
    val xmlFiles = files.filterKeys { it.endsWith(".xml", true) }
    if (settings == null) report += "ERROR • Missing settings.gradle or settings.gradle.kts."
    else {
        report += "PASS • Gradle settings file found."
        if (!Regex("include\\s*\\(?[^\\n]*app", RegexOption.IGNORE_CASE).containsMatchIn(settings)) report += "WARNING • Could not confirm that the app module is included in Gradle settings."
    }
    if (rootBuild == null) report += "WARNING • Root build.gradle(.kts) not found; project may use another build layout."
    else report += "PASS • Root Gradle build file found."
    if (appBuild == null) report += "ERROR • Missing app/build.gradle or app/build.gradle.kts."
    else {
        report += "PASS • App module Gradle file found."
        if (!Regex("com\\.android\\.application").containsMatchIn(appBuild)) report += "WARNING • Android application plugin was not detected in app Gradle configuration."
        if (!Regex("applicationId\\s*=\\s*[\"']").containsMatchIn(appBuild)) report += "WARNING • applicationId was not detected; verify the Android package configuration."
        if (!Regex("compileSdk").containsMatchIn(appBuild)) report += "WARNING • compileSdk was not detected."
        if (!Regex("minSdk").containsMatchIn(appBuild)) report += "WARNING • minSdk was not detected."
    }
    if (manifest == null) report += "ERROR • AndroidManifest.xml not found in the app module."
    else {
        report += "PASS • Android manifest found."
        if (!Regex("<application").containsMatchIn(manifest)) report += "ERROR • Manifest has no application element."
        if (!Regex("<activity").containsMatchIn(manifest)) report += "WARNING • No activity declaration found in manifest."
        if (!Regex("android.intent.action.MAIN").containsMatchIn(manifest) || !Regex("android.intent.category.LAUNCHER").containsMatchIn(manifest)) report += "WARNING • No standard launcher activity intent filter detected."
        val targetSdk = Regex("""targetSdk(?:Version)?\s*[= ]\s*["']?(\d+)""").find(appBuild.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val componentBlocks = Regex(
            """(?is)<(activity|activity-alias|service|receiver|provider)\b[^>]*(?:/>|>.*?</\1\s*>)"""
        ).findAll(manifest).map { it.value }.toList()
        if (targetSdk != null && targetSdk >= 31) {
            val missingExported = componentBlocks.filter { component ->
                Regex("""<intent-filter\b""", RegexOption.IGNORE_CASE).containsMatchIn(component) &&
                    !Regex("""android:exported\s*=\s*["'](true|false)["']""", RegexOption.IGNORE_CASE).containsMatchIn(component)
            }
            if (missingExported.isNotEmpty()) {
                report += "ERROR • Android 12+ target detected, but ${missingExported.size} manifest component(s) with intent filters are missing android:exported."
            } else {
                report += "PASS • Android 12+ manifest exported attributes checked for components with intent filters."
            }

        val componentDetails = componentBlocks.mapNotNull { block ->
            val opening = Regex("""(?is)^<(activity|activity-alias|service|receiver|provider)\b([^>]*)""").find(block)
                ?: return@mapNotNull null
            val type = opening.groupValues[1].lowercase(Locale.ROOT)
            val attributes = opening.groupValues[2]
            val name = Regex("""android:name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(attributes)?.groupValues?.get(1)
            val exported = Regex("""android:exported\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(attributes)?.groupValues?.get(1)
            Triple(type, name, exported)
        }
        val duplicateComponents = componentDetails.mapNotNull { (type, name, _) ->
            name?.let { "$type:$it" }
        }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (duplicateComponents.isNotEmpty()) {
            report += "WARNING • Duplicate manifest component declaration(s): ${duplicateComponents.take(6).joinToString()}."
        }
        val invalidExported = componentDetails.filter { (_, _, value) ->
            value != null && !value.equals("true", true) && !value.equals("false", true)
        }
        if (invalidExported.isNotEmpty()) {
            report += "ERROR • ${invalidExported.size} manifest component(s) have an invalid android:exported value; use true or false."
        }
        val launcherComponents = componentBlocks.filter { block ->
            Regex("""android.intent.action.MAIN""", RegexOption.IGNORE_CASE).containsMatchIn(block) &&
                Regex("""android.intent.category.LAUNCHER""", RegexOption.IGNORE_CASE).containsMatchIn(block)
        }
        val launcherNotExported = launcherComponents.filter { block ->
            val value = Regex("""android:exported\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.get(1)
            !value.equals("true", true)
        }
        if (launcherNotExported.isNotEmpty()) {
            report += "ERROR • Launcher component(s) must declare android:exported=\"true\" to be launchable."
        } else if (launcherComponents.isNotEmpty()) {
            report += "PASS • Launcher component is explicitly exported."
        }
        val declaredPermissions = Regex("""<uses-permission(?:-sdk-\d+)?\b[^>]*android:name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(manifest).map { it.groupValues[1] }.toList()
        val duplicatePermissions = declaredPermissions.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (duplicatePermissions.isNotEmpty()) {
            report += "WARNING • Duplicate permission declaration(s): ${duplicatePermissions.take(8).joinToString()}."
        } else if (declaredPermissions.isNotEmpty()) {
            report += "PASS • Manifest permission declarations contain no duplicates."
        }
        }
    }
    if (kotlinFiles.isEmpty() && javaFiles.isEmpty()) report += "ERROR • No Kotlin or Java source files found."
    else report += "PASS • Found ${kotlinFiles.size} Kotlin and ${javaFiles.size} Java source file(s)."
    if (xmlFiles.isEmpty()) {
        report += "INFO • No XML resource files were included in this workspace."
    } else {
        var validXml = 0
        xmlFiles.forEach { (path, content) ->
            try {
                val parser = android.util.Xml.newPullParser()
                parser.setInput(java.io.StringReader(content))
                while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) { }
                validXml++
            } catch (e: Exception) {
                report += "ERROR • XML parse failed in $path: ${e.message?.take(140) ?: "malformed XML"}"
            }
        }
        report += if (validXml == xmlFiles.size) "PASS • All ${xmlFiles.size} XML file(s) are well-formed." else "WARNING • ${xmlFiles.size - validXml} of ${xmlFiles.size} XML file(s) need correction."
    }
    xmlFiles.forEach { (path, content) ->
        val declaredIds = Regex("""@\+id/([A-Za-z_][A-Za-z0-9_]*)""").findAll(content)
            .map { it.groupValues[1] }.toList()
        val duplicates = declaredIds.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (duplicates.isNotEmpty()) {
            report += "WARNING • Duplicate view ID declaration(s) in $path: ${duplicates.take(8).joinToString()}."
        }
    }
    val resourceFiles = files.keys.filter { it.contains("/src/main/res/") }
    val invalidResourceNames = resourceFiles.filter { path ->
        val name = path.substringAfterLast('/').substringBeforeLast('.')
        !name.matches(Regex("[a-z0-9_]+")) || name.firstOrNull()?.isDigit() == true
    }
    if (invalidResourceNames.isNotEmpty()) report += "WARNING • Android resource filenames should use lowercase letters, digits and underscores: ${invalidResourceNames.take(5).joinToString()}"
    val wrapperFiles = paths.filter { it.endsWith("gradlew") || it.endsWith("gradle-wrapper.properties") }
    if (wrapperFiles.any { it.endsWith("gradlew") } && wrapperFiles.any { it.endsWith("gradle-wrapper.properties") }) {
        report += "PASS • Gradle wrapper scripts and properties are present."
    } else {
        report += "WARNING • Gradle wrapper files are incomplete or missing; a build machine may need a compatible Gradle installation."
    }
    val sourceFiles = kotlinFiles + javaFiles
    sourceFiles.forEach { (path, content) ->
        if (content.isBlank()) report += "WARNING • Empty source file: $path"
        val packageName = Regex("""(?m)^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)""").find(content)?.groupValues?.get(1)
        val sourceRoot = if (path.contains("/src/main/java/")) "/src/main/java/" else null
        if (packageName != null && sourceRoot != null) {
            val relativeDirectory = path.substringAfter(sourceRoot).substringBeforeLast('/', "")
            val expectedDirectory = packageName.replace('.', '/')
            if (relativeDirectory.isNotBlank() && relativeDirectory != expectedDirectory) {
                report += "WARNING • Package/path mismatch in $path (declares $packageName)."
            }
        }
    }
    val dynamicVersions = Regex("""(?m)(implementation|api|runtimeOnly|testImplementation)\s*\(?\s*["'][^"']+:[^"']+:[^"']*\+["']""")
    if (dynamicVersions.containsMatchIn(appBuild.orEmpty())) {
        report += "WARNING • A dynamic '+' dependency version was detected; pin a fixed version for reproducible builds."
    }
    val declaredTypes = mutableMapOf<String, MutableList<String>>()
    sourceFiles.forEach { (path, content) ->
        val packageName = Regex("(?m)^\\s*package\\s+([A-Za-z_][A-Za-z0-9_.]*)").find(content)?.groupValues?.get(1).orEmpty()
        val typePattern = Regex("""(?m)^\s*(?:(?:public|private|protected|internal|abstract|final|open|sealed|data|enum|annotation)\s+)*(?:class|interface|object)\s+([A-Za-z_][A-Za-z0-9_]*)""")
        typePattern.findAll(content).forEach { match ->
            val key = packageName + "." + match.groupValues[1]
            declaredTypes.getOrPut(key) { mutableListOf() }.add(path)
        }
    }
    val duplicateTypes = declaredTypes.filterValues { it.size > 1 }
    duplicateTypes.forEach { (type, locations) ->
        report += "WARNING • Duplicate type declaration '" + type + "' found in: " + locations.joinToString() + "."
    }
    val allSource = (kotlinFiles.values + javaFiles.values).joinToString("\n")
    val secretPatterns = listOf(
        Regex("""(?i)\bsk-[A-Za-z0-9_-]{20,}\b"""),
        Regex("""(?i)(api[_-]?key|secret[_-]?key|access[_-]?token)\s*[:=]\s*["'][^"']{16,}["']""")
    )
    val exposedSecretCount = secretPatterns.sumOf { pattern -> pattern.findAll(allSource).count() }
    if (exposedSecretCount > 0) report += "ERROR • Possible hard-coded credential(s) detected in source code ($exposedSecretCount match(es)); move secrets to secure configuration and rotate exposed keys."
    if (allSource.contains("TODO") || allSource.contains("FIXME")) report += "WARNING • TODO/FIXME markers remain in source files."
    if (allSource.contains("fun main(") && manifest != null) report += "INFO • A main() function was found; confirm the Android launcher Activity is also implemented."
    val unsafe = paths.filter { it.startsWith("/") || it.split('/').any { part -> part == ".." || part.isBlank() } }
    if (unsafe.isNotEmpty()) report += "ERROR • Unsafe project paths detected: ${unsafe.size}."
    val totalBytes = files.values.sumOf { it.toByteArray(Charsets.UTF_8).size }
    report += "INFO • Source package size: ${totalBytes / 1024} KB across ${files.size} file(s)."
    val errorCount = report.count { it.startsWith("ERROR •") }
    val warningCount = report.count { it.startsWith("WARNING •") }
    val passCount = report.count { it.startsWith("PASS •") }
    report.add(0, "SUMMARY • $errorCount error(s), $warningCount warning(s), $passCount passed check(s).")
    report += "LIMITATION • This is static inspection only. It does not run Gradle, compile code, resolve dependencies, execute tests, or install an APK."
    return report
}

data class AssistantMessage(val role: String, val content: String)
private fun readAssistantHistory(raw: String?): List<AssistantMessage> =
    AssistantHistoryStore.decode(raw)

private fun writeAssistantHistory(messages: List<AssistantMessage>): String =
    AssistantHistoryStore.encode(messages)

private data class CharacterProfile(val id: Long, val name: String, val description: String, val imageUri: String? = null)
private fun readCharacters(raw: String?): List<CharacterProfile> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val a = JSONArray(raw)
        (0 until a.length()).map { i ->
            val p = a.getJSONObject(i)
            CharacterProfile(p.optLong("id"), p.optString("name"), p.optString("description"), p.optString("imageUri").takeIf { it.isNotBlank() })
        }
    } catch (_: Exception) { emptyList() }
}
private fun writeCharacters(items: List<CharacterProfile>): String {
    val a = JSONArray()
    items.forEach { p -> a.put(JSONObject().put("id", p.id).put("name", p.name).put("description", p.description).put("imageUri", p.imageUri ?: "")) }
    return a.toString()
}
private fun readProjects(raw: String?): List<SavedProject> {
    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val array = JSONArray(raw)
        (0 until array.length()).map { i ->
            val p = array.getJSONObject(i)
            val sceneArray = p.optJSONArray("scenes") ?: JSONArray()
            val scenes = (0 until sceneArray.length()).map { j ->
                val s = sceneArray.getJSONObject(j)
                ScenePlan(s.optString("title"), s.optString("visual"), s.optString("action"), s.optString("dialogue"), s.optString("mediaUri").takeIf { it.isNotBlank() }, s.optInt("durationSeconds", 5).coerceIn(2, 20), s.optString("transitionAfter", "Cut").takeIf { it in listOf("Cut", "Black pause 0.4s", "Black pause 0.8s") } ?: "Cut", s.optLong("clipStartMs", 0L).coerceAtLeast(0L), s.optLong("clipEndMs", -1L).takeIf { it > 0L }, s.optLong("timelineStartMs", -1L).takeIf { it >= 0L })
            }
            val mediaArray = p.optJSONArray("selectedMedia") ?: JSONArray()
            val media = (0 until mediaArray.length()).mapNotNull { mediaArray.optString(it).takeIf { value -> value.isNotBlank() } }
            SavedProject(
                p.optLong("id"), p.optString("name"), p.optString("prompt"), scenes, p.optString("aiText"),
                media, p.optString("backgroundAudioUri").takeIf { it.isNotBlank() },
                p.optString("voiceoverAudioUri").takeIf { it.isNotBlank() },
                p.optString("openingTitle"), p.optString("endingTitle"),
                p.optInt("titleDurationSeconds", 3).coerceIn(1, 10), p.optString("voiceText")
            )
        }
    } catch (_: Exception) { emptyList() }
}
private fun writeProjects(projects: List<SavedProject>): String {
    val array = JSONArray()
    projects.forEach { p ->
        val scenes = JSONArray()
        p.scenes.forEach { s -> scenes.put(JSONObject().put("title", s.title).put("visual", s.visual).put("action", s.action).put("dialogue", s.dialogue).put("mediaUri", s.mediaUri ?: "").put("durationSeconds", s.durationSeconds.coerceIn(2, 20)).put("transitionAfter", s.transitionAfter).put("clipStartMs", s.clipStartMs.coerceAtLeast(0L)).put("clipEndMs", s.clipEndMs ?: -1L).put("timelineStartMs", s.timelineStartMs ?: -1L)) }
        val media = JSONArray()
        p.selectedMedia.forEach { media.put(it) }
        array.put(JSONObject().put("id", p.id).put("name", p.name).put("prompt", p.prompt)
            .put("scenes", scenes).put("aiText", p.aiText).put("selectedMedia", media)
            .put("backgroundAudioUri", p.backgroundAudioUri ?: "").put("voiceoverAudioUri", p.voiceoverAudioUri ?: "")
            .put("openingTitle", p.openingTitle).put("endingTitle", p.endingTitle)
            .put("titleDurationSeconds", p.titleDurationSeconds.coerceIn(1, 10)).put("voiceText", p.voiceText))
    }
    return array.toString()
}

@Composable
private fun NovaAiApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("nova_ai_workspace", android.content.Context.MODE_PRIVATE) }
    var prompt by rememberSaveable { mutableStateOf(prefs.getString("last_prompt", "") ?: "") }
    var selected by rememberSaveable { mutableStateOf("Story Studio") }
    var plan by remember { mutableStateOf<List<ScenePlan>>(emptyList()) }
    var editHistory by remember { mutableStateOf(EditHistory<List<ScenePlan>>()) }
    fun applySceneEdit(updated: List<ScenePlan>) {
        if (updated != plan) {
            editHistory = editHistory.record(plan)
            plan = updated
        }
    }
    fun undoSceneEdit() {
        val result = editHistory.undo(plan) ?: return
        plan = result.first
        editHistory = result.second
    }
    fun redoSceneEdit() {
        val result = editHistory.redo(plan) ?: return
        plan = result.first
        editHistory = result.second
    }
    var projects by remember { mutableStateOf(readProjects(prefs.getString("projects_json", "[]"))) }
    var activeProjectId by rememberSaveable { mutableStateOf<Long?>(null) }
    var projectNotice by rememberSaveable { mutableStateOf("") }
    var subtitleNotice by rememberSaveable { mutableStateOf("") }
    var heroName by rememberSaveable { mutableStateOf(prefs.getString("hero_name", "") ?: "") }
    var heroDescription by rememberSaveable { mutableStateOf(prefs.getString("hero_description", "") ?: "") }
    var savedCharacter by rememberSaveable { mutableStateOf(prefs.getString("saved_character", "") ?: "") }
    var characterImageUri by rememberSaveable { mutableStateOf(prefs.getString("character_image_uri", "") ?: "") }
    var imageModel by rememberSaveable { mutableStateOf((prefs.getString("image_model", null)?.takeUnless { it == "gpt-image-1" }) ?: "gpt-image-2.5-sunburst") }
    var imagePrompt by rememberSaveable { mutableStateOf("") }
    var imageStatus by rememberSaveable { mutableStateOf("Ready. Image generation may incur provider charges.") }
    var imageBusy by remember { mutableStateOf(false) }
    var confirmImageGeneration by remember { mutableStateOf(false) }
    var confirmSceneImageIndex by remember { mutableStateOf<Int?>(null) }
    var sceneImageStatus by rememberSaveable { mutableStateOf("Generated scene images will be assigned directly to their timeline scenes.") }
    var characters by remember { mutableStateOf(readCharacters(prefs.getString("characters_json", "[]"))) }
    var selectedCharacterName by rememberSaveable { mutableStateOf(prefs.getString("selected_character_name", "") ?: "") }
    var characterMenuOpen by remember { mutableStateOf(false) }
    var allowPaid by rememberSaveable { mutableStateOf(false) }
    var autoModel by rememberSaveable { mutableStateOf(true) }
    var endpoint by rememberSaveable { mutableStateOf(prefs.getString("api_endpoint", "https://api.openai.com/v1") ?: "https://api.openai.com/v1") }
    var model by rememberSaveable { mutableStateOf(prefs.getString("api_model", "") ?: "") }
    var apiKey by remember { mutableStateOf(SecureCredentialStore.read(context).orEmpty()) }
    var aiResult by rememberSaveable { mutableStateOf("") }
    var aiStatus by rememberSaveable { mutableStateOf("Not connected — enter a compatible provider's details.") }
    var busy by remember { mutableStateOf(false) }
    var voiceText by rememberSaveable { mutableStateOf("") }
    var sceneCountText by rememberSaveable { mutableStateOf("20") }
    var selectedMedia by remember { mutableStateOf<List<Uri>>(try { val saved = JSONArray(prefs.getString("selected_media", "[]") ?: "[]"); (0 until saved.length()).mapNotNull { saved.optString(it).takeIf { v -> v.isNotBlank() }?.let(Uri::parse) } } catch (_: Exception) { emptyList() }) }
    var backgroundAudioUri by remember { mutableStateOf(prefs.getString("background_audio_uri", null)?.takeIf { it.isNotBlank() }?.let(Uri::parse)) }
    var voiceoverAudioUri by remember { mutableStateOf(prefs.getString("voiceover_audio_uri", null)?.takeIf { it.isNotBlank() }?.let(Uri::parse)) }
    var soundEffects by remember { mutableStateOf(readSoundEffects(prefs.getString("sound_effects_json", "[]"))) }
    var audioLayers by remember { mutableStateOf(readAudioLayers(prefs.getString("audio_layers_json", "[]"))) }
    var videoOverlays by remember { mutableStateOf(readVideoOverlays(prefs.getString("video_overlays_json", "[]"))) }
    var videoOverlayNotice by rememberSaveable { mutableStateOf("Add video clips as picture-in-picture overlays on two independent tracks.") }
    var audioLayerNotice by rememberSaveable { mutableStateOf("Import multiple music and voice-over clips; each gets its own timeline position and gain.") }
    var audioEditHistory by remember { mutableStateOf(EditHistory<AudioEditorSnapshot>()) }
    fun audioSnapshot() = AudioEditorSnapshot(writeAudioLayers(audioLayers), writeSoundEffects(soundEffects))
    fun recordAudioEdit() { audioEditHistory = audioEditHistory.record(audioSnapshot()) }
    var activeAudioSliderEdits by remember { mutableStateOf(setOf<String>()) }
    fun beginAudioSliderEdit(key: String) {
        if (key !in activeAudioSliderEdits) {
            recordAudioEdit()
            activeAudioSliderEdits = activeAudioSliderEdits + key
        }
    }
    fun finishAudioSliderEdit(key: String) {
        activeAudioSliderEdits = activeAudioSliderEdits - key
    }
    fun undoAudioEdit() {
        val result = audioEditHistory.undo(audioSnapshot()) ?: return
        audioLayers = readAudioLayers(result.first.audioLayersJson)
        soundEffects = readSoundEffects(result.first.soundEffectsJson)
        audioEditHistory = result.second
        prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).putString("sound_effects_json", writeSoundEffects(soundEffects)).apply()
        audioLayerNotice = "Audio edit undone."
    }
    fun redoAudioEdit() {
        val result = audioEditHistory.redo(audioSnapshot()) ?: return
        audioLayers = readAudioLayers(result.first.audioLayersJson)
        soundEffects = readSoundEffects(result.first.soundEffectsJson)
        audioEditHistory = result.second
        prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).putString("sound_effects_json", writeSoundEffects(soundEffects)).apply()
        audioLayerNotice = "Audio edit restored."
    }
    var soundEffectNotice by rememberSaveable { mutableStateOf("Add impact, ambience or transition sounds.") }
    var musicVolume by remember { mutableFloatStateOf(prefs.getFloat("music_volume", 0.22f).coerceIn(0f, 1f)) }
    var voiceoverVolume by remember { mutableFloatStateOf(prefs.getFloat("voiceover_volume", 1f).coerceIn(0f, 1f)) }
    var automaticDuckingEnabled by rememberSaveable { mutableStateOf(prefs.getBoolean("automatic_ducking_enabled", true)) }
    var duckingGain by remember { mutableFloatStateOf(prefs.getFloat("ducking_gain", 0.35f).coerceIn(0f, 1f)) }
    var duckingAttackMs by remember { mutableFloatStateOf(prefs.getFloat("ducking_attack_ms", 120f).coerceIn(0f, 1000f)) }
    var duckingReleaseMs by remember { mutableFloatStateOf(prefs.getFloat("ducking_release_ms", 280f).coerceIn(0f, 2000f)) }
    var musicFadeInSeconds by remember { mutableFloatStateOf(prefs.getFloat("music_fade_in_seconds", 1.2f).coerceIn(0f, 8f)) }
    var musicFadeOutSeconds by remember { mutableFloatStateOf(prefs.getFloat("music_fade_out_seconds", 2f).coerceIn(0f, 8f)) }
    var voiceFadeInSeconds by remember { mutableFloatStateOf(prefs.getFloat("voice_fade_in_seconds", 0.15f).coerceIn(0f, 5f)) }
    var voiceFadeOutSeconds by remember { mutableFloatStateOf(prefs.getFloat("voice_fade_out_seconds", 0.35f).coerceIn(0f, 5f)) }
    var openingTitle by rememberSaveable { mutableStateOf(prefs.getString("opening_title", "") ?: "") }
    var endingTitle by rememberSaveable { mutableStateOf(prefs.getString("ending_title", "") ?: "") }
    var titleDurationText by rememberSaveable { mutableStateOf("3") }
    var selectedLanguageTag by rememberSaveable { mutableStateOf(Locale.getDefault().toLanguageTag()) }
    var selectedVoiceName by rememberSaveable { mutableStateOf("") }
    var characterVoiceAssignments by remember { mutableStateOf(CharacterVoiceAssignments.decode(prefs.getString("character_voice_assignments", null))) }
    var voiceAssignmentMenuSpeaker by remember { mutableStateOf<String?>(null) }
    var languageMenuOpen by remember { mutableStateOf(false) }
    var voiceMenuOpen by remember { mutableStateOf(false) }
    var speechStatus by rememberSaveable { mutableStateOf("Tap the microphone to dictate text.") }
    val storyMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri -> try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { } }
        selectedMedia = (selectedMedia + uris).distinct().take(40)
    }
    val projectBackupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            projectNotice = "Building complete workspace archive, including referenced media…"
            val result = runCatching {
                withContext(Dispatchers.IO) { WorkspaceArchive.export(context, uri, writeProjects(projects), writeCharacters(characters)) }
            }
            projectNotice = result.fold(
                { "Complete workspace ZIP exported with ${it} media file(s)." },
                { "Backup export failed: ${it.message ?: "unknown error"}" }
            )
        }
    }
    val projectBackupImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            projectNotice = "Restoring workspace archive and media…"
            val result = runCatching { withContext(Dispatchers.IO) { WorkspaceArchive.import(context, uri) } }
            result.fold(
                onSuccess = { archive ->
                    val restoreResult = runCatching {
                        val importedProjects = readProjects(archive.projectsJson)
                        val importedCharacters = readCharacters(archive.charactersJson)
                        val mergedProjects = WorkspaceBackupMerge.mergeById(importedProjects, projects, SavedProject::id)
                        val mergedCharacters = WorkspaceBackupMerge.mergeById(importedCharacters, characters, CharacterProfile::id)
                        val saved = prefs.edit().putString("projects_json", writeProjects(mergedProjects))
                            .putString("characters_json", writeCharacters(mergedCharacters)).commit()
                        check(saved) { "Project metadata could not be saved; existing workspace was left unchanged." }
                        projects = mergedProjects
                        characters = mergedCharacters
                        "Workspace restored: ${importedProjects.size} project(s), ${importedCharacters.size} character(s), ${archive.mediaCount} media file(s)."
                    }
                    projectNotice = restoreResult.getOrElse { error ->
                        withContext(Dispatchers.IO) { WorkspaceArchive.cleanupImportedMedia(context, archive) }
                        "Backup restore failed: ${error.message ?: "workspace could not be saved"}"
                    }
                },
                onFailure = { error -> projectNotice = "Backup import failed: ${error.message ?: "invalid archive"}" }
            )
        }
    }
    val backgroundAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            backgroundAudioUri = uri
            prefs.edit().putString("background_audio_uri", uri.toString()).apply()
        }
    }
    val voiceoverAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            voiceoverAudioUri = uri
            prefs.edit().putString("voiceover_audio_uri", uri.toString()).apply()
        }
    }
    val musicLayersPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val additions = uris.mapIndexedNotNull { index, uri -> runCatching {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            AudioLayerClip("music_${System.currentTimeMillis()}_$index", TimelineTrack.MUSIC, uri.toString(), readAudioDurationMs(context, uri))
        }.getOrNull() }
        if (additions.isNotEmpty()) { recordAudioEdit(); audioLayers = (audioLayers + additions).take(MultiTrackTimeline.MAX_CLIPS); prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply(); audioLayerNotice = "${additions.size} music clip(s) added." }
        else if (uris.isNotEmpty()) audioLayerNotice = "Could not read one or more music files."
    }
    val voiceLayersPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val additions = uris.mapIndexedNotNull { index, uri -> runCatching {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            AudioLayerClip("voice_${System.currentTimeMillis()}_$index", TimelineTrack.VOICEOVER, uri.toString(), readAudioDurationMs(context, uri))
        }.getOrNull() }
        if (additions.isNotEmpty()) { recordAudioEdit(); audioLayers = (audioLayers + additions).take(MultiTrackTimeline.MAX_CLIPS); prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply(); audioLayerNotice = "${additions.size} voice-over clip(s) added." }
        else if (uris.isNotEmpty()) audioLayerNotice = "Could not read one or more voice-over files."
    }
    val videoOverlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val additions = uris.mapIndexedNotNull { index, uri -> runCatching {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            val mime = context.contentResolver.getType(uri).orEmpty()
            require(mime.startsWith("video/")) { "Choose video files for overlay tracks." }
            val duration = readVideoDurationMs(context, uri)
            VideoOverlayClip("overlay_${System.currentTimeMillis()}_$index", uri.toString(), duration,
                track = if ((videoOverlays.size + index) % 2 == 0) TimelineTrack.VIDEO_OVERLAY_1 else TimelineTrack.VIDEO_OVERLAY_2)
        }.getOrNull() }
        if (additions.isNotEmpty()) {
            videoOverlays = (videoOverlays + additions).take(40)
            prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
            videoOverlayNotice = "${additions.size} video overlay clip(s) added."
        } else if (uris.isNotEmpty()) videoOverlayNotice = "Could not read the selected video overlay files."
    }
    val soundEffectPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val additions = uris.mapIndexedNotNull { index, uri -> runCatching {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            SoundEffectClip("sfx_${System.currentTimeMillis()}_${soundEffects.size}_$index", uri.toString(), readAudioDurationMs(context, uri))
        }.getOrNull() }
        if (additions.isNotEmpty()) {
            recordAudioEdit()
            soundEffects = (soundEffects + additions).take(MultiTrackTimeline.MAX_CLIPS)
            prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply()
            soundEffectNotice = "${additions.size} sound effect(s) added."
        } else if (uris.isNotEmpty()) soundEffectNotice = "Audio duration could not be read; choose another audio file."
    }
    val characterImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                characterImageUri = uri.toString()
                prefs.edit().putString("character_image_uri", characterImageUri).apply()
            } catch (_: Exception) {
                characterImageUri = uri.toString()
                prefs.edit().putString("character_image_uri", characterImageUri).apply()
            }
        }
    }
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) { voiceText = spoken; speechStatus = "Speech converted to text." }
            else speechStatus = "No speech was detected. Try again."
        } else speechStatus = "Speech input was cancelled or unavailable."
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your story idea or dialogue")
            }
            try { speechLauncher.launch(intent); speechStatus = "Listening…" }
            catch (_: Exception) { speechStatus = "No speech recognition app is available on this phone." }
        } else speechStatus = "Microphone permission was denied. You can still type text."
    }
    var voiceStatus by rememberSaveable { mutableStateOf("Preparing Android text-to-speech…") }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember {
        TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            voiceStatus = if (status == TextToSpeech.SUCCESS) "On-device speech engine ready." else "No compatible speech engine is available."
        }
    }
    DisposableEffect(tts) {
        onDispose { tts.stop(); tts.shutdown() }
    }

    var projectImportBusy by remember { mutableStateOf(false) }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var startSeconds by rememberSaveable { mutableStateOf("0") }
    var endSeconds by rememberSaveable { mutableStateOf("15") }
    var trimRotation by rememberSaveable { mutableStateOf("0") }
    var trimAspectRatio by rememberSaveable { mutableStateOf("Original") }
    var trimCropLeft by rememberSaveable { mutableFloatStateOf(0f) }
    var trimCropRight by rememberSaveable { mutableFloatStateOf(0f) }
    var trimCropTop by rememberSaveable { mutableFloatStateOf(0f) }
    var trimCropBottom by rememberSaveable { mutableFloatStateOf(0f) }
    var imageDurationText by rememberSaveable { mutableStateOf("5") }
    var exportFrameRate by rememberSaveable { mutableIntStateOf(VideoExportFrameRate.normalize(prefs.getInt("scene_export_fps", 30))) }
    var videoStatus by rememberSaveable { mutableStateOf("Select a video to begin.") }
    var videoBusy by remember { mutableStateOf(false) }
    var runwayApiKeyDraft by remember { mutableStateOf(RunwayCredentialStore.read(context).orEmpty()) }
    var runwayPrompt by rememberSaveable { mutableStateOf("") }
    var runwayDurationSeconds by rememberSaveable { mutableIntStateOf(5) }
    var runwayAspectRatio by rememberSaveable { mutableStateOf("16:9") }
    var runwayBusy by remember { mutableStateOf(false) }
    var runwayConfirmGeneration by remember { mutableStateOf(false) }
    var runwayStatus by rememberSaveable { mutableStateOf("Runway video generation is optional and may use paid credits.") }
    var runwayImportedJobId by rememberSaveable { mutableStateOf(prefs.getString("runway_imported_job_id", "") ?: "") }
    var runwayJob by remember {
        mutableStateOf(
            prefs.getString("runway_task_id", null)?.takeIf { it.isNotBlank() }?.let { taskId ->
                val savedPrompt = prefs.getString("runway_task_prompt", null)?.takeIf { it.isNotBlank() }
                if (savedPrompt == null) null else {
                    val resultUrl = prefs.getString("runway_result_url", null)?.takeIf { it.startsWith("https://") }
                    VideoGenerationJob(
                        id = "restored_$taskId", prompt = savedPrompt,
                        providerId = RunwayVideoGenerationProvider.PROVIDER_ID,
                        modelId = RunwayVideoGenerationProvider.DEFAULT_MODEL,
                        status = if (resultUrl != null) VideoGenerationStatus.SUCCEEDED else VideoGenerationStatus.SUBMITTED,
                        remoteJobId = taskId, progressPercent = if (resultUrl != null) 100 else 0,
                        resultUrl = resultUrl
                    )
                }
            }
        )
    }
    fun saveRunwayJob(job: VideoGenerationJob) {
        runwayJob = job
        prefs.edit()
            .putString("runway_task_id", job.remoteJobId.orEmpty())
            .putString("runway_task_prompt", job.prompt)
            .putString("runway_result_url", job.resultUrl.orEmpty())
            .apply()
    }
    var sceneReelBusy by remember { mutableStateOf(false) }
    var burnInSubtitles by rememberSaveable { mutableStateOf(true) }
    var subtitleFontSize by rememberSaveable { mutableFloatStateOf(prefs.getFloat("subtitle_font_size", 25f).coerceIn(18f, 32f)) }
    var subtitleBottomPadding by rememberSaveable { mutableFloatStateOf(prefs.getFloat("subtitle_bottom_padding", 18f).coerceIn(8f, 56f)) }
    var sceneReelStatus by rememberSaveable { mutableStateOf("Assign gallery media to scenes, then export a scene reel.") }
    var assistantPrompt by rememberSaveable { mutableStateOf("") }
    var assistantHistory by remember { mutableStateOf(readAssistantHistory(prefs.getString("assistant_history", "[]"))) }
    var personalMemories by remember { mutableStateOf(PersonalMemoryStore.decode(prefs.getString("personal_memories", "[]"))) }
    var personalMemoryDraft by rememberSaveable { mutableStateOf("") }
    var personalMemoryEditingId by rememberSaveable { mutableStateOf<String?>(null) }
    var personalMemorySearch by rememberSaveable { mutableStateOf("") }
    var personalMemorySuggestions by remember { mutableStateOf(emptyList<String>()) }
    var assistantResult by rememberSaveable { mutableStateOf("") }
    var assistantStatus by rememberSaveable { mutableStateOf("NOVA Personal Assistant is ready. Connect your own AI provider to begin.") }
    var assistantBusy by remember { mutableStateOf(false) }
    val restoredAgentRegistry = remember {
        AgentToolRegistry.personalAssistant(
            onCreateScenes = { _, _, _, _ -> "Restored action is review-only until explicitly run again." },
            onSaveMemory = { "Restored memory action is review-only until explicitly run again." },
            onReadProjectFile = { "Restored file-read action is review-only until explicitly approved again." },
            onAnalyzeProject = { "Restored project-analysis action is review-only until explicitly approved again." }
        )
    }
    var agentTaskHistory by remember {
        mutableStateOf(AgentTaskHistoryStore.decode(prefs.getString("agent_task_history", "[]"), restoredAgentRegistry))
    }
    var pendingAgentPlan by remember {
        mutableStateOf(
            AgentTaskPlanStore.decode(prefs.getString("pending_agent_plan", null), restoredAgentRegistry)
                ?.let(AgentTaskRecovery::recoverAfterRestart)
        )
    }
    LaunchedEffect(pendingAgentPlan) {
        val currentPlan = pendingAgentPlan
        val updatedHistory = if (currentPlan != null) AgentTaskHistoryStore.upsert(agentTaskHistory, currentPlan) else agentTaskHistory
        agentTaskHistory = updatedHistory
        val editor = prefs.edit().putString("agent_task_history", AgentTaskHistoryStore.encode(updatedHistory))
        if (currentPlan == null) editor.remove("pending_agent_plan")
        else editor.putString("pending_agent_plan", AgentTaskPlanStore.encode(currentPlan))
        editor.apply()
    }
    var codeLabFiles by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pendingProjectFileChange by remember { mutableStateOf<ProjectFileChangePreview?>(null) }
    var codeLabSelectedPath by rememberSaveable { mutableStateOf("") }
    var codeLabNotice by rememberSaveable { mutableStateOf("Open an assistant project bundle to edit its files here.") }
    var buildReport by remember { mutableStateOf<List<String>>(emptyList()) }
    val diagnosticsExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                    writer.write("NOVA AI — ANDROID PROJECT DIAGNOSTICS\n")
                    writer.write("Generated: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(java.util.Date())}\n")
                    writer.write("Files inspected: ${codeLabFiles.size}\n\n")
                    writer.write(buildReport.joinToString("\n"))
                    writer.write("\n")
                } ?: throw IllegalStateException("Could not open the selected destination.")
                codeLabNotice = "Diagnostic report exported."
            } catch (e: Exception) {
                codeLabNotice = e.message ?: "Could not export diagnostic report."
            }
        }
    }
    val projectZipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            projectImportBusy = true
            codeLabNotice = "Importing and checking project ZIP…"
            scope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { readProjectZip(it) }
                            ?: throw IllegalStateException("Could not open the selected ZIP file.")
                    }
                    codeLabFiles = imported
                    codeLabSelectedPath = imported.keys.firstOrNull().orEmpty()
                    prefs.edit().putString("code_lab_files", JSONObject(imported).toString()).apply()
                    buildReport = emptyList()
                    codeLabNotice = "Imported ${imported.size} file(s). Workspace saved on this phone."
                } catch (e: Exception) {
                    codeLabNotice = e.message ?: "Project ZIP import failed."
                } finally { projectImportBusy = false }
            }
        }
    }
    val videoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        videoUri = uri
        videoStatus = if (uri != null) "Video selected. Set the trim range and export." else "No video selected."
    }
    val videoExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { outputUri ->
        val inputUri = videoUri
        if (outputUri != null && inputUri != null) {
            videoBusy = true
            videoStatus = "Trimming and exporting MP4…"
            scope.launch {
                try {
                    val range = VideoTrimRange.fromSeconds(startSeconds, endSeconds)
                    withContext(Dispatchers.IO) { VideoEditor.trimVideo(context, inputUri, outputUri, range.startMs, range.endMs, VideoRotation(trimRotation.toFloat()).degrees, VideoCrop(trimCropLeft.toInt(), trimCropRight.toInt(), trimCropTop.toInt(), trimCropBottom.toInt()), trimAspectRatio.toAspectRatio()) }
                    videoStatus = "MP4 export completed. Find it in the folder you selected."
                } catch (e: Exception) {
                    videoStatus = e.message ?: "Export failed. Check the video and time range."
                } finally { videoBusy = false }
            }
        } else videoStatus = "Select a source video before exporting."
    }
    val runwayVideoSaveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { outputUri ->
        val resultUrl = runwayJob?.resultUrl
        if (outputUri != null && !resultUrl.isNullOrBlank()) {
            runwayBusy = true
            runwayStatus = "Downloading the provider-confirmed MP4…"
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val destination = context.contentResolver.openOutputStream(outputUri)
                            ?: throw IllegalStateException("Could not open the selected MP4 destination.")
                        destination.use {
                            RunwayVideoGenerationProvider(RunwayCredentialStore.read(context).orEmpty())
                                .downloadTo(resultUrl, it)
                        }
                    }
                    runwayStatus = "Generated MP4 streamed and saved to your selected folder."
                } catch (error: Exception) {
                    runwayStatus = error.message ?: "Could not download the generated video."
                } finally {
                    runwayBusy = false
                }
            }
        }
    }
    val sceneReelExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { outputUri ->
        val exportScenes = plan.filter { !it.mediaUri.isNullOrBlank() }
        val sceneUris = exportScenes.mapNotNull { it.mediaUri?.let(Uri::parse) }
        val sceneDurations = exportScenes.map { it.durationSeconds.coerceIn(2, 20) }
        val sceneTransitions = exportScenes.map { it.transitionAfter }
        if (outputUri != null && sceneUris.isNotEmpty()) {
            sceneReelBusy = true
            sceneReelStatus = "Composing scene media into MP4…"
            scope.launch {
                try {
                    VideoEditor.exportSceneReel(context, sceneUris, outputUri, backgroundAudioUri, (imageDurationText.toIntOrNull() ?: 5).coerceIn(2, 20), openingTitle.trim(), endingTitle.trim(), (titleDurationText.toIntOrNull() ?: 3).coerceIn(2, 8), voiceoverAudioUri, sceneDurations, sceneTransitions, exportScenes.map { it.dialogue }, burnInSubtitles, subtitleFontSize.toInt(), subtitleBottomPadding.toInt(), musicVolume, voiceoverVolume, exportFrameRate, exportScenes.map { it.clipStartMs }, exportScenes.map { it.clipEndMs }, musicFadeInSeconds, musicFadeOutSeconds, voiceFadeInSeconds, voiceFadeOutSeconds, buildProjectExportTimeline(exportScenes, backgroundAudioUri, voiceoverAudioUri, openingTitle, endingTitle, titleDurationText.toIntOrNull() ?: 3, musicVolume, voiceoverVolume, audioLayers, soundEffects, videoOverlays), automaticDuckingEnabled, duckingGain, duckingAttackMs.toLong(), duckingReleaseMs.toLong(), exportScenes.map { it.timelineStartMs })
                    sceneReelStatus = "Scene reel MP4 exported with title cards and mixed audio levels. Original scene clip audio is muted."
                } catch (e: Exception) {
                    sceneReelStatus = e.message ?: "Scene reel export failed. Check the selected media files."
                } finally { sceneReelBusy = false }
            }
        } else if (outputUri == null) sceneReelStatus = "Export cancelled."
        else sceneReelStatus = "Assign media to at least one scene first."
    }
    val voiceExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { outputUri ->
        val exportText = voiceText.ifBlank { plan.joinToString("\n\n") { scene -> "${scene.title}. ${scene.dialogue}" } }.ifBlank { aiResult }
        val speechText = VoiceoverPlanner.speechText(exportText)
        val voiceLines = CharacterVoicePlanner.build(speechText, characterVoiceAssignments, selectedVoiceName)
        if (outputUri != null && voiceLines.isNotEmpty() && ttsReady) {
            val exportId = System.currentTimeMillis()
            val segmentFiles = voiceLines.indices.map { index -> File(context.cacheDir, "nova_voice_${exportId}_${index}.wav") }
            val utteranceIds = voiceLines.indices.map { index -> "nova_voice_${exportId}_${index}" }
            val defaultVoice = tts.voices.orEmpty().firstOrNull { it.name == selectedVoiceName }
            var nextSegment = 0
            voiceStatus = "Rendering ${voiceLines.size} character voice segment(s)…"
            fun renderSegment(index: Int) {
                val line = voiceLines[index]
                val selectedVoice = tts.voices.orEmpty().firstOrNull { it.name == line.voiceName } ?: defaultVoice
                if (selectedVoice != null) {
                    tts.voice = selectedVoice
                    tts.language = selectedVoice.locale
                } else {
                    tts.language = tts.availableLanguages.orEmpty().firstOrNull { it.toLanguageTag() == selectedLanguageTag } ?: Locale.getDefault()
                }
                val result = tts.synthesizeToFile(line.text, android.os.Bundle(), segmentFiles[index], utteranceIds[index])
                if (result == TextToSpeech.ERROR) {
                    segmentFiles.forEach { it.delete() }
                    voiceStatus = "TTS could not render segment ${index + 1}. Check that the selected character voices are installed."
                }
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { }
                override fun onDone(id: String?) {
                    if (id == utteranceIds.getOrNull(nextSegment)) {
                        nextSegment += 1
                        if (nextSegment < voiceLines.size) {
                            renderSegment(nextSegment)
                        } else {
                            scope.launch {
                                val mergedFile = File(context.cacheDir, "nova_voice_${exportId}_merged.wav")
                                try {
                                    withContext(Dispatchers.IO) {
                                        PcmWavMerger.merge(segmentFiles, mergedFile)
                                        context.contentResolver.openOutputStream(outputUri)?.use { target ->
                                            mergedFile.inputStream().use { source -> source.copyTo(target) }
                                        } ?: throw IllegalStateException("Could not open the selected audio destination.")
                                    }
                                    voiceStatus = "Multi-character voice-over WAV exported successfully (${voiceLines.size} segments)."
                                } catch (e: Exception) {
                                    voiceStatus = e.message ?: "Combined voice-over export failed. Try a compatible installed TTS voice."
                                } finally {
                                    segmentFiles.forEach { it.delete() }
                                    mergedFile.delete()
                                }
                            }
                        }
                    }
                }
                override fun onError(id: String?) {
                    if (id != null && id in utteranceIds) {
                        segmentFiles.forEach { it.delete() }
                        voiceStatus = "A character voice segment could not be rendered. Check the installed voice languages."
                    }
                }
            })
            renderSegment(0)
        } else voiceStatus = "Enter dialogue or generate a story, then select an installed voice."
    }
    val assistantExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { outputUri ->
        if (outputUri != null && assistantResult.isNotBlank()) {
            try {
                context.contentResolver.openOutputStream(outputUri)?.use { it.write(assistantResult.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("Could not open the selected file destination.")
                assistantStatus = "Assistant output saved to your selected file."
            } catch (e: Exception) { assistantStatus = e.message ?: "Could not save assistant output." }
        }
    }
    val assistantZipExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { outputUri ->
        if (outputUri != null && assistantResult.isNotBlank()) {
            try {
                val files = if (codeLabFiles.isNotEmpty()) codeLabFiles else extractAssistantFiles(assistantResult)
                context.contentResolver.openOutputStream(outputUri)?.use { raw ->
                    ZipOutputStream(raw).use { zip ->
                        files.forEach { (path, content) ->
                            zip.putNextEntry(ZipEntry(path))
                            zip.write(content.toByteArray(Charsets.UTF_8))
                            zip.closeEntry()
                        }
                    }
                } ?: throw IllegalStateException("Could not open the selected ZIP destination.")
                assistantStatus = "Project bundle exported: ${files.size} file(s)."
            } catch (e: Exception) { assistantStatus = e.message ?: "Could not create project ZIP." }
        }
    }
    val subtitleExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { outputUri ->
        if (outputUri != null) {
            try {
                val subtitleText = buildSrt(plan)
                context.contentResolver.openOutputStream(outputUri)?.use { it.write(subtitleText.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("Could not create subtitle file.")
                subtitleNotice = "SRT subtitles exported successfully."
            } catch (e: Exception) {
                subtitleNotice = e.message ?: "Subtitle export failed."
            }
        }
    }
    LaunchedEffect(Unit) {
        val saved = prefs.getString("code_lab_files", null)
        if (!saved.isNullOrBlank()) {
            try {
                val json = JSONObject(saved)
                val restored = linkedMapOf<String, String>()
                json.keys().forEach { key -> restored[key] = json.optString(key) }
                codeLabFiles = restored
                codeLabSelectedPath = restored.keys.firstOrNull().orEmpty()
                codeLabNotice = "Restored saved workspace."
            } catch (_: Exception) { codeLabNotice = "Saved workspace could not be read." }
        }
    }
    LaunchedEffect(characterVoiceAssignments) {
        prefs.edit().putString("character_voice_assignments", CharacterVoiceAssignments.encode(characterVoiceAssignments)).apply()
    }
    LaunchedEffect(selectedMedia) {
        val mediaJson = JSONArray()
        selectedMedia.forEach { mediaJson.put(it.toString()) }
        prefs.edit().putString("selected_media", mediaJson.toString()).apply()
    }
    LaunchedEffect(prompt, heroName, heroDescription, savedCharacter, endpoint, model) {
        prefs.edit()
            .putString("last_prompt", prompt)
            .putString("hero_name", heroName)
            .putString("hero_description", heroDescription)
            .putString("saved_character", savedCharacter)
            .putString("api_endpoint", endpoint)
            .putString("api_model", model)
            .apply()
    }
    val bg = Color(0xFF080B14)
    val cyan = Color(0xFF67E8F9)
    val muted = Color(0xFFB8C2D6)

    MaterialTheme(colorScheme = darkColorScheme(primary = cyan, secondary = Color(0xFFA78BFA), background = bg, surface = Color(0xFF141A29))) {
        Surface(Modifier.fillMaxSize(), color = bg) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF172B49), Color(0xFF29214A), Color(0xFF123746))
                                ),
                                RoundedCornerShape(28.dp)
                            )
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("✦  NOVA AI", color = cyan, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.weight(1f))
                                Surface(color = Color(0x3322D3EE), shape = RoundedCornerShape(50)) {
                                    Text("STUDIO", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                }
                            }
                            Text("Imagine it.\nMake it cinematic.", color = Color.White, fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.ExtraBold)
                            Text("One creative universe for stories, characters, voices and video.", color = Color(0xFFD5E2F3), fontSize = 13.sp)
                            Spacer(Modifier.height(3.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("PLAN", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("•", color = muted)
                                Text("CREATE", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("•", color = muted)
                                Text("DIRECT", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("•", color = muted)
                                Text("EDIT", color = cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Surface(color = Color(0x44202E45), shape = RoundedCornerShape(13.dp)) {
                                    Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                                        Text(projects.size.toString(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Text("PROJECTS", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Surface(color = Color(0x44202E45), shape = RoundedCornerShape(13.dp)) {
                                    Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                                        Text(characters.size.toString(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                        Text("CHARACTERS", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Surface(color = Color(0x44202E45), shape = RoundedCornerShape(13.dp)) {
                                    Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                                        Text("OFFLINE", color = Color(0xFF86EFAC), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        Text("STORY MODE", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        listOf("Story Studio", "Video Editor", "Characters", "Voice", "Personal AI", "Build Engine", "AI Setup", "Owner").forEach { tab ->
                            FilterChip(
                                selected = selected == tab,
                                onClick = { selected = tab },
                                label = { Text(tab, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF18364B),
                                    selectedLabelColor = cyan,
                                    containerColor = Color(0xFF141A29),
                                    labelColor = muted
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected == tab,
                                    borderColor = Color(0xFF344158),
                                    selectedBorderColor = cyan
                                )
                            )
                        }
                    }
                }
                when (selected) {

                    "Build Engine" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("NOVA BUILD ENGINE", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Android project diagnostics", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Text("Inspect the files currently open in Code Lab before sending the project to a real build environment.", color = muted, fontSize = 12.sp)
                                    Text("Workspace: ${codeLabFiles.size} file(s)", color = cyan, fontWeight = FontWeight.SemiBold)

                                    OutlinedButton(onClick = { projectZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, enabled = !projectImportBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (projectImportBusy) "Importing project ZIP…" else "Import Android project ZIP")
                                    }
                                    Text("ZIP import is limited to 50 files and 2 MB expanded text. Unsafe paths, duplicate entries and oversized archives are rejected.", color = muted, fontSize = 11.sp)
                                    Text(codeLabNotice, color = cyan, fontSize = 11.sp)
                                    Button(onClick = { buildReport = inspectAndroidProject(codeLabFiles) }, enabled = codeLabFiles.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Run project diagnostics") }
                                    OutlinedButton(onClick = { diagnosticsExportLauncher.launch("NOVA_Android_Diagnostics.txt") }, enabled = buildReport.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Export diagnostic report (TXT)") }
                                    if (buildReport.isNotEmpty()) {
                                        Divider(color = Color(0xFF344158))
                                        Text("DIAGNOSTIC REPORT", color = cyan, fontWeight = FontWeight.Bold)
                                        buildReport.forEach { line ->
                                            val color = when {
                                                line.startsWith("ERROR") -> Color(0xFFFCA5A5)
                                                line.startsWith("WARNING") -> Color(0xFFFFD166)
                                                line.startsWith("PASS") -> Color(0xFF86EFAC)
                                                else -> muted
                                            }
                                            Text(line, color = color, fontSize = 12.sp)
                                        }
                                    }
                                    Text("Next build stage: connect a secure, owner-approved remote build runner. No GitHub token is requested or stored in this phase.", color = Color(0xFFFFD166), fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    "Story Studio" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(22.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                    Text("STORY STUDIO", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Turn an idea into a movie plan", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(
                                        value = prompt, onValueChange = { prompt = it }, modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Describe your story idea") },
                                        placeholder = { Text("Example: A young inventor discovers a hidden city...") }, minLines = 3
                                    )
                                    Box {
                                        OutlinedButton(onClick = { characterMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                            Text(if (selectedCharacterName.isBlank()) "＋ Choose a character profile" else "Character continuity: $selectedCharacterName")
                                        }
                                        DropdownMenu(expanded = characterMenuOpen, onDismissRequest = { characterMenuOpen = false }) {
                                            DropdownMenuItem(text = { Text("No character profile") }, onClick = {
                                                selectedCharacterName = ""
                                                prefs.edit().remove("selected_character_name").apply()
                                                characterMenuOpen = false
                                            })
                                            characters.forEach { profile ->
                                                DropdownMenuItem(text = { Text(profile.name) }, onClick = {
                                                    selectedCharacterName = profile.name
                                                    prefs.edit().putString("selected_character_name", profile.name).apply()
                                                    characterMenuOpen = false
                                                })
                                            }
                                        }
                                    }
                                    Text(
                                        if (selectedCharacterName.isBlank()) "Optional: select a saved character to keep appearance and personality consistent across every scene."
                                        else "The selected character's saved appearance and personality will be included in every scene prompt.",
                                        color = muted, fontSize = 11.sp
                                    )
                                    OutlinedTextField(value = sceneCountText, onValueChange = { sceneCountText = it.filter(Char::isDigit).take(3) }, modifier = Modifier.fillMaxWidth(), label = { Text("Number of scenes (1–100)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                    OutlinedButton(onClick = { storyMediaPicker.launch(arrayOf("image/*", "video/*")) }, modifier = Modifier.fillMaxWidth()) { Text("＋ Add images / video from gallery") }
                                    Text(if (selectedMedia.isEmpty()) "No visual references added." else "${selectedMedia.size} media file(s) saved on this phone.", color = cyan, fontSize = 12.sp)
                                    selectedMedia.forEachIndexed { mediaIndex, mediaUri ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Text("ASSET ${mediaIndex + 1} • ${mediaUri.lastPathSegment?.takeLast(28) ?: "Selected media"}", color = muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                                            TextButton(onClick = { selectedMedia = selectedMedia.filterNot { it == mediaUri } }) { Text("Remove", color = Color(0xFFFCA5A5)) }
                                        }
                                    }
                                    Button(onClick = {
                                        val character = characters.firstOrNull { it.name == selectedCharacterName }
                                        plan = createLocalPlan(prompt, (sceneCountText.toIntOrNull() ?: 20).coerceIn(1, 100), character?.name.orEmpty(), character?.description.orEmpty())
                                    editHistory = EditHistory()
                                        aiResult = ""
                                    }, enabled = prompt.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                                        Text("Build ${(sceneCountText.toIntOrNull() ?: 20).coerceIn(1, 100)}-scene offline plan")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            busy = true
                                            aiStatus = "Connecting to your selected AI provider…"
                                            aiResult = ""
                                            scope.launch {
                                                try {
                                                    val result = withContext(Dispatchers.IO) {
                                                        AiClient.generateStory(
                                                            endpoint, model, apiKey,
                                                            prompt + characters.firstOrNull { it.name == selectedCharacterName }?.let {
                                                                "\n\n" + CharacterContinuity.build(it.name, it.description)
                                                            }.orEmpty(),
                                                            (sceneCountText.toIntOrNull() ?: 20).coerceIn(1, 100)
                                                        )
                                                    }
                                                    aiResult = result
                                                    aiStatus = "Connected request completed successfully."
                                                } catch (e: Exception) {
                                                    aiStatus = e.message ?: "Could not connect. Check endpoint, model, key and internet."
                                                } finally { busy = false }
                                            }
                                        },
                                        enabled = prompt.isNotBlank() && endpoint.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank() && allowPaid && !busy,
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (busy) "Generating with AI…" else "Generate with connected AI") }
                                    Text("Offline planner works without internet. Connected AI needs your own compatible provider endpoint, model name and API key. Check the provider's pricing before use.", color = muted, fontSize = 12.sp)
                                    Text("AI status: $aiStatus", color = if (aiStatus.contains("successfully")) Color(0xFF86EFAC) else Color(0xFFFFD166), fontSize = 12.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            if (prompt.isNotBlank() && (plan.isNotEmpty() || aiResult.isNotBlank())) {
                                                val id = activeProjectId ?: System.currentTimeMillis()
                                                val saved = SavedProject(
                                                    id, prompt.trim().take(42), prompt, plan.toList(), aiResult,
                                                    selectedMedia.map { it.toString() }, backgroundAudioUri?.toString(),
                                                    voiceoverAudioUri?.toString(), openingTitle, endingTitle,
                                                    titleDurationText.toIntOrNull()?.coerceIn(1, 10) ?: 3, voiceText
                                                )
                                                projects = listOf(saved) + projects.filterNot { it.id == id || it.prompt == prompt }
                                                activeProjectId = id
                                                prefs.edit().putString("projects_json", writeProjects(projects)).apply()
                                                projectNotice = "Project saved on this phone. Future saves will update this project."
                                            } else projectNotice = "Build a story plan before saving."
                                        }, modifier = Modifier.weight(1f)) { Text("Save project") }
                                        OutlinedButton(onClick = {
                                            val scenesText = plan.joinToString("\n\n") { "${it.title}\nVISUAL: ${it.visual}\nACTION: ${it.action}\nDIALOGUE: ${it.dialogue}" }
                                            val exportText = "NOVA AI STORY\n\nIDEA: $prompt\n\n${if (aiResult.isNotBlank()) aiResult else scenesText}"
                                            val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "NOVA AI Story"); putExtra(Intent.EXTRA_TEXT, exportText) }
                                            context.startActivity(Intent.createChooser(send, "Export story plan"))
                                            projectNotice = "Choose an app to share or save your story plan."
                                        }, modifier = Modifier.weight(1f)) { Text("Export / Share") }
                                    }
                                    OutlinedButton(
                                        onClick = { if (plan.isNotEmpty()) subtitleExportLauncher.launch("NOVA_subtitles.srt") else subtitleNotice = "Build a story plan first." },
                                        enabled = plan.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Export scene dialogue as SRT subtitles") }
                                    if (subtitleNotice.isNotBlank()) Text(subtitleNotice, color = cyan, fontSize = 12.sp)
                                    if (projectNotice.isNotBlank()) Text(projectNotice, color = cyan, fontSize = 12.sp)
                                }
                            }
                        }
                        if (aiResult.isNotBlank()) {
                            item {
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29)), shape = RoundedCornerShape(18.dp)) {
                                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("AI-GENERATED STORY PLAN", color = cyan, fontWeight = FontWeight.Bold)
                                        Text(aiResult, color = Color.White)
                                    }
                                }
                            }
                        }
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(14.dp)) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text("WORKSPACE BACKUP", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Create a ZIP backup of projects, character profiles and referenced media. Media is copied into the archive and restored to app storage.", color = muted, fontSize = 11.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { projectBackupExportLauncher.launch("NOVA_AI_Workspace_Backup.json") }, modifier = Modifier.weight(1f)) { Text("Export full ZIP backup") }
                                        OutlinedButton(onClick = { projectBackupImportLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) }, modifier = Modifier.weight(1f)) { Text("Restore ZIP backup") }
                                    }
                                }
                            }
                        }
                        if (projects.isNotEmpty()) {
                            item { Text("SAVED PROJECTS", color = cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                            items(projects, key = { it.id }) { saved ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29)), shape = RoundedCornerShape(14.dp)) {
                                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Text(saved.name, color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(saved.prompt, color = muted, fontSize = 12.sp, maxLines = 2)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = {
                                                activeProjectId = saved.id
                                                prompt = saved.prompt
                                                plan = saved.scenes
                                            editHistory = EditHistory()
                                                aiResult = saved.aiText
                                                selectedMedia = saved.selectedMedia.mapNotNull { raw -> runCatching { Uri.parse(raw) }.getOrNull() }
                                                backgroundAudioUri = saved.backgroundAudioUri?.let(Uri::parse)
                                                voiceoverAudioUri = saved.voiceoverAudioUri?.let(Uri::parse)
                                                openingTitle = saved.openingTitle
                                                endingTitle = saved.endingTitle
                                                titleDurationText = saved.titleDurationSeconds.toString()
                                                voiceText = saved.voiceText
                                                projectNotice = "Project loaded with its media and audio selections. Save changes to update this project."
                                            }) { Text("Open") }
                                            TextButton(onClick = {
                                                projects = projects.filterNot { it.id == saved.id }
                                                if (activeProjectId == saved.id) activeProjectId = null
                                                prefs.edit().putString("projects_json", writeProjects(projects)).apply()
                                                projectNotice = "Project deleted."
                                            }) { Text("Delete", color = Color(0xFFFCA5A5)) }
                                        }
                                    }
                                }
                            }
                        }
                        if (plan.isNotEmpty()) {
                            item {
                                Text("YOUR OFFLINE STORY PLAN", color = cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text("TIMELINE • ${plan.size} scenes • ${plan.filter { !it.mediaUri.isNullOrBlank() }.sumOf { it.durationSeconds }} sec minimum still-image time", color = Color(0xFF86EFAC), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { undoSceneEdit() }, enabled = editHistory.undo.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("↶ Undo") }
                                    OutlinedButton(onClick = { redoSceneEdit() }, enabled = editHistory.redo.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("↷ Redo") }
                                    Text("History: ${editHistory.undo.size}/50", color = muted, fontSize = 10.sp, modifier = Modifier.padding(top = 14.dp))
                                }
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    plan.forEachIndexed { index, item ->
                                        Surface(color = if (item.mediaUri.isNullOrBlank()) Color(0xFF273247) else Color(0xFF155E75), shape = RoundedCornerShape(7.dp)) {
                                            Text("${index + 1} • ${item.durationSeconds}s", color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp))
                                        }
                                    }
                                }
                                Text("Based on: ${prompt.trim()}", color = muted, fontSize = 13.sp)
                            }
                            itemsIndexed(plan) { sceneIndex, scene ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29)), shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Text(scene.title, color = cyan, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                            Row {
                                                TextButton(onClick = { if (sceneIndex > 0) { val reordered = plan.toMutableList(); val item = reordered.removeAt(sceneIndex); reordered.add(sceneIndex - 1, item); applySceneEdit(reordered) } }, enabled = sceneIndex > 0) { Text("↑", color = cyan) }
                                                TextButton(onClick = { if (sceneIndex < plan.lastIndex) { val reordered = plan.toMutableList(); val item = reordered.removeAt(sceneIndex); reordered.add(sceneIndex + 1, item); applySceneEdit(reordered) } }, enabled = sceneIndex < plan.lastIndex) { Text("↓", color = cyan) }
                                            }
                                        }
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            Text("SCENE LENGTH", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            OutlinedTextField(value = scene.durationSeconds.toString(), onValueChange = { value -> val seconds = value.filter(Char::isDigit).take(2).toIntOrNull()?.coerceIn(2, 20); if (seconds != null) applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(durationSeconds = seconds) else item }) }, modifier = Modifier.width(105.dp), label = { Text("Seconds (2–20)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                        }
                                        var transitionMenuOpen by remember(sceneIndex) { mutableStateOf(false) }
                                        Text("TRANSITION AFTER THIS SCENE", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Box {
                                            OutlinedButton(onClick = { transitionMenuOpen = true }, modifier = Modifier.fillMaxWidth(), enabled = sceneIndex < plan.lastIndex) {
                                                Text(if (sceneIndex == plan.lastIndex) "Last scene • no transition" else scene.transitionAfter)
                                            }
                                            DropdownMenu(expanded = transitionMenuOpen, onDismissRequest = { transitionMenuOpen = false }) {
                                                listOf("Cut", "Black pause 0.4s", "Black pause 0.8s").forEach { transition ->
                                                    DropdownMenuItem(text = { Text(transition) }, onClick = {
                                                        applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(transitionAfter = transition) else item })
                                                        transitionMenuOpen = false
                                                    })
                                                }
                                            }
                                        }
                                        Text("Black pause inserts a short black frame between scenes; Cut joins clips directly.", color = muted, fontSize = 10.sp)
                                        Text("VISUAL DIRECTION", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        OutlinedTextField(value = scene.visual, onValueChange = { edited -> applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(visual = edited) else item }) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                                        Text("ACTION", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        OutlinedTextField(value = scene.action, onValueChange = { edited -> applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(action = edited) else item }) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                                        Text("DIALOGUE / NARRATION", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        OutlinedTextField(value = scene.dialogue, onValueChange = { edited -> applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(dialogue = edited) else item }) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                                        OutlinedButton(
                                            onClick = { confirmSceneImageIndex = sceneIndex },
                                            enabled = allowPaid && !imageBusy && endpoint.isNotBlank() && imageModel.isNotBlank() && apiKey.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(if (imageBusy && confirmSceneImageIndex == sceneIndex) "Generating scene image…" else "Generate AI image for this scene") }
                                        Text(if (scene.mediaUri.isNullOrBlank()) "No generated image assigned yet." else "Scene has an assigned media asset.", color = muted, fontSize = 10.sp)
                                        var assetMenuOpen by remember(sceneIndex) { mutableStateOf(false) }
                                        val assignedAsset = selectedMedia.firstOrNull { it.toString() == scene.mediaUri }
                                        Text("SCENE MEDIA", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Box {
                                            OutlinedButton(onClick = { assetMenuOpen = true }, modifier = Modifier.fillMaxWidth()) {
                                                Text(if (assignedAsset == null) "＋ Assign gallery media" else "Assigned: ${assignedAsset.lastPathSegment?.takeLast(24) ?: "Media file"}")
                                            }
                                            DropdownMenu(expanded = assetMenuOpen, onDismissRequest = { assetMenuOpen = false }) {
                                                DropdownMenuItem(text = { Text("No media assigned") }, onClick = {
                                                    applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(mediaUri = null) else item })
                                                    assetMenuOpen = false
                                                })
                                                selectedMedia.forEachIndexed { assetIndex, asset ->
                                                    DropdownMenuItem(text = { Text("Asset ${assetIndex + 1} • ${asset.lastPathSegment?.takeLast(24) ?: "Media"}") }, onClick = {
                                                        applySceneEdit(plan.mapIndexed { i, item -> if (i == sceneIndex) item.copy(mediaUri = asset.toString()) else item })
                                                        assetMenuOpen = false
                                                    })
                                                }
                                            }
                                        }
                                        Text(if (assignedAsset == null) "No media linked to this scene yet." else "This scene is linked to a gallery asset and can be included in Scene Reel MP4 export.", color = muted, fontSize = 11.sp)
                                        if (assignedAsset != null && context.contentResolver.getType(assignedAsset).orEmpty().startsWith("video/")) {
                                            OutlinedButton(
                                                onClick = {
                                                    val original = plan.getOrNull(sceneIndex)
                                                    if (original == null) {
                                                        projectNotice = "This scene is no longer on the timeline."
                                                    } else if (plan.size >= 100) {
                                                        projectNotice = "The 100-scene timeline limit has been reached."
                                                    } else {
                                                        projectNotice = "Reading source video and preparing a split…"
                                                        scope.launch {
                                                            try {
                                                                val segments = withContext(Dispatchers.IO) {
                                                                    val retriever = MediaMetadataRetriever()
                                                                    val durationMs = try {
                                                                        retriever.setDataSource(context, assignedAsset)
                                                                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                                                            ?.toLongOrNull()?.takeIf { it > 0L }
                                                                            ?: throw IllegalStateException("Could not read the source video's duration.")
                                                                    } finally {
                                                                        retriever.release()
                                                                    }
                                                                    VideoClipSplit.split(durationMs, original.durationSeconds, original.clipStartMs, original.clipEndMs)
                                                                }
                                                                val (firstDialogue, secondDialogue) = VideoClipSplit.splitDialogue(original.dialogue)
                                                                val first = original.copy(
                                                                    title = (original.title.ifBlank { "Untitled scene" } + " • Part 1").take(120),
                                                                    dialogue = firstDialogue,
                                                                    durationSeconds = segments.first.durationSeconds,
                                                                    transitionAfter = "Cut",
                                                                    clipStartMs = segments.first.startMs,
                                                                    clipEndMs = segments.first.endMs
                                                                )
                                                                val second = original.copy(
                                                                    title = (original.title.ifBlank { "Untitled scene" } + " • Part 2").take(120),
                                                                    dialogue = secondDialogue,
                                                                    durationSeconds = segments.second.durationSeconds,
                                                                    clipStartMs = segments.second.startMs,
                                                                    clipEndMs = segments.second.endMs
                                                                )
                                                                if (plan.getOrNull(sceneIndex) != original) {
                                                                    throw IllegalStateException("The timeline changed before the split completed. Please try again.")
                                                                }
                                                                val updated = plan.toMutableList().apply {
                                                                    removeAt(sceneIndex)
                                                                    addAll(sceneIndex, listOf(first, second))
                                                                }
                                                                applySceneEdit(updated)
                                                                projectNotice = "Video split into two independent timeline clips. Undo is available."
                                                            } catch (error: Exception) {
                                                                projectNotice = error.message ?: "Could not split this video clip."
                                                            }
                                                        }
                                                    }
                                                },
                                                enabled = plan.size < 100,
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Split video clip at midpoint") }
                                        }
                                        if (projectNotice.isNotBlank()) Text(projectNotice, color = cyan, fontSize = 11.sp)
                                    }
                                }
                            }
                            item {
                                if (confirmSceneImageIndex != null) {
                                    val targetIndex = confirmSceneImageIndex!!.coerceIn(0, (plan.size - 1).coerceAtLeast(0))
                                    val targetScene = plan.getOrNull(targetIndex)
                                    val selectedCharacter = characters.firstOrNull { it.name == selectedCharacterName }
                                    val referenceUriText = selectedCharacter?.imageUri?.takeIf { it.isNotBlank() }
                                        ?: characterImageUri.takeIf { it.isNotBlank() }
                                    AlertDialog(
                                        onDismissRequest = { if (!imageBusy) confirmSceneImageIndex = null },
                                        title = { Text("Approve scene image generation?") },
                                        text = { Text(
                                            "Generate an image for ${targetScene?.title ?: "this scene"}. " +
                                                (if (referenceUriText != null) "The saved character reference image and scene prompt will be uploaded to your configured provider. " else "The scene prompt and character description will be sent to your configured provider. ") +
                                                "Cloud generation may incur charges. Your approval is required for this request."
                                        ) },
                                        confirmButton = {
                                            TextButton(onClick = {
                                                val sceneToRender = targetScene
                                                confirmSceneImageIndex = null
                                                if (sceneToRender == null) {
                                                    sceneImageStatus = "Selected scene no longer exists."
                                                } else {
                                                    imageBusy = true
                                                    sceneImageStatus = "Generating ${sceneToRender.title}…"
                                                    scope.launch {
                                                        val result = runCatching {
                                                            val profile = characters.firstOrNull { it.name == selectedCharacterName }
                                                            val characterName = profile?.name ?: heroName
                                                            val characterDescription = profile?.description ?: heroDescription
                                                            val requestPrompt = MediaPromptPlanner.sceneImage(
                                                                characterName, characterDescription,
                                                                sceneToRender.title, sceneToRender.visual,
                                                                sceneToRender.action, "cinematic, high-detail, consistent storyboard film still"
                                                            )
                                                            withContext(Dispatchers.IO) {
                                                                val referenceText = profile?.imageUri?.takeIf { it.isNotBlank() }
                                                                    ?: characterImageUri.takeIf { it.isNotBlank() }
                                                                if (referenceText.isNullOrBlank()) {
                                                                    AiMediaClient.generateImage(endpoint, imageModel.trim(), apiKey, requestPrompt)
                                                                } else {
                                                                    val referenceUri = Uri.parse(referenceText)
                                                                    val mimeType = context.contentResolver.getType(referenceUri)?.lowercase(Locale.ROOT)
                                                                        ?: throw IllegalStateException("Could not identify the saved character reference image type.")
                                                                    require(mimeType in setOf("image/png", "image/jpeg", "image/webp")) {
                                                                        "Character reference must be PNG, JPEG or WebP."
                                                                    }
                                                                    val referenceBytes = context.contentResolver.openInputStream(referenceUri)?.use { input ->
                                                                        val output = ByteArrayOutputStream()
                                                                        val buffer = ByteArray(8192)
                                                                        while (true) {
                                                                            val count = input.read(buffer)
                                                                            if (count < 0) break
                                                                            require(output.size() + count <= ImageEditMultipart.MAX_IMAGE_BYTES) {
                                                                                "Character reference exceeds the 15 MB upload safety limit."
                                                                            }
                                                                            output.write(buffer, 0, count)
                                                                        }
                                                                        output.toByteArray()
                                                                    } ?: throw IllegalStateException("Could not read the saved character reference image.")
                                                                    require(referenceBytes.isNotEmpty()) { "Saved character reference image is empty." }
                                                                    val extension = when (mimeType) {
                                                                        "image/png" -> "png"
                                                                        "image/jpeg" -> "jpg"
                                                                        else -> "webp"
                                                                    }
                                                                    AiMediaClient.generateImageWithReference(
                                                                        endpoint, imageModel.trim(), apiKey,
                                                                        "Use this as the character identity reference. Preserve recognisable identity, hairstyle, skin tone, age appearance, clothing and distinctive features. Compose the following scene around the same character: $requestPrompt",
                                                                        referenceBytes, mimeType, "nova_scene_character.$extension"
                                                                    )
                                                                }
                                                            }
                                                        }
                                                        result.onSuccess { bytes ->
                                                            val saveResult = runCatching {
                                                                withContext(Dispatchers.IO) {
                                                                    val values = ContentValues().apply {
                                                                        put(MediaStore.Images.Media.DISPLAY_NAME, "NOVA_SCENE_${targetIndex + 1}_${System.currentTimeMillis()}.png")
                                                                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                                                                        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NOVA AI/Scenes")
                                                                    }
                                                                    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                                                        ?: throw IllegalStateException("Could not create a Gallery image entry.")
                                                                    try {
                                                                        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                                                            ?: throw IllegalStateException("Could not open Gallery image output.")
                                                                        uri
                                                                    } catch (error: Exception) {
                                                                        context.contentResolver.delete(uri, null, null)
                                                                        throw error
                                                                    }
                                                                }
                                                            }
                                                            saveResult.onSuccess { uri ->
                                                                selectedMedia = (selectedMedia + uri).distinct().take(40)
                                                                applySceneEdit(plan.mapIndexed { i, item ->
                                                                    if (i == targetIndex) item.copy(mediaUri = uri.toString()) else item
                                                                })
                                                                sceneImageStatus = "Scene image saved to Gallery and assigned to ${sceneToRender.title}."
                                                            }.onFailure { error ->
                                                                sceneImageStatus = "Image generated, but Gallery save failed: ${error.message ?: "unknown error"}"
                                                            }
                                                        }.onFailure { error ->
                                                            sceneImageStatus = error.message ?: "Scene image generation failed. Check provider support."
                                                        }
                                                        imageBusy = false
                                                    }
                                                }
                                            }, enabled = !imageBusy) { Text("Approve and generate") }
                                        },
                                        dismissButton = { TextButton(onClick = { confirmSceneImageIndex = null }) { Text("Cancel") } }
                                    )
                                }
                                Text(sceneImageStatus, color = cyan, fontSize = 11.sp)
                                if (!allowPaid) Text("Enable cloud AI requests in Owner Control Center to unlock generation.", color = Color(0xFFFFD166), fontSize = 11.sp)
                            }
                        }
                    }
                    "Video Editor" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("NOVA AI VIDEO GENERATOR", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Text-to-video • Runway Gen-4.5", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                    Text("Optional cloud generation. Your prompt is sent to Runway after approval; the provider may charge credits. Local editing and export remain available without this service.", color = muted, fontSize = 12.sp)
                                    OutlinedTextField(
                                        value = runwayApiKeyDraft,
                                        onValueChange = { runwayApiKeyDraft = it.take(8192) },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Runway API key") },
                                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                        singleLine = true
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                runCatching { RunwayCredentialStore.save(context, runwayApiKeyDraft) }
                                                    .onSuccess { runwayStatus = "Runway API key saved in encrypted device storage." }
                                                    .onFailure { runwayStatus = it.message ?: "Could not save Runway API key." }
                                            },
                                            enabled = runwayApiKeyDraft.isNotBlank() && !runwayBusy,
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Save key") }
                                        OutlinedButton(
                                            onClick = {
                                                runCatching { RunwayCredentialStore.clear(context) }
                                                    .onSuccess { runwayApiKeyDraft = ""; runwayStatus = "Saved Runway API key removed." }
                                                    .onFailure { runwayStatus = it.message ?: "Could not remove Runway API key." }
                                            },
                                            enabled = !runwayBusy,
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Remove key") }
                                    }
                                    OutlinedTextField(
                                        value = runwayPrompt,
                                        onValueChange = { runwayPrompt = it.take(1_000) },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("Describe the video (max 1,000 characters)") },
                                        placeholder = { Text("Subject, action, location, camera movement, lighting and mood…") },
                                        minLines = 3
                                    )
                                    Text("Duration", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(5, 10).forEach { seconds ->
                                            OutlinedButton(
                                                onClick = { runwayDurationSeconds = seconds },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = if (runwayDurationSeconds == seconds) cyan else Color.White
                                                )
                                            ) { Text(if (runwayDurationSeconds == seconds) "✓ $seconds sec" else "$seconds sec") }
                                        }
                                    }
                                    Text("Aspect ratio", color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("16:9", "9:16").forEach { ratio ->
                                            OutlinedButton(
                                                onClick = { runwayAspectRatio = ratio },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = if (runwayAspectRatio == ratio) cyan else Color.White
                                                )
                                            ) { Text(if (runwayAspectRatio == ratio) "✓ $ratio" else ratio) }
                                        }
                                    }
                                    Text(
                                        if (allowPaid) "Owner cloud approval is ON; generation still needs separate confirmation below."
                                        else "Cloud generation is locked. Enable Allow cloud AI requests in Owner Control Center first.",
                                        color = if (allowPaid) cyan else Color(0xFFFFD166), fontSize = 11.sp
                                    )
                                    Button(
                                        onClick = { runwayConfirmGeneration = true },
                                        enabled = allowPaid && !runwayBusy && runwayApiKeyDraft.isNotBlank() &&
                                            runwayPrompt.isNotBlank() && runwayPrompt.length <= 1_000,
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(if (runwayBusy) "Working…" else "Generate video • approval required") }
                                    val activeRunwayJob = runwayJob
                                    if (activeRunwayJob?.remoteJobId != null) {
                                        Text("Task: ${activeRunwayJob.status.name} • ${activeRunwayJob.remoteJobId}", color = cyan, fontSize = 12.sp)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    val task = runwayJob ?: return@OutlinedButton
                                                    runwayBusy = true
                                                    runwayStatus = "Checking provider task status…"
                                                    scope.launch {
                                                        try {
                                                            val snapshot = RunwayVideoGenerationProvider(RunwayCredentialStore.read(context).orEmpty()).refresh(task.remoteJobId.orEmpty())
                                                            val updated = VideoGenerationProviderMapper.refresh(task, snapshot)
                                                            saveRunwayJob(updated)
                                                            runwayStatus = when (updated.status) {
                                                                VideoGenerationStatus.SUCCEEDED -> "Runway confirmed the video is ready."
                                                                VideoGenerationStatus.FAILED -> updated.errorMessage ?: "Runway generation failed."
                                                                else -> "Provider status: ${updated.status.name}. Check again later."
                                                            }
                                                        } catch (error: Exception) {
                                                            runwayStatus = error.message ?: "Could not refresh the Runway task."
                                                        } finally { runwayBusy = false }
                                                    }
                                                },
                                                enabled = !runwayBusy && activeRunwayJob.status in setOf(VideoGenerationStatus.SUBMITTED, VideoGenerationStatus.PROCESSING),
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Check status") }
                                            OutlinedButton(
                                                onClick = { runwayVideoSaveLauncher.launch("NOVA_AI_generated.mp4") },
                                                enabled = !runwayBusy && activeRunwayJob.status == VideoGenerationStatus.SUCCEEDED,
                                                modifier = Modifier.weight(1f)
                                            ) { Text("Save MP4") }
                                        }
                                    }
                                    val completedJob = activeRunwayJob
                                    if (completedJob != null && completedJob.status == VideoGenerationStatus.SUCCEEDED) {
                                        OutlinedButton(
                                            onClick = {
                                                val resultUrl = completedJob.resultUrl ?: return@OutlinedButton
                                                if (completedJob.id == runwayImportedJobId) {
                                                    runwayStatus = "This generated clip is already in the project."
                                                } else if (plan.size >= 100) {
                                                    runwayStatus = "Project scene limit reached. Remove a scene before importing another clip."
                                                } else {
                                                    runwayBusy = true
                                                    runwayStatus = "Importing generated MP4 into the project timeline…"
                                                    scope.launch {
                                                        try {
                                                            val imported = withContext(Dispatchers.IO) {
                                                                importGeneratedVideoToGallery(
                                                                    context,
                                                                    RunwayVideoGenerationProvider(RunwayCredentialStore.read(context).orEmpty()),
                                                                    resultUrl,
                                                                    "NOVA_AI_${System.currentTimeMillis()}.mp4"
                                                                )
                                                            }
                                                            val mediaUri = imported.first
                                                            val durationSeconds = kotlin.math.ceil(imported.second / 1000.0)
                                                                .toInt().coerceIn(2, 20)
                                                            val newScene = ScenePlan(
                                                                title = "AI Generated Clip ${plan.size + 1}",
                                                                visual = completedJob.prompt,
                                                                action = "Runway Gen-4.5 generated video",
                                                                dialogue = "",
                                                                mediaUri = mediaUri.toString(),
                                                                durationSeconds = durationSeconds
                                                            )
                                                            applySceneEdit(plan + newScene)
                                                            selectedMedia = (selectedMedia + mediaUri).distinct().take(40)
                                                            runwayImportedJobId = completedJob.id
                                                            prefs.edit()
                                                                .putString("runway_imported_job_id", completedJob.id)
                                                                .putString("selected_media", JSONArray(selectedMedia.map { it.toString() }).toString())
                                                                .apply()
                                                            val projectId = activeProjectId
                                                            if (projectId != null) {
                                                                val existing = projects.firstOrNull { it.id == projectId }
                                                                if (existing != null) {
                                                                    val updatedProject = existing.copy(
                                                                        scenes = plan + newScene,
                                                                        selectedMedia = (existing.selectedMedia + mediaUri.toString()).distinct().take(40)
                                                                    )
                                                                    projects = listOf(updatedProject) + projects.filterNot { it.id == projectId }
                                                                    prefs.edit().putString("projects_json", writeProjects(projects)).apply()
                                                                }
                                                            }
                                                            runwayStatus = "Generated MP4 imported into Gallery and added as a new project timeline scene (${durationSeconds}s)."
                                                        } catch (error: Exception) {
                                                            runwayStatus = error.message ?: "Could not import the generated video into the project."
                                                        } finally {
                                                            runwayBusy = false
                                                        }
                                                    }
                                                }
                                            },
                                            enabled = !runwayBusy && completedJob.status == VideoGenerationStatus.SUCCEEDED &&
                                                completedJob.id != runwayImportedJobId && plan.size < 100,
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(if (completedJob.id == runwayImportedJobId) "✓ Added to project" else "Add generated clip to project timeline") }
                                    }
                                    if (runwayBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = cyan)
                                    Text(runwayStatus, color = cyan, fontSize = 12.sp)
                                    if (runwayConfirmGeneration) {
                                        AlertDialog(
                                            onDismissRequest = { if (!runwayBusy) runwayConfirmGeneration = false },
                                            title = { Text("Approve paid video generation?") },
                                            text = { Text(
                                                "This sends your prompt to Runway using the Gen-4.5 model for a $runwayDurationSeconds-second $runwayAspectRatio clip. Runway may charge credits. The request cannot be undone after submission. Continue only if you approve this cloud upload and possible charge."
                                            ) },
                                            confirmButton = {
                                                TextButton(
                                                    onClick = {
                                                        runwayConfirmGeneration = false
                                                        runwayBusy = true
                                                        runwayStatus = "Submitting approved generation request to Runway…"
                                                        scope.launch {
                                                            try {
                                                                val key = RunwayCredentialStore.read(context).orEmpty()
                                                                check(key.isNotBlank()) { "Save your Runway API key first." }
                                                                val request = VideoGenerationRequest(
                                                                    prompt = runwayPrompt.trim(),
                                                                    modelId = RunwayVideoGenerationProvider.DEFAULT_MODEL,
                                                                    durationSeconds = runwayDurationSeconds,
                                                                    aspectRatio = runwayAspectRatio
                                                                )
                                                                val provider = RunwayVideoGenerationProvider(key)
                                                                val local = VideoGenerationJob(
                                                                    id = java.util.UUID.randomUUID().toString(),
                                                                    prompt = runwayPrompt.trim(),
                                                                    providerId = RunwayVideoGenerationProvider.PROVIDER_ID,
                                                                    modelId = RunwayVideoGenerationProvider.DEFAULT_MODEL
                                                                ).beginSubmission()
                                                                val remote = provider.submit(request)
                                                                saveRunwayJob(VideoGenerationProviderMapper.submitted(local, remote))
                                                                runwayStatus = "Runway accepted the task. Check status after a short wait; no progress is invented."
                                                            } catch (error: Exception) {
                                                                runwayStatus = error.message ?: "Runway video request failed."
                                                            } finally { runwayBusy = false }
                                                        }
                                                    },
                                                    enabled = !runwayBusy
                                                ) { Text("Approve and generate") }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { runwayConfirmGeneration = false }) { Text("Cancel") }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            val previewScenes = plan.filter { !it.mediaUri.isNullOrBlank() }
                            val estimatedRuntimeMs = if (previewScenes.isEmpty()) 0L else runCatching {
                                val titleMs = (titleDurationText.toIntOrNull() ?: 3).coerceIn(2, 8) * 1_000L
                                PlacedSceneTimeline.calculateTotalDurationMs(
                                    PlacedSceneTimeline.buildSceneSlots(
                                        previewScenes.map(::sceneTimelineDurationMs),
                                        previewScenes.map { it.transitionAfter },
                                        if (openingTitle.isNotBlank()) titleMs else 0L,
                                        previewScenes.map { it.timelineStartMs }
                                    ),
                                    if (endingTitle.isNotBlank()) titleMs else 0L
                                )
                            }.getOrDefault(0L)
                            val sceneSlots = if (previewScenes.isEmpty()) emptyList() else runCatching {
                                val titleMs = (titleDurationText.toIntOrNull() ?: 3).coerceIn(2, 8) * 1_000L
                                PlacedSceneTimeline.buildSceneSlots(
                                    sceneDurationsMs = previewScenes.map(::sceneTimelineDurationMs),
                                    transitions = previewScenes.map { it.transitionAfter },
                                    openingTitleDurationMs = if (openingTitle.isNotBlank()) titleMs else 0L,
                                    requestedStartsMs = previewScenes.map { it.timelineStartMs }
                                )
                            }.getOrDefault(emptyList())
                            val baseEditorTimeline = runCatching {
                                ProjectTimelineFactory.build(
                                    scenes = previewScenes.map { ProjectTimelineScene(it.mediaUri.orEmpty(), it.clipStartMs) },
                                    sceneSlots = sceneSlots,
                                    musicUri = backgroundAudioUri?.toString(),
                                    voiceoverUri = voiceoverAudioUri?.toString(),
                                    durationMs = estimatedRuntimeMs,
                                    musicGain = musicVolume,
                                    voiceoverGain = voiceoverVolume
                                )
                            }.getOrDefault(MultiTrackTimeline())
                            val editorTimeline = runCatching {
                                val withAudioLayers = audioLayers.fold(baseEditorTimeline) { timeline, clip ->
                                    val sourceStart = clip.sourceStartMs.coerceIn(0L, clip.durationMs - 1L)
                                    val start = clip.startMs.coerceIn(0L, (estimatedRuntimeMs - 1L).coerceAtLeast(0L))
                                    val sourceEnd = minOf(clip.sourceEndMs, sourceStart + ((estimatedRuntimeMs - start).coerceAtLeast(0L) * clip.playbackSpeed).toLong())
                                    if (sourceEnd <= sourceStart || estimatedRuntimeMs <= start) timeline else timeline.add(TimelineClip(clip.id, clip.track, clip.uri, start, sourceStart, sourceEnd, playbackSpeed = clip.playbackSpeed, gain = clip.gain, fadeInMs = clip.fadeInMs, fadeOutMs = clip.fadeOutMs))
                                }
                                val withEffects = soundEffects.fold(withAudioLayers) { timeline, effect ->
                                    val start = effect.startMs.coerceIn(0L, (estimatedRuntimeMs - 1L).coerceAtLeast(0L))
                                    val sourceEnd = minOf(effect.durationMs, (estimatedRuntimeMs - start).coerceAtLeast(0L))
                                    if (sourceEnd <= 0L) timeline else timeline.add(TimelineClip(effect.id, TimelineTrack.SOUND_EFFECT, effect.uri, start, 0L, sourceEnd, gain = effect.gain, fadeInMs = effect.fadeInMs.coerceAtMost(sourceEnd), fadeOutMs = effect.fadeOutMs.coerceAtMost(sourceEnd)))
                                }
                                videoOverlays.fold(withEffects) { timeline, clip ->
                                    val start = clip.startMs.coerceAtLeast(0L)
                                    val sourceStart = clip.sourceStartMs.coerceIn(0L, clip.durationMs - 1L)
                                    val sourceEnd = minOf(clip.sourceEndMs, sourceStart + (estimatedRuntimeMs - start).coerceAtLeast(0L))
                                    if (estimatedRuntimeMs <= start || sourceEnd <= sourceStart) timeline else timeline.add(TimelineClip(clip.id, clip.track, clip.uri, start, sourceStart, sourceEnd))
                                }
                            }.getOrDefault(baseEditorTimeline)
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("NOVA VIDEO EDITOR", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Trim a clip and export MP4", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = { undoSceneEdit() },
                                            enabled = editHistory.undo.isNotEmpty(),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("↶ Undo scene edit") }
                                        OutlinedButton(
                                            onClick = { redoSceneEdit() },
                                            enabled = editHistory.redo.isNotEmpty(),
                                            modifier = Modifier.weight(1f)
                                        ) { Text("↷ Redo scene edit") }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { undoAudioEdit() }, enabled = audioEditHistory.undo.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("↶ Undo audio") }
                                        OutlinedButton(onClick = { redoAudioEdit() }, enabled = audioEditHistory.redo.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("↷ Redo audio") }
                                    }
                                    Text("Audio history • ${audioEditHistory.undo.size}/50 steps • clip import, remove, split, move and trim", color = muted, fontSize = 10.sp)
                                    Text(
                                        "Scene history • ${editHistory.undo.size}/50 steps • covers scene order, duration, transitions, media assignment and split edits",
                                        color = muted,
                                        fontSize = 10.sp
                                    )
                                    Text("This trim tool uses Media3 clipping and export to create a new MP4 for the selected start/end range, retaining supported audio and video. Export may take longer because media can be re-encoded.", color = muted, fontSize = 12.sp)
                                    Divider(color = Color(0xFF344158))
                                    Text("VIDEO OVERLAY TRACKS • PICTURE-IN-PICTURE", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Add videos on two independent overlay tracks. They appear as smaller picture-in-picture windows over the main scene during export.", color = muted, fontSize = 12.sp)
                                    OutlinedButton(onClick = { videoOverlayPicker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) {
                                        Text("＋ Add video overlay clips")
                                    }
                                    Text(videoOverlayNotice, color = muted, fontSize = 11.sp)
                                    videoOverlays.forEach { clip ->
                                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF26364B))) {
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text("${if (clip.track == TimelineTrack.VIDEO_OVERLAY_1) "OVERLAY 1 • TOP RIGHT" else "OVERLAY 2 • BOTTOM RIGHT"} • ${SceneTimeline.formatDuration(clip.sourceEndMs - clip.sourceStartMs)}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                Text("Timeline start • ${SceneTimeline.formatDuration(clip.startMs)}", color = cyan, fontSize = 10.sp)
                                                Text("Overlay size • ${(clip.scale * 100).toInt()}%", color = muted, fontSize = 10.sp)
                                                Slider(value = clip.scale, onValueChange = { value ->
                                                    videoOverlays = videoOverlays.map { if (it.id == clip.id) it.copy(scale = value.coerceIn(0.15f, 0.60f)) else it }
                                                    prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
                                                }, valueRange = 0.15f..0.60f)
                                                Text("Horizontal position • ${(clip.anchorX * 100).toInt()}", color = muted, fontSize = 10.sp)
                                                Slider(value = clip.anchorX, onValueChange = { value ->
                                                    videoOverlays = videoOverlays.map { if (it.id == clip.id) it.copy(anchorX = value.coerceIn(-0.90f, 0.90f)) else it }
                                                    prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
                                                }, valueRange = -0.90f..0.90f)
                                                Text("Vertical position • ${(clip.anchorY * 100).toInt()}", color = muted, fontSize = 10.sp)
                                                Slider(value = clip.anchorY, onValueChange = { value ->
                                                    videoOverlays = videoOverlays.map { if (it.id == clip.id) it.copy(anchorY = value.coerceIn(-0.90f, 0.90f)) else it }
                                                    prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
                                                }, valueRange = -0.90f..0.90f)
                                                Slider(value = clip.startMs.coerceIn(0L, estimatedRuntimeMs.coerceAtLeast(0L)).toFloat(),
                                                    onValueChange = { value ->
                                                        videoOverlays = videoOverlays.map { if (it.id == clip.id) it.copy(startMs = value.toLong().coerceIn(0L, (estimatedRuntimeMs - 1L).coerceAtLeast(0L))) else it }
                                                        prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
                                                    },
                                                    valueRange = 0f..estimatedRuntimeMs.coerceAtLeast(1L).toFloat())
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    TextButton(onClick = {
                                                        val nextTrack = if (clip.track == TimelineTrack.VIDEO_OVERLAY_1) TimelineTrack.VIDEO_OVERLAY_2 else TimelineTrack.VIDEO_OVERLAY_1
                                                        videoOverlays = videoOverlays.map { if (it.id == clip.id) it.copy(track = nextTrack) else it }
                                                        prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
                                                    }, modifier = Modifier.weight(1f)) { Text("Switch overlay position") }
                                                    TextButton(onClick = {
                                                        videoOverlays = videoOverlays.filterNot { it.id == clip.id }
                                                        prefs.edit().putString("video_overlays_json", writeVideoOverlays(videoOverlays)).apply()
                                                        videoOverlayNotice = "Overlay clip removed."
                                                    }, modifier = Modifier.weight(1f)) { Text("Remove") }
                                                }
                                            }
                                        }
                                    }
                                    Text("SCENE REEL EXPORT", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Create a single MP4 with optional title cards, ordered scenes, background music, voice-over and embedded subtitles. Original scene clip audio is muted.", color = muted, fontSize = 12.sp)
                                    Text("OUTPUT FRAME RATE • $exportFrameRate FPS", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        VideoExportFrameRate.SUPPORTED.forEach { fps ->
                                            OutlinedButton(
                                                onClick = {
                                                    exportFrameRate = fps
                                                    prefs.edit().putInt("scene_export_fps", fps).apply()
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) { Text(if (exportFrameRate == fps) "✓ $fps FPS" else "$fps FPS") }
                                        }
                                    }
                                    Text("24 FPS • cinematic motion   |   30 FPS • standard   |   60 FPS • smoother motion. Final support depends on the device encoder.", color = muted, fontSize = 10.sp)
                                    OutlinedTextField(value = imageDurationText, onValueChange = { imageDurationText = it.filter(Char::isDigit).take(2) }, modifier = Modifier.fillMaxWidth(), label = { Text("Default image duration (2–20 seconds)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                    OutlinedTextField(value = openingTitle, onValueChange = { value -> openingTitle = value.take(60); prefs.edit().putString("opening_title", value.take(60)).apply() }, modifier = Modifier.fillMaxWidth(), label = { Text("Opening title (optional)") }, singleLine = true)
                                    OutlinedTextField(value = endingTitle, onValueChange = { value -> endingTitle = value.take(60); prefs.edit().putString("ending_title", value.take(60)).apply() }, modifier = Modifier.fillMaxWidth(), label = { Text("Closing title (optional)") }, singleLine = true)
                                    OutlinedTextField(value = titleDurationText, onValueChange = { titleDurationText = it.filter(Char::isDigit).take(1) }, modifier = Modifier.fillMaxWidth(), label = { Text("Title card duration (2–8 seconds)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                     Text("Assigned scene assets: ${previewScenes.size}", color = cyan, fontSize = 12.sp)
                                     Text(
                                         if (previewScenes.isEmpty()) "ESTIMATED REEL LENGTH • Assign scene media to calculate"
                                         else "ESTIMATED REEL LENGTH • ${SceneTimeline.formatDuration(estimatedRuntimeMs)}",
                                         color = Color(0xFF86EFAC),
                                         fontWeight = FontWeight.Bold,
                                         fontSize = 13.sp
                                     )
                                     Text("Estimate uses each assigned scene's selected duration plus title cards and black-pause transitions. Video clips shorter than the selected duration can make the final export shorter.",
                                         color = muted, fontSize = 11.sp)
                                     if (sceneSlots.isNotEmpty()) {
                                         Divider(color = Color(0xFF344158))
                                         Text("SCENE TIMELINE • ABSOLUTE POSITIONS", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                         if (openingTitle.isNotBlank()) {
                                             Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                 Text("Opening title", color = Color.White, fontSize = 12.sp)
                                                 Text("00:00 – ${SceneTimeline.formatDuration(sceneSlots.first().startMs)}", color = muted, fontSize = 11.sp)
                                             }
                                         }
                                         sceneSlots.forEach { slot ->
                                             val scene = previewScenes.getOrNull(slot.sceneIndex)
                                             if (scene != null) {
                                                 Card(
                                                     colors = CardDefaults.cardColors(containerColor = Color(0xFF202F49)),
                                                     shape = RoundedCornerShape(10.dp)
                                                 ) {
                                                     Row(
                                                         Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp)
                                                             .pointerInput(scene, slot.sceneIndex, previewScenes.size) {
                                                                 var dragDistancePx = 0f
                                                                 detectDragGestures(
                                                                     onDragEnd = {
                                                                         val dragThresholdPx = size.height * 0.5f
                                                                         val direction = when {
                                                                             dragDistancePx <= -dragThresholdPx -> -1
                                                                             dragDistancePx >= dragThresholdPx -> 1
                                                                             else -> 0
                                                                         }
                                                                         val targetScene = previewScenes.getOrNull(slot.sceneIndex + direction)
                                                                         val fromIndex = plan.indexOf(scene)
                                                                         val targetIndex = targetScene?.let(plan::indexOf) ?: -1
                                                                         if (direction != 0 && fromIndex >= 0 && targetIndex >= 0) {
                                                                             applySceneEdit(SceneOrder.move(plan, fromIndex, targetIndex))
                                                                             projectNotice = "Scene reordered on the video track. Timeline positions were recalculated; undo is available."
                                                                         }
                                                                         dragDistancePx = 0f
                                                                     },
                                                                     onDragCancel = { dragDistancePx = 0f }
                                                                 ) { change, dragAmount ->
                                                                     change.consume()
                                                                     dragDistancePx += dragAmount.y
                                                                 }
                                                             },
                                                         horizontalArrangement = Arrangement.SpaceBetween,
                                                         verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                                     ) {
                                                         Column(Modifier.weight(1f)) {
                                                             Text("SCENE ${slot.sceneIndex + 1} • DRAG HEADER ↑↓ TO REORDER", color = cyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                                             Text(scene.title.ifBlank { "Untitled scene" }, color = Color.White, fontSize = 12.sp, maxLines = 1)
                                                         }
                                                         Text(
                                                             "${SceneTimeline.formatDuration(slot.startMs)} – ${SceneTimeline.formatDuration(slot.endMs)}",
                                                             color = Color(0xFF86EFAC),
                                                             fontSize = 11.sp,
                                                             fontWeight = FontWeight.SemiBold
                                                         )
                                                     }
                                                 }
                                                 val sourceIndex = plan.indexOf(scene)
                                                 val previousScene = previewScenes.getOrNull(slot.sceneIndex - 1)
                                                 val nextScene = previewScenes.getOrNull(slot.sceneIndex + 1)
                                                 val previousSlot = sceneSlots.getOrNull(slot.sceneIndex - 1)
                                                 val minimumStartMs = if (previousSlot == null) {
                                                     if (openingTitle.isNotBlank()) (titleDurationText.toIntOrNull() ?: 3).coerceIn(2, 8) * 1_000L else 0L
                                                 } else previousSlot.endMs + SceneTimeline.transitionPauseDurationMs(previewScenes[slot.sceneIndex - 1].transitionAfter)
                                                 Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                     OutlinedButton(
                                                         onClick = {
                                                             if (sourceIndex >= 0) {
                                                                 val nextStart = (slot.startMs - 500L).coerceAtLeast(minimumStartMs)
                                                                 applySceneEdit(plan.mapIndexed { i, item -> if (i == sourceIndex) item.copy(timelineStartMs = nextStart) else item })
                                                                 projectNotice = "Clip moved earlier on the video track. Following clips were reflowed; undo is available."
                                                             }
                                                         },
                                                         enabled = sourceIndex >= 0 && slot.startMs > minimumStartMs,
                                                         modifier = Modifier.weight(1f)
                                                     ) { Text("← 0.5s") }
                                                     OutlinedButton(
                                                         onClick = {
                                                             if (sourceIndex >= 0) {
                                                                 val nextStart = Math.addExact(slot.startMs, 500L)
                                                                 applySceneEdit(plan.mapIndexed { i, item -> if (i == sourceIndex) item.copy(timelineStartMs = nextStart) else item })
                                                                 projectNotice = "Added 0.5s placement gap before this clip. Following clips were reflowed; undo is available."
                                                             }
                                                         },
                                                         enabled = sourceIndex >= 0,
                                                         modifier = Modifier.weight(1f)
                                                     ) { Text("+ 0.5s gap") }
                                                     OutlinedButton(
                                                         onClick = {
                                                             if (sourceIndex >= 0) {
                                                                 applySceneEdit(plan.mapIndexed { i, item -> if (i == sourceIndex) item.copy(timelineStartMs = null) else item })
                                                                 projectNotice = "Clip placement reset to automatic sequential position."
                                                             }
                                                         },
                                                         enabled = sourceIndex >= 0 && scene.timelineStartMs != null,
                                                         modifier = Modifier.weight(1f)
                                                     ) { Text("Auto") }
                                                 }
                                                 Row(
                                                     Modifier.fillMaxWidth(),
                                                     horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                 ) {
                                                     OutlinedButton(
                                                         onClick = {
                                                             val target = previousScene?.let(plan::indexOf) ?: -1
                                                             if (sourceIndex >= 0 && target >= 0) applySceneEdit(SceneOrder.move(plan, sourceIndex, target))
                                                         },
                                                         enabled = sourceIndex >= 0 && previousScene != null,
                                                         modifier = Modifier.weight(1f)
                                                     ) { Text("↑ Move earlier") }
                                                     OutlinedButton(
                                                         onClick = {
                                                             val target = nextScene?.let(plan::indexOf) ?: -1
                                                             if (sourceIndex >= 0 && target >= 0) applySceneEdit(SceneOrder.move(plan, sourceIndex, target))
                                                         },
                                                         enabled = sourceIndex >= 0 && nextScene != null,
                                                         modifier = Modifier.weight(1f)
                                                     ) { Text("↓ Move later") }
                                                      OutlinedButton(
                                                          onClick = {
                                                              if (sourceIndex in plan.indices && plan.size < 100) {
                                                                  val original = plan[sourceIndex]
                                                                  val duplicate = original.copy(title = (original.title.ifBlank { "Untitled scene" } + " (Copy)").take(120))
                                                                  applySceneEdit(SceneOrder.insertAfter(plan, sourceIndex, duplicate, 100))
                                                              }
                                                          },
                                                          enabled = sourceIndex >= 0 && plan.size < 100,
                                                          modifier = Modifier.weight(1f)
                                                      ) { Text("＋ Duplicate") }
                                                 }
                                                 val sourceRange = runCatching {
                                                     SceneSourceRange(
                                                         scene.clipStartMs,
                                                         scene.clipEndMs ?: Math.addExact(
                                                             scene.clipStartMs,
                                                             scene.durationSeconds.coerceIn(2, 20) * 1_000L
                                                         )
                                                     )
                                                 }.getOrNull()
                                                 if (sourceRange != null) {
                                                     Text(
                                                         "SOURCE TRIM • ${SceneTimeline.formatDuration(sourceRange.startMs)} – ${SceneTimeline.formatDuration(sourceRange.endMs)}",
                                                         color = muted,
                                                         fontSize = 10.sp
                                                     )
                                                     Row(
                                                         Modifier.fillMaxWidth(),
                                                         horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                     ) {
                                                         OutlinedButton(
                                                             onClick = {
                                                                 runCatching {
                                                                     val trimmed = SceneSourceTrim.trimStart(sourceRange)
                                                                     applySceneEdit(plan.mapIndexed { index, item ->
                                                                         if (index == sourceIndex) item.copy(
                                                                             clipStartMs = trimmed.startMs,
                                                                             clipEndMs = trimmed.endMs
                                                                         ) else item
                                                                     })
                                                                     projectNotice = "Trimmed 0.5 seconds from the start of ${scene.title}."
                                                                 }.onFailure { projectNotice = it.message ?: "Could not trim scene start." }
                                                             },
                                                             enabled = sourceRange.durationMs > SceneSourceTrim.MIN_CLIP_DURATION_MS,
                                                             modifier = Modifier.weight(1f)
                                                         ) { Text("Trim start") }
                                                         OutlinedButton(
                                                             onClick = {
                                                                 runCatching {
                                                                     val trimmed = SceneSourceTrim.trimEnd(sourceRange)
                                                                     applySceneEdit(plan.mapIndexed { index, item ->
                                                                         if (index == sourceIndex) item.copy(
                                                                             clipStartMs = trimmed.startMs,
                                                                             clipEndMs = trimmed.endMs
                                                                         ) else item
                                                                     })
                                                                     projectNotice = "Trimmed 0.5 seconds from the end of ${scene.title}."
                                                                 }.onFailure { projectNotice = it.message ?: "Could not trim scene end." }
                                                             },
                                                             enabled = sourceRange.durationMs > SceneSourceTrim.MIN_CLIP_DURATION_MS,
                                                             modifier = Modifier.weight(1f)
                                                         ) { Text("Trim end") }
                                                         OutlinedButton(
                                                             onClick = {
                                                                 applySceneEdit(plan.mapIndexed { index, item ->
                                                                     if (index == sourceIndex) item.copy(clipStartMs = 0L, clipEndMs = null) else item
                                                                 })
                                                                 projectNotice = "Source trim reset for ${scene.title}."
                                                             },
                                                             enabled = scene.clipStartMs != 0L || scene.clipEndMs != null,
                                                             modifier = Modifier.weight(1f)
                                                         ) { Text("Reset") }
                                                     }
                                                 }
                                                 val transitionMs = SceneTimeline.transitionPauseDurationMs(scene.transitionAfter)
                                                 if (slot.sceneIndex < sceneSlots.lastIndex && transitionMs > 0L) {
                                                     Text(
                                                         "↳ ${scene.transitionAfter} • ${SceneTimeline.formatDuration(transitionMs)}",
                                                         color = Color(0xFFFFD166),
                                                         fontSize = 10.sp,
                                                         modifier = Modifier.padding(start = 10.dp)
                                                     )
                                                 }
                                             }
                                         }
                                         if (endingTitle.isNotBlank()) {
                                             Text("Closing title • final ${SceneTimeline.formatDuration((titleDurationText.toIntOrNull() ?: 3).coerceIn(2, 8) * 1_000L)}", color = muted, fontSize = 11.sp)
                                         }
                                     }
                                    if (sceneSlots.isNotEmpty()) {
                                        Divider(color = Color(0xFF344158))
                                        Text("MULTI-TRACK LAYERS • MIX PREVIEW", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Video, music and voice-over are composed as separate export tracks. Audio tracks are clipped to the estimated reel length.", color = muted, fontSize = 10.sp)
                                        Surface(color = Color(0xFF123B4A), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                Text("VIDEO TRACK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                                Text("${editorTimeline.clipsOn(TimelineTrack.VIDEO).size} clips • ${SceneTimeline.formatDuration(estimatedRuntimeMs)}", color = Color(0xFF67E8F9), fontSize = 11.sp)
                                            }
                                        }
                                        Surface(color = if (backgroundAudioUri != null) Color(0xFF3B2F16) else Color(0xFF202A3A), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                Text("MUSIC TRACK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                                Text(if (editorTimeline.clipsOn(TimelineTrack.MUSIC).isNotEmpty()) "Looped to reel • ${(musicVolume * 100).toInt()}%" else "Not assigned", color = if (backgroundAudioUri != null) Color(0xFFFCD34D) else muted, fontSize = 11.sp)
                                            }
                                        }
                                        Surface(color = if (voiceoverAudioUri != null) Color(0xFF183A2C) else Color(0xFF202A3A), shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                Text("VOICE-OVER TRACK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                                Text(if (editorTimeline.clipsOn(TimelineTrack.VOICEOVER).isNotEmpty()) "Separate layer • ${(voiceoverVolume * 100).toInt()}%" else "Not assigned", color = if (voiceoverAudioUri != null) Color(0xFF86EFAC) else muted, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    if (audioLayers.isNotEmpty()) {
                                        Text("EDIT TIMELINE • CLIP POSITIONS", color = cyan, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                        AudioClipTimelineOverview(
                                            clips = audioLayers,
                                            durationMs = estimatedRuntimeMs,
                                            onMoveClip = { clipId, startMs ->
                                                recordAudioEdit()
                                                audioLayers = audioLayers.map { if (it.id == clipId) it.copy(startMs = startMs) else it }
                                                prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply()
                                            },
                                            onTrimClip = { clipId, sourceStartMs, sourceEndMs ->
                                                recordAudioEdit()
                                                audioLayers = audioLayers.map { if (it.id == clipId) it.copy(sourceStartMs = sourceStartMs, sourceEndMs = sourceEndMs) else it }
                                                prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply()
                                            }
                                        )
                                    }
                                    OutlinedButton(onClick = { backgroundAudioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text(if (backgroundAudioUri == null) "＋ Add background music" else "Change background music") }
                                    OutlinedButton(onClick = { musicLayersPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text("＋ Add multiple music clips") }
                                    OutlinedButton(onClick = { voiceLayersPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text("＋ Add multiple voice-over clips") }
                                    Text(audioLayerNotice, color = muted, fontSize = 11.sp)
                                    audioLayers.forEachIndexed { index, clip ->
                                        Card(colors = CardDefaults.cardColors(containerColor = if (clip.track == TimelineTrack.MUSIC) Color(0xFF302817) else Color(0xFF173329))) {
                                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                 var waveformExpanded by remember(clip.id) { mutableStateOf(false) }
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("${if (clip.track == TimelineTrack.MUSIC) "MUSIC" else "VOICE"} ${index + 1} • ${clip.durationMs / 1000f}s", color = Color.White, fontSize = 12.sp)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        TextButton(onClick = {
                                                            if (audioLayers.size >= MultiTrackTimeline.MAX_CLIPS) {
                                                                audioLayerNotice = "Audio clip limit reached."
                                                            } else {
                                                                recordAudioEdit()
                                                                val clipDuration = AudioLayerFadeSettings.timelineDurationMs(clip.sourceStartMs, clip.sourceEndMs, clip.playbackSpeed)
                                                                val duplicate = clip.copy(id = "${clip.id}_copy_${System.currentTimeMillis()}", startMs = Math.addExact(clip.startMs, clipDuration))
                                                                audioLayers = audioLayers + duplicate
                                                                prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply()
                                                                audioLayerNotice = "Audio clip duplicated after the original."
                                                            }
                                                        }) { Text("Duplicate") }
                                                        TextButton(onClick = { recordAudioEdit(); audioLayers = audioLayers.filterNot { it.id == clip.id }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }) { Text("Remove") }
                                                    }
                                                }
                                                TextButton(onClick = { waveformExpanded = !waveformExpanded }) {
    Text(if (waveformExpanded) "Hide decoded waveform" else "Show decoded waveform")
}
if (waveformExpanded) {
    AudioWaveformPreview(Uri.parse(clip.uri), if (clip.track == TimelineTrack.MUSIC) Color(0xFFFCD34D) else Color(0xFF86EFAC))
}
Text("TIMELINE POSITION • ${SceneTimeline.formatDuration(clip.startMs)}", color = Color(0xFF67E8F9), fontSize = 10.sp)
                                                Slider(value = clip.startMs.coerceIn(0L, estimatedRuntimeMs.coerceAtLeast(0L)).toFloat(), onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:position"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(startMs = v.toLong()) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = 0f..estimatedRuntimeMs.coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:position") })
                                                Text("SOURCE IN • ${SceneTimeline.formatDuration(clip.sourceStartMs)}", color = muted, fontSize = 10.sp)
                                                Slider(value = clip.sourceStartMs.toFloat(), onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:source-in"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(sourceStartMs = v.toLong().coerceIn(0L, clip.sourceEndMs - 1L)) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = 0f..(clip.sourceEndMs - 1L).coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:source-in") })
                                                Text("SOURCE OUT • ${SceneTimeline.formatDuration(clip.sourceEndMs)}", color = muted, fontSize = 10.sp)
                                                Slider(value = clip.sourceEndMs.toFloat(), onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:source-out"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(sourceEndMs = v.toLong().coerceIn(clip.sourceStartMs + 1L, clip.durationMs)) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = (clip.sourceStartMs + 1L).toFloat()..clip.durationMs.coerceAtLeast(clip.sourceStartMs + 1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:source-out") })
                                                Text("PLAYBACK SPEED • ${"%.2f".format(clip.playbackSpeed)}x", color = Color(0xFF93C5FD), fontSize = 10.sp)
                                                Slider(value = clip.playbackSpeed, onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:speed"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(playbackSpeed = v) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = 0.25f..4f, onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:speed") })
                                                Text("GAIN • ${(clip.gain * 100).toInt()}%", color = Color(0xFFC4B5FD), fontSize = 10.sp)
                                                Slider(value = clip.gain, onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:gain"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(gain = v) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = 0f..2f, onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:gain") })
                                                val fadeLimitMs = minOf(5_000L, AudioLayerFadeSettings.timelineDurationMs(clip.sourceStartMs, clip.sourceEndMs, clip.playbackSpeed))
                                                val safeFades = AudioLayerFadeSettings.fromRaw(clip.fadeInMs, clip.fadeOutMs, fadeLimitMs)
                                                Text("FADE IN • ${(safeFades.fadeInMs / 100) / 10f}s", color = Color(0xFF67E8F9), fontSize = 10.sp)
                                                Slider(value = safeFades.fadeInMs.toFloat(), onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:fade-in"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(fadeInMs = v.toLong().coerceIn(0L, fadeLimitMs)) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = 0f..fadeLimitMs.coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:fade-in") })
                                                Text("FADE OUT • ${(safeFades.fadeOutMs / 100) / 10f}s", color = Color(0xFF67E8F9), fontSize = 10.sp)
                                                Slider(value = safeFades.fadeOutMs.toFloat(), onValueChange = { v -> beginAudioSliderEdit("clip:${clip.id}:fade-out"); audioLayers = audioLayers.map { if (it.id == clip.id) it.copy(fadeOutMs = v.toLong().coerceIn(0L, fadeLimitMs)) else it }; prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply() }, valueRange = 0f..fadeLimitMs.coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("clip:${clip.id}:fade-out") })
                                                OutlinedButton(onClick = {
                                                    val splitSource = clip.sourceStartMs + (clip.sourceEndMs - clip.sourceStartMs) / 2L
                                                    val splitOffset = splitSource - clip.sourceStartMs
                                                    if (splitSource > clip.sourceStartMs && splitSource < clip.sourceEndMs && audioLayers.size < MultiTrackTimeline.MAX_CLIPS) {
                                                        recordAudioEdit()
                                                        val right = clip.copy(id = "${clip.id}_split_${System.currentTimeMillis()}", startMs = clip.startMs + (splitOffset / clip.playbackSpeed).toLong(), sourceStartMs = splitSource)
                                                        audioLayers = audioLayers.flatMap { if (it.id == clip.id) listOf(it.copy(sourceEndMs = splitSource), right) else listOf(it) }
                                                        prefs.edit().putString("audio_layers_json", writeAudioLayers(audioLayers)).apply()
                                                        audioLayerNotice = "Clip split into two continuous audio segments."
                                                    } else audioLayerNotice = "Clip cannot be split further or the track limit is reached."
                                                }, modifier = Modifier.fillMaxWidth()) { Text("Split clip at midpoint") }
                                            }
                                        }
                                    }
                                    if (backgroundAudioUri != null) {
                                        Text("Background music selected", color = Color(0xFF86EFAC), fontSize = 12.sp)
                                        AudioWaveformPreview(backgroundAudioUri!!, Color(0xFFFCD34D))
                                        TextButton(onClick = { backgroundAudioUri = null; prefs.edit().remove("background_audio_uri").apply() }) { Text("Remove music") }
                                    }
                                    OutlinedButton(onClick = { voiceoverAudioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text(if (voiceoverAudioUri == null) "＋ Add separate voice-over audio" else "Change voice-over audio") }
                                    if (voiceoverAudioUri != null) {
                                        Text("Separate voice-over track selected", color = Color(0xFF86EFAC), fontSize = 12.sp)
                                        AudioWaveformPreview(voiceoverAudioUri!!, Color(0xFF86EFAC))
                                        TextButton(onClick = { voiceoverAudioUri = null; prefs.edit().remove("voiceover_audio_uri").apply() }) { Text("Remove voice-over") }
                                    }
                                    if (backgroundAudioUri != null) {
                                        Text("MUSIC LEVEL • ${(musicVolume * 100).toInt()}%", color = Color(0xFF67E8F9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Slider(value = musicVolume, onValueChange = { musicVolume = it; prefs.edit().putFloat("music_volume", it).apply() }, valueRange = 0f..1f)
                                    }
                                    if (voiceoverAudioUri != null) {
                                        Text("VOICE-OVER LEVEL • ${(voiceoverVolume * 100).toInt()}%", color = Color(0xFF67E8F9), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Slider(value = voiceoverVolume, onValueChange = { voiceoverVolume = it; prefs.edit().putFloat("voiceover_volume", it).apply() }, valueRange = 0f..1f)
                                    }
                                    if (backgroundAudioUri != null) {
                                        Text("MUSIC FADE IN • ${musicFadeInSeconds} sec", color = Color(0xFFFCD34D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Slider(value = musicFadeInSeconds, onValueChange = { musicFadeInSeconds = it; prefs.edit().putFloat("music_fade_in_seconds", it).apply() }, valueRange = 0f..8f)
                                        Text("MUSIC FADE OUT • ${musicFadeOutSeconds} sec", color = Color(0xFFFCD34D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Slider(value = musicFadeOutSeconds, onValueChange = { musicFadeOutSeconds = it; prefs.edit().putFloat("music_fade_out_seconds", it).apply() }, valueRange = 0f..8f)
                                    }
                                    if (voiceoverAudioUri != null) {
                                        Text("VOICE FADE IN • ${voiceFadeInSeconds} sec", color = Color(0xFF86EFAC), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Slider(value = voiceFadeInSeconds, onValueChange = { voiceFadeInSeconds = it; prefs.edit().putFloat("voice_fade_in_seconds", it).apply() }, valueRange = 0f..5f)
                                        Text("VOICE FADE OUT • ${voiceFadeOutSeconds} sec", color = Color(0xFF86EFAC), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Slider(value = voiceFadeOutSeconds, onValueChange = { voiceFadeOutSeconds = it; prefs.edit().putFloat("voice_fade_out_seconds", it).apply() }, valueRange = 0f..5f)
                                    }
                                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A))) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("AUTOMATIC MUSIC DUCKING", color = Color(0xFF67E8F9), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                    Text("Lower music while voice-over is active, then smoothly restore it.", color = muted, fontSize = 10.sp)
                                                }
                                                Switch(checked = automaticDuckingEnabled, onCheckedChange = {
                                                    automaticDuckingEnabled = it
                                                    prefs.edit().putBoolean("automatic_ducking_enabled", it).apply()
                                                })
                                            }
                                            if (automaticDuckingEnabled) {
                                                Text("MUSIC DURING SPEECH • ${(duckingGain * 100).toInt()}%", color = Color(0xFFFCD34D), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                Slider(value = duckingGain, onValueChange = { duckingGain = it; prefs.edit().putFloat("ducking_gain", it).apply() }, valueRange = 0f..1f)
                                                Text("ATTACK • ${duckingAttackMs.toInt()} ms", color = Color(0xFF67E8F9), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                Slider(value = duckingAttackMs, onValueChange = { duckingAttackMs = it; prefs.edit().putFloat("ducking_attack_ms", it).apply() }, valueRange = 0f..1000f)
                                                Text("RELEASE • ${duckingReleaseMs.toInt()} ms", color = Color(0xFF67E8F9), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                Slider(value = duckingReleaseMs, onValueChange = { duckingReleaseMs = it; prefs.edit().putFloat("ducking_release_ms", it).apply() }, valueRange = 0f..2000f)
                                            } else {
                                                Text("Music ducking is disabled. Music will keep its selected level during dialogue.", color = muted, fontSize = 10.sp)
                                            }
                                        }
                                    }
                                    Divider(color = Color(0xFF344158))
                                    Text("SOUND EFFECTS TRACK • ${soundEffects.size} CLIP(S)", color = Color(0xFFC4B5FD), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    Text("Import multiple SFX clips, place them on the reel timeline, adjust position and gain, then include them in MP4 export.", color = muted, fontSize = 11.sp)
                                    OutlinedButton(onClick = { soundEffectPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) { Text("＋ Add sound effects") }
                                    soundEffects.forEachIndexed { index, effect ->
                                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF24213D))) {
                                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("SFX ${index + 1} • ${effect.durationMs / 1000f}s", color = Color.White, fontSize = 12.sp)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        TextButton(onClick = {
                                                            if (soundEffects.size >= MultiTrackTimeline.MAX_CLIPS) {
                                                                soundEffectNotice = "Sound effect clip limit reached."
                                                            } else {
                                                                recordAudioEdit()
                                                                val duplicate = effect.copy(id = "${effect.id}_copy_${System.currentTimeMillis()}", startMs = Math.addExact(effect.startMs, effect.durationMs))
                                                                soundEffects = soundEffects + duplicate
                                                                prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply()
                                                                soundEffectNotice = "Sound effect duplicated after the original."
                                                            }
                                                        }) { Text("Duplicate") }
                                                        TextButton(onClick = { recordAudioEdit(); soundEffects = soundEffects.filterNot { it.id == effect.id }; prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply() }) { Text("Remove") }
                                                    }
                                                }
                                                Text("POSITION • ${SceneTimeline.formatDuration(effect.startMs)}", color = Color(0xFFC4B5FD), fontSize = 10.sp)
                                                Slider(value = effect.startMs.coerceIn(0L, estimatedRuntimeMs.coerceAtLeast(0L)).toFloat(), onValueChange = { v -> beginAudioSliderEdit("sfx:${effect.id}:position"); soundEffects = soundEffects.map { if (it.id == effect.id) it.copy(startMs = v.toLong()) else it }; prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply() }, valueRange = 0f..estimatedRuntimeMs.coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("sfx:${effect.id}:position") })
                                                Text("VOLUME • ${(effect.gain * 100).toInt()}%", color = Color(0xFFC4B5FD), fontSize = 10.sp)
                                                Slider(value = effect.gain, onValueChange = { v -> beginAudioSliderEdit("sfx:${effect.id}:gain"); soundEffects = soundEffects.map { if (it.id == effect.id) it.copy(gain = v) else it }; prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply() }, valueRange = 0f..2f, onValueChangeFinished = { finishAudioSliderEdit("sfx:${effect.id}:gain") })
                                                Text("FADE IN • ${(effect.fadeInMs / 100) / 10f}s", color = Color(0xFFC4B5FD), fontSize = 10.sp)
                                                Slider(value = effect.fadeInMs.coerceIn(0L, minOf(5_000L, effect.durationMs)).toFloat(), onValueChange = { v -> beginAudioSliderEdit("sfx:${effect.id}:fade-in"); soundEffects = soundEffects.map { if (it.id == effect.id) it.copy(fadeInMs = v.toLong().coerceIn(0L, effect.durationMs)) else it }; prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply() }, valueRange = 0f..minOf(5_000L, effect.durationMs).coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("sfx:${effect.id}:fade-in") })
                                                Text("FADE OUT • ${(effect.fadeOutMs / 100) / 10f}s", color = Color(0xFFC4B5FD), fontSize = 10.sp)
                                                Slider(value = effect.fadeOutMs.coerceIn(0L, minOf(5_000L, effect.durationMs)).toFloat(), onValueChange = { v -> beginAudioSliderEdit("sfx:${effect.id}:fade-out"); soundEffects = soundEffects.map { if (it.id == effect.id) it.copy(fadeOutMs = v.toLong().coerceIn(0L, effect.durationMs)) else it }; prefs.edit().putString("sound_effects_json", writeSoundEffects(soundEffects)).apply() }, valueRange = 0f..minOf(5_000L, effect.durationMs).coerceAtLeast(1L).toFloat(), onValueChangeFinished = { finishAudioSliderEdit("sfx:${effect.id}:fade-out") })
                                            }
                                        }
                                    }
                                    Text(soundEffectNotice, color = muted, fontSize = 11.sp)
                                    if (backgroundAudioUri != null && voiceoverAudioUri != null) {
                                        Text("Voice-forward mix: music is quieter by default.", color = muted, fontSize = 11.sp)
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Burn subtitles into MP4", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("Dialogue appears on the video; SRT export remains separate.", color = muted, fontSize = 11.sp)
                                        }
                                        Switch(checked = burnInSubtitles, onCheckedChange = { burnInSubtitles = it })
                                    }
                                    Text("SUBTITLE FONT SIZE • ${subtitleFontSize.toInt()} px", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Slider(value = subtitleFontSize, onValueChange = { subtitleFontSize = it; prefs.edit().putFloat("subtitle_font_size", it).apply() }, valueRange = 18f..32f)
                                    Text("SUBTITLE POSITION • ${subtitleBottomPadding.toInt()} px from bottom", color = Color(0xFFA78BFA), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Slider(value = subtitleBottomPadding, onValueChange = { subtitleBottomPadding = it; prefs.edit().putFloat("subtitle_bottom_padding", it).apply() }, valueRange = 8f..56f)
                                    Button(onClick = { sceneReelExportLauncher.launch("NOVA_scene_reel.mp4") }, enabled = plan.any { !it.mediaUri.isNullOrBlank() } && !sceneReelBusy, modifier = Modifier.fillMaxWidth()) { Text(if (sceneReelBusy) "Composing MP4…" else "Export scenes + audio as MP4") }
                                    OutlinedButton(onClick = {
                                        val exportScenes = plan.filter { !it.mediaUri.isNullOrBlank() }
                                        val sceneUris = exportScenes.mapNotNull { it.mediaUri?.let(Uri::parse) }
                                        if (Build.VERSION.SDK_INT < 29) {
                                            sceneReelStatus = "Direct Gallery saving requires Android 10+. Use Export scenes + audio to choose a folder."
                                        } else if (sceneUris.isEmpty()) {
                                            sceneReelStatus = "Assign media to at least one scene first."
                                        } else {
                                            sceneReelBusy = true
                                            sceneReelStatus = "Rendering and saving to Gallery / Movies/NOVA AI…"
                                            scope.launch {
                                                var galleryUri: Uri? = null
                                                try {
                                                    val name = "NOVA_scene_reel_${System.currentTimeMillis()}.mp4"
                                                    galleryUri = withContext(Dispatchers.IO) {
                                                        val values = ContentValues().apply {
                                                            put(MediaStore.Video.Media.DISPLAY_NAME, name)
                                                            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                                                            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NOVA AI")
                                                            put(MediaStore.Video.Media.IS_PENDING, 1)
                                                        }
                                                        context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                                                    } ?: error("Android could not create a Gallery media entry.")
                                                    withContext(Dispatchers.IO) {
                                                        VideoEditor.exportSceneReel(context, sceneUris, galleryUri!!, backgroundAudioUri,
                                                            (imageDurationText.toIntOrNull() ?: 5).coerceIn(2, 20),
                                                            openingTitle.trim(), endingTitle.trim(),
                                                            (titleDurationText.toIntOrNull() ?: 3).coerceIn(2, 8),
                                                            voiceoverAudioUri, exportScenes.map { it.durationSeconds.coerceIn(2, 20) },
                                                            exportScenes.map { it.transitionAfter }, exportScenes.map { it.dialogue },
                                                            burnInSubtitles, subtitleFontSize.toInt(), subtitleBottomPadding.toInt(),
                                                            musicVolume, voiceoverVolume, exportFrameRate, exportScenes.map { it.clipStartMs }, exportScenes.map { it.clipEndMs }, musicFadeInSeconds, musicFadeOutSeconds, voiceFadeInSeconds, voiceFadeOutSeconds,
                                                             buildProjectExportTimeline(exportScenes, backgroundAudioUri, voiceoverAudioUri, openingTitle, endingTitle, titleDurationText.toIntOrNull() ?: 3, musicVolume, voiceoverVolume, audioLayers, soundEffects, videoOverlays), automaticDuckingEnabled, duckingGain, duckingAttackMs.toLong(), duckingReleaseMs.toLong(), exportScenes.map { it.timelineStartMs })
                                                    }
                                                    withContext(Dispatchers.IO) {
                                                        val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                                                        context.contentResolver.update(galleryUri!!, done, null, null)
                                                    }
                                                    sceneReelStatus = "Saved to Gallery • Movies/NOVA AI"
                                                } catch (e: Exception) {
                                                    galleryUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                                                    sceneReelStatus = e.message ?: "Gallery export failed."
                                                } finally { sceneReelBusy = false }
                                            }
                                        }
                                    }, enabled = plan.any { !it.mediaUri.isNullOrBlank() } && !sceneReelBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text("Save scene reel directly to Gallery")
                                    }
                                    if (sceneReelBusy) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = cyan)
                                        Text("Please keep NOVA open while the MP4 is being composed and saved.", color = muted, fontSize = 11.sp)
                                    }
                                    Text(sceneReelStatus, color = when {
                                        sceneReelStatus.contains("exported", true) || sceneReelStatus.contains("successfully", true) -> Color(0xFF86EFAC)
                                        sceneReelStatus.contains("failed", true) || sceneReelStatus.contains("could not", true) || sceneReelStatus.contains("error", true) -> Color(0xFFFCA5A5)
                                        else -> Color(0xFFFFD166)
                                    }, fontSize = 12.sp)

                                    OutlinedButton(onClick = { videoPickerLauncher.launch("video/*") }, modifier = Modifier.fillMaxWidth()) { Text(if (videoUri == null) "Choose video" else "Choose another video") }
                                    Text(if (videoUri == null) "No source video selected" else "Source video selected", color = cyan, fontSize = 12.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(value = startSeconds, onValueChange = { startSeconds = it.filter(Char::isDigit).take(6) }, modifier = Modifier.weight(1f), label = { Text("Start (seconds)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                        OutlinedTextField(value = endSeconds, onValueChange = { endSeconds = it.filter(Char::isDigit).take(6) }, modifier = Modifier.weight(1f), label = { Text("End (seconds)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                    }
                                    Text("ROTATE OUTPUT", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("0", "90", "180", "270").forEach { degrees ->
                                            OutlinedButton(onClick = { trimRotation = degrees }, modifier = Modifier.weight(1f)) {
                                                Text(if (trimRotation == degrees) "✓ $degrees°" else "$degrees°")
                                            }
                                        }
                                    }
                                    Text("OUTPUT ASPECT RATIO", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        listOf("Original", "9:16", "16:9", "1:1", "4:5").forEach { ratio ->
                                            OutlinedButton(
                                                onClick = { trimAspectRatio = ratio },
                                                modifier = Modifier.weight(1f)
                                            ) { Text(if (trimAspectRatio == ratio) "✓ $ratio" else ratio, fontSize = 10.sp) }
                                        }
                                    }
                                    Text(
                                        if (trimAspectRatio == "Original") "Original keeps your manual crop settings."
                                        else "$trimAspectRatio applies a centered crop using source dimensions and selected rotation; this overrides the freeform sliders.",
                                        color = muted, fontSize = 10.sp
                                    )
                                    CropFramePreview(
                                        source = videoUri,
                                        targetAspectRatio = trimAspectRatio.toAspectRatio(),
                                        leftInsetPercent = trimCropLeft.toInt(),
                                        rightInsetPercent = trimCropRight.toInt(),
                                        topInsetPercent = trimCropTop.toInt(),
                                        bottomInsetPercent = trimCropBottom.toInt(),
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    )
                                    Text("FREEFORM CROP • ADJUST EACH EDGE", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text("LEFT • ${trimCropLeft.toInt()}%", color = muted, fontSize = 11.sp)
                                    Slider(value = trimCropLeft, onValueChange = { trimCropLeft = it }, valueRange = 0f..40f)
                                    Text("RIGHT • ${trimCropRight.toInt()}%", color = muted, fontSize = 11.sp)
                                    Slider(value = trimCropRight, onValueChange = { trimCropRight = it }, valueRange = 0f..40f)
                                    Text("TOP • ${trimCropTop.toInt()}%", color = muted, fontSize = 11.sp)
                                    Slider(value = trimCropTop, onValueChange = { trimCropTop = it }, valueRange = 0f..40f)
                                    Text("BOTTOM • ${trimCropBottom.toInt()}%", color = muted, fontSize = 11.sp)
                                    Slider(value = trimCropBottom, onValueChange = { trimCropBottom = it }, valueRange = 0f..40f)
                                    Text("Each edge is adjustable independently. At least 20% of each frame dimension is preserved.", color = muted, fontSize = 11.sp)
                                    Button(onClick = { videoExportLauncher.launch("NOVA_edited_clip.mp4") }, enabled = videoUri != null && runCatching { VideoTrimRange.fromSeconds(startSeconds, endSeconds) }.isSuccess && !videoBusy, modifier = Modifier.fillMaxWidth()) { Text(if (videoBusy) "Exporting…" else "Export trimmed MP4") }
                                    OutlinedButton(onClick = {
                                        val inputUri = videoUri
                                        if (Build.VERSION.SDK_INT < 29) {
                                            videoStatus = "Direct Gallery saving requires Android 10+. Use Export trimmed MP4 to choose a folder."
                                        } else if (inputUri == null) {
                                            videoStatus = "Choose a source video first."
                                        } else {
                                            videoBusy = true
                                            videoStatus = "Trimming and saving to Gallery / Movies/NOVA AI…"
                                            scope.launch {
                                                var galleryUri: Uri? = null
                                                try {
                                                    val range = VideoTrimRange.fromSeconds(startSeconds, endSeconds)
                                                    val name = "NOVA_edited_clip_${System.currentTimeMillis()}.mp4"
                                                    galleryUri = withContext(Dispatchers.IO) {
                                                        val values = ContentValues().apply {
                                                            put(MediaStore.Video.Media.DISPLAY_NAME, name)
                                                            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                                                            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NOVA AI")
                                                            put(MediaStore.Video.Media.IS_PENDING, 1)
                                                        }
                                                        context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                                                    } ?: error("Android could not create a Gallery media entry.")
                                                    withContext(Dispatchers.IO) {
                                                        VideoEditor.trimVideo(context, inputUri, galleryUri!!, range.startMs, range.endMs,
                                                            VideoRotation(trimRotation.toFloat()).degrees,
                                                            VideoCrop(trimCropLeft.toInt(), trimCropRight.toInt(), trimCropTop.toInt(), trimCropBottom.toInt()), trimAspectRatio.toAspectRatio())
                                                    }
                                                    withContext(Dispatchers.IO) {
                                                        val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                                                        context.contentResolver.update(galleryUri!!, done, null, null)
                                                    }
                                                    videoStatus = "Saved to Gallery • Movies/NOVA AI"
                                                } catch (e: Exception) {
                                                    galleryUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                                                    videoStatus = e.message ?: "Gallery export failed."
                                                } finally { videoBusy = false }
                                            }
                                        }
                                    }, enabled = videoUri != null && runCatching { VideoTrimRange.fromSeconds(startSeconds, endSeconds) }.isSuccess && !videoBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text("Save trimmed video directly to Gallery")
                                    }
                                    if (videoBusy) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = cyan)
                                        Text("Copying the selected video range. Please wait…", color = muted, fontSize = 11.sp)
                                    }
                                    Text(videoStatus, color = when {
                                        videoStatus.contains("completed", true) -> Color(0xFF86EFAC)
                                        videoStatus.contains("failed", true) || videoStatus.contains("could not", true) || videoStatus.contains("error", true) -> Color(0xFFFCA5A5)
                                        else -> Color(0xFFFFD166)
                                    }, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    "Personal AI" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                                    Text("NOVA PERSONAL AI ASSISTANT", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Your owner-controlled AI workspace", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Text("Ask for help, software designs, complete source-code drafts, debugging guidance, scripts or project plans. This version can generate and save text/code files; it does not yet execute arbitrary programs or control other apps.", color = muted, fontSize = 12.sp)
                                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101D2D)), shape = RoundedCornerShape(14.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("PERSONAL MEMORY • ON-DEVICE", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                    Text("${personalMemories.size}/${PersonalMemoryStore.MAX_ENTRIES} saved facts or preferences", color = muted, fontSize = 10.sp)
                                                }
                                                if (personalMemories.isNotEmpty()) TextButton(onClick = {
                                                    personalMemories = emptyList()
                                                    prefs.edit().remove("personal_memories").apply()
                                                    assistantStatus = "Saved personal context cleared from this device."
                                                }) { Text("Forget all", color = Color(0xFFFCA5A5), fontSize = 11.sp) }
                                            }
                                            Text("Only save information you choose. Saved context is added to future assistant requests; it is not inferred automatically from chats.", color = muted, fontSize = 11.sp)
                                            OutlinedButton(
                                                onClick = {
                                                    personalMemorySuggestions = PersonalMemorySuggestions.from(
                                                        assistantHistory, personalMemories
                                                    )
                                                    assistantStatus = if (personalMemorySuggestions.isEmpty()) {
                                                        "No clear preference statements found in recent user messages."
                                                    } else {
                                                        "${personalMemorySuggestions.size} possible memory suggestion(s). Review and save only what you approve."
                                                    }
                                                },
                                                enabled = assistantHistory.any { it.role == "user" }
                                            ) { Text("Find memory suggestions from recent chat") }
                                            personalMemorySuggestions.forEach { suggestion ->
                                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17263A))) {
                                                    Row(
                                                        Modifier.fillMaxWidth().padding(8.dp),
                                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                                    ) {
                                                        Text(suggestion, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                                        TextButton(onClick = {
                                                            try {
                                                                personalMemories = PersonalMemoryStore.add(
                                                                    personalMemories, suggestion,
                                                                    java.util.UUID.randomUUID().toString(), System.currentTimeMillis()
                                                                )
                                                                prefs.edit().putString("personal_memories", PersonalMemoryStore.encode(personalMemories)).apply()
                                                                personalMemorySuggestions = personalMemorySuggestions - suggestion
                                                                assistantStatus = "Approved suggestion saved on this phone."
                                                            } catch (e: Exception) {
                                                                assistantStatus = e.message ?: "Could not save this suggestion."
                                                            }
                                                        }, enabled = personalMemories.size < PersonalMemoryStore.MAX_ENTRIES) {
                                                            Text("Save", color = Color(0xFF86EFAC), fontSize = 10.sp)
                                                        }
                                                        TextButton(onClick = {
                                                            personalMemorySuggestions = personalMemorySuggestions - suggestion
                                                        }) { Text("Dismiss", color = muted, fontSize = 10.sp) }
                                                    }
                                                }
                                            }
                                            OutlinedTextField(
                                                value = personalMemoryDraft,
                                                onValueChange = { personalMemoryDraft = it.take(PersonalMemoryStore.MAX_ENTRY_CHARS) },
                                                modifier = Modifier.fillMaxWidth(),
                                                label = { Text("What should NOVA remember?") },
                                                placeholder = { Text("Example: I prefer Roman Urdu and free offline-first tools.") },
                                                minLines = 2
                                            )
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        try {
                                                            personalMemories = if (personalMemoryEditingId != null) {
                                                                PersonalMemoryStore.update(personalMemories, personalMemoryEditingId!!, personalMemoryDraft)
                                                            } else {
                                                                PersonalMemoryStore.add(personalMemories, personalMemoryDraft,
                                                                    java.util.UUID.randomUUID().toString(), System.currentTimeMillis())
                                                            }
                                                            prefs.edit().putString("personal_memories", PersonalMemoryStore.encode(personalMemories)).apply()
                                                            personalMemoryDraft = ""
                                                            personalMemoryEditingId = null
                                                            assistantStatus = "Personal memory saved on this phone."
                                                        } catch (e: Exception) {
                                                            assistantStatus = e.message ?: "Could not save this memory."
                                                        }
                                                    },
                                                    enabled = personalMemoryDraft.isNotBlank() &&
                                                        (personalMemoryEditingId != null || personalMemories.size < PersonalMemoryStore.MAX_ENTRIES),
                                                    modifier = Modifier.weight(1f)
                                                ) { Text(if (personalMemoryEditingId != null) "Update memory" else "Save memory") }
                                                if (personalMemoryEditingId != null) {
                                                    OutlinedButton(onClick = {
                                                        personalMemoryEditingId = null
                                                        personalMemoryDraft = ""
                                                    }) { Text("Cancel") }
                                                }
                                            }
                                            OutlinedTextField(
                                                value = personalMemorySearch,
                                                onValueChange = { personalMemorySearch = it.take(120) },
                                                modifier = Modifier.fillMaxWidth(),
                                                label = { Text("Search saved memories") },
                                                singleLine = true
                                            )
                                            val visibleMemories = PersonalMemoryStore.search(personalMemories, personalMemorySearch).asReversed()
                                            if (visibleMemories.isEmpty()) {
                                                Text("No matching saved memories.", color = muted, fontSize = 11.sp)
                                            }
                                            visibleMemories.forEach { memory ->
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                    Text(memory.content, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                                    TextButton(onClick = {
                                                        personalMemoryEditingId = memory.id
                                                        personalMemoryDraft = memory.content
                                                        assistantStatus = "Edit the selected memory, then tap Update memory."
                                                    }) { Text("Edit", color = cyan, fontSize = 10.sp) }
                                                    TextButton(onClick = {
                                                        personalMemories = PersonalMemoryStore.remove(personalMemories, memory.id)
                                                        if (personalMemoryEditingId == memory.id) {
                                                            personalMemoryEditingId = null
                                                            personalMemoryDraft = ""
                                                        }
                                                        prefs.edit().putString("personal_memories", PersonalMemoryStore.encode(personalMemories)).apply()
                                                        assistantStatus = "Selected personal memory forgotten."
                                                    }) { Text("Forget", color = Color(0xFFFCA5A5), fontSize = 10.sp) }
                                                }
                                            }
                                        }
                                    }
                                    if (agentTaskHistory.isNotEmpty()) {
                                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101D2D)), shape = RoundedCornerShape(14.dp)) {
                                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text("PERSONAL AI • TASK HISTORY", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                        Text("${agentTaskHistory.size}/${AgentTaskHistoryStore.MAX_TASKS} recent task snapshots saved on this phone", color = muted, fontSize = 10.sp)
                                                    }
                                                    TextButton(onClick = {
                                                        agentTaskHistory = emptyList()
                                                        prefs.edit().remove("agent_task_history").apply()
                                                        assistantStatus = "Personal AI task history cleared from this device."
                                                    }) { Text("Clear", color = Color(0xFFFCA5A5), fontSize = 11.sp) }
                                                }
                                                agentTaskHistory.asReversed().forEach { savedTask ->
                                                    Column(Modifier.fillMaxWidth().background(Color(0xFF17243A), RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                        Text(savedTask.request.take(180), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                        Text("${savedTask.status} • ${savedTask.steps.count { it.status == AgentStepStatus.SUCCEEDED }}/${savedTask.steps.size} steps complete", color = muted, fontSize = 10.sp)
                                                        savedTask.steps.forEach { savedStep ->
                                                            Text("${savedStep.status}: ${savedStep.title}", color = if (savedStep.status == AgentStepStatus.FAILED) Color(0xFFFFB86B) else muted, fontSize = 10.sp)
                                                        }
                                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            OutlinedButton(onClick = {
                                                                pendingAgentPlan = savedTask
                                                                assistantPrompt = savedTask.request
                                                                assistantResult = savedTask.request
                                                                assistantStatus = "Saved task opened for review. No action has been repeated."
                                                            }, modifier = Modifier.weight(1f)) { Text("Review") }
                                                            val failedStep = savedTask.steps.singleOrNull { it.status == AgentStepStatus.FAILED }
                                                            if (savedTask.status == AgentPlanStatus.FAILED && failedStep != null) {
                                                                OutlinedButton(onClick = {
                                                                    val result = AgentTaskEngine.retryFailedStep(savedTask, failedStep.id)
                                                                    when (result) {
                                                                        is AgentPolicyResult.Allowed -> {
                                                                            pendingAgentPlan = result.plan
                                                                            assistantPrompt = result.plan.request
                                                                            assistantResult = result.plan.request
                                                                            assistantStatus = "Retry prepared. All permissions were reset; review and approve the task again before it runs."
                                                                        }
                                                                        is AgentPolicyResult.Blocked -> assistantStatus = result.reason
                                                                    }
                                                                }, modifier = Modifier.weight(1f)) { Text("Prepare retry") }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        Text("No saved Personal AI tasks yet. Approved task plans will appear here for review and recovery.", color = muted, fontSize = 11.sp)
                                    }
                                    OutlinedTextField(value = assistantPrompt, onValueChange = { assistantPrompt = it }, modifier = Modifier.fillMaxWidth(), label = { Text("What should NOVA do?") }, placeholder = { Text("Example: Write a complete Kotlin utility app and explain how to build it…") }, minLines = 4)
                                    Button(onClick = {
                                        assistantBusy = true
                                        assistantStatus = "NOVA is preparing your response…"
                                        assistantResult = ""
                                        scope.launch {
                                            try {
                                                val userMessage = assistantPrompt.trim()
                                                val previousHistory = assistantHistory
                                                val reply = withContext(Dispatchers.IO) {
                                                    AiClient.assistantReply(endpoint, model, apiKey, userMessage, previousHistory, PersonalMemoryStore.context(personalMemories))
                                                }
                                                assistantResult = reply
                                                assistantHistory = (previousHistory + listOf(AssistantMessage("user", userMessage), AssistantMessage("assistant", reply))).takeLast(24)
                                                prefs.edit().putString("assistant_history", writeAssistantHistory(assistantHistory)).apply()
                                                assistantStatus = "Response ready. Conversation saved on this device."
                                            } catch (e: Exception) {
                                                assistantStatus = e.message ?: "Assistant request failed. Check provider settings."
                                            } finally { assistantBusy = false }
                                        }
                                    }, enabled = assistantPrompt.isNotBlank() && endpoint.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank() && allowPaid && !assistantBusy, modifier = Modifier.fillMaxWidth()) {
                                        Text(if (assistantBusy) "NOVA is thinking…" else "Ask NOVA")
                                    }
                                    Text(assistantStatus, color = if (assistantResult.isNotBlank()) Color(0xFF86EFAC) else Color(0xFFFFD166), fontSize = 12.sp)
                                    if (assistantHistory.isNotEmpty()) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("RECENT CONVERSATION", color = cyan, fontWeight = FontWeight.Bold)
                                            TextButton(onClick = {
                                                assistantHistory = emptyList()
                                                assistantResult = ""
                                                prefs.edit().remove("assistant_history").apply()
                                                assistantStatus = "Conversation cleared from this device."
                                            }) { Text("Clear chat", color = Color(0xFFFCA5A5)) }
                                        }
                                        assistantHistory.takeLast(8).forEach { message ->
                                            Card(colors = CardDefaults.cardColors(containerColor = if (message.role == "user") Color(0xFF24334B) else Color(0xFF101827))) {
                                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(if (message.role == "user") "YOU" else "NOVA", color = if (message.role == "user") Color(0xFF93C5FD) else cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    SelectionContainer { Text(message.content, color = Color.White, fontSize = 12.sp) }
                                                }
                                            }
                                        }
                                    }
                                    if (assistantResult.isNotBlank()) {
                                        Divider(color = Color(0xFF344158))
                                        Text("NOVA RESPONSE", color = cyan, fontWeight = FontWeight.Bold)
                                        SelectionContainer { Text(assistantResult, color = Color.White, fontSize = 13.sp) }

                                        OutlinedButton(
                                            onClick = {
                                                assistantBusy = true
                                                pendingAgentPlan = null
                                                assistantStatus = "NOVA is preparing a restricted action proposal…"
                                                scope.launch {
                                                    try {
                                                        val brief = assistantResult.take(24_000)
                                                        val requestedScenes = sceneCountText.toIntOrNull()?.coerceIn(1, 60) ?: 20
                                                        val originalRequest = assistantPrompt.ifBlank { "Prepare a safe local action from NOVA response" }
                                                        val registry = AgentToolRegistry.personalAssistant(
                                                            onCreateScenes = { _, _, _, _ -> "Awaiting owner approval." },
                                                            onSaveMemory = { "Awaiting owner approval." },
                                                            onReadProjectFile = { "Awaiting owner approval." },
                                                            onAnalyzeProject = { "Awaiting owner approval." }
                                                        )
                                                        val allowedToolIds = AgentTaskIntentRouter.allowedToolIds(originalRequest, registry)
                                                        if (allowedToolIds.isEmpty()) {
                                                            assistantStatus = AgentTaskIntentRouter.unsupportedMessage()
                                                        } else {
                                                            val proposal = withContext(Dispatchers.IO) {
                                                                AiClient.proposePersonalTask(
                                                                    endpoint, model, apiKey,
                                                                    originalRequest,
                                                                    brief, requestedScenes, heroName, heroDescription,
                                                                    registry.promptCatalog(allowedToolIds)
                                                                )
                                                            }
                                                            when (val result = AgentTaskPlanParser.parseProposal(
                                                                proposal,
                                                                originalRequest,
                                                                java.util.UUID.randomUUID().toString(),
                                                                registry,
                                                                allowedToolIds
                                                            )) {
                                                                is AgentTaskProposalResult.Ready -> {
                                                                    pendingAgentPlan = result.plan
                                                                    assistantStatus = "Action proposal ready. Review the step, then explicitly approve it."
                                                                }
                                                                is AgentTaskProposalResult.Unsupported -> {
                                                                    assistantStatus = result.reason
                                                                }
                                                            }
                                                        }
                                                    } catch (e: Exception) {
                                                        assistantStatus = e.message ?: "Could not prepare a safe action proposal."
                                                    } finally { assistantBusy = false }
                                                }
                                            },
                                            enabled = assistantResult.isNotBlank() && endpoint.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank() && allowPaid && !assistantBusy,
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text(if (assistantBusy) "Preparing action…" else "Prepare owner-approved action plan") }
                                        pendingAgentPlan?.let { proposedPlan ->
                                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF101D2D))) {
                                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text("NOVA ACTION REVIEW", color = cyan, fontWeight = FontWeight.Bold)
                                                    Text("Proposed action: ${proposedPlan.steps.size}", color = Color.White, fontSize = 12.sp)
                                                    proposedPlan.steps.forEach { step ->
                                                        Text("• ${step.title}", color = Color.White, fontSize = 13.sp)
                                                        Text("Tool: ${step.tool.id} • Permission: ${step.tool.requiredPermissions.joinToString()}", color = muted, fontSize = 10.sp)
                                                        step.arguments.forEach { (key, value) ->
                                                            Text("${key}: ${value.take(500)}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                                                        }
                                                    }
                                                    if (proposedPlan.status == AgentPlanStatus.AWAITING_OWNER_APPROVAL) {
                                                        Text("No action runs until you approve. Review every action and argument. NOVA can create Story Studio scenes, save explicitly requested memories, read or audit the imported Code Lab workspace, and stage a file-edit preview. Applying an edit always requires a separate tap in Code Lab.", color = Color(0xFFFFD166), fontSize = 11.sp)
                                                        Button(
                                                        onClick = {
                                                            try {
                                                                val registry = AgentToolRegistry.personalAssistant(
                                                                    onCreateScenes = { story, count, plannedHero, plannedDescription ->
                                                                        val productionPackage = StoryStudioPackageBuilder.build(
                                                                            story, count, plannedHero, plannedDescription
                                                                        )
                                                                        prompt = story
                                                                        prefs.edit().putString("last_prompt", story).apply()
                                                                        applySceneEdit(productionPackage.scenes.map { draft ->
                                                                            ScenePlan(draft.title, draft.visual, draft.action, draft.dialogue)
                                                                        })
                                                                        savedCharacter = productionPackage.characterBible
                                                                        voiceText = productionPackage.voiceover.text
                                                                        prefs.edit()
                                                                            .putString("agent_character_bible", productionPackage.characterBible)
                                                                            .putString("agent_voiceover_script", productionPackage.voiceover.text)
                                                                            .putString("agent_scene_image_prompts", JSONArray(productionPackage.sceneImagePrompts).toString())
                                                                            .apply()
                                                                        selected = "Story Studio"
                                                                        "Created ${productionPackage.scenes.size} editable scenes, a reusable character bible, a ${productionPackage.voiceover.wordCount}-word Voice Studio script and ${productionPackage.sceneImagePrompts.size} scene-image prompts. No images, video or paid services were generated or called."
                                                                    },
                                                                    onSaveMemory = { content ->
                                                                        personalMemories = PersonalMemoryStore.add(
                                                                            personalMemories, content,
                                                                            java.util.UUID.randomUUID().toString(), System.currentTimeMillis()
                                                                        )
                                                                        prefs.edit().putString("personal_memories", PersonalMemoryStore.encode(personalMemories)).apply()
                                                                        "Saved this user-requested preference to NOVA's on-device personal memory."
                                                                    },
                                                                    onReadProjectFile = { path ->
                                                                        ProjectWorkspaceTools.readTextFile(codeLabFiles, path)
                                                                    },
                                                                    onAnalyzeProject = {
                                                                        inspectAndroidProject(codeLabFiles).joinToString("\\n")
                                                                    },
                                                                    onProposeProjectEdit = { path, content, summary ->
                                                                        val preview = ProjectFileChangePreview.prepare(codeLabFiles, path, content, summary)
                                                                        pendingProjectFileChange = preview
                                                                        codeLabSelectedPath = path
                                                                        "A preview is ready for $path. It has NOT been applied or saved. Open NOVA Code Lab, review the proposed content, then tap Apply this preview to workspace if you approve."
                                                                    }
                                                                )
                                                                val approved = AgentTaskEngine.approvePlan(
                                                                    proposedPlan,
                                                                    proposedPlan.requiredPermissions
                                                                )
                                                                var workingPlan = (approved as? AgentPolicyResult.Allowed)?.plan
                                                                    ?: throw IllegalStateException((approved as AgentPolicyResult.Blocked).reason)
                                                                pendingAgentPlan = workingPlan
                                                                check(prefs.edit().putString("pending_agent_plan", AgentTaskPlanStore.encode(workingPlan)).commit()) {
                                                                    "Could not persist the approved task before execution."
                                                                }
                                                                proposedPlan.steps.forEach { proposedStep ->
                                                                    if (proposedStep.tool.requiresFreshOwnerApproval) {
                                                                        val sensitive = AgentTaskEngine.approveSensitiveStep(workingPlan, proposedStep.id)
                                                                        workingPlan = (sensitive as? AgentPolicyResult.Allowed)?.plan
                                                                            ?: throw IllegalStateException((sensitive as AgentPolicyResult.Blocked).reason)
                                                                        pendingAgentPlan = workingPlan
                                                                        check(prefs.edit().putString("pending_agent_plan", AgentTaskPlanStore.encode(workingPlan)).commit()) {
                                                                            "Could not persist the owner approval."
                                                                        }
                                                                    }
                                                                    val authorization = AgentTaskEngine.authorizeNextStep(workingPlan)
                                                                    val runningPlan = (authorization as? AgentPolicyResult.Allowed)?.plan
                                                                        ?: throw IllegalStateException((authorization as AgentPolicyResult.Blocked).reason)
                                                                    // Commit RUNNING before invoking a side-effecting handler. On process death,
                                                                    // recovery marks this step interrupted instead of executing it twice.
                                                                    pendingAgentPlan = runningPlan
                                                                    check(prefs.edit().putString("pending_agent_plan", AgentTaskPlanStore.encode(runningPlan)).commit()) {
                                                                        "Could not persist the action state before execution."
                                                                    }
                                                                    val result = registry.executeAuthorized(runningPlan, proposedStep.id)
                                                                    val completed = AgentTaskEngine.completeStep(runningPlan, proposedStep.id, result)
                                                                    workingPlan = (completed as? AgentPolicyResult.Allowed)?.plan
                                                                        ?: throw IllegalStateException((completed as AgentPolicyResult.Blocked).reason)
                                                                    pendingAgentPlan = workingPlan
                                                                    check(prefs.edit().putString("pending_agent_plan", AgentTaskPlanStore.encode(workingPlan)).commit()) {
                                                                        "Could not persist the completed action."
                                                                    }
                                                                }
                                                                pendingAgentPlan = workingPlan
                                                                assistantStatus = workingPlan.steps.mapNotNull { it.result }.joinToString("\n")
                                                            } catch (e: Exception) {
                                                                val interruptedPlan = pendingAgentPlan
                                                                if (interruptedPlan?.steps?.any { it.status == AgentStepStatus.RUNNING } == true) {
                                                                    val recovered = AgentTaskRecovery.recoverAfterRestart(interruptedPlan)
                                                                    pendingAgentPlan = recovered
                                                                    prefs.edit().putString("pending_agent_plan", AgentTaskPlanStore.encode(recovered)).commit()
                                                                }
                                                                assistantStatus = e.message ?: "Approved action could not be completed. Check the saved task review before trying again."
                                                            }
                                                        },
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) { Text("Approve & execute local actions") }
                                                        TextButton(onClick = { pendingAgentPlan = null; assistantStatus = "Action proposal discarded." }) {
                                                            Text("Reject proposal", color = Color(0xFFFCA5A5))
                                                        }
                                                    } else {
                                                        Text("Plan status: ${proposedPlan.status}", color = if (proposedPlan.status == AgentPlanStatus.FAILED) Color(0xFFFFB86B) else Color(0xFF86EFAC), fontSize = 12.sp)
                                                        if (proposedPlan.status == AgentPlanStatus.FAILED) {
                                                            Text(
                                                                "An action may have been interrupted. Check Story Studio or Personal Memory for its result before creating another task. NOVA will not automatically repeat it.",
                                                                color = Color(0xFFFFD166),
                                                                fontSize = 11.sp
                                                            )
                                                        }
                                                        proposedPlan.audit.takeLast(8).forEach { entry ->
                                                            Text("${entry.event}: ${entry.detail}", color = muted, fontSize = 10.sp)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val brief = assistantResult.take(24_000)
                                                prompt = brief
                                                prefs.edit().putString("last_prompt", brief).apply()
                                                try {
                                                    val requestedScenes = sceneCountText.toIntOrNull()?.coerceIn(1, 60) ?: 20
                                                    applySceneEdit(createLocalPlan(brief, requestedScenes, heroName, heroDescription))
                                                    selected = "Story Studio"
                                                    assistantStatus = "Local scene plan created from NOVA's response. Review the scenes and save the project in Story Studio."
                                                } catch (e: Exception) {
                                                    assistantStatus = e.message ?: "Could not convert the response into a scene plan."
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) { Text("Turn NOVA response into editable scenes") }
                                        OutlinedButton(onClick = { assistantExportLauncher.launch("NOVA_Assistant_Output.txt") }, modifier = Modifier.fillMaxWidth()) { Text("Save response / code as TXT") }
                                        OutlinedButton(onClick = { assistantZipExportLauncher.launch("NOVA_Project_Bundle.zip") }, modifier = Modifier.fillMaxWidth()) { Text("Export project files as ZIP") }
                                        OutlinedButton(onClick = {
                                            try {
                                                val loaded = extractAssistantFiles(assistantResult)
                                                codeLabFiles = loaded
                                                codeLabSelectedPath = loaded.keys.firstOrNull().orEmpty()
                                                codeLabNotice = "Loaded ${loaded.size} file(s). Select a file below to edit."
                                            } catch (e: Exception) {
                                                codeLabNotice = e.message ?: "Could not open project bundle."
                                            }
                                        }, modifier = Modifier.fillMaxWidth()) { Text("Open project in NOVA Code Lab") }
                                        if (codeLabFiles.isNotEmpty()) {
                                            Divider(color = Color(0xFF344158))
                                            Text("NOVA CODE LAB • ${codeLabFiles.size} FILE(S)", color = cyan, fontWeight = FontWeight.Bold)
                                            Text(codeLabNotice, color = muted, fontSize = 11.sp)
                                            codeLabFiles.keys.forEach { path ->
                                                OutlinedButton(
                                                    onClick = { codeLabSelectedPath = path },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = if (codeLabSelectedPath == path) cyan else Color.White
                                                    )
                                                ) { Text(path, maxLines = 1) }
                                            }
                                            if (codeLabSelectedPath in codeLabFiles) {
                                                Text("EDITING: $codeLabSelectedPath", color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                OutlinedTextField(
                                                    value = codeLabFiles[codeLabSelectedPath] ?: "",
                                                    onValueChange = { edited ->
                                                        codeLabFiles = codeLabFiles.toMutableMap().apply { put(codeLabSelectedPath, edited) }
                                                        if (pendingProjectFileChange?.path == codeLabSelectedPath) pendingProjectFileChange = null
                                                    },
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = 220.dp),
                                                    label = { Text("Source code / file content") },
                                                    minLines = 10,
                                                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, color = Color.White)
                                                )
                                            }
                                            pendingProjectFileChange?.let { preview ->
                                                if (preview.path == codeLabSelectedPath) {
                                                    Divider(color = Color(0xFF344158))
                                                    Text("AI EDIT PREVIEW • NOT APPLIED", color = Color(0xFFFFD166), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                    Text(preview.summary, color = Color.White, fontSize = 12.sp)
                                                    Text(
                                                        ProjectFileChangePreview.previewText(preview),
                                                        color = cyan,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())
                                                    )
                                                    Button(
                                                        onClick = {
                                                            try {
                                                                codeLabFiles = ProjectFileChangePreview.apply(codeLabFiles, preview)
                                                                check(prefs.edit().putString("code_lab_files", JSONObject(codeLabFiles).toString()).commit()) {
                                                                    "Could not save the approved project edit."
                                                                }
                                                                pendingProjectFileChange = null
                                                                codeLabNotice = "Approved edit applied and saved to the local Code Lab workspace."
                                                            } catch (e: Exception) {
                                                                codeLabNotice = e.message ?: "Could not apply the preview. Create a fresh preview."
                                                            }
                                                        },
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) { Text("Apply this preview to workspace") }
                                                    OutlinedButton(
                                                        onClick = { pendingProjectFileChange = null; codeLabNotice = "AI edit preview discarded." },
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) { Text("Discard preview") }
                                                }
                                            }
                                            OutlinedButton(onClick = {
                                                prefs.edit().putString("code_lab_files", JSONObject(codeLabFiles).toString()).apply()
                                                codeLabNotice = "Workspace saved on this phone."
                                            }, modifier = Modifier.fillMaxWidth()) { Text("Save Code Lab workspace") }
                                            OutlinedButton(onClick = { assistantZipExportLauncher.launch("NOVA_CodeLab_Project.zip") }, modifier = Modifier.fillMaxWidth()) { Text("Export edited project ZIP") }
                                            Text("Editor supports text/source editing and local workspace saving. Compilation and execution are not enabled yet.", color = Color(0xFFFFD166), fontSize = 11.sp)
                                        }
                                        val bundleCheck = checkAssistantBundle(assistantResult)
                                        Text("PRE-EXPORT CHECK • ${bundleCheck.files} file(s)", color = cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        if (bundleCheck.errors.isEmpty()) Text("No path, duplicate-file or size-limit errors detected.", color = Color(0xFF86EFAC), fontSize = 11.sp)
                                        bundleCheck.errors.forEach { Text("ERROR: $it", color = Color(0xFFFCA5A5), fontSize = 11.sp) }
                                        bundleCheck.warnings.forEach { Text("CHECK: $it", color = Color(0xFFFFD166), fontSize = 11.sp) }
                                        Text("These are static packaging checks only; they do not compile or execute the generated project.", color = muted, fontSize = 11.sp)
                                        Text("Multi-file projects use <<<FILE: relative/path>>> ... <<<END_FILE>>> markers. Unmarked replies export as a README text file.", color = muted, fontSize = 11.sp)
                                    }
                                    Text("Safety: cloud requests use your configured provider and may cost money. The existing owner approval switch must be ON. NOVA will not silently install software, spend money or run external actions.", color = Color(0xFFFFD166), fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    "Characters" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("CHARACTER WORKSHOP", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Create a character profile", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(value = heroName, onValueChange = { heroName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Character name") }, singleLine = true)
                                    OutlinedTextField(value = heroDescription, onValueChange = { heroDescription = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Appearance and personality") }, minLines = 3)
                                    OutlinedButton(onClick = { characterImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) { Text(if (characterImageUri.isBlank()) "Add character reference image" else "Change character reference image") }
                                    Text(if (characterImageUri.isBlank()) "No visual reference selected" else "Visual reference saved on this phone.", color = cyan, fontSize = 12.sp)
                                    OutlinedTextField(value = imageModel, onValueChange = { imageModel = it; prefs.edit().putString("image_model", it).apply() }, modifier = Modifier.fillMaxWidth(), label = { Text("Image model (provider-supported)") }, singleLine = true)
                                    OutlinedTextField(value = imagePrompt, onValueChange = { imagePrompt = it.take(12000) }, modifier = Modifier.fillMaxWidth(), label = { Text("Generate character reference image") }, placeholder = { Text("Describe pose, outfit, lighting and background…") }, minLines = 3)
                                    Text("If a reference image is selected, approving generation uploads it to your configured provider for identity-guided image editing. Use a provider/model that supports /images/edits. Charges may apply.", color = muted, fontSize = 12.sp)
                                    Text(if (allowPaid) "Owner cloud approval is ON. You must still approve each generation separately." else "Turn ON Allow cloud AI requests in Owner Control Center before image generation is enabled.", color = if (allowPaid) cyan else Color(0xFFFFD166), fontSize = 11.sp)
                                    Button(onClick = { confirmImageGeneration = true }, enabled = allowPaid && !imageBusy && imagePrompt.isNotBlank() && heroName.isNotBlank() && apiKey.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                                        Text(if (imageBusy) "Generating image…" else "Generate image (approval required)")
                                    }
                                    Text(imageStatus, color = cyan, fontSize = 12.sp)
                                    Button(onClick = {
                                        if (heroName.isNotBlank() && heroDescription.isNotBlank()) {
                                            val profile = CharacterProfile(System.currentTimeMillis(), heroName.trim(), heroDescription.trim(), characterImageUri.takeIf { it.isNotBlank() })
                                            characters = listOf(profile) + characters.filterNot { it.name.equals(profile.name, ignoreCase = true) }
                                            prefs.edit().putString("characters_json", writeCharacters(characters)).apply()
                                            savedCharacter = "${profile.name} — ${profile.description}"
                                        }
                                    }, enabled = heroName.isNotBlank() && heroDescription.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Save character profile") }
                                }
                            }
                        }
                        if (characters.isNotEmpty()) {
                            item { Text("CHARACTER LIBRARY", color = cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                            items(characters, key = { it.id }) { character ->
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29)), shape = RoundedCornerShape(14.dp)) {
                                    Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        Text(character.name, color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(character.description, color = muted, fontSize = 12.sp)
                                        if (!character.imageUri.isNullOrBlank()) Text("Character reference image saved on this phone", color = cyan, fontSize = 11.sp)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = { heroName = character.name; heroDescription = character.description; characterImageUri = character.imageUri ?: ""; prefs.edit().putString("character_image_uri", characterImageUri).apply(); savedCharacter = "${character.name} — ${character.description}" }) { Text("Edit / Load") }
                                            TextButton(onClick = {
                                                characters = characters.filterNot { it.id == character.id }
                                                prefs.edit().putString("characters_json", writeCharacters(characters)).apply()
                                            }) { Text("Delete", color = Color(0xFFFCA5A5)) }
                                        }
                                    }
                                }
                            }
                        }
                        if (savedCharacter.isNotBlank()) item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29))) {
                                Column(Modifier.padding(16.dp)) {
                                    Text("SAVED CHARACTER", color = cyan, fontWeight = FontWeight.Bold)
                                    Text(savedCharacter, color = Color.White)
                                }
                            }
                        }
                        item { Text("Identity consistency depends on the selected provider and image model. NOVA uploads the selected reference only after you approve; exact face matching is not guaranteed.", color = muted, fontSize = 12.sp) }
                    item { if (confirmImageGeneration) {
                        AlertDialog(
                            onDismissRequest = { if (!imageBusy) confirmImageGeneration = false },
                            title = { Text("Approve image generation?") },
                            text = { Text(if (characterImageUri.isNotBlank()) "This uploads your selected character reference image and prompt to the configured provider /images/edits endpoint. The provider may charge your account. Continue only if you approve this upload and generation." else "This sends your prompt and configured character details to the selected provider using your API key. The provider may charge your account. Continue only if you approve this request.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmImageGeneration = false
                                    imageBusy = true
                                    imageStatus = "Sending approved request to image provider…"
                                    val requestPrompt = runCatching {
                                        MediaPromptPlanner.characterReference(heroName, heroDescription, imagePrompt)
                                    }.getOrNull()
                                    if (requestPrompt == null) {
                                        imageBusy = false
                                        imageStatus = "Character prompt is incomplete. Add a name, appearance and image direction."
                                    } else scope.launch {
                                        val result = runCatching {
                                            withContext(Dispatchers.IO) {
                                                run {
                                                    val referenceUri = characterImageUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                                                    if (referenceUri == null) {
                                                        AiMediaClient.generateImage(endpoint, imageModel.trim(), apiKey, requestPrompt)
                                                    } else {
                                                        val mimeType = context.contentResolver.getType(referenceUri)?.lowercase(Locale.ROOT)
                                                            ?: throw IllegalStateException("Could not identify the selected reference image type.")
                                                        require(mimeType in setOf("image/png", "image/jpeg", "image/webp")) {
                                                            "Reference image must be PNG, JPEG or WebP."
                                                        }
                                                        val referenceBytes = context.contentResolver.openInputStream(referenceUri)?.use { input ->
                                                            val output = ByteArrayOutputStream()
                                                            val buffer = ByteArray(8192)
                                                            while (true) {
                                                                val count = input.read(buffer)
                                                                if (count < 0) break
                                                                require(output.size() + count <= ImageEditMultipart.MAX_IMAGE_BYTES) {
                                                                    "Reference image exceeds the 15 MB upload safety limit."
                                                                }
                                                                output.write(buffer, 0, count)
                                                            }
                                                            output.toByteArray()
                                                        } ?: throw IllegalStateException("Could not read the selected reference image.")
                                                        require(referenceBytes.isNotEmpty()) { "Selected reference image is empty." }
                                                        val extension = when (mimeType) {
                                                            "image/png" -> "png"
                                                            "image/jpeg" -> "jpg"
                                                            else -> "webp"
                                                        }
                                                        val editPrompt = "Use the uploaded image as the primary character identity reference. Preserve the same person's facial identity, age appearance, hairstyle, skin tone, and distinctive features. Do not redesign or replace the character. Apply the requested pose, outfit, scene and lighting while keeping the character recognizably consistent. $requestPrompt"
                                                        AiMediaClient.generateImageWithReference(
                                                            endpoint, imageModel.trim(), apiKey, editPrompt,
                                                            referenceBytes, mimeType, "nova_character_reference.$extension"
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        result.onSuccess { bytes ->
                                            val saved = withContext(Dispatchers.IO) {
                                                val values = ContentValues().apply {
                                                    put(MediaStore.Images.Media.DISPLAY_NAME, "NOVA_AI_${System.currentTimeMillis()}.png")
                                                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                                                    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NOVA AI")
                                                }
                                                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                                    ?: throw IllegalStateException("Could not create a Gallery image entry.")
                                                try {
                                                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                                        ?: throw IllegalStateException("Could not open Gallery image output.")
                                                    uri
                                                } catch (e: Exception) {
                                                    context.contentResolver.delete(uri, null, null)
                                                    throw e
                                                }
                                            }
                                            characterImageUri = saved.toString()
                                            prefs.edit().putString("character_image_uri", characterImageUri).apply()
                                            imageStatus = "Image generated and saved to Gallery. Review it, then save the character profile."
                                        }.onFailure { imageStatus = it.message ?: "Image generation failed. Check provider compatibility and connection." }
                                        imageBusy = false
                                    }
                                }, enabled = !imageBusy) { Text("Approve and generate") }
                            },
                            dismissButton = { TextButton(onClick = { confirmImageGeneration = false }) { Text("Cancel") } }
                        )
                    } }
                    }
                    "Voice" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A))) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    Text("VOICE STUDIO", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Speech and character voices", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(value = voiceText, onValueChange = { voiceText = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Text to speak") }, placeholder = { Text("Paste dialogue or a narration script…") }, minLines = 4)
                                    val voiceoverEstimate = remember(voiceText) { VoiceoverPlanner.estimate(voiceText) }
                                    if (voiceoverEstimate.wordCount > 0) {
                                        Text("Estimated narration: " + voiceoverEstimate.durationSeconds + "s • " + voiceoverEstimate.wordCount + " words", color = muted, fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val script = VoiceoverPlanner.buildScript(plan.mapIndexed { index, scene ->
                                                VoiceoverScene(index + 1, scene.title, scene.dialogue, scene.durationSeconds)
                                            })
                                            if (script.text.isNotBlank()) {
                                                voiceText = script.text
                                                voiceStatus = "Scene-by-scene narration script prepared • " + script.wordCount + " words • about " + script.durationSeconds + "s."
                                            } else {
                                                voiceStatus = "Generate a story with scene dialogue first."
                                            }
                                        },
                                        enabled = plan.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text("Generate scene-by-scene voice script") }
                                    val availableLocales = remember(ttsReady) { if (ttsReady) tts.availableLanguages.orEmpty().sortedBy { it.displayName }.distinctBy { it.toLanguageTag() } else emptyList() }
                                    val availableVoices = remember(ttsReady, selectedLanguageTag) { if (ttsReady) tts.voices.orEmpty().filter { it.locale.toLanguageTag() == selectedLanguageTag }.sortedBy { it.name } else emptyList() }
                                    Box {
                                        OutlinedButton(onClick = { languageMenuOpen = true }, modifier = Modifier.fillMaxWidth(), enabled = availableLocales.isNotEmpty()) { Text("Language: ${availableLocales.firstOrNull { it.toLanguageTag() == selectedLanguageTag }?.displayName ?: selectedLanguageTag}") }
                                        DropdownMenu(expanded = languageMenuOpen, onDismissRequest = { languageMenuOpen = false }) {
                                            availableLocales.forEach { locale -> DropdownMenuItem(text = { Text(locale.displayName) }, onClick = { selectedLanguageTag = locale.toLanguageTag(); selectedVoiceName = ""; languageMenuOpen = false }) }
                                        }
                                    }
                                    Box {
                                        OutlinedButton(onClick = { voiceMenuOpen = true }, modifier = Modifier.fillMaxWidth(), enabled = availableVoices.isNotEmpty()) { Text("Voice style: ${availableVoices.firstOrNull { it.name == selectedVoiceName }?.name ?: availableVoices.firstOrNull()?.name ?: "Default installed voice"}") }
                                        DropdownMenu(expanded = voiceMenuOpen, onDismissRequest = { voiceMenuOpen = false }) {
                                            availableVoices.forEach { voice -> DropdownMenuItem(text = { Text("${voice.name} • ${voice.locale.displayName} • ${voice.quality}") }, onClick = { selectedVoiceName = voice.name; voiceMenuOpen = false }) }
                                        }
                                    }
                                    Text("Only languages and voice variants installed on this phone are shown. More can be added through Android Text-to-Speech settings.", color = muted, fontSize = 11.sp)
                                    val parsedUtterances = remember(voiceText) { CharacterVoicePlanner.build(voiceText, emptyMap()) }
                                    val scriptSpeakers = remember(parsedUtterances) { parsedUtterances.map { it.speaker }.distinct() }
                                    if (scriptSpeakers.isNotEmpty()) {
                                        Text("CHARACTER VOICE CAST", color = cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("Assign an installed voice to each speaker. Unassigned characters use the selected default voice.", color = muted, fontSize = 11.sp)
                                        scriptSpeakers.forEach { speaker ->
                                            Box {
                                                OutlinedButton(onClick = { voiceAssignmentMenuSpeaker = speaker }, modifier = Modifier.fillMaxWidth(), enabled = availableVoices.isNotEmpty()) {
                                                    Text("$speaker • ${availableVoices.firstOrNull { it.name == characterVoiceAssignments[speaker] }?.name ?: "Default voice"}")
                                                }
                                                DropdownMenu(expanded = voiceAssignmentMenuSpeaker == speaker, onDismissRequest = { voiceAssignmentMenuSpeaker = null }) {
                                                    DropdownMenuItem(text = { Text("Use default voice") }, onClick = {
                                                        characterVoiceAssignments = characterVoiceAssignments - speaker
                                                        voiceAssignmentMenuSpeaker = null
                                                    })
                                                    availableVoices.forEach { voice ->
                                                        DropdownMenuItem(text = { Text("${voice.name} • ${voice.locale.displayName}") }, onClick = {
                                                            characterVoiceAssignments = characterVoiceAssignments + (speaker to voice.name)
                                                            voiceAssignmentMenuSpeaker = null
                                                        })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    OutlinedButton(onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }, modifier = Modifier.fillMaxWidth()) { Text("🎙 Speak to enter text") }
                                    Text(speechStatus, color = cyan, fontSize = 12.sp)
                                    Button(onClick = {
                                        val spoken = voiceText.ifBlank { aiResult }
                                        if (spoken.isNotBlank() && ttsReady) {
                                            val lines = CharacterVoicePlanner.build(spoken, characterVoiceAssignments, selectedVoiceName)
                                            if (lines.isEmpty()) {
                                                voiceStatus = "No spoken dialogue was found."
                                            } else {
                                                var nextIndex = 0
                                                val baseVoice = tts.voices.orEmpty().firstOrNull { it.name == selectedVoiceName }
                                                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                                    override fun onStart(id: String?) { }
                                                    override fun onDone(id: String?) {
                                                        scope.launch {
                                                            if (nextIndex < lines.size) {
                                                                val line = lines[nextIndex++]
                                                                val voice = tts.voices.orEmpty().firstOrNull { it.name == line.voiceName } ?: baseVoice
                                                                if (voice != null) {
                                                                    tts.voice = voice
                                                                    tts.language = voice.locale
                                                                } else {
                                                                    tts.language = availableLocales.firstOrNull { it.toLanguageTag() == selectedLanguageTag } ?: Locale.getDefault()
                                                                }
                                                                tts.speak(line.text, TextToSpeech.QUEUE_FLUSH, null, "nova_character_${nextIndex}")
                                                            } else {
                                                                voiceStatus = "Character dialogue playback completed."
                                                            }
                                                        }
                                                    }
                                                    override fun onError(id: String?) {
                                                        scope.launch { voiceStatus = "A dialogue line could not be spoken. Check the installed voice languages." }
                                                    }
                                                })
                                                nextIndex = 1
                                                val first = lines.first()
                                                val firstVoice = tts.voices.orEmpty().firstOrNull { it.name == first.voiceName } ?: baseVoice
                                                if (firstVoice != null) {
                                                    tts.voice = firstVoice
                                                    tts.language = firstVoice.locale
                                                } else {
                                                    tts.language = availableLocales.firstOrNull { it.toLanguageTag() == selectedLanguageTag } ?: Locale.getDefault()
                                                }
                                                tts.speak(first.text, TextToSpeech.QUEUE_FLUSH, null, "nova_character_1")
                                                voiceStatus = "Playing ${lines.size} dialogue line(s) with speaker voice assignments."
                                            }
                                        } else voiceStatus = "Enter text or generate a story first."
                                    }, enabled = ttsReady, modifier = Modifier.fillMaxWidth()) { Text("Play dialogue with character voices") }
                                    OutlinedButton(onClick = { if (voiceText.isNotBlank()) { prompt = voiceText; selected = "Story Studio"; voiceStatus = "Voice text copied to Story Studio." } }, enabled = voiceText.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Use text as story idea") }
                                    OutlinedButton(onClick = { tts.stop(); voiceStatus = "Speech stopped." }, modifier = Modifier.fillMaxWidth()) { Text("Stop voice") }
                                    OutlinedButton(onClick = { voiceExportLauncher.launch("NOVA_voiceover.wav") }, enabled = ttsReady && (voiceText.isNotBlank() || plan.isNotEmpty() || aiResult.isNotBlank()), modifier = Modifier.fillMaxWidth()) { Text("Export voice-over as WAV") }
                                    Text(voiceStatus, color = if (ttsReady) Color(0xFF86EFAC) else Color(0xFFFFD166), fontSize = 12.sp)
                                    Text("Uses Android speech recognition and installed on-device text-to-speech voices. Character-wise playback and WAV export apply each speaker's selected voice; combined WAV export requires compatible PCM 16-bit output from the installed TTS engine.", color = muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    "AI Setup" -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A)), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("CONNECT YOUR AI PROVIDER", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("Free-first connection setup", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, modifier = Modifier.fillMaxWidth(), label = { Text("API base URL") }, singleLine = true)
                                    OutlinedTextField(value = model, onValueChange = { model = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Model name") }, singleLine = true)
                                    OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, modifier = Modifier.fillMaxWidth(), label = { Text("API key") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true)
                                    OutlinedButton(onClick = {
                                        busy = true
                                        aiStatus = "Discovering available models…"
                                        scope.launch {
                                            try {
                                                val selectedModel = withContext(Dispatchers.IO) { AiClient.discoverModel(endpoint, apiKey, autoModel) }
                                                model = selectedModel
                                                aiStatus = "Model selected: $selectedModel"
                                            } catch (e: Exception) {
                                                aiStatus = e.message ?: "Could not discover models."
                                            } finally { busy = false }
                                        }
                                    }, enabled = endpoint.isNotBlank() && apiKey.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) { Text(if (autoModel) "Auto-discover best available model" else "Discover first available model") }
                                    Text("Model selection follows your Owner setting. Discovery contacts your provider and uses your internet connection.", color = muted, fontSize = 12.sp)
                                    Text("Use a provider that supports the OpenAI-compatible /chat/completions API. No API key is bundled. Connected generation stays blocked until you explicitly enable cloud requests in Owner controls. Check provider pricing first.", color = muted, fontSize = 12.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            try {
                                                SecureCredentialStore.save(context, apiKey)
                                                aiStatus = if (apiKey.isBlank()) "Saved an empty credential." else "API key encrypted and saved on this device."
                                            } catch (e: Exception) {
                                                aiStatus = e.message ?: "Could not securely save the API key."
                                            }
                                        }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Save key securely") }
                                        OutlinedButton(onClick = {
                                            try {
                                                SecureCredentialStore.clear(context)
                                                apiKey = ""
                                                aiStatus = "Saved API key cleared from this device."
                                            } catch (e: Exception) {
                                                aiStatus = e.message ?: "Could not clear the saved API key."
                                            }
                                        }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Clear saved key") }
                                    }
                                    Text("The API key is encrypted with an Android Keystore AES-GCM key and stored only on this device. Saving is optional. Clear it here to remove the encrypted credential.", color = muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    else -> {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17243A))) {
                                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("OWNER CONTROL CENTER", color = cyan, fontWeight = FontWeight.Bold)
                                    Text("You stay in control", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Automatic model selection", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("Choose a preferred model from your provider model list", color = muted, fontSize = 12.sp)
                                        }
                                        Switch(checked = autoModel, onCheckedChange = { autoModel = it })
                                    }
                                    Divider(color = Color(0xFF344158))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Allow cloud AI requests (may cost)", color = Color.White, fontWeight = FontWeight.SemiBold)
                                            Text("OFF blocks connected AI generation. Turn ON only after checking provider pricing.", color = muted, fontSize = 12.sp)
                                        }
                                        Switch(checked = allowPaid, onCheckedChange = { allowPaid = it })
                                    }
                                    Text("This switch is an explicit local approval gate, not a billing meter. Confirm costs with your provider before enabling; it resets OFF when the app restarts.", color = Color(0xFFFFD166), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF141A29))) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("FREE-FIRST • OWNER-FIRST", color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold)
                            Text("No provider is bundled. Offline story planning remains available without internet. Realistic video generation still needs a compatible model and enough device or cloud computing resources.", color = muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioClipTimelineOverview(clips: List<AudioLayerClip>, durationMs: Long, onMoveClip: (String, Long) -> Unit, onTrimClip: (String, Long, Long) -> Unit) {
    val totalDuration = durationMs.coerceAtLeast(1L)
    val moveClip by rememberUpdatedState(onMoveClip)
    val trimClip by rememberUpdatedState(onTrimClip)
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var playheadMs by rememberSaveable { mutableLongStateOf(0L) }
    var selectedClipId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedClip = clips.firstOrNull { it.id == selectedClipId }
    val playheadPositionMs = playheadMs.coerceIn(0L, totalDuration)
    val snapTimeline = remember(clips) {
        MultiTrackTimeline(clips.map { clip ->
            TimelineClip(
                id = clip.id,
                track = clip.track,
                sourceUri = clip.uri,
                timelineStartMs = clip.startMs,
                sourceStartMs = clip.sourceStartMs,
                sourceEndMs = clip.sourceEndMs,
                playbackSpeed = clip.playbackSpeed,
                gain = clip.gain,
                fadeInMs = clip.fadeInMs,
                fadeOutMs = clip.fadeOutMs
            )
        })
    }
    val scrollState = rememberScrollState()
    val timelineScope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rulerColor = Color(0xFF94A3B8)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("TIMELINE ZOOM", color = rulerColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { zoom = (zoom / 1.5f).coerceAtLeast(1f); timelineScope.launch { scrollState.animateScrollTo(0) } }, enabled = zoom > 1f) { Text("−") }
            Text("${"%.1f".format(zoom)}x", color = Color.White, fontSize = 11.sp)
            TextButton(onClick = { zoom = (zoom * 1.5f).coerceAtMost(8f) }) { Text("+") }
            TextButton(onClick = { zoom = 1f; timelineScope.launch { scrollState.animateScrollTo(0) } }) { Text("Fit") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("PLAYHEAD", color = Color(0xFFF87171), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(SceneTimeline.formatDuration(playheadPositionMs), color = Color.White, fontSize = 10.sp)
        }
        Slider(
            value = playheadPositionMs.toFloat(),
            onValueChange = { playheadMs = it.toLong().coerceIn(0L, totalDuration) },
            valueRange = 0f..totalDuration.toFloat(),
            modifier = Modifier.fillMaxWidth()
        )
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val virtualWidth = maxWidth * zoom
            val virtualWidthPx = with(density) { virtualWidth.toPx().coerceAtLeast(1f) }
            Column(Modifier.horizontalScroll(scrollState).width(virtualWidth), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    (0..8).forEach { tick ->
                        val atMs = totalDuration * tick / 8L
                        Text(SceneTimeline.formatDuration(atMs), color = rulerColor, fontSize = 9.sp)
                    }
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.fillMaxWidth().height(22.dp)
                        .pointerInput(totalDuration, zoom, virtualWidthPx) {
                            detectDragGestures(
                                onDragStart = { point ->
                                    playheadMs = AudioTimelineScale.positionToTime(point.x, size.width.toFloat(), totalDuration)
                                }
                            ) { change, _ ->
                                change.consume()
                                playheadMs = AudioTimelineScale.positionToTime(change.position.x, size.width.toFloat(), totalDuration)
                            }
                        }
                ) {
                    (0..8).forEach { tick ->
                        Box(Modifier.offset(x = virtualWidth * (tick / 8f)).width(1.dp).height(18.dp).background(Color(0xFF475569)))
                    }
                }
                listOf(TimelineTrack.MUSIC, TimelineTrack.VOICEOVER).forEach { track ->
                    val trackClips = clips.filter { it.track == track }
                    if (trackClips.isNotEmpty()) {
                        Text(if (track == TimelineTrack.MUSIC) "MUSIC" else "VOICE-OVER", color = if (track == TimelineTrack.MUSIC) Color(0xFFFCD34D) else Color(0xFF86EFAC), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(38.dp).background(Color(0xFF111827), RoundedCornerShape(8.dp))) {
                            trackClips.forEachIndexed { index, clip ->
                                val clipDurationMs = kotlin.math.ceil((clip.sourceEndMs - clip.sourceStartMs).coerceAtLeast(1L).toDouble() / clip.playbackSpeed).toLong().coerceAtLeast(1L)
                                val startFraction = (clip.startMs.toFloat() / totalDuration).coerceIn(0f, 1f)
                                val widthFraction = (clipDurationMs.toFloat() / totalDuration).coerceAtMost(1f - startFraction)
                                if (widthFraction > 0.002f) {
                                    androidx.compose.foundation.layout.Box(
                                        Modifier.offset(x = virtualWidth * startFraction).width(virtualWidth * widthFraction).height(27.dp).align(androidx.compose.ui.Alignment.CenterStart)
                                            .clickable { selectedClipId = clip.id }
                                            .pointerInput(clip.id, totalDuration, zoom) {
                                                detectDragGestures { change, dragAmount ->
                                                    change.consume()
                                                    val deltaMs = AudioTimelineScale.pixelsToTimelineDelta(dragAmount.x, virtualWidthPx, totalDuration)
                                                    val proposed = (clip.startMs + deltaMs).coerceIn(0L, totalDuration - 1L)
                                                    val otherClips = snapTimeline.copy(
                                                        clips = snapTimeline.clips.filterNot { it.id == clip.id }
                                                    )
                                                    val snapped = TimelineSnap.snap(
                                                        positionMs = proposed,
                                                        timeline = otherClips,
                                                        gridIntervalMs = 100L,
                                                        thresholdMs = 120L,
                                                        playheadMs = playheadPositionMs
                                                    )
                                                    moveClip(clip.id, snapped.coerceIn(0L, totalDuration - 1L))
                                                }
                                            }
                                            .background(if (selectedClipId == clip.id) Color(0xFF2563EB) else if (track == TimelineTrack.MUSIC) Color(0xFFB7791F) else Color(0xFF237A55), RoundedCornerShape(5.dp)),
                                        contentAlignment = androidx.compose.ui.Alignment.Center
                                    ) {
                                        if (widthFraction > 0.035f) Text("${index + 1}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        Box(
                                            Modifier.align(androidx.compose.ui.Alignment.CenterStart).width(7.dp).fillMaxHeight()
                                                .pointerInput(clip.id, clip.sourceStartMs, clip.sourceEndMs, zoom) {
                                                    detectDragGestures { change, dragAmount ->
                                                        change.consume()
                                                        val sourceDelta = AudioTimelineScale.pixelsToSourceDelta(dragAmount.x, virtualWidthPx, totalDuration, clip.playbackSpeed)
                                                        val nextStart = (clip.sourceStartMs + sourceDelta).coerceIn(0L, clip.sourceEndMs - 100L)
                                                        trimClip(clip.id, nextStart, clip.sourceEndMs)
                                                    }
                                                }
                                                .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                                        )
                                        Box(
                                            Modifier.align(androidx.compose.ui.Alignment.CenterEnd).width(7.dp).fillMaxHeight()
                                                .pointerInput(clip.id, clip.sourceStartMs, clip.sourceEndMs, zoom) {
                                                    detectDragGestures { change, dragAmount ->
                                                        change.consume()
                                                        val sourceDelta = AudioTimelineScale.pixelsToSourceDelta(dragAmount.x, virtualWidthPx, totalDuration, clip.playbackSpeed)
                                                        val nextEnd = (clip.sourceEndMs + sourceDelta).coerceIn(clip.sourceStartMs + 100L, clip.durationMs)
                                                        trimClip(clip.id, clip.sourceStartMs, nextEnd)
                                                    }
                                                }
                                                .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                                        )
                                    }
                                }
                            }
                            val playheadX = virtualWidth * (playheadPositionMs.toFloat() / totalDuration).coerceIn(0f, 1f)
                            Box(
                                Modifier.offset(x = playheadX).width(2.dp).fillMaxHeight()
                                    .background(Color(0xFFF87171))
                            )
                        }
                    }
                }
            }
        }
        if (selectedClip != null) {
            val selectedLength = kotlin.math.ceil((selectedClip.sourceEndMs - selectedClip.sourceStartMs).coerceAtLeast(1L).toDouble() / selectedClip.playbackSpeed).toLong()
            Text(
                "SELECTED • ${if (selectedClip.track == TimelineTrack.MUSIC) "MUSIC" else "VOICE"} • START ${SceneTimeline.formatDuration(selectedClip.startMs)} • LENGTH ${SceneTimeline.formatDuration(selectedLength)}",
                color = Color(0xFF93C5FD), fontSize = 9.sp, fontWeight = FontWeight.Bold
            )
        } else {
            Text("Tap a clip to select it. Use the playhead slider to move the timeline marker.", color = rulerColor, fontSize = 9.sp)
        }
        Text("Drag clips to move • 100 ms snap • Zoom up to 8x • trim and speed affect clip length.", color = rulerColor, fontSize = 9.sp)
    }
}

private fun createLocalPlan(
    rawPrompt: String,
    requestedCount: Int = 20,
    characterName: String = "",
    characterDescription: String = ""
): List<ScenePlan> {
    val continuity = CharacterContinuity.build(characterName, characterDescription)
    return StoryPlanner.create(rawPrompt, requestedCount, continuity).map { draft ->
        ScenePlan(draft.title, draft.visual, draft.action, draft.dialogue)
    }
}

private fun buildSrt(scenes: List<ScenePlan>): String {
    fun stamp(milliseconds: Long): String {
        val hours = milliseconds / 3_600_000
        val minutes = (milliseconds % 3_600_000) / 60_000
        val seconds = (milliseconds % 60_000) / 1_000
        val millis = milliseconds % 1_000
        return "%02d:%02d:%02d,%03d".format(hours, minutes, seconds, millis)
    }
    val cues = mutableListOf<String>()
    var cueNumber = 1
    var sceneStartMs = 0L
    scenes.forEachIndexed { sceneIndex, scene ->
        val lines = scene.dialogue.lines().map { it.trim() }.filter { it.isNotBlank() }
        val sceneDurationMs = scene.durationSeconds.coerceIn(2, 20) * 1_000L
        if (lines.isNotEmpty()) {
            lines.forEachIndexed { lineIndex, line ->
                // Divide the scene's own timeline evenly so subtitles never drift past its end.
                val cueStart = sceneStartMs + (sceneDurationMs * lineIndex / lines.size)
                val cueEnd = sceneStartMs + (sceneDurationMs * (lineIndex + 1) / lines.size)
                cues += "$cueNumber\n${stamp(cueStart)} --> ${stamp(cueEnd.coerceAtLeast(cueStart + 1))}\n$line"
                cueNumber++
            }
        }
        sceneStartMs += sceneDurationMs
        if (sceneIndex < scenes.lastIndex) {
            sceneStartMs += when (scene.transitionAfter) {
                "Black pause 0.4s" -> 400L
                "Black pause 0.8s" -> 800L
                else -> 0L
            }
        }
    }
    return if (cues.isEmpty()) "" else cues.joinToString("\n\n", postfix = "\n")
}
