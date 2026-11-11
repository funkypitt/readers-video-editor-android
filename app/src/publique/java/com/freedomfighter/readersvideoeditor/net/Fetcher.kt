package com.freedomfighter.readersvideoeditor.net

import android.content.Context

/**
 * Fetching a video from an address — not in this build.
 *
 * The public app carries no part of yt-dlp: not the code, not the Python it runs on. The real
 * one lives in `src/prive`; both are the same object with the same shape, so nothing elsewhere
 * has to ask which build it is in.
 */
object Fetcher {
    /** Whether this build can do it at all. */
    const val AVAILABLE = false

    fun version(context: Context): String = ""
}
