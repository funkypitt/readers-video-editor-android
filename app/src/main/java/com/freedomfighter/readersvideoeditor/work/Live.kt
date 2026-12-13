package com.freedomfighter.readersvideoeditor.work

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot

/**
 * What the screens and the notification show of the work in hand. Lives with the process: after
 * the process is gone, where a project stands is read again from its files (see [Prepare.progress]).
 */
object Live {
    const val MODEL = "model"
    const val FETCH = "fetch"
    const val UPDATE = "update"
    const val EXTRACT = "extract"
    const val LANGUAGE = "language"
    const val TRANSCRIBE = "transcribe"
    const val LAYOUT = "layout"
    const val EXPORT = "export"

    var projectId by mutableStateOf("")
    /** model | fetch | extract | transcribe | layout | export; "" while nothing runs. */
    var phase by mutableStateOf("")
    var percent by mutableIntStateOf(0)
    var error by mutableStateOf("")
    var errorProjectId by mutableStateOf("")
    /** Projects waiting their turn. */
    val waiting = mutableStateListOf<String>()
    /** A video just fetched from an address: its project, for the screen to open. */
    var fetched by mutableStateOf("")
    /** Why the last fetch failed, shown on the home screen; "" when it did not. */
    var fetchError by mutableStateOf("")
    /** The edit just produced, shown on its project until the person closes it. */
    var exported by mutableStateOf<Pair<String, com.freedomfighter.readersvideoeditor.export.Exported>?>(null)

    fun running(id: String) = id == projectId && phase.isNotEmpty()
    fun busy(id: String) = running(id) || id in waiting

    /** Updates [phase] and [percent] together so observers never see a new phase paired with the old phase's 99 %. */
    fun progress(newPhase: String, newPercent: Int) {
        Snapshot.withMutableSnapshot {
            phase = newPhase
            percent = newPercent
        }
    }

    fun clearActive(clearWaiting: Boolean = false) {
        Snapshot.withMutableSnapshot {
            projectId = ""
            phase = ""
            percent = 0
            if (clearWaiting) waiting.clear()
        }
        timed = ""
        timedProject = ""
        since = 0L
        sincePercent = 0
    }

    // Plain fields, not Compose state: read while composing, state written there would start a
    // recomposition chasing its own tail.
    private var timed = ""
    private var timedProject = ""
    private var since = 0L
    private var sincePercent = 0

    /**
     * What is left to wait at the pace held since this phase began, in milliseconds, or −1 while
     * that cannot honestly be said (too early, or too little done). A bare percentage says nothing
     * about whether to put the telephone down; this does.
     */
    fun remaining(phase: String, percent: Int): Long {
        if (phase != timed || projectId != timedProject) {
            timed = phase; timedProject = projectId; since = SystemClock.elapsedRealtime(); sincePercent = percent
        }
        val done = percent - sincePercent
        if (since == 0L || done < 3 || percent >= 100) return -1
        val gone = SystemClock.elapsedRealtime() - since
        return if (gone < 20_000) -1 else gone * (100 - percent) / done
    }
}
