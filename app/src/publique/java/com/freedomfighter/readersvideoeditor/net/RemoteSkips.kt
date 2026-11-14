package com.freedomfighter.readersvideoeditor.net

import android.content.Context
import java.io.File

/** Nothing to ask: this build fetches nothing from an address. Same shape as the private build's. */
object RemoteSkips {
    fun remember(dir: File, videoId: String?) = Unit
    fun lookup(context: Context, dir: File): Boolean = false
}
