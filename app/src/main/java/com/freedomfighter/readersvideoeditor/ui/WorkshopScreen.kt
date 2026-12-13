package com.freedomfighter.readersvideoeditor.ui

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.freedomfighter.readersvideoeditor.MainActivity
import com.freedomfighter.readersvideoeditor.R
import com.freedomfighter.readersvideoeditor.cut.PcmFileSound
import com.freedomfighter.readersvideoeditor.data.Project
import com.freedomfighter.readersvideoeditor.net.RemoteSkips
import com.freedomfighter.readersvideoeditor.net.RemoteUi
import com.freedomfighter.readersvideoeditor.work.Live
import com.freedomfighter.readersvideoeditor.work.Prepare
import com.freedomfighter.readersvideoeditor.work.WorkService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The workshop: the page of a transcribed project, the highlighter (and the strike-out pen inside
 * what is kept), word search, and what the edit comes to.
 */
@Composable
fun WorkshopScreen(activity: MainActivity, p: Project) {
    val importing = Live.running(p.id) && Live.phase != Live.EXPORT
    val ws by produceState<Workshop?>(null, p.id, importing) {
        if (importing) { value = null; return@produceState }
        value = withContext(Dispatchers.IO) {
            val pcm = activity.app.projects.file(p.id, Prepare.SOUND)
            Workshop.open(
                activity.app.projects.file(p.id, Prepare.TOKENS),
                activity.app.projects.file(p.id, "selection.json"),
                pcm.length() / 2 / 16_000.0,
            )
        }
    }
    Page {
        val ctx = LocalContext.current
        val w = ws
        if (importing) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                ScreenTitle(p.name, onBack = { activity.nav.back() })
                T(
                    WorkService.phaseLabel(ctx, Live.phase, Live.percent),
                    Modifier.padding(horizontal = rowPadH, vertical = 16.dp),
                    align = TextAlign.Start, maxLines = 3,
                )
                TextRow(stringResource(R.string.stop), onClick = { WorkService.cancelProject(ctx, p.id) })
            }
        } else if (w == null) {
            Column(Modifier.fillMaxSize()) { ScreenTitle(p.name, onBack = { activity.nav.back() }) }
        } else {
            WorkshopBody(activity, p, w)
        }
    }
}

