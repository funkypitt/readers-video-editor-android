package com.freedomfighter.readersvideoeditor

import android.app.Application
import com.freedomfighter.readersvideoeditor.data.Exports
import com.freedomfighter.readersvideoeditor.data.Prefs
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.data.Projects
import com.freedomfighter.readersvideoeditor.data.Stage
import com.freedomfighter.readersvideoeditor.ui.ProjectState
import com.freedomfighter.readersvideoeditor.work.Live
import com.freedomfighter.readersvideoeditor.work.Prepare

class App : Application() {
    // lazy: the service can run before Application.onCreate is done
    val prefs: Prefs by lazy { Prefs(this) }
    val projects: Projects by lazy { Projects(this, prefs) }

    override fun onCreate() {
        super.onCreate(); prefs; projects
        Exports.cleanUp(this)
    }

    /** Where a project stands, as its row says it: from the work in hand, else from [savedProgress]. */
    fun stateOf(p: Project, savedProgress: Int? = null): ProjectState = when {
        Live.running(p.id) -> ProjectState.Working(Live.percent)
        p.id in Live.waiting -> ProjectState.Waiting
        p.stage == Stage.READY -> ProjectState.Ready
        p.stage == Stage.NEW -> ProjectState.New
        com.freedomfighter.readersvideoeditor.ui.isFinal(p.error) -> ProjectState.NoSpeech
        else -> ProjectState.Stopped(savedProgress ?: Prepare.progress(projects, p))
    }
}
