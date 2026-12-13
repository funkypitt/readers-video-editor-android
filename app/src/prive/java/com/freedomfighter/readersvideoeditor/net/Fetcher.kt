package com.freedomfighter.readersvideoeditor.net

import android.content.Context
import android.media.MediaMetadataRetriever
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File

/**
 * Fetching a video from an address (YouTube, X), with yt-dlp, in the private build only — the
 * public one has an object of the same shape in `src/publique`, empty.
 *
 * No ffmpeg (it would weigh 30 to 40 MB more per architecture): a file already holding picture
 * and sound when the site offers one good enough, otherwise the two tracks fetched apart and put
 * together without re-encoding by [Mux].
 */
object Fetcher {
    const val AVAILABLE = true
    private const val TAG = "ReadersVideoEditor"

    /** [videoKey]: the video's id on YouTube, to ask SponsorBlock about; null when from elsewhere. */
    data class Fetched(val file: File, val title: String, val videoKey: String? = null)

    @Volatile private var ready = false

    /** Unpacks Python and yt-dlp into the app's files: seconds, the first time and after every update of the app. */
    @Synchronized
    fun prepare(context: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(context.applicationContext)
        ready = true
    }

    /** Whether [text] looks like an address yt-dlp can be handed. */
    fun isAddress(text: String): Boolean = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(text.trim())

