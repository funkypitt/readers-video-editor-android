package com.freedomfighter.readersvideoeditor.ui

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.cut.PcmFileSound
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.work.Prepare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.freedomfighter.readersvideoeditor.net.RemoteSkips
import com.freedomfighter.readersvideoeditor.net.RemoteUi
import kotlinx.coroutines.withContext

/**
 * The workshop: the page of a transcribed project, the highlighter, and what the edit comes to.
 * A passage is selected as text is anywhere on the phone — hold a word, pull the two handles —
 * then marked or erased with the buttons that take the toolbar's first row meanwhile. Or, if the
 * settings say so, by two touches with a tool in hand: its first word, then its last.
 */
@Composable
fun WorkshopScreen(activity: MainActivity, p: Project) {
    val ws by produceState<Workshop?>(null, p.id) {
        value = withContext(Dispatchers.IO) {
            val pcm = activity.app.projects.file(p.id, Prepare.SOUND)
            Workshop.open(activity.app.projects.file(p.id, Prepare.TOKENS), activity.app.projects.file(p.id, "selection.json"),
                pcm.length() / 2 / 16_000.0)
        }
    }
    Page {
        val w = ws
        if (w == null) {
            Column(Modifier.fillMaxSize()) { ScreenTitle(p.name, onBack = { activity.nav.back() }) }
        } else Workshop(activity, p, w)
    }
}

@Composable
private fun Workshop(activity: MainActivity, p: Project, ws: Workshop) {
    val list = rememberLazyListState()
    var menu by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf(false) }

    // The sound stays open while the page is: the edit's length is worked out on it after each change.
    val sound = remember(p.id) { runCatching { PcmFileSound(activity.app.projects.file(p.id, Prepare.SOUND)) }.getOrNull() }
    DisposableEffect(sound) { onDispose { sound?.close() } }
    LaunchedEffect(ws.version, ws.mode, ws.fade) {
        ws.cuts = null
        delay(150)
        ws.cuts = withContext(Dispatchers.Default) { ws.computeCuts(sound) }
    }
    // Written a moment after the last change, not at every touch.
    LaunchedEffect(ws.version, ws.mode, ws.fade, ws.imageFade, ws.square) {
        delay(300)
        withContext(Dispatchers.IO) { runCatching { ws.save() } }
    }
    val twoTouches = activity.app.prefs.settings.collectAsState().value.twoTouches
    LaunchedEffect(twoTouches) { ws.sel = null; ws.anchor = null }
    BackHandler(enabled = ws.sel != null || ws.anchor != null) { ws.sel = null; ws.anchor = null }

    // The source, played under the page; paused when the app goes to the background.
    val ctx = LocalContext.current
    val playback = remember(p.sourceUri) { Playback(ctx, Uri.parse(p.sourceUri)) }
    DisposableEffect(playback) { onDispose { playback.release() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, playback) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { playback.stopEdit(); playback.exo.pause() } }
        lifecycle.addObserver(obs); onDispose { lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(playback) { while (true) { playback.tick(); delay(40) } }
    val heard = if (playback.playing || playback.positionMs > 0) Playback.tokenAt(ws.tokens, playback.positionMs) else -1

    // The page follows the word being heard, unless the person scrolled it in the last three seconds.
    var lastTouch by remember { mutableLongStateOf(0L) }
    var following by remember { mutableStateOf(false) }
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress && !following) lastTouch = SystemClock.uptimeMillis() }
    val heardParagraph = if (heard >= 0) ws.paragraphs.indexOfLast { it <= heard } else -1
    LaunchedEffect(heardParagraph, playback.playing) {
        if (heardParagraph < 0 || !playback.playing || SystemClock.uptimeMillis() - lastTouch < 3_000) return@LaunchedEffect
        val visible = list.layoutInfo.visibleItemsInfo
        val shown = visible.any { it.index == heardParagraph } && visible.lastOrNull()?.index != heardParagraph
        if (!shown) { following = true; runCatching { list.animateScrollToItem(heardParagraph) }; following = false }
    }
    val listen: (Int) -> Unit = { i -> playback.playFrom(ws.tokens[i].start) }
    val onWord: (Int) -> Unit = { i -> if (twoTouches && ws.tool != Tool.LISTEN) ws.touch(i) else listen(i) }
    val onTime: (Int) -> Unit = { i -> playback.playFrom(ws.tokens[i].start) }
    val playEdit: () -> Unit = { ws.cuts?.takeIf { it.isNotEmpty() }?.let { playback.playEdit(it) } }

    // Passages that look like advertisements. For a fetched video, its viewers' marks are asked
    // for here too when they could not be had right after the fetch.
    LaunchedEffect(p.id) {
        val got = withContext(Dispatchers.IO) { runCatching { RemoteSkips.lookup(ctx, activity.app.projects.dir(p.id)) }.getOrDefault(false) }
        if (got) ws.loadSuggestions()
    }
    val pending = remember(ws.version, ws.mode, ws.refusals) { ws.pending() }
    val scope = rememberCoroutineScope()
    val paragraphOf: (Suggestion) -> Int = { s -> ws.paragraphs.indexOfLast { it <= s.range.first }.coerceAtLeast(0) }
    val review: () -> Unit = {
        // To the next proposal below the top of the page, round to the first.
        val top = list.firstVisibleItemIndex
        val next = pending.map(paragraphOf).firstOrNull { it > top } ?: pending.firstOrNull()?.let(paragraphOf)
        if (next != null) scope.launch { runCatching { list.animateScrollToItem(next) } }
    }
    val label: @Composable (Suggestion) -> String = { s -> if (s.remote) RemoteUi.skipLabel(s.category) else stringResource(R.string.ad_looks) }
    val page: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            if (pending.isNotEmpty()) AdsBar(pending.size, onCutAll = { ws.accept(pending) }, onReview = review, onDismiss = { ws.refuse(pending) })
            PageView(ws, list, playing = heard, handles = !twoTouches, modifier = Modifier.weight(1f).fillMaxWidth(),
                pending = pending, labelOf = label, onAccept = { ws.accept(listOf(it)) }, onRefuse = { ws.refuse(listOf(it)) },
                onWord = onWord, onTime = onTime)
        }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
        ScreenTitle(p.name, onBack = { activity.nav.back() }, trailing = "⋯", onTrailing = { menu = "more" })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth > maxHeight
            val side = maxWidth * 0.42f
            val tall = maxHeight
            if (wide) {
                // Landscape: the picture and the controls in a column on the left, the page on the right.
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(side).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        if (p.hasVideo) Picture(playback, p.width, p.height, maxHeight = tall * 0.45f)
                        PlayerControls(playback, !ws.cuts.isNullOrEmpty(), playEdit)
                        if (!ExportPanel(p)) Toolbar(ws, twoTouches, onListen = listen, onProduce = { sheet = true })
                    }
                    page(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (p.hasVideo) Picture(playback, p.width, p.height, maxHeight = tall * 0.26f)
                    PlayerControls(playback, !ws.cuts.isNullOrEmpty(), playEdit)
                    Rule()
                    page(Modifier.weight(1f))
                    if (!ExportPanel(p)) Toolbar(ws, twoTouches, onListen = listen, onProduce = { sheet = true })
                }
            }
        }
    }
    if (sheet) ProduceSheet(p, ws, onDismiss = { sheet = false }, onProduce = { opts ->
        playback.stopEdit(); playback.exo.pause()
        activity.startExport(p.id, opts)
    })
    when (menu) {
        "more" -> TextMenu(p.name, listOf(
            MenuItem(stringResource(R.string.delete_project)) { menu = "delete" },
        ), onDismiss = { menu = "" })
        "delete" -> TextMenu(stringResource(R.string.delete_project_title), listOf(
            MenuItem(stringResource(R.string.delete), stringResource(if (p.sourceCopied) R.string.delete_project_copied else R.string.delete_keeps_original)) {
                activity.deleteProject(p.id)
            }), onDismiss = { menu = "" })
    }
}

