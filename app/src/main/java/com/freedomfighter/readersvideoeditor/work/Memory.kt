package com.freedomfighter.readersvideoeditor.work

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs

/**
 * The checks made before a long piece of work starts, so that it is refused with a clear reason
 * rather than killed halfway: room on the disk for the sound, room in memory for whisper.
 */
object Memory {
    /** Free memory whisper needs beside itself, by model (measured on the desktop twin, with a margin). */
    fun neededMb(model: String): Long = if (model == "high") 1_400 else 600

    fun availableMb(ctx: Context): Long {
        val info = ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return info.availMem / 1_000_000
    }

    fun freeBytes(ctx: Context): Long = StatFs(ctx.filesDir.path).availableBytes

    /** What the 16 kHz sound of [durationMs] takes on disk, and 200 MB to breathe. */
    fun soundBytes(durationMs: Long): Long = durationMs / 1000 * 32_000 + 200_000_000
}
