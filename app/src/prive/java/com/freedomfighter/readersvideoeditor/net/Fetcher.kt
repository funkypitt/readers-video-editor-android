package com.freedomfighter.readersvideoeditor.net

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL

/**
 * Fetching a video from an address (YouTube, X), with yt-dlp. In the private build only: the
 * public one has a stub of the same shape in `src/publique`.
 */
object Fetcher {
    const val AVAILABLE = true

    @Volatile private var ready = false

    /** Unpacks Python and yt-dlp into the app's files: seconds, the first time and after every update of the app. */
    @Synchronized
    fun prepare(context: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(context.applicationContext)
        ready = true
    }

    /** What version is in place, for the settings row to show. */
    fun version(context: Context): String =
        runCatching { prepare(context); YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull().orEmpty()
}