/**
 * Over the page while passages look like advertisements: how many, that nothing is cut until
 * the person says so, and the three answers for all of them at once.
 */
@Composable
private fun AdsBar(count: Int, onCutAll: () -> Unit, onReview: () -> Unit, onDismiss: () -> Unit) {
    val colors = LocalColors.current
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().background(colors.bg).padding(horizontal = if (colors.tiles) 6.dp else 0.dp, vertical = 2.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 6.dp)) {
            T(ctx.resources.getQuantityString(R.plurals.ads_found, count, count), size = LocalTypo.current.small * 1.2f, maxLines = 2)
            Small(stringResource(R.string.ads_bar_hint), maxLines = 2)
        }
        Row(Modifier.fillMaxWidth()) {
            Seg(stringResource(R.string.ads_cut_all), active = true, modifier = Modifier.weight(1.2f), onClick = onCutAll)
            Seg(stringResource(R.string.ads_review), active = false, modifier = Modifier.weight(1f), onClick = onReview)
            Seg(stringResource(R.string.ads_dismiss), active = false, modifier = Modifier.weight(1f), onClick = onDismiss)
        }
        Rule()
    }
}

/**
 * Always at the foot of the page: what the highlighter marks (or, while a passage is selected,
 * what to do with it), undo and redo, and the button that produces the edit, with its length.
 */
