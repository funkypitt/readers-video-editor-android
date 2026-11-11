package com.freedomfighter.readersvideoeditor

import android.app.Application
import com.freedomfighter.readersvideoeditor.data.Exports
import com.freedomfighter.readersvideoeditor.data.Prefs
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.data.Projects
import com.freedomfighter.readersvideoeditor.data.Stage
import com.freedomfighter.readersvideoeditor.ui.ProjectState

class App : Application() {
    // lazy: the service can run before Application.onCreate is done
    val prefs: Prefs by lazy { Prefs(this) }
    val projects: Projects by lazy { Projects(this) }

    override fun onCreate() {
        super.onCreate(); prefs; projects
        Exports.cleanUp(this)
    }

    /** Where a project stands, as its row says it. */
    fun stateOf(p: Project): ProjectState = when (p.stage) {
        Stage.READY -> ProjectState.Ready
        Stage.NEW -> ProjectState.New
        else -> ProjectState.Stopped(0)
    }
}
