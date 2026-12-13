package com.freedomfighter.readersvideoeditor.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.freedomfighter.readersvideoeditor.cut.Cut
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** What to produce, as the « produce » sheet asked for it. */
data class ExportOptions(
    /** Fade to black (or 0.5 s sound fade) between two separate kept passages; removals always stay straight cuts. */
    val betweenFade: Boolean,
    /** The centre of the picture as a square. */
    val square: Boolean,
    /** The sound alone, as M4A: always so for a file without a picture. */
    val soundOnly: Boolean,
)

/** Where a finished edit was put. */
data class Exported(val uri: Uri, val name: String, val mime: String, val logUri: Uri?)

/**
 * The edit made by Media3's Transformer on the phone's own encoders: every kept piece clipped
 * from the source, its sound faded, its picture faded to black where it should be, one after the
 * other in a single sequence. Not resumable: stopped, it starts again from the beginning — it is
 * quick, the encoding being the hardware's.
 *
 * The Transformer is made and driven on the main thread (it needs a Looper); [run] suspends there.
 */
object Exporter {
    private const val TAG = "ReadersVideoEditor"

    /** H.264 bitrates by output height: 8 Mbit/s at 1080, 5 at 720, 2.5 below. */
    fun videoBitrate(height: Int): Int = when {
        height >= 1000 -> 8_000_000
        height >= 700 -> 5_000_000
        else -> 2_500_000
    }

    /** The output picture's short side: the source's, never above 1080, always even for hardware H.264 encoders. */
    fun outputShortSide(width: Int, height: Int): Int =
        (minOf(1080, minOf(width, height).takeIf { it > 0 } ?: 1080) and -2).coerceAtLeast(2)

    fun composition(source: Uri, cuts: List<Cut>, opts: ExportOptions, hasVideo: Boolean, width: Int, height: Int): Composition {
        val video = hasVideo && !opts.soundOnly
        val short = outputShortSide(width, height)
        val items = cuts.mapIndexed { k, c ->
            val length = c.f - c.d
            val item = MediaItem.Builder().setUri(source).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs((c.d * 1000).toLong())
                    .setEndPositionMs((c.f * 1000).toLong())
                    .build()
            ).build()
            val videoEffects = buildList {
                if (video) {
                    if (opts.square) {
                        add(Presentation.createForAspectRatio(1f, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                        add(Presentation.createForShortSide(short))
                    } else if (minOf(width, height) > 1080) {
                        add(Presentation.createForShortSide(short))
                    } else if (width > 0 && height > 0 && ((width and 1) != 0 || (height and 1) != 0)) {
                        add(Presentation.createForWidthAndHeight((width and -2).coerceAtLeast(2), (height and -2).coerceAtLeast(2), Presentation.LAYOUT_SCALE_TO_FIT))
                    }
                    if (opts.betweenFade && (c.vi || c.vo))
                        add(FadeToBlack(c.vi, c.vo, minOf(com.freedomfighter.readersvideoeditor.cut.C.PASSAGE_FADE, length / 2), length, "piece $k"))
                }
            }
            EditedMediaItem.Builder(item)
                .setRemoveVideo(!video)
                .setEffects(Effects(listOf(FadeAudioProcessor(c.fi, c.fo, length)), videoEffects))
                .build()
        }
        val sequence = if (video) EditedMediaItemSequence.withAudioAndVideoFrom(items) else EditedMediaItemSequence.withAudioFrom(items)
        val builder = Composition.Builder(sequence)
        if (video) {
            val hdr = if (android.os.Build.VERSION.SDK_INT >= 31) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC
                      else Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
            builder.setHdrMode(hdr)
        }
        return builder.build()
    }

    /**
     * Produces the edit into [out]. [onProgress] gets 0–100; [cancelled] is asked every half
     * second. Returns false when stopped; throws [ExportException] when the phone could not.
     */
    suspend fun run(
        ctx: Context, composition: Composition, out: File, video: Boolean, outHeight: Int,
        onProgress: (Int) -> Unit, cancelled: () -> Boolean,
    ): Boolean {
        out.parentFile?.mkdirs(); out.delete()
        val encoders = DefaultEncoderFactory.Builder(ctx)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(videoBitrate(outHeight)).build())
            .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(192_000).build())
            .setEnableFallback(true)
            .build()
        var done: ((Result<ExportResult>) -> Unit)? = null
        val transformer = Transformer.Builder(ctx)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .apply { if (video) setVideoMimeType(MimeTypes.VIDEO_H264) }
            .setEncoderFactory(encoders)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { done?.invoke(Result.success(exportResult)) }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done?.invoke(Result.failure(exportException))
                }
            })
            .build()
        val holder = ProgressHolder()
        return suspendCancellableCoroutine { cont ->
            var finished = false
            done = { r ->
                if (!finished) {
                    finished = true
                    r.onSuccess { Log.d(TAG, "export: ${it.durationMs} ms, ${it.fileSizeBytes} bytes"); cont.resume(true) }
                     .onFailure { cont.resumeWithException(it) }
                }
            }
            cont.invokeOnCancellation { runCatching { transformer.cancel() } }
            transformer.start(composition, out.path)
            // Polled on the same thread as the Transformer, as it requires.
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val poll = object : Runnable {
                override fun run() {
                    if (finished) return
                    if (cancelled()) {
                        finished = true; runCatching { transformer.cancel() }; out.delete(); cont.resume(false); return
                    }
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    handler.postDelayed(this, 500)
                }
            }
            handler.post(poll)
        }
    }

    /**
     * The finished file where the person finds it: Movies/Reader's Video Editor (Music/… for a
     * sound), named after the source with "_edit", and "_edit 2"… rather than over an earlier one.
     */
    fun publish(ctx: Context, file: File, stem: String, soundOnly: Boolean): Pair<Uri, String> {
        val folder = if (soundOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val relative = "$folder/$FOLDER/"
        val ext = if (soundOnly) "m4a" else "mp4"
        val mime = if (soundOnly) "audio/mp4" else "video/mp4"
        val collection = if (soundOnly) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                         else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val name = freeName(ctx, collection, relative, safe(stem) + "_edit", ext)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(collection, values) ?: error("cannot create $name")
        try {
            ctx.contentResolver.openOutputStream(uri, "w")!!.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 20) } }
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { ctx.contentResolver.delete(uri, null, null) }; throw e
        }
        return uri to name
    }

    /** The edit's log beside it, in Documents/Reader's Video Editor. */
    fun publishLog(ctx: Context, name: String, text: String): Uri? = runCatching {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relative = "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER/"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name.substringBeforeLast('.') + ".txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
        }
        val uri = ctx.contentResolver.insert(collection, values)!!
        ctx.contentResolver.openOutputStream(uri, "w")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        uri
    }.getOrNull()

    const val FOLDER = "Reader's Video Editor"

    private fun safe(stem: String) = stem.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().ifBlank { "video" }.take(80)

    private fun freeName(ctx: Context, collection: Uri, relative: String, base: String, ext: String): String {
        val taken = HashSet<String>()
        runCatching {
            ctx.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(relative), null)?.use { c ->
                while (c.moveToNext()) taken += c.getString(0)
            }
        }
        if ("$base.$ext" !in taken) return "$base.$ext"
        var k = 2
        while ("$base $k.$ext" in taken) k++
        return "$base $k.$ext"
    }
}
