package com.freedomfighter.readersvideoeditor.net

import android.content.Context
import java.io.File

/**
 * Fetching a video from an address — not in this build.
 *
 * The public app carries no part of yt-dlp: not the code, not the Python it runs on, not even the
 * words. The real one lives in `src/prive`; both are the same object with the same shape, so
 * nothing elsewhere has to ask which build it is in.
 */
object Fetcher {
    /** Whether this build can do it at all. */
    const val AVAILABLE = false

    data class Fetched(val file: File, val title: String, val videoKey: String? = null)

    fun isAddress(text: String): Boolean = false
    fun addressIn(text: String): String? = null

    fun fetch(
        context: Context, url: String, directory: File, processId: String,
        onProgress: (Int) -> Unit, cancelled: () -> Boolean, onUpdating: () -> Unit = {},
    ): Fetched? = null

    fun cancel(processId: String) = Unit
    fun update(context: Context): String = ""
    fun version(context: Context): String = ""
}
