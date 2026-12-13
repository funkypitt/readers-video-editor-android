package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.R

/** One paragraph's text, and which token each of its characters belongs to (−1: none). */
private class Laid(val first: Int, val text: String, val owner: IntArray, val spans: List<IntRange>)

/** A paragraph on screen: where it is and how its text was laid out. */
private class Shown(val laid: Laid) {
    var layout: TextLayoutResult? = null
    var coords: LayoutCoordinates? = null
}

/** An end of the selection on screen: the foot of its text line there, and that line's height. */
private class Edge(val foot: Offset, val line: Float)

/**
 * The paragraphs on screen, asked where a word is and which word is under a point. The selection
 * runs over paragraphs, so its gestures and its handles belong to the page, not to a paragraph.
 */
private class Sheet {
    val shown = HashMap<Int, Shown>()
    var root: LayoutCoordinates? = null

    /** The token at [pos] (in the page's coordinates). Not [strict]: the nearest paragraph's, when between two. */
    fun tokenAt(pos: Offset, strict: Boolean): Int {
        val r = root?.takeIf { it.isAttached } ?: return -1
        var best: Shown? = null
        var at = Offset.Zero
        var dist = Float.MAX_VALUE
        for (s in shown.values) {
            val c = s.coords?.takeIf { it.isAttached } ?: continue
            if (s.layout == null) continue
            val local = c.localPositionOf(r, pos)
            val d = when { local.y < 0 -> -local.y; local.y > c.size.height -> local.y - c.size.height; else -> 0f }
            if (strict && (d > 0f || local.x < 0 || local.x > c.size.width)) continue
            if (d < dist) { dist = d; best = s; at = Offset(local.x, local.y.coerceIn(0f, c.size.height - 1f)) }
        }
        val s = best ?: return -1
        val owner = s.laid.owner
        if (owner.isEmpty()) return -1
        val off = s.layout!!.getOffsetForPosition(at).coerceIn(0, owner.size - 1)
        return owner[off].takeIf { it >= 0 } ?: owner.getOrElse(off - 1) { -1 }
    }

    /** Where the selection's first word begins ([start]) or its last word ends, if that word is on screen. */
    fun edge(token: Int, start: Boolean): Edge? {
        val r = root?.takeIf { it.isAttached } ?: return null
        for (s in shown.values) {
            val k = token - s.laid.first
            if (k !in s.laid.spans.indices) continue
            val c = s.coords?.takeIf { it.isAttached } ?: return null
            val l = s.layout ?: return null
            val span = s.laid.spans[k]
            val box = l.getBoundingBox(if (start) span.first else span.last)
            return Edge(r.localPositionOf(c, Offset(if (start) box.left else box.right, box.bottom)), box.height)
        }
        return null
    }
}

/**
 * The page: the transcription in paragraphs, the time of each paragraph above it, what is
 * highlighted painted as with a highlighter (or struck through, when the highlighter marks what
 * is cut), the passages without words shown as words of their own, and the word being heard
 * underlined.
 *
 * A touch on a word gives its token. Holding a word selects it, as text is selected anywhere on
 * the phone: the finger can go on without lifting to take more, and the two handles under the
 * ends of the selection are pulled to move them; the page scrolls by itself when a pull reaches
 * its top or bottom edge. A touch elsewhere lets go of the selection.
 */