@Composable
private fun Toolbar(ws: Workshop, twoTouches: Boolean, onListen: (Int) -> Unit, onProduce: () -> Unit) {
    val colors = LocalColors.current
    Column(Modifier.fillMaxWidth().background(colors.bg).padding(horizontal = if (colors.tiles) 6.dp else 0.dp, vertical = 2.dp)) {
        Rule()
        val sel = ws.sel
        if (twoTouches) {
            if (ws.anchor != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Small(stringResource(if (ws.tool == Tool.ERASE) R.string.pick_last_erase else R.string.pick_last),
                        Modifier.weight(1f).padding(horizontal = rowPadH, vertical = 10.dp), color = colors.fg, maxLines = 2)
                    Seg(stringResource(R.string.action_cancel), active = false, modifier = Modifier.weight(0.4f)) { ws.anchor = null }
                }
            } else {
                Row(Modifier.fillMaxWidth()) {
                    Seg(stringResource(R.string.mode_keep), ws.mode == Mode.KEEP, Modifier.weight(1f)) { ws.mode = Mode.KEEP }
                    Seg(stringResource(R.string.mode_cut), ws.mode == Mode.CUT, Modifier.weight(1f)) { ws.mode = Mode.CUT }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Seg(stringResource(R.string.tool_listen), ws.tool == Tool.LISTEN, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.LISTEN }
                Seg(stringResource(R.string.tool_highlight), ws.tool == Tool.HIGHLIGHT, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.HIGHLIGHT }
                Seg(stringResource(R.string.tool_erase), ws.tool == Tool.ERASE, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.ERASE }
            }
        } else if (sel != null) {
            Row(Modifier.fillMaxWidth()) {
                Seg(stringResource(R.string.tool_highlight), active = !ws.allMarked(sel), modifier = Modifier.weight(1f), enabled = !ws.allMarked(sel)) { ws.markSelected() }
                Seg(stringResource(R.string.tool_erase), active = false, modifier = Modifier.weight(1f), enabled = ws.anyMarked(sel)) { ws.eraseSelected() }
                Seg(stringResource(R.string.tool_listen), active = false, modifier = Modifier.weight(1f)) { onListen(sel.first) }
                Seg("✕", active = false, modifier = Modifier.weight(0.5f), spoken = stringResource(R.string.action_cancel)) { ws.sel = null }
            }
        } else {
            if (ws.ranges.isEmpty()) Small(stringResource(R.string.select_hint),
                Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 8.dp), maxLines = 4)
            Row(Modifier.fillMaxWidth()) {
                Seg(stringResource(R.string.mode_keep), ws.mode == Mode.KEEP, Modifier.weight(1f)) { ws.mode = Mode.KEEP }
                Seg(stringResource(R.string.mode_cut), ws.mode == Mode.CUT, Modifier.weight(1f)) { ws.mode = Mode.CUT }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Seg(stringResource(R.string.undo), false, Modifier.weight(1f), enabled = ws.canUndo) { ws.undo() }
            Seg(stringResource(R.string.redo), false, Modifier.weight(1f), enabled = ws.canRedo) { ws.redo() }
            val cuts = ws.cuts
            val length = cuts?.sumOf { it.f - it.d } ?: -1.0
            Seg(
                stringResource(R.string.produce), active = !cuts.isNullOrEmpty(), modifier = Modifier.weight(1.6f),
                enabled = !cuts.isNullOrEmpty(),
                secondary = when {
                    cuts == null -> "…"
                    cuts.isEmpty() -> stringResource(R.string.edit_empty)
                    else -> stringResource(R.string.edit_length, clock((length * 1000).toLong()))
                },
                onClick = onProduce,
            )
        }
    }
}

/**
 * A button of the toolbar: a word, centred, filled when it is the one in use. Dimmed when it can
 * do nothing (undo with nothing to undo): a button that does nothing says so.
 */
@Composable
fun Seg(
    label: String, active: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true,
    secondary: String? = null,
    /** What a screen reader says, when the label is a sign (▶, ❚❚) rather than a word. */
    spoken: String? = null,
    onClick: () -> Unit,
) {
    val colors = LocalColors.current
    val typo = LocalTypo.current
    val bg = when { active -> colors.accent; colors.tiles -> colors.tile; else -> colors.bg }
    val fg = if (active) colors.onAccent else colors.fg
    Box(
        modifier
            .padding(if (colors.tiles) 3.dp else 0.dp)
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(if (colors.tiles) 14.dp else 0.dp))
            .background(bg)
            .alpha(if (enabled) 1f else 0.35f)
            .noRippleClickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (spoken != null) contentDescription = spoken
                if (active) selected = true
            }
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(label, size = typo.small * 1.2f, color = fg, align = TextAlign.Center, maxLines = 1)
            if (secondary != null) T(secondary, size = typo.small * 0.95f, color = fg.copy(alpha = 0.7f), align = TextAlign.Center, maxLines = 1)
        }
    }
}