@Composable
private fun WorkshopBody(activity: MainActivity, p: Project, ws: Workshop) {
    val list = rememberLazyListState()
    var menu by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matchIdx by remember { mutableIntStateOf(0) }

    // The sound stays open while the page is: the edit's length is worked out on it after each change.
    val sound = remember(p.id) { runCatching { PcmFileSound(activity.app.projects.file(p.id, Prepare.SOUND)) }.getOrNull() }
    DisposableEffect(sound) { onDispose { sound?.close() } }
    LaunchedEffect(ws.version, ws.mode, ws.betweenFade) {
        ws.cuts = null
        delay(120)
        ws.cuts = withContext(Dispatchers.Default) { ws.computeCuts(sound) }
    }
    // Written a moment after the last change, and always flushed on stop, dispose, or export.
    LaunchedEffect(ws.version, ws.mode, ws.betweenFade, ws.square) {
        delay(250)
        withContext(Dispatchers.IO) { runCatching { ws.save() } }
    }
    DisposableEffect(ws) {
        onDispose { kotlin.concurrent.thread(name = "ws-save", isDaemon = true) { runCatching { ws.save() } } }
    }

    val twoTouches = activity.app.prefs.settings.collectAsState().value.twoTouches
    LaunchedEffect(twoTouches) { ws.sel = null; ws.anchor = null }
    BackHandler(enabled = ws.sel != null || ws.anchor != null || searching) {
        when {
            ws.sel != null || ws.anchor != null -> { ws.sel = null; ws.anchor = null }
            searching -> { searching = false; query = "" }
        }
    }

    // The source, played under the page; paused and saved when the app goes to the background.
    val ctx = LocalContext.current
    val playback = remember(p.sourceUri) { Playback(ctx, Uri.parse(p.sourceUri)) }
    DisposableEffect(playback) { onDispose { playback.release() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, playback, ws) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                playback.stopEdit()
                playback.exo.pause()
                kotlin.concurrent.thread(name = "ws-stop-save", isDaemon = true) { runCatching { ws.save() } }
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // Poll at 40 ms only while started and actively playing/buffering/previewing an edit.
    LaunchedEffect(lifecycle, playback, playback.playing, playback.waiting, playback.edit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            playback.tick()
            while (playback.playing || playback.waiting || playback.edit != null) {
                playback.tick()
                delay(40)
            }
        }
    }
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

    // Search matches & navigation
    val matches = remember(ws, query) { if (searching && query.isNotBlank()) ws.findMatches(query) else emptyList() }
    LaunchedEffect(matches) { matchIdx = 0 }
    val activeMatch = if (matches.isNotEmpty()) matches[matchIdx.coerceIn(0, matches.size - 1)] else -1
    val scope = rememberCoroutineScope()
    LaunchedEffect(activeMatch) {
        if (activeMatch >= 0) {
            val para = ws.paragraphs.indexOfLast { it <= activeMatch }.coerceAtLeast(0)
            runCatching { list.animateScrollToItem(para) }
        }
    }
    val jumpNextMarked: () -> Unit = {
        val starts = (ws.ranges.map { it.first } + ws.struck.map { it.first }).distinct().sorted()
        if (starts.isNotEmpty()) {
            val top = list.firstVisibleItemIndex
            val paras = starts.map { tok -> ws.paragraphs.indexOfLast { it <= tok }.coerceAtLeast(0) }.distinct().sorted()
            val target = paras.firstOrNull { it > top } ?: paras.first()
            scope.launch { runCatching { list.animateScrollToItem(target) } }
        }
    }

    // Passages that look like advertisements.
    LaunchedEffect(p.id) {
        val got = withContext(Dispatchers.IO) { runCatching { RemoteSkips.lookup(ctx, activity.app.projects.dir(p.id)) }.getOrDefault(false) }
        if (got) ws.loadSuggestions()
    }
    val pending = remember(ws.version, ws.mode, ws.refusals) { ws.pending() }
    val paragraphOf: (Suggestion) -> Int = { s -> ws.paragraphs.indexOfLast { it <= s.range.first }.coerceAtLeast(0) }
    val review: () -> Unit = {
        val top = list.firstVisibleItemIndex
        val next = pending.map(paragraphOf).firstOrNull { it > top } ?: pending.firstOrNull()?.let(paragraphOf)
        if (next != null) scope.launch { runCatching { list.animateScrollToItem(next) } }
    }
    val label: @Composable (Suggestion) -> String = { s -> if (s.remote) RemoteUi.skipLabel(s.category) else stringResource(R.string.ad_looks) }
    val page: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            if (searching) {
                SearchBar(
                    query = query,
                    onQuery = { query = it },
                    matchIndex = if (matches.isEmpty()) -1 else matchIdx,
                    matchCount = matches.size,
                    onPrev = { if (matches.isNotEmpty()) matchIdx = (matchIdx - 1 + matches.size) % matches.size },
                    onNext = { if (matches.isNotEmpty()) matchIdx = (matchIdx + 1) % matches.size },
                    onClose = { searching = false; query = "" },
                )
            }
            if (pending.isNotEmpty()) AdsBar(pending.size, onCutAll = { ws.accept(pending) }, onReview = review, onDismiss = { ws.refuse(pending) })
            PageView(
                ws, list, playing = heard, handles = !twoTouches, modifier = Modifier.weight(1f).fillMaxWidth(),
                pending = pending, labelOf = label, onAccept = { ws.accept(listOf(it)) }, onRefuse = { ws.refuse(listOf(it)) },
                searchMatch = activeMatch, onWord = onWord, onTime = onTime,
            )
        }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
        ScreenTitle(p.name, onBack = { activity.nav.back() }, trailing = "⋯", onTrailing = { menu = "more" })
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth > maxHeight
            val side = maxWidth * 0.43f
            val tall = maxHeight
            if (wide) {
                // Landscape: keep the picture pinned on the left so scrolling controls never hides the video.
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(side).fillMaxHeight()) {
                        if (p.hasVideo) Picture(playback, p.width, p.height, maxHeight = tall * 0.44f)
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                            PlayerControls(playback, !ws.cuts.isNullOrEmpty(), playEdit, p.durationMs)
                            if (!ExportPanel(p)) Toolbar(ws, twoTouches, onListen = listen, onProduce = { sheet = true })
                        }
                    }
                    page(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (p.hasVideo) Picture(playback, p.width, p.height, maxHeight = tall * 0.25f)
                    PlayerControls(playback, !ws.cuts.isNullOrEmpty(), playEdit, p.durationMs)
                    Rule()
                    page(Modifier.weight(1f))
                    if (!ExportPanel(p)) Toolbar(ws, twoTouches, onListen = listen, onProduce = { sheet = true })
                }
            }
        }
    }
    if (sheet) ProduceSheet(p, ws, onDismiss = { sheet = false }, onProduce = { opts ->
        playback.stopEdit(); playback.exo.pause()
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { ws.save() } }
            activity.startExport(p.id, opts)
        }
    })
    val hasMarks = ws.ranges.isNotEmpty() || ws.struck.isNotEmpty()
    when (menu) {
        "more" -> TextMenu(
            p.name,
            buildList {
                add(MenuItem(stringResource(R.string.find_in_text)) { searching = true })
                if (hasMarks) {
                    add(MenuItem(stringResource(R.string.next_marked)) { jumpNextMarked() })
                    add(MenuItem(stringResource(R.string.clear_marks)) { ws.clearAll() })
                }
                add(MenuItem(stringResource(R.string.save_transcript)) {
                    activity.saveTranscript(p.name, ws.plainTranscript())
                })
                add(MenuItem(stringResource(R.string.open_subtitles), stringResource(R.string.open_subtitles_hint)) {
                    activity.pickSubtitles(p.id)
                })
                add(MenuItem(stringResource(R.string.delete_project)) { menu = "delete" })
            },
            onDismiss = { menu = "" },
        )
        "delete" -> TextMenu(stringResource(R.string.delete_project_title), listOf(
            MenuItem(stringResource(R.string.delete), stringResource(if (p.sourceCopied) R.string.delete_project_copied else R.string.delete_keeps_original)) {
                activity.deleteProject(p.id)
            }), onDismiss = { menu = "" })
    }
}

