package com.freedomfighter.readersvideoeditor.data

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Where a project's preparation stands. Never moved back by an error: the work picks up from here. */
enum class Stage { NEW, EXTRACTING, EXTRACTED, TRANSCRIBING, READY }

/**
 * One video or recording being edited. Kept as `project.json` in its own folder
 * (`filesDir/projects/<id>/`), beside the sound, the pieces of transcription and the selection.
 */
data class Project(
    val id: String,
    val name: String,
    /** A content address kept with a persistable permission, or "file://…" for a copy in the project. */
    val sourceUri: String,
    /** The file was copied into the project (shared, opened with, fetched): it goes with the project. */
    val sourceCopied: Boolean,
    val mime: String,
    val durationMs: Long,
    val hasVideo: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    /** The language whisper is told: "" lets it find it. */
    val language: String = "",
    /** The transcription model: "normal" or "high". */
    val model: String = "normal",
    val stage: Stage = Stage.NEW,
    /** The language whisper heard, once it has. */
    val heardLanguage: String = "",
    /** The language chosen by hand was kept after the app said the recording sounds like another. */
    val languageSure: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val openedAt: Long = System.currentTimeMillis(),
    /** Why the last piece of work stopped, shown on the project; "" when it did not. */
    val error: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("sourceUri", sourceUri).put("sourceCopied", sourceCopied)
        .put("mime", mime).put("durationMs", durationMs).put("hasVideo", hasVideo)
        .put("width", width).put("height", height).put("language", language).put("model", model)
        .put("stage", stage.name).put("heardLanguage", heardLanguage).put("languageSure", languageSure)
        .put("createdAt", createdAt).put("openedAt", openedAt).put("error", error)

    companion object {
        fun fromJson(o: JSONObject) = Project(
            id = o.getString("id"),
            name = o.optString("name"),
            sourceUri = o.optString("sourceUri"),
            sourceCopied = o.optBoolean("sourceCopied"),
            mime = o.optString("mime"),
            durationMs = o.optLong("durationMs"),
            hasVideo = o.optBoolean("hasVideo"),
            width = o.optInt("width"),
            height = o.optInt("height"),
            language = o.optString("language"),
            model = o.optString("model", "normal"),
            stage = runCatching { Stage.valueOf(o.optString("stage")) }.getOrDefault(Stage.NEW),
            heardLanguage = o.optString("heardLanguage"),
            languageSure = o.optBoolean("languageSure"),
            createdAt = o.optLong("createdAt"),
            openedAt = o.optLong("openedAt"),
            error = o.optString("error"),
        )
    }
}

/**
 * Every file of a project is written whole or not at all: to `x.tmp`, synced to the disk, then
 * renamed. A file that is there is complete — which is what lets interrupted work pick up from
 * the files alone.
 */
object Atomic {
    fun write(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { out -> out.write(bytes); out.fd.sync() }
            if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) { "cannot write ${file.name}" } }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun write(file: File, text: String) = write(file, text.toByteArray(Charsets.UTF_8))

    /** The text of a file, or null when it is not there (or not readable). */
    fun read(file: File): String? = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
}
