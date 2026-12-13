package com.freedomfighter.readersvideoeditor.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/** A file that cannot be made into a project, and why, in words for the screen. */
class NotUsable(val reason: Reason, val bytes: Long = 0) : Exception(reason.name) {
    enum class Reason { NOT_MEDIA, NO_SOUND, NO_SPACE, NOT_READABLE }
}

/** The projects on this phone, newest opened first. */
class Projects(private val context: Context, private val prefs: Prefs) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }
    private val _all = MutableStateFlow(load())
    val all: StateFlow<List<Project>> = _all

    fun dir(id: String) = File(root, id)
    fun file(id: String, name: String) = File(dir(id), name)
    fun get(id: String): Project? = _all.value.firstOrNull { it.id == id }

    private fun load(): List<Project> = (root.listFiles() ?: emptyArray())
        .mapNotNull { d -> Atomic.read(File(d, "project.json"))?.let { runCatching { Project.fromJson(JSONObject(it)) }.getOrNull() } }
        .sortedByDescending { it.openedAt }

    @Synchronized
    private fun save(p: Project) {
        Atomic.write(file(p.id, "project.json"), p.toJson().toString(1))
        _all.value = (_all.value.filter { it.id != p.id } + p).sortedByDescending { it.openedAt }
    }

    /** Changes a project and writes it; null when it is gone. Safe from any thread. */
    @Synchronized
    fun update(id: String, change: (Project) -> Project): Project? {
        val p = get(id) ?: return null
        return change(p).also { save(it) }
    }

    fun touch(id: String) { update(id) { it.copy(openedAt = System.currentTimeMillis()) } }

    /** Everything of the project goes: its sound, its transcription, its copy of the file. Never the original. */
    @Synchronized
    fun delete(id: String) {
        dir(id).deleteRecursively()
        _all.value = _all.value.filter { it.id != id }
    }

    /**
     * A project for a file picked in the documents: the file stays where it is (a video weighs
     * gigabytes), read through a permission kept across restarts.
     */
    fun fromPicked(uri: Uri): Project {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val probe = probe(uri)
        val p = Project(
            id = newId(), name = displayName(uri), sourceUri = uri.toString(), sourceCopied = false,
            mime = context.contentResolver.getType(uri).orEmpty(), durationMs = probe.durationMs,
            hasVideo = probe.hasVideo, width = probe.width, height = probe.height,
            language = prefs.newProjectLanguage(), model = prefs.settings.value.model,
        )
        save(p)
        return p
    }

    /**
     * A project for a file handed over by another app (shared, « open with »): its access ends
     * with that app's grant, so the file is copied into the project. [onProgress] gets 0–100.
     */
    fun fromShared(uri: Uri, onProgress: (Int) -> Unit, cancelled: () -> Boolean): Project? {
        val probe = probe(uri)
        val size = sizeOf(uri)
        val free = StatFs(context.filesDir.path).availableBytes
        if (size > 0 && free < size * 11 / 10) throw NotUsable(NotUsable.Reason.NO_SPACE, size * 11 / 10)
        val id = newId()
        val name = displayName(uri)
        val mime = context.contentResolver.getType(uri).orEmpty()
        val ext = extension(uri, mime)
        val target = file(id, "source.$ext")
        val tmp = File(target.parentFile, target.name + ".part")
        target.parentFile?.mkdirs()
        try {
            (context.contentResolver.openInputStream(uri) ?: throw NotUsable(NotUsable.Reason.NOT_READABLE)).use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    var last = -1
                    while (true) {
                        if (cancelled()) { dir(id).deleteRecursively(); return null }
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (size > 0) { val pc = (done * 100 / size).toInt(); if (pc != last) { last = pc; onProgress(pc) } }
                    }
                    out.fd.sync()
                }
            }
            check(tmp.renameTo(target))
        } catch (e: Exception) {
            dir(id).deleteRecursively(); throw e
        }
        val p = Project(
            id = id, name = name, sourceUri = Uri.fromFile(target).toString(), sourceCopied = true, mime = mime,
            durationMs = probe.durationMs, hasVideo = probe.hasVideo, width = probe.width, height = probe.height,
            language = prefs.newProjectLanguage(), model = prefs.settings.value.model,
        )
        save(p)
        return p
    }

    /** A project for a file already in place in the project's folder (a video fetched from an address). */
    fun fromFetched(id: String, file: File, name: String): Project {
        val uri = Uri.fromFile(file)
        val probe = probe(uri)
        val detectedMime = android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase())
            ?: if (probe.hasVideo) "video/mp4" else "audio/mp4"
        val p = Project(
            id = id, name = name, sourceUri = uri.toString(), sourceCopied = true, mime = detectedMime,
            durationMs = probe.durationMs, hasVideo = probe.hasVideo, width = probe.width, height = probe.height,
            language = prefs.newProjectLanguage(), model = prefs.settings.value.model,
        )
        save(p)
        return p
    }

    /** A fresh folder for a file that is still to come (a fetch from an address). */
    fun reserve(): String = newId().also { dir(it).mkdirs() }

    /** Whether the project's file can still be read: an SD card taken out, a file moved or deleted. */
    fun sourceReadable(p: Project): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(p.sourceUri), "r")?.use { true } ?: false
    }.getOrDefault(false)

    /**
     * The file found again by the person: it must be the same recording (its length to the
     * second), or the transcription would no longer match it.
     */
    fun relink(id: String, uri: Uri): Boolean {
        val p = get(id) ?: return false
        val probe = runCatching { probe(uri) }.getOrNull() ?: return false
        if (kotlin.math.abs(probe.durationMs - p.durationMs) > 1000) return false
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        update(id) { it.copy(sourceUri = uri.toString(), sourceCopied = false) }
        return true
    }

    data class Probe(val durationMs: Long, val hasVideo: Boolean, val width: Int, val height: Int)

    /** What the file is: its length, whether it has a picture, its size as shown (rotation applied). */
    fun probe(uri: Uri): Probe {
        val r = MediaMetadataRetriever()
        try {
            // A file one may not read is not a file that is not a video: the two are told apart.
            val readable = runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false }.getOrDefault(false)
            if (!readable) throw NotUsable(NotUsable.Reason.NOT_READABLE)
            try { r.setDataSource(context, uri) } catch (e: Exception) { throw NotUsable(NotUsable.Reason.NOT_MEDIA) }
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val hasVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            if (duration <= 0) throw NotUsable(NotUsable.Reason.NOT_MEDIA)
            if (!hasAudio) throw NotUsable(NotUsable.Reason.NO_SOUND)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) { val t = w; w = h; h = t }
            return Probe(duration, hasVideo, w, h)
        } finally { runCatching { r.release() } }
    }

    private fun displayName(uri: Uri): String {
        val raw = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "video"
        return raw.substringBeforeLast('.').ifBlank { raw }
    }

    private fun sizeOf(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        }
    }.getOrNull() ?: -1L

    private fun extension(uri: Uri, mime: String): String {
        val fromName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.substringAfterLast('.', "") else null
            }
        }.getOrNull().orEmpty().lowercase()
        if (fromName.length in 2..4 && fromName.all { it.isLetterOrDigit() }) return fromName
        return android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "mp4"
    }

    private fun newId(): String {
        val b = ByteArray(4)
        SecureRandom().nextBytes(b)
        val id = b.joinToString("") { "%02x".format(it) }
        return if (dir(id).exists()) newId() else id
    }
}
