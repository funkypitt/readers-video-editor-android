package com.freedomfighter.readersvideoeditor.ui

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.freedomfighter.readersvideoeditor.R

/** The screens, one at a time; back goes down the stack. */
sealed interface Screen {
    data object Home : Screen
    data class Project(val id: String) : Screen
    data object Settings : Screen
}

class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    fun go(s: Screen) { if (current != s) stack += s }
    /** Back one screen; false on the first one (the system then leaves the app). */
    fun back(): Boolean { if (stack.size <= 1) return false; stack.removeAt(stack.size - 1); return true }
    fun home() { while (stack.size > 1) stack.removeAt(stack.size - 1) }

    fun toStrings(): ArrayList<String> = ArrayList(stack.map { s ->
        when (s) {
            is Screen.Home -> "home"
            is Screen.Settings -> "settings"
            is Screen.Project -> "project:${s.id}"
        }
    })

    fun restore(items: List<String>?) {
        if (items.isNullOrEmpty()) return
        val parsed = items.mapNotNull { raw ->
            when {
                raw == "home" -> Screen.Home
                raw == "settings" -> Screen.Settings
                raw.startsWith("project:") -> Screen.Project(raw.removePrefix("project:"))
                else -> null
            }
        }
        if (parsed.isNotEmpty()) {
            stack.clear()
            if (parsed.first() != Screen.Home) stack += Screen.Home
            for (s in parsed) if (stack.lastOrNull() != s) stack += s
        }
    }
}

/** Something long the screen waits for (a copy), with its share done and a way to stop it. */
class Busy(val label: String, val onStop: (() -> Unit)?) {
    var percent by mutableStateOf(-1)
}

/** A length as one reads it on a clock: 0:42, 12:05, 1:02:09. */
fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** A size in the reader's units: 190 MB, 1.2 GB (Mo, Go in French). */
fun sizeText(ctx: Context, bytes: Long): String =
    if (bytes >= 1_000_000_000) ctx.getString(R.string.size_gb, bytes / 1e9)
    else ctx.getString(R.string.size_mb, (bytes / 1_000_000).toInt())
