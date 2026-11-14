package com.freedomfighter.readersvideoeditor.net

import android.content.Context
import android.util.Log
import com.freedomfighter.readersvideoeditor.App
import com.freedomfighter.readersvideoeditor.data.Atomic
import com.freedomfighter.readersvideoeditor.ui.Workshop
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * SponsorBlock: the passages of a YouTube video its viewers marked as sponsor messages, self
 * promotion or reminders to subscribe, asked once after the video is fetched and kept with the
 * project (`ads.json`, as on the desktop). They are only ever proposed as cuts.
 *
 * Only the first four characters of the SHA-256 of the video's id leave the phone: the answer
 * holds every video whose fingerprint starts the same, and the right one is picked here.
 * Silent when anything fails: the passages are then simply not proposed.
 */
object RemoteSkips {
    private const val TAG = "ReadersVideoEditor"
    private const val API = "https://sponsor.ajay.app/api/skipSegments/"
    val CATEGORIES = listOf("sponsor", "selfpromo", "interaction")

    data class Segment(val category: String, val start: Double, val end: Double)

    /** The video fetched into [dir] is [videoId] on YouTube (null: from elsewhere, nothing to ask). */
    fun remember(dir: File, videoId: String?) {
        if (videoId.isNullOrBlank()) return
        val file = File(dir, Workshop.ADS_FILE)
        runCatching {
            val o = Atomic.read(file)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            Atomic.write(file, o.put("video", videoId).toString())
        }
    }

    /**
     * Asks, when the project has a video to ask about that was not answered yet and the setting
     * allows it. True when an answer was written (even "nothing marked").
     */
    fun lookup(context: Context, dir: File): Boolean {
        val app = context.applicationContext as? App ?: return false
        if (!app.prefs.settings.value.skipLookup) return false
        val file = File(dir, Workshop.ADS_FILE)
        val o = Atomic.read(file)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return false
        val id = o.optString("video")
        if (id.isBlank() || o.optBoolean("checked")) return false
        val segments = runCatching { ask(id) }.onFailure { Log.d(TAG, "SponsorBlock: ${it.message}") }.getOrNull() ?: return false
        val a = JSONArray()
        for (s in segments) a.put(JSONObject().put("category", s.category).put("start", s.start).put("end", s.end))
        // read again: a dismissal may have been written meanwhile
        val now = Atomic.read(file)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: o
        Atomic.write(file, now.put("checked", true).put("sponsorblock", a).toString())
        return true
    }

    /** The first four hexadecimal characters of the SHA-256 of [videoId]. */
    fun prefix(videoId: String): String =
        MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(4)

    fun url(videoId: String): String =
        API + prefix(videoId) + "?categories=" + URLEncoder.encode(JSONArray(CATEGORIES).toString(), "UTF-8")

    /** The marked passages of [videoId]; empty when none (404). Throws when the answer cannot be had. */
    private fun ask(videoId: String): List<Segment> {
        val c = URL(url(videoId)).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "ReadersVideoEditor")
            return when (val code = c.responseCode) {
                404 -> emptyList()
                200 -> parse(c.inputStream.bufferedReader().use { it.readText() }, videoId)
                else -> throw IllegalStateException("HTTP $code")
            }
        } finally { c.disconnect() }
    }

    /** The answer for a fingerprint → the passages to skip of the one video asked about. */
    fun parse(body: String, videoId: String): List<Segment> {
        val all = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        for (k in 0 until all.length()) {
            val v = all.optJSONObject(k) ?: continue
            if (v.optString("videoID") != videoId) continue
            val segs = v.optJSONArray("segments") ?: return emptyList()
            val out = ArrayList<Segment>()
            for (i in 0 until segs.length()) {
                val s = segs.optJSONObject(i) ?: continue
                if (s.optString("actionType", "skip") != "skip") continue
                val cat = s.optString("category")
                if (cat !in CATEGORIES) continue
                val t = s.optJSONArray("segment") ?: continue
                val a = t.optDouble(0, -1.0); val b = t.optDouble(1, -1.0)
                if (a >= 0 && b - a >= 0.5) out += Segment(cat, Math.round(a * 1000) / 1000.0, Math.round(b * 1000) / 1000.0)
            }
            return out.sortedBy { it.start }
        }
        return emptyList()
    }
}
