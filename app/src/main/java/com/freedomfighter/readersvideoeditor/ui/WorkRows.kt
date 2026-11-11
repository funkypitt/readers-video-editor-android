package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.freedomfighter.readers.speech.whisper.Models
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.data.Stage
import com.freedomfighter.readersvideoeditor.work.Live
import com.freedomfighter.readersvideoeditor.work.Prepare
import com.freedomfighter.readersvideoeditor.work.WorkService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The preparation of a project, as the page shows it: the button that starts it, then what it is
 * doing and how long it still has to go, with a way to stop it; where it stopped and a way to
 * pick it up; why it failed and a way to try again.
 */
@Composable
fun WorkRows(activity: MainActivity, p: Project, readable: Boolean) {
    val ctx = LocalContext.current
    when {
        Live.running(p.id) -> {
            T(WorkService.phaseLabel(ctx, Live.phase, Live.percent), Modifier.padding(horizontal = rowPadH, vertical = 10.dp),
                align = TextAlign.Start, maxLines = 3)
            Small(stringResource(R.string.leave_note), Modifier.padding(horizontal = rowPadH).padding(bottom = 10.dp), maxLines = 4)
            TextRow(stringResource(R.string.stop), onClick = { WorkService.cancel(ctx) })
        }
        p.id in Live.waiting -> {
            T(stringResource(R.string.state_waiting), Modifier.padding(horizontal = rowPadH, vertical = 10.dp), align = TextAlign.Start)
            TextRow(stringResource(R.string.stop), onClick = { WorkService.cancel(ctx) })
        }
        p.stage == Stage.READY -> T(stringResource(R.string.state_ready), Modifier.padding(horizontal = rowPadH, vertical = 10.dp), align = TextAlign.Start)
        else -> {
            val error = if (Live.errorProjectId == p.id) Live.error else p.error
            if (error.isNotBlank()) Small(errorText(ctx, error), Modifier.padding(horizontal = rowPadH).padding(bottom = 8.dp), color = LocalColors.current.fg, maxLines = 6)
            // Nothing heard: trying again would only say it again.
            if (isFinal(error)) return
            val modelHere by produceState<Boolean?>(null, p.model, Live.phase) {
                value = withContext(Dispatchers.IO) { Models.isDownloaded(ctx, Models.byKey(p.model)) }
            }
            val started = p.stage != Stage.NEW
            val percent = if (started) Prepare.progress(activity.app.projects, p) else 0
            val fetch = modelHere == false
            val label = when {
                fetch -> R.string.transcribe_fetch
                error.isNotBlank() -> R.string.retry
                started -> R.string.resume
                else -> R.string.transcribe
            }
            val secondary = when {
                fetch -> ctx.getString(R.string.quality_download, sizeText(ctx, Models.byKey(p.model).mb * 1_000_000L))
                started -> ctx.getString(R.string.state_stopped, percent)
                else -> null
            }
            TextRow(stringResource(label), secondary = secondary, inverted = readable && modelHere != null,
                onClick = { if (readable && modelHere != null) activity.startPrepare(p.id, fetch) })
        }
    }
}