@Composable
fun PageView(
    ws: Workshop,
    state: LazyListState,
    playing: Int,
    /** The phone's text selection (hold, handles); false: touches only, the screen makes passages of them. */
    handles: Boolean,
    modifier: Modifier = Modifier,
    /** Passages proposed as cuts, waiting for an answer: framed on the page, with their two buttons. */
    pending: List<Suggestion> = emptyList(),
    labelOf: @Composable (Suggestion) -> String = { "" },
    onAccept: (Suggestion) -> Unit = {},
    onRefuse: (Suggestion) -> Unit = {},
    /** Current search match token index, highlighted on the page (−1 when not searching). */
    searchMatch: Int = -1,
    onWord: (Int) -> Unit,
    onTime: (Int) -> Unit,
) {
    val colors = LocalColors.current
    val tick = rememberTick()
    val sheet = remember(ws) { Sheet() }
    var laidOut by remember { mutableIntStateOf(0) }
    // A pull in progress: the point aimed at, the end of the selection that stays put.
    var pulling by remember { mutableStateOf(false) }
    val pull = remember { object { var aim = Offset.Zero; var fixed = 0 } }
    fun extend() {
        val t = sheet.tokenAt(pull.aim, strict = false)
        if (t >= 0) ws.sel = minOf(pull.fixed, t)..maxOf(pull.fixed, t)
    }
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val step = with(LocalDensity.current) { 14.dp.toPx() }
    // While a pull is near the top or the bottom of the page, the page scrolls under it.
    LaunchedEffect(pulling) {
        if (!pulling) return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val h = sheet.root?.takeIf { it.isAttached }?.size?.height ?: continue
            val y = pull.aim.y
            val depth = when { y < edge -> -(edge - y) / edge; y > h - edge -> (y - (h - edge)) / edge; else -> 0f }
            if (depth != 0f) { state.scrollBy(depth.coerceIn(-1.5f, 1.5f) * step); extend() }
        }
    }
    Box(
        modifier.clipToBounds()
            .onGloballyPositioned { sheet.root = it }
            .pointerInput(ws, handles) {
                val reach = 26.dp.toPx()
                val radius = HANDLE.toPx()
                // Which handle is under the finger: 1 the first word's, 2 the last word's, 0 none.
                fun handleAt(pos: Offset): Int {
                    val sel = ws.sel ?: return 0
                    val a = sheet.edge(sel.first, true)?.let { (pos - Offset(it.foot.x - radius, it.foot.y + radius)).getDistance() } ?: Float.MAX_VALUE
                    val b = sheet.edge(sel.last, false)?.let { (pos - Offset(it.foot.x + radius, it.foot.y + radius)).getDistance() } ?: Float.MAX_VALUE
                    return when { minOf(a, b) > reach -> 0; a <= b -> 1; else -> 2 }
                }
                suspend fun AwaitPointerEventScope.pull(id: PointerId, fixed: Int, aim: (Offset) -> Offset) {
                    pull.fixed = fixed
                    try {
                        while (true) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            pull.aim = aim(c.position)
                            pulling = true
                            extend()
                        }
                    } finally { pulling = false }
                }
                awaitEachGesture {
                    // Seen before the list sees it: a handle, or a word held, must not scroll the page.
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val handle = handleAt(down.position)
                    if (handle != 0) {
                        val sel = ws.sel ?: return@awaitEachGesture
                        down.consume()
                        // The handle hangs under the line; what is aimed at is the middle of the line above it.
                        val e = sheet.edge(if (handle == 1) sel.first else sel.last, handle == 1) ?: return@awaitEachGesture
                        val grab = down.position - Offset(e.foot.x, e.foot.y - e.line / 2)
                        pull(down.id, if (handle == 1) sel.last else sel.first) { it - grab }
                        return@awaitEachGesture
                    }
                    val wasScrolling = state.isScrollInProgress
                    var outcome = 0 // 0: held, 1: a touch, 2: moved away (the list scrolls) or given up
                    withTimeoutOrNull(if (handles) viewConfiguration.longPressTimeoutMillis else 60_000L) {
                        while (true) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                            if (c == null) { outcome = 2; break }
                            if (!c.pressed) {
                                // Observe the Final pass of this UP event so taps consumed by timestamps or ad buttons
                                // during Main never clear the selection or trigger a word click underneath.
                                val fin = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                                outcome = if (c.isConsumed || fin?.isConsumed == true) 2 else 1
                                break
                            }
                            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) { outcome = 2; break }
                        }
                    }
                    when (outcome) {
                        1 -> if (ws.sel != null) ws.sel = null
                             else if (!wasScrolling) sheet.tokenAt(down.position, strict = true).let { if (it >= 0) onWord(it) }
                        0 -> if (handles) {
                            val t = sheet.tokenAt(down.position, strict = true)
                            if (t < 0) return@awaitEachGesture
                            tick()
                            ws.sel = t..t
                            pull(down.id, t) { it }
                        }
                    }
                }
            }
            .drawWithContent {
                drawContent()
                // Read so that the handles follow the page as it scrolls and as paragraphs are laid out.
                state.firstVisibleItemIndex; state.firstVisibleItemScrollOffset; laidOut
                val sel = ws.sel ?: return@drawWithContent
                sheet.edge(sel.first, true)?.let { handle(it.foot, true, colors.accent, colors.bg) }
                sheet.edge(sel.last, false)?.let { handle(it.foot, false, colors.accent, colors.bg) }
            },
    ) {
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top = 8.dp, bottom = 52.dp)) {
            items(ws.paragraphs.size, key = { it }) { k ->
                val range = ws.paragraph(k)
                val here = pending.filter { it.range.first <= range.last && range.first <= it.range.last }
                // A proposed passage: a dashed line down its side, its name and its two buttons above it.
                val stripe = colors.fg
                Column(Modifier.fillMaxWidth()
                    .then(if (here.isEmpty()) Modifier else Modifier.drawBehind {
                        val x = (rowPadH / 2).toPx()
                        drawLine(stripe, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                    })
                    .padding(horizontal = rowPadH, vertical = 8.dp)) {
                    for (s in here) if (s.range.first in range) SuggestionHead(labelOf(s), onAccept = { onAccept(s) }, onRefuse = { onRefuse(s) })
                    Small(clock((ws.tokens[range.first].start * 1000).toLong()),
                        Modifier.padding(bottom = 2.dp).noRippleClickable { onTime(range.first) }, maxLines = 1)
                    Paragraph(ws, sheet, k, range, if (playing in range) playing else -1,
                        if (searchMatch in range) searchMatch else -1,
                        here.map { it.range }) { laidOut++ }
                }
            }
        }
    }
}

