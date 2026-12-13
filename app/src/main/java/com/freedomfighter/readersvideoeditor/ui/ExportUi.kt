package com.freedomfighter.readersvideoeditor.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.export.ExportOptions
import com.freedomfighter.readersvideoeditor.work.Live
import com.freedomfighter.readersvideoeditor.work.WorkService

/**
 * The sheet before producing: video or sound alone, the choice between straight cuts and a fade to
 * black between separate kept passages (removals always stay straight cuts), the square picture —
 * each row changes in place, nothing hidden — then the button.
 */
@Composable
fun ProduceSheet(p: Project, ws: Workshop, onDismiss: () -> Unit, onProduce: (ExportOptions) -> Unit) {
    val colors = LocalColors.current
    var soundOnly by remember { mutableStateOf(!p.hasVideo) }
    val showBetween = ws.mode == Mode.KEEP && ws.hasPassageJoins()
    val videoOut = p.hasVideo && !soundOnly
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(colors.bg.copy(alpha = 0.6f)).noRippleClickable(onClick = onDismiss)) {
        CompositionLocalProvider(LocalInTile provides true) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .then(if (colors.tiles) Modifier.padding(horizontal = tileGap).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) else Modifier)
                    .background(if (colors.tiles) colors.tile else colors.bg)
                    .noRippleClickable { }
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .verticalScroll(rememberScrollState())
            ) {
                if (colors.tiles) Spacer(Modifier.height(10.dp)) else Rule(color = colors.fg)
                Small(stringResource(R.string.produce_title), Modifier.padding(horizontal = rowPadH).padding(top = 14.dp, bottom = 2.dp), maxLines = 1)
                if (p.hasVideo) {
                    TextRow(stringResource(R.string.output_row, stringResource(if (soundOnly) R.string.output_sound else R.string.output_video))) {
                        soundOnly = !soundOnly
                    }
                }
                if (showBetween) {
                    val choice = when {
                        !ws.betweenFade -> stringResource(R.string.between_straight)
                        videoOut -> stringResource(R.string.between_fade)
                        else -> stringResource(R.string.between_fade_sound)
                    }
                    TextRow(
                        stringResource(R.string.between_row, choice),
                        secondary = stringResource(R.string.between_hint),
                    ) { ws.betweenFade = !ws.betweenFade }
                }
                if (videoOut) {
                    TextRow(stringResource(R.string.square_row, stringResource(if (ws.square) R.string.yes else R.string.no))) {
                        ws.square = !ws.square
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    Seg(stringResource(R.string.action_cancel), false, Modifier.weight(1f), onClick = onDismiss)
                    Seg(stringResource(R.string.produce_go), true, Modifier.weight(1.4f)) {
                        onDismiss()
                        onProduce(ExportOptions(betweenFade = showBetween && ws.betweenFade, square = ws.square, soundOnly = !videoOut))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/**
 * In place of the toolbar while the edit is being produced, and once it is: the gauge and a
 * way to stop; then where it went, and watch, log, share, close.
 */
@Composable
fun ExportPanel(p: Project): Boolean {
    val ctx = LocalContext.current
    val colors = LocalColors.current
    val done = Live.exported?.takeIf { it.first == p.id }?.second
    val working = Live.running(p.id) && Live.phase == Live.EXPORT
    val waiting = p.id in Live.waiting
    val error = if (Live.errorProjectId == p.id) Live.error else ""
    if (!working && !waiting && done == null && error.isBlank()) return false
    Column(Modifier.fillMaxWidth().background(colors.bg)) {
        Rule()
        when {
            working || waiting -> {
                T(if (waiting) stringResource(R.string.state_waiting) else WorkService.phaseLabel(ctx, Live.phase, Live.percent),
                    Modifier.padding(horizontal = rowPadH, vertical = 10.dp), size = LocalTypo.current.title, align = TextAlign.Start, maxLines = 2)
                Small(stringResource(R.string.leave_note), Modifier.padding(horizontal = rowPadH).padding(bottom = 6.dp), maxLines = 3)
                Seg(stringResource(R.string.stop), false, Modifier.fillMaxWidth()) { WorkService.cancelProject(ctx, p.id) }
            }
            done != null -> {
                T(stringResource(R.string.export_done), Modifier.padding(horizontal = rowPadH).padding(top = 10.dp), size = LocalTypo.current.title, align = TextAlign.Start)
                Small(done.name, Modifier.padding(horizontal = rowPadH).padding(bottom = 6.dp), maxLines = 2)
                Row(Modifier.fillMaxWidth()) {
                    Seg(stringResource(if (done.mime.startsWith("audio")) R.string.listen else R.string.watch), true, Modifier.weight(1f)) {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(done.uri, done.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                    }
                    Seg(stringResource(R.string.share), false, Modifier.weight(1f)) {
                        val send = Intent(Intent.ACTION_SEND).setType(done.mime).putExtra(Intent.EXTRA_STREAM, done.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        send.clipData = ClipData.newRawUri(done.name, done.uri)
                        runCatching { ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.share_title))) }
                    }
                    if (done.logUri != null) {
                        Seg(stringResource(R.string.view_log), false, Modifier.weight(0.9f)) {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW)
                                        .setDataAndType(done.logUri, "text/plain")
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                )
                            }
                        }
                    }
                    Seg(stringResource(R.string.close), false, Modifier.weight(0.9f)) { Live.exported = null }
                }
            }
            else -> {
                Small(errorText(ctx, error), Modifier.padding(horizontal = rowPadH, vertical = 10.dp), color = colors.fg, maxLines = 6)
                Seg(stringResource(R.string.close), false, Modifier.fillMaxWidth()) { Live.error = ""; Live.errorProjectId = "" }
            }
        }
    }
    return true
}
