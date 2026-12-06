package com.novaai.studio

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class WorkspaceArchiveImport(val projectsJson: String, val charactersJson: String, val mediaCount: Int, internal val restoredFilePaths: List<String>)

internal object WorkspaceArchive {
    private const val FORMAT = "NOVA_AI_WORKSPACE_ARCHIVE"
    private const val VERSION = 2
    private const val MAX_MANIFEST = 10 * 1024 * 1024
    private const val MAX_MEDIA_COUNT = 150
    private const val MAX_SINGLE_MEDIA = 150L * 1024 * 1024
    private const val MAX_TOTAL_MEDIA = 400L * 1024 * 1024

    fun export(context: Context, destination: Uri, projectsJson: String, charactersJson: String): Int {
        val projects = JSONArray(projectsJson)
        val characters = JSONArray(charactersJson)
        val refs = linkedSetOf<String>()
        collectUris(projects, refs)
        collectUris(characters, refs)
        require(refs.size <= MAX_MEDIA_COUNT) { "Too many media references." }
        val mediaMap = JSONObject()
        refs.forEachIndexed { index, uri -> mediaMap.put(uri, "media/media-${index + 1}.bin") }
        val manifest = JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis()).put("projects", projects)
            .put("characters", characters).put("mediaMap", mediaMap)
        var total = 0L
        val tempFile = File.createTempFile("nova_workspace_", ".zip", context.cacheDir)
        try {
        ZipOutputStream(FileOutputStream(tempFile).buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            refs.forEach { uri ->
                zip.putNextEntry(ZipEntry(mediaMap.getString(uri)))
                val input = context.contentResolver.openInputStream(Uri.parse(uri))
                    ?: throw IllegalStateException("Could not read media: $uri")
                input.use { stream ->
                    val buffer = ByteArray(65536)
                    var item = 0L
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        item += n
                        total += n
                        require(item <= MAX_SINGLE_MEDIA && total <= MAX_TOTAL_MEDIA) { "Media exceeds archive size limits." }
                        zip.write(buffer, 0, n)
                    }
                }
                zip.closeEntry()
            }
        }
        context.contentResolver.openOutputStream(destination, "w")?.use { output ->
            tempFile.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                }
                output.flush()
            }
        } ?: throw IllegalStateException("Could not open backup destination.")
        return refs.size
        } finally {
            tempFile.delete()
        }
    }

    fun import(context: Context, source: Uri): WorkspaceArchiveImport {
        val root = File(context.filesDir, "nova_workspace_media").apply { mkdirs() }
        val created = mutableListOf<File>()
        try {
            var manifest: JSONObject? = null
            var total = 0L
            var count = 0
            val restored = mutableMapOf<String, String>()
            val input = context.contentResolver.openInputStream(source)
                ?: throw IllegalStateException("Could not open selected backup.")
            ZipInputStream(input.buffered()).use { zip ->
                val first = zip.nextEntry
                require(first != null && first.name == "manifest.json" && !first.isDirectory) { "ZIP manifest is missing or invalid." }
                manifest = JSONObject(String(zip.readBounded(MAX_MANIFEST.toLong()), Charsets.UTF_8))
                zip.closeEntry()
                val parsed = manifest ?: throw IllegalStateException("Backup manifest is missing.")
                require(parsed.optString("format") == FORMAT && parsed.optInt("version", -1) == VERSION) { "Unsupported archive version." }
                val map = parsed.optJSONObject("mediaMap") ?: JSONObject()
                require(map.length() <= MAX_MEDIA_COUNT) { "Archive contains too many media files." }
                val expected = map.keys().asSequence().associateWith { map.getString(it) }
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) { zip.closeEntry(); continue }
                    require(isSafeMediaEntry(entry.name) && entry.name in expected.values) { "Unsafe or unexpected ZIP entry." }
                    require(!restored.containsKey(entry.name)) { "Duplicate media entry." }
                    val file = File(root, "restore-${UUID.randomUUID()}.bin")
                    created += file
                    FileOutputStream(file).use { output ->
                        val buffer = ByteArray(65536)
                        var item = 0L
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            item += n
                            total += n
                            require(item <= MAX_SINGLE_MEDIA && total <= MAX_TOTAL_MEDIA) { "Archive media exceeds size limits." }
                            output.write(buffer, 0, n)
                        }
                    }
                    restored[entry.name] = Uri.fromFile(file).toString()
                    count++
                    zip.closeEntry()
                }
                require(restored.keys.containsAll(expected.values)) { "Backup is missing one or more media files." }
            }
            val parsed = manifest ?: throw IllegalStateException("Backup manifest is missing.")
            val replacements = JSONObject()
            val map = parsed.getJSONObject("mediaMap")
            map.keys().forEach { original -> replacements.put(original, restored[map.getString(original)]) }
            val projects = parsed.optJSONArray("projects") ?: JSONArray()
            val characters = parsed.optJSONArray("characters") ?: JSONArray()
            replaceUris(projects, replacements)
            replaceUris(characters, replacements)
            require(projects.length() > 0 || characters.length() > 0) { "Backup contains no projects or characters." }
            return WorkspaceArchiveImport(projects.toString(), characters.toString(), count, created.map { it.absolutePath })
        } catch (e: Exception) {
            created.forEach { it.delete() }
            throw e
        }
    }

    fun cleanupImportedMedia(context: Context, archive: WorkspaceArchiveImport) {
        val root = File(context.filesDir, "nova_workspace_media").canonicalFile
        archive.restoredFilePaths.forEach { path ->
            runCatching {
                val file = File(path).canonicalFile
                if (file.parentFile == root) file.delete()
            }
        }
    }

    internal fun isSafeMediaEntry(name: String): Boolean {
        if (!name.startsWith("media/") || name.length > 100) return false
        val parts = name.split('/')
        return parts.size == 2 && parts[0] == "media" && parts[1].matches(Regex("media-[0-9]{1,3}\\.bin"))
    }

    private fun collectUris(value: Any?, target: MutableSet<String>) {
        when (value) {
            is JSONObject -> value.keys().forEach { collectUris(value.opt(it), target) }
            is JSONArray -> for (i in 0 until value.length()) collectUris(value.opt(i), target)
            is String -> if (value.startsWith("content://") || value.startsWith("file://")) target.add(value)
        }
    }

    private fun replaceUris(value: Any?, replacements: JSONObject) {
        when (value) {
            is JSONObject -> value.keys().asSequence().toList().forEach { key ->
                val child = value.opt(key)
                if (child is String && replacements.has(child)) value.put(key, replacements.getString(child))
                else replaceUris(child, replacements)
            }
            is JSONArray -> for (i in 0 until value.length()) {
                val child = value.opt(i)
                if (child is String && replacements.has(child)) value.put(i, replacements.getString(child))
                else replaceUris(child, replacements)
            }
        }
    }

    private fun ZipInputStream.readBounded(limit: Long): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            total += n
            require(total <= limit) { "Backup manifest exceeds 10 MB." }
            output.write(buffer, 0, n)
        }
        return output.toByteArray()
    }
}