private val HANDLE = 11.dp

/** A selection handle, as the phone draws them: a drop hanging under the line, its point at [foot]. */
private fun DrawScope.handle(foot: Offset, start: Boolean, color: Color, around: Color) {
    val r = HANDLE.toPx()
    val centre = Offset(if (start) foot.x - r else foot.x + r, foot.y + r)
    val corner = Offset(if (start) foot.x - r else foot.x, foot.y)
    val rim = 1.5.dp.toPx()
    drawCircle(around, r + rim, centre)
    drawRect(around, corner - Offset(rim, rim), Size(r + 2 * rim, r + 2 * rim))
    drawCircle(color, r, centre)
    drawRect(color, corner, Size(r, r))
}

/** Above a proposed passage: what it looks like, and the buttons that cut it or leave it. */
@Composable
private fun SuggestionHead(label: String, onAccept: () -> Unit, onRefuse: () -> Unit) {
    val colors = LocalColors.current
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Small(label, Modifier.weight(1f).padding(end = 6.dp), color = colors.fg, maxLines = 2)
        Seg(stringResource(R.string.ad_cut), active = true, modifier = Modifier.widthIn(min = 84.dp), onClick = onAccept)
        Seg(stringResource(R.string.ad_keep), active = false, modifier = Modifier.widthIn(min = 84.dp), onClick = onRefuse)
    }
}