    /** The first web address in a shared text, stripped of trailing sentence punctuation. */
    fun addressIn(text: String): String? =
        Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)?.value
            ?.trimEnd('.', ',', ';', ':', '!', '?', ')', '>', ']', '"', '\'')
            ?.takeIf { isAddress(it) }

    /**
     * The video at [url] into [directory] as `source.mp4`, or null when stopped. [onProgress]
     * gets 0–100; [onUpdating] is called when yt-dlp must be brought up to date first.
     */
    fun fetch(
        context: Context, url: String, directory: File, processId: String,
        onProgress: (Int) -> Unit, cancelled: () -> Boolean, onUpdating: () -> Unit = {},
    ): Fetched? {
        prepare(context)
        directory.mkdirs()
        freshen(context, onUpdating)
        if (cancelled()) return null
        val info = attempt(context, cancelled, onUpdating) { describe(url, processId) }
        if (cancelled()) return null
        val title = info.optString("title").ifBlank { info.optString("id") }.ifBlank { "video" }.take(120)
        val target = File(directory, "source.mp4")
        val plan = plan(info)
        Log.d(TAG, "fetch: $url → ${if (plan.split) "two tracks, ${plan.videoHeight}p" else "one file, ${plan.progressiveHeight}p"}")
        if (!plan.split) {
            run(context, url, "b[ext=mp4][width<=1920][height<=1920]/b[ext=mp4]/b", File(directory, "one.%(ext)s"), processId, { onProgress(it) }, cancelled, onUpdating) ?: return null
            val got = directory.listFiles { f -> f.name.startsWith("one.") && !f.name.endsWith(".part") }?.firstOrNull()
                ?: throw IllegalStateException("nothing came down")
            check(got.renameTo(target)) { "cannot move ${got.name}" }
        } else {
            val v = File(directory, "video.mp4")
            val a = File(directory, "audio.m4a")
            val vFmt = "bv[vcodec^=avc1][width<=1080][height<=1920][ext=mp4]/bv[vcodec^=avc1][height<=1080][ext=mp4]"
            val aFmt = "ba[acodec^=mp4a][ext=m4a]/ba[ext=m4a]"
            run(context, url, vFmt, v, processId, { onProgress(it * 85 / 100) }, cancelled, onUpdating) ?: return null
            run(context, url, aFmt, a, processId, { onProgress(85 + it * 15 / 100) }, cancelled, onUpdating) ?: return null
            Mux.join(v, a, target)
            v.delete(); a.delete()
        }
        directory.listFiles { f -> f.name.endsWith(".part") || f.name.endsWith(".ytdl") }?.forEach { it.delete() }
        if (cancelled()) { target.delete(); return null }
        val videoKey = info.optString("id").takeIf { it.isNotBlank() && info.optString("extractor_key").equals("Youtube", ignoreCase = true) }
        return Fetched(target, title, videoKey)
    }

    private data class Plan(val split: Boolean, val progressiveHeight: Int, val videoHeight: Int)

    /**
     * One file when the site's best file with both tracks is 720p or more (by short side, so 9:16
     * Shorts/Reels up to 1080×1920 qualify too), or when nothing better exists apart; otherwise
     * the H.264 picture (short side ≤ 1080p) and the AAC sound apart, joined after.
     */
    private fun plan(info: JSONObject): Plan {
        val formats = info.optJSONArray("formats") ?: return Plan(false, 0, 0)
        var progressive = 0
        var videoOnly = 0
        var audioOnly = false
        for (k in 0 until formats.length()) {
            val f = formats.optJSONObject(k) ?: continue
            val v = f.optString("vcodec", "none"); val a = f.optString("acodec", "none")
            val w = f.optInt("width", 0); val h = f.optInt("height", 0); val ext = f.optString("ext")
            val shortSide = if (w > 0 && h > 0) minOf(w, h) else h
            val longSide = maxOf(w, h)
            if (v != "none" && a != "none" && ext == "mp4") progressive = maxOf(progressive, shortSide)
            if (v.startsWith("avc1") && a == "none" && ext == "mp4" && shortSide <= 1080 && longSide <= 1920)
                videoOnly = maxOf(videoOnly, shortSide)
            if (v == "none" && (a.startsWith("mp4a") || a != "none") && ext == "m4a") audioOnly = true
        }
        val split = progressive < 720 && audioOnly && videoOnly > progressive
        return Plan(split, progressive, videoOnly)
    }

    private fun describe(url: String, processId: String): JSONObject {
        val request = YoutubeDLRequest(url).apply {
            addOption("-J"); addOption("--skip-download"); addOption("--no-playlist"); addOption("--no-warnings")
        }
        val response = YoutubeDL.getInstance().execute(request, "$processId-describe")
        return JSONObject(response.out.orEmpty().trim().ifEmpty { throw IllegalStateException(tail(response.err) ?: "no answer") })
    }

    /** One download; null when stopped. */
    private fun run(
        context: Context, url: String, format: String, out: File, processId: String,
        onProgress: (Int) -> Unit, cancelled: () -> Boolean, onUpdating: () -> Unit,
    ): Unit? {
        val request = YoutubeDLRequest(url).apply {
            addOption("-f", format)
            addOption("-o", out.absolutePath)
            addOption("--no-playlist"); addOption("--no-mtime"); addOption("--newline")
            addOption("--retries", "3")
        }
        return try {
            attempt(context, cancelled, onUpdating) {
                YoutubeDL.getInstance().execute(request, processId) { progress, _, _ -> onProgress(progress.toInt().coerceIn(0, 100)) }
            }
            Unit
        } catch (e: Exception) {
            if (cancelled()) null else throw e
        }
    }

    /** One attempt, and a second after an update when the site turned away an old yt-dlp (never on cancel). */
    private fun <T> attempt(context: Context, cancelled: () -> Boolean, onUpdating: () -> Unit, block: () -> T): T =
        runCatching { block() }.getOrElse { first ->
            if (cancelled() || !stale(first)) throw IllegalStateException(tail(first.message) ?: first.javaClass.simpleName, first)
            Log.w(TAG, "yt-dlp turned away: updating, then trying again")
            onUpdating()
            runCatching { update(context) }
            if (cancelled()) throw IllegalStateException("cancelled", first)
            runCatching { block() }.getOrElse { second -> throw IllegalStateException(tail(second.message) ?: second.javaClass.simpleName, second) }
        }

    /** Whether what came back is a site turning away a yt-dlp it considers too old. */
    private fun stale(e: Throwable): Boolean {
        val text = e.message.orEmpty()
        return listOf("403", "Forbidden", "version is out of date", "older than 90 days", "nsig extraction failed",
            "challenge solving failed", "Sign in to confirm", "SABR", "Requested format is not available", "'NoneType'")
            .any { text.contains(it, ignoreCase = true) }
    }

    /**
     * yt-dlp brought up to date at most once a day, before fetching: the copy the library ships
     * with is months old, and YouTube turns such a copy away with warnings rather than a plain
     * refusal (seen with 2025.11.12: « n challenge solving failed »).
     */
    private fun freshen(context: Context, onUpdating: () -> Unit) {
        val mark = File(context.filesDir, "yt-dlp-checked")
        if (mark.isFile && System.currentTimeMillis() - mark.lastModified() < 24 * 3600 * 1000L) return
        onUpdating()
        val result = runCatching { update(context) }
        Log.d(TAG, "yt-dlp update: ${result.getOrNull() ?: result.exceptionOrNull()?.message} → ${version(context)}")
        if (result.isSuccess) { mark.writeText(version(context)); mark.setLastModified(System.currentTimeMillis()) }
    }

    fun cancel(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
        runCatching { YoutubeDL.getInstance().destroyProcessById("$processId-describe") }
    }

    /** yt-dlp itself, brought up to date: sites change and yt-dlp follows within days. */
    @Synchronized
    fun update(context: Context): String {
        prepare(context)
        return YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.NIGHTLY)?.name ?: "NOTHING"
    }

    /** What version is in place, for the settings row to show. */
    fun version(context: Context): String =
        runCatching { prepare(context); YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull().orEmpty()

    /** The last lines of what yt-dlp said, its progress lines left out. */
    private fun tail(text: String?): String? = text?.trim()?.lines()
        ?.filter { it.isNotBlank() && !it.startsWith("[download]") }
        ?.takeLast(3)?.joinToString("\n")?.takeIf { it.isNotBlank() }?.take(400)

    /** The height of a fetched file, to say what came down. */
    fun height(file: File): Int = runCatching {
        MediaMetadataRetriever().use { it.setDataSource(file.path); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0 }
    }.getOrDefault(0)
}