@Composable
private fun SearchBar(
    query: String,
    onQuery: (String) -> Unit,
    matchIndex: Int,
    matchCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxWidth().background(LocalColors.current.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = rowPadH, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReaderTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.weight(1f).focusRequester(focus),
                placeholder = stringResource(R.string.find_placeholder),
                imeAction = ImeAction.Search,
                onImeAction = onNext,
            )
            if (query.isNotBlank()) {
                Small(
                    if (matchCount > 0) "${matchIndex + 1}/$matchCount" else stringResource(R.string.find_none),
                    Modifier.padding(horizontal = 6.dp),
                    maxLines = 1,
                )
            }
            Seg("↑", false, Modifier.width(44.dp), enabled = matchCount > 1, onClick = onPrev)
            Seg("↓", false, Modifier.width(44.dp), enabled = matchCount > 1, onClick = onNext)
            Seg("✕", false, Modifier.width(44.dp), spoken = stringResource(R.string.close), onClick = onClose)
        }
        Rule()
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
 * what to do with it — including striking out inside what is kept), undo and redo, and the button
 * that produces the edit, with its length.
 */
@Composable
private fun Toolbar(ws: Workshop, twoTouches: Boolean, onListen: (Int) -> Unit, onProduce: () -> Unit) {
    val colors = LocalColors.current
    Column(Modifier.fillMaxWidth().background(colors.bg).padding(horizontal = if (colors.tiles) 6.dp else 0.dp, vertical = 2.dp)) {
        Rule()
        val sel = ws.sel
        if (twoTouches) {
            if (ws.anchor != null) {
                val promptId = when (ws.tool) {
                    Tool.ERASE -> R.string.pick_last_erase
                    Tool.STRIKE -> R.string.pick_last_strike
                    else -> R.string.pick_last
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Small(stringResource(promptId),
                        Modifier.weight(1f).padding(horizontal = rowPadH, vertical = 10.dp), color = colors.fg, maxLines = 2)
                    Seg(stringResource(R.string.action_cancel), active = false, modifier = Modifier.weight(0.4f)) { ws.anchor = null }
                }
            } else {
                Row(Modifier.fillMaxWidth()) {
                    Seg(stringResource(R.string.mode_keep), ws.mode == Mode.KEEP, Modifier.weight(1f)) { ws.changeMode(Mode.KEEP) }
                    Seg(stringResource(R.string.mode_cut), ws.mode == Mode.CUT, Modifier.weight(1f)) { ws.changeMode(Mode.CUT) }
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Seg(stringResource(R.string.tool_listen), ws.tool == Tool.LISTEN, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.LISTEN }
                Seg(stringResource(R.string.tool_highlight), ws.tool == Tool.HIGHLIGHT, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.HIGHLIGHT }
                if (ws.mode == Mode.KEEP) {
                    Seg(stringResource(R.string.tool_strike), ws.tool == Tool.STRIKE, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.STRIKE }
                }
                Seg(stringResource(R.string.tool_erase), ws.tool == Tool.ERASE, Modifier.weight(1f)) { ws.anchor = null; ws.tool = Tool.ERASE }
            }
        } else if (sel != null) {
            Row(Modifier.fillMaxWidth()) {
                Seg(stringResource(R.string.tool_highlight), active = !ws.allMarked(sel), modifier = Modifier.weight(1f), enabled = !ws.allMarked(sel)) {
                    ws.markSelected()
                }
                if (ws.mode == Mode.KEEP) {
                    Seg(stringResource(R.string.tool_strike), active = false, modifier = Modifier.weight(1f), enabled = !ws.allStruck(sel)) {
                        ws.strikeSelected()
                    }
                }
                Seg(stringResource(R.string.tool_erase), active = false, modifier = Modifier.weight(0.9f), enabled = ws.anyTouched(sel)) {
                    ws.eraseSelected()
                }
                Seg(stringResource(R.string.tool_listen), active = false, modifier = Modifier.weight(0.9f)) { onListen(sel.first) }
                Seg("✕", active = false, modifier = Modifier.weight(0.45f), spoken = stringResource(R.string.action_cancel)) { ws.sel = null }
            }
        } else {
            if (ws.ranges.isEmpty() && ws.struck.isEmpty()) Small(stringResource(R.string.select_hint),
                Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 8.dp), maxLines = 4)
            Row(Modifier.fillMaxWidth()) {
                Seg(stringResource(R.string.mode_keep), ws.mode == Mode.KEEP, Modifier.weight(1f)) { ws.changeMode(Mode.KEEP) }
                Seg(stringResource(R.string.mode_cut), ws.mode == Mode.CUT, Modifier.weight(1f)) { ws.changeMode(Mode.CUT) }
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