@Composable
private fun Paragraph(
    ws: Workshop, sheet: Sheet, k: Int, range: IntRange,
    playing: Int, searchMatch: Int, proposed: List<IntRange>, onLaidOut: () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = LocalColors.current
    val typo = LocalTypo.current
    val laid = remember(ws, range) {
        val sb = StringBuilder()
        val spans = ArrayList<IntRange>()
        var prevWord: String? = null
        for (i in range) {
            val t = ws.tokens[i]
            val secs = Math.round(t.end - t.start).toInt().coerceAtLeast(1)
            val word = t.text ?: if (secs >= 60) ctx.getString(R.string.no_words_clock, clock(secs * 1000L))
                                 else ctx.getString(R.string.no_words, secs)
            if (sb.isNotEmpty()) {
                val glueCjk = prevWord != null && t.text != null && prevWord.isNotEmpty() && word.isNotEmpty() &&
                    com.freedomfighter.readersvideoeditor.cut.Spread.isCjk(prevWord.last()) &&
                    com.freedomfighter.readersvideoeditor.cut.Spread.isCjk(word[0])
                if (!glueCjk) sb.append(' ')
            }
            spans += sb.length until sb.length + word.length
            sb.append(word)
            prevWord = t.text
        }
        val owner = IntArray(sb.length) { -1 }
        spans.forEachIndexed { n, s ->
            for (c in s) owner[c] = range.first + n
            if (n + 1 < spans.size && s.last + 1 < spans[n + 1].first) owner[s.last + 1] = range.first + n
        }
        Laid(range.first, sb.toString(), owner, spans)
    }
    val shown = remember(laid) { Shown(laid) }
    DisposableEffect(sheet, k, shown) {
        sheet.shown[k] = shown
        onDispose { if (sheet.shown[k] === shown) sheet.shown.remove(k) }
    }
    // The part of the selection in this paragraph: the others are not restyled when it moves.
    val sel = ws.sel?.let { s -> (maxOf(s.first, range.first)..minOf(s.last, range.last)).takeIf { !it.isEmpty() } }
    val anchor = ws.anchor?.takeIf { it in range }
    val styled: AnnotatedString = remember(laid, ws.version, ws.mode, sel, anchor, playing, searchMatch, colors, proposed) {
        buildAnnotatedString {
            append(laid.text)
            val cut = ws.mode == Mode.CUT
            for ((n, s) in laid.spans.withIndex()) {
                val i = range.first + n
                val t = ws.tokens[i]
                val marked = ws.isMarked(i)
                val struckHere = !cut && ws.isStruck(i)
                val next = n + 1 < laid.spans.size
                // the space after a word goes with it when the next word has the same mark: one stroke
                val endMarked = if (next && marked && ws.isMarked(i + 1)) laid.spans[n + 1].first else s.last + 1
                val endStruck = if (next && struckHere && ws.isStruck(i + 1)) laid.spans[n + 1].first else s.last + 1
                if (t.text == null) addStyle(SpanStyle(color = colors.dim, fontStyle = FontStyle.Italic), s.first, s.last + 1)
                // Proposed as a cut and not cut yet: slanted and paler, never struck through nor filled.
                if (proposed.any { i in it }) addStyle(if (marked || struckHere) SpanStyle(fontStyle = FontStyle.Italic)
                    else SpanStyle(fontStyle = FontStyle.Italic, color = colors.dim), s.first, s.last + 1)
                if (marked) {
                    if (cut) addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.dim), s.first, endMarked)
                    else addStyle(SpanStyle(background = colors.accent, color = colors.onAccent), s.first, endMarked)
                } else if (struckHere) {
                    addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.dim), s.first, endStruck)
                }
                if (sel != null && i in sel) {
                    // Selected: a wash over the page; over the highlighter's ink, that ink made lighter.
                    val wash = if (marked && !cut) colors.accent.copy(alpha = 0.55f) else colors.fg.copy(alpha = 0.2f)
                    addStyle(SpanStyle(background = wash), s.first, if (next && i + 1 in sel) laid.spans[n + 1].first else s.last + 1)
                }
                if (anchor == i) addStyle(SpanStyle(background = colors.accent.copy(alpha = 0.45f), color = colors.fg), s.first, s.last + 1)
                if (searchMatch == i) {
                    addStyle(
                        SpanStyle(
                            background = colors.fg.copy(alpha = 0.28f),
                            textDecoration = TextDecoration.Underline,
                        ),
                        s.first, s.last + 1,
                    )
                }
                if (playing == i) {
                    val crossed = (cut && marked) || struckHere
                    addStyle(
                        SpanStyle(
                            textDecoration = if (crossed) TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                            else TextDecoration.Underline,
                        ),
                        s.first, s.last + 1,
                    )
                }
            }
        }
    }
    BasicText(
        styled,
        Modifier.fillMaxWidth().onGloballyPositioned { shown.coords = it },
        style = TextStyle(
            color = colors.fg, fontFamily = typo.family, fontWeight = typo.weight,
            fontSize = typo.title, lineHeight = typo.title * 1.45f,
        ),
        onTextLayout = { shown.layout = it; onLaidOut() },
    )
}
