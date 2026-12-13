package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.data.Stage
import com.freedomfighter.readersvideoeditor.net.RemoteUi
import com.freedomfighter.readersvideoeditor.work.Live
import com.freedomfighter.readersvideoeditor.work.Prepare
import com.freedomfighter.readersvideoeditor.work.WorkService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first screen: open a file, pick up a project where it was left. */
@Composable
fun HomeScreen(activity: MainActivity) {
    val projects by activity.app.projects.all.collectAsState()
    val savedProgress by produceState<Map<String, Int>>(emptyMap(), projects, Live.projectId, Live.phase) {
        value = withContext(Dispatchers.IO) {
            projects
                .filter { it.stage != Stage.READY && it.stage != Stage.NEW }
                .associate { it.id to Prepare.progress(activity.app.projects, it) }
        }
    }
    Page {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            ScreenTitle(stringResource(R.string.app_name), onBack = null)
            LazyColumn(Modifier.weight(1f).padding(vertical = 4.dp)) {
                // Work the system or the person stopped: picked up from here, in one tap.
                projects.firstOrNull { activity.app.stateOf(it, savedProgress[it.id] ?: 0) is ProjectState.Stopped }?.let { p ->
                    val state = activity.app.stateOf(p, savedProgress[p.id] ?: 0) as ProjectState.Stopped
                    item(key = "interrupted") {
                        TextRow(
                            stringResource(R.string.interrupted),
                            secondary = stringResource(R.string.interrupted_hint, p.name, state.percent),
                            inverted = true,
                            onClick = {
                                activity.openProject(p.id)
                                val needsChoice = p.error.startsWith("NO_MODEL") || p.error.startsWith("LANGUAGE:")
                                if (!needsChoice) activity.startPrepare(p.id, false)
                            },
                        )
                        VSpace(8.dp)
                    }
                }
                item {
                    TextRow(
                        stringResource(R.string.open_file), secondary = stringResource(R.string.open_file_hint),
                        onClick = { activity.pickFile() },
                    )
                }
                // The private build only: a video from an address. Nothing at all in the public one.
                item(key = "address") { RemoteUi.AddressRow(onFetch = { activity.startFetch(it) }) }
                if (Live.phase == Live.FETCH || Live.phase == Live.UPDATE || (Live.waiting.isNotEmpty() && projects.none { it.id in Live.waiting })) {
                    item(key = "fetching") {
                        val ctx = LocalContext.current
                        T(WorkService.phaseLabel(ctx, Live.phase.ifEmpty { "" }, Live.percent), Modifier.padding(horizontal = rowPadH, vertical = 8.dp),
                            size = LocalTypo.current.title, align = TextAlign.Start, maxLines = 2)
                        TextRow(stringResource(R.string.stop), size = LocalTypo.current.title, onClick = { WorkService.cancel(ctx) })
                    }
                }
                if (Live.fetchError.isNotBlank()) {
                    item(key = "fetch-error") {
                        Small(Live.fetchError, Modifier.padding(horizontal = rowPadH, vertical = 8.dp).noRippleClickable { Live.fetchError = "" },
                            color = LocalColors.current.fg, maxLines = 6)
                    }
                }
                if (projects.isNotEmpty()) {
                    item { Small(stringResource(R.string.resume_header), Modifier.padding(horizontal = rowPadH).padding(top = 22.dp, bottom = 4.dp)) }
                    items(projects, key = { it.id }) { p ->
                        TextRow(p.name, secondary = projectLine(activity, p, savedProgress[p.id]), onClick = { activity.openProject(p.id) })
                    }
                }
                item { VSpace(16.dp) }
                item { TextRow(stringResource(R.string.settings), size = LocalTypo.current.title, onClick = { activity.nav.go(Screen.Settings) }) }
            }
        }
    }
}

/** Under a project's name: its length, and where its preparation stands. */
@Composable
fun projectLine(activity: MainActivity, p: Project, savedProgress: Int? = null): String {
    val ctx = LocalContext.current
    val state = activity.app.stateOf(p, savedProgress ?: 0)
    return clock(p.durationMs) + " · " + when (state) {
        is ProjectState.Ready -> ctx.getString(R.string.state_ready)
        is ProjectState.Working -> WorkService.phaseLabel(ctx, Live.phase, state.percent)
        is ProjectState.Waiting -> ctx.getString(R.string.state_waiting)
        is ProjectState.Stopped -> ctx.getString(R.string.state_stopped, state.percent)
        is ProjectState.New -> ctx.getString(R.string.state_new)
        is ProjectState.NoSpeech -> ctx.getString(R.string.state_no_speech)
    }
}

/** What a project's row says about it. */
sealed interface ProjectState {
    data object New : ProjectState
    data object Waiting : ProjectState
    data class Working(val percent: Int) : ProjectState
    data class Stopped(val percent: Int) : ProjectState
    data object Ready : ProjectState
    /** Transcribed, and nothing was said: music, silence. */
    data object NoSpeech : ProjectState
}
