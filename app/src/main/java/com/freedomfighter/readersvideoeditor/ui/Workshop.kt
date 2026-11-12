package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.freedomfighter.readersvideoeditor.cut.C
import com.freedomfighter.readersvideoeditor.cut.Cut
import com.freedomfighter.readersvideoeditor.cut.Cuts
import com.freedomfighter.readersvideoeditor.cut.Sound
import com.freedomfighter.readersvideoeditor.cut.Token
import com.freedomfighter.readersvideoeditor.data.Atomic
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Mode { KEEP, CUT }
enum class Tool { LISTEN, HIGHLIGHT, ERASE }

/**
 * The tokens of a transcribed project, its paragraphs, and what the person highlighted on them.
 * The highlighted ranges mean "kept" or "cut" by [mode]: changing the mode never touches them,
 * as on the desktop.
 */
class Workshop(
    val tokens: List<Token>,
    /** Token index where each paragraph begins, in order, starting with 0. */
    val paragraphs: List<Int>,
    /** The words' times were spread over phrases, not heard one by one (CHANTIER.md §7). */
    val estimated: Boolean,
    /** Length of the sound, in seconds. */
    val duration: Double,
    private val selectionFile: File,
) {
    var ranges by mutableStateOf<List<IntRange>>(emptyList()); private set
    var mode by mutableStateOf(Mode.KEEP)
    /** The passage selected on the page (first word..last word), waiting to be marked or erased. */
    var sel by mutableStateOf<IntRange?>(null)
    /** With the two-touch gesture: the tool in hand, and the first word touched, waiting for the last. */
    var tool by mutableStateOf(Tool.HIGHLIGHT)
    var anchor by mutableStateOf<Int?>(null)
    var fade by mutableStateOf(C.FADE_DEFAULT)
    var imageFade by mutableStateOf(true)
    var square by mutableStateOf(false)
    /** Bumped at every change of what is highlighted: the paragraphs restyle on it. */
    var version by mutableIntStateOf(0); private set
    /** The pieces of the edit, worked out after each change; null while that is being done. */
    var cuts by mutableStateOf<List<Cut>?>(emptyList())

    private val undo = ArrayDeque<List<IntRange>>()
    private val redo = ArrayDeque<List<IntRange>>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    private var marked = BooleanArray(tokens.size)

    fun isMarked(i: Int) = i in marked.indices && marked[i]

    /** Paragraph [k] as the token indices [first, end). */
    fun paragraph(k: Int): IntRange = paragraphs[k] until (if (k + 1 < paragraphs.size) paragraphs[k + 1] else tokens.size)

    /** The two-touch gesture: a word touched with the highlighter or the eraser, the first of a passage or its last. */
    fun touch(i: Int) {
        if (tool == Tool.LISTEN) return
        val a = anchor
        if (a == null) { anchor = i; return }
        anchor = null
        val range = minOf(a, i)..maxOf(a, i)
        apply(if (tool == Tool.HIGHLIGHT) Cuts.cleanRanges(ranges + listOf(range), tokens.size) else subtract(ranges, range))
    }

    /** Highlights the selected passage, and lets go of the selection. */
    fun markSelected() { val r = sel ?: return; sel = null; apply(Cuts.cleanRanges(ranges + listOf(r), tokens.size)) }

    /** Takes the highlighter's mark off the selected passage, and lets go of the selection. */
    fun eraseSelected() { val r = sel ?: return; sel = null; apply(subtract(ranges, r)) }

    fun anyMarked(r: IntRange) = r.any { isMarked(it) }
    fun allMarked(r: IntRange) = r.all { isMarked(it) }

    private fun subtract(rs: List<IntRange>, cut: IntRange): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (r in rs) {
            if (r.last < cut.first || r.first > cut.last) { out += r; continue }
            if (r.first < cut.first) out += r.first..(cut.first - 1)
            if (r.last > cut.last) out += (cut.last + 1)..r.last
        }
        return out
    }

    private fun apply(new: List<IntRange>, record: Boolean = true) {
        if (new == ranges) return
        if (record) {
            undo.addLast(ranges); if (undo.size > 100) undo.removeFirst()
            redo.clear()
        }
        set(new)
    }

    private fun set(new: List<IntRange>) {
        ranges = new
        marked = BooleanArray(tokens.size).also { m -> for (r in new) for (i in r) if (i in m.indices) m[i] = true }
        version++
        canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty()
    }

    fun undo() { val prev = undo.removeLastOrNull() ?: return; redo.addLast(ranges); set(prev) }
    fun redo() { val next = redo.removeLastOrNull() ?: return; undo.addLast(ranges); set(next) }

    /** The pieces of the edit for what is highlighted now (reads the sound around each edge). */
    fun computeCuts(sound: Sound?): List<Cut> =
        Cuts.compute(sound, tokens, ranges, fade, duration, inverse = mode == Mode.CUT, estimated = estimated)

    // ---- kept on disk: selection.json ----

    fun save() {
        val r = JSONArray(); for (x in ranges) r.put(JSONArray().put(x.first).put(x.last))
        Atomic.write(selectionFile, JSONObject()
            .put("mode", if (mode == Mode.CUT) "cut" else "keep").put("ranges", r)
            .put("fade", fade).put("imageFade", imageFade).put("square", square).toString())
    }

    private fun load() {
        val o = Atomic.read(selectionFile)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        mode = if (o.optString("mode") == "cut") Mode.CUT else Mode.KEEP
        fade = o.optDouble("fade", C.FADE_DEFAULT)
        imageFade = o.optBoolean("imageFade", true)
        square = o.optBoolean("square", false)
        val a = o.optJSONArray("ranges") ?: JSONArray()
        set(Cuts.cleanRanges((0 until a.length()).map { val p = a.getJSONArray(it); p.getInt(0)..p.getInt(1) }, tokens.size))
    }

    companion object {
        /** A transcribed project's page, from `tokens.json` and `selection.json`; null if not transcribed. */
        fun open(tokensFile: File, selectionFile: File, duration: Double): Workshop? {
            val o = Atomic.read(tokensFile)?.let { JSONObject(it) } ?: return null
            val tj = o.getJSONArray("tokens")
            val tokens = (0 until tj.length()).map {
                val t = tj.getJSONArray(it)
                Token(if (t.isNull(0)) null else t.getString(0), t.getDouble(1), t.getDouble(2), t.getInt(3))
            }
            val pj = o.optJSONArray("paragraphs") ?: JSONArray().put(0)
            val paragraphs = (0 until pj.length()).map { pj.getInt(it) }.filter { it in tokens.indices }.distinct().sorted()
                .let { if (it.firstOrNull() == 0) it else listOf(0) + it }
            return Workshop(tokens, paragraphs, o.optBoolean("estimated", true), duration, selectionFile).also { it.load() }
        }
    }
}
