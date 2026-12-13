package com.freedomfighter.readersvideoeditor.ui

import android.content.Context
import com.freedomfighter.readersvideoeditor.R

/** The words for an error code kept with a project (see WorkService.describe), in today's language. */
fun errorText(ctx: Context, code: String): String {
    val (kind, detail) = code.substringBefore(':') to code.substringAfter(':', "")
    return when (kind) {
        "NO_MODEL" -> ctx.getString(R.string.error_no_model)
        "NO_NETWORK" -> ctx.getString(R.string.error_no_network)
        "NO_MEMORY" -> ctx.getString(R.string.error_memory)
        "NO_SPACE" -> ctx.getString(R.string.error_no_space, sizeText(ctx, detail.toLongOrNull() ?: 0))
        "SOURCE_GONE" -> ctx.getString(R.string.error_source)
        "NO_SPEECH" -> ctx.getString(R.string.error_no_speech)
        "EMPTY_SRT" -> ctx.getString(R.string.error_empty_srt)
        "SYSTEM_STOPPED" -> ctx.getString(R.string.error_system_stopped)
        "EXPORT" -> ctx.getString(R.string.error_export, detail)
        "FAILED" -> ctx.getString(R.string.error_failed, detail)
        else -> code    // written by an earlier copy of the app, already in words
    }
}

/** Errors that trying again would only repeat: no « try again » for them. */
fun isFinal(code: String): Boolean = code.startsWith("NO_SPEECH")
