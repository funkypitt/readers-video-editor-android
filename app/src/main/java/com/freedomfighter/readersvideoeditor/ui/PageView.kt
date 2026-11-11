package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.freedomfighter.readersvideoeditor.R

/**
 * The page: the transcription in paragraphs, the time of each paragraph above it, what is
 * highlighted painted as with a highlighter (or struck through, when the highlighter marks what
 * is cut), the passages without words shown as words of their own, and the word being heard
 * underlined. A tap on a word gives its token; the page scrolls freely under the finger.
 */
@Composable
fun PageView(
    ws: Workshop,
    state: LazyListState,
    playing: Int,
    modifier: Modifier = Modifier,
    onWord: (Int) -> Unit,
    onTime: (Int) -> Unit,
) {
    LazyColumn(modifier, state = state, contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
        items(ws.paragraphs.size, key = { it }) { k ->
            val range = ws.paragraph(k)
            Column(Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 8.dp)) {
                Small(clock((ws.tokens[range.first].start * 1000).toLong()),
                    Modifier.padding(bottom = 2.dp).noRippleClickable { onTime(range.first) }, maxLines = 1)
                Paragraph(ws, range, if (playing in range) playing else -1, onWord)
            }
        }
    }
}

/** One paragraph's text, and which token each of its characters belongs to (−1: none). */
private class Laid(val text: String, val owner: IntArray, val spans: List<IntRange>)

@Composable
private fun Paragraph(ws: Workshop, range: IntRange, playing: Int, onWord: (Int) -> Unit) {
    val ctx = LocalContext.current
    val colors = LocalColors.current
    val typo = LocalTypo.current
    val laid = remember(ws, range) {
        val sb = StringBuilder()
        val spans = ArrayList<IntRange>()
        for (i in range) {
            if (sb.isNotEmpty()) sb.append(' ')
            val t = ws.tokens[i]
            val word = t.text ?: ctx.getString(R.string.no_words, Math.round(t.end - t.start).toInt().coerceAtLeast(1))
            spans += sb.length until sb.length + word.length
            sb.append(word)
        }
        val owner = IntArray(sb.length) { -1 }
        spans.forEachIndexed { k, s -> for (c in s) owner[c] = range.first + k; if (s.last + 1 < owner.size) owner[s.last + 1] = range.first + k }
        Laid(sb.toString(), owner, spans)
    }
    val styled: AnnotatedString = remember(laid, ws.version, ws.mode, ws.anchor, playing, colors) {
        buildAnnotatedString {
            append(laid.text)
            val cut = ws.mode == Mode.CUT
            for ((k, s) in laid.spans.withIndex()) {
                val i = range.first + k
                val t = ws.tokens[i]
                // the space after a word goes with it when the next word is marked too: one stroke
                val joined = k + 1 < laid.spans.size && ws.isMarked(i) && ws.isMarked(i + 1)
                val end = if (joined) laid.spans[k + 1].first else s.last + 1
                if (t.text == null) addStyle(SpanStyle(color = colors.dim, fontStyle = FontStyle.Italic), s.first, s.last + 1)
                if (ws.isMarked(i)) {
                    if (cut) addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.dim), s.first, end)
                    else addStyle(SpanStyle(background = colors.accent, color = colors.onAccent), s.first, end)
                }
                if (ws.anchor == i) addStyle(SpanStyle(background = colors.accent.copy(alpha = 0.45f), color = colors.fg), s.first, s.last + 1)
                if (playing == i) addStyle(SpanStyle(textDecoration = if (cut && ws.isMarked(i)) TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough)) else TextDecoration.Underline), s.first, s.last + 1)
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        styled,
        Modifier.fillMaxWidth().pointerInput(laid) {
            detectTapGestures { pos ->
                val l = layout ?: return@detectTapGestures
                val off = l.getOffsetForPosition(pos).coerceIn(0, laid.owner.size - 1)
                val owner = laid.owner.getOrElse(off) { -1 }.takeIf { it >= 0 } ?: laid.owner.getOrElse(off - 1) { -1 }
                if (owner >= 0) onWord(owner)
            }
        },
        style = TextStyle(
            color = colors.fg, fontFamily = typo.family, fontWeight = typo.weight,
            fontSize = typo.title, lineHeight = typo.title * 1.45f,
        ),
        onTextLayout = { layout = it },
    )
}

