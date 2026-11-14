package com.freedomfighter.readersvideoeditor.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.freedomfighter.readersvideoeditor.cut.Ads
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
 * A passage proposed as a cut because it looks like an advertisement. [remote]: marked as a
 * sponsor message by the viewers of the video ([category] says which kind); otherwise found by
 * its words. [key] names it across openings, by its times (`sb:`/`tx:` start-end), so that a dismissal is remembered.
 */
data class Suggestion(val key: String, val range: IntRange, val remote: Boolean, val category: String = "")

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

    /** The passages that look like advertisements, those dismissed, and a counter the screen follows. */
    var suggestions by mutableStateOf<List<Suggestion>>(emptyList()); private set
    private var dismissed = HashSet<String>()
    var refusals by mutableIntStateOf(0); private set
    private val adsFile = File(selectionFile.parentFile, ADS_FILE)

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

    // ---- passages that look like advertisements ----

    /** Whether the passage is out of the edit as things stand: struck through, or left out of what is kept. */
    fun isCut(r: IntRange): Boolean = if (mode == Mode.CUT) allMarked(r) else ranges.isNotEmpty() && !anyMarked(r)

    /** The proposals still waiting for an answer: neither dismissed nor already out of the edit. */
    fun pending(): List<Suggestion> = suggestions.filter { it.key !in dismissed && !isCut(it.range) }

    /**
     * The passages cut, in one step that undo takes back, as an ordinary cut would leave the
     * highlighting: struck through when the highlighter marks what is cut; taken out of what is
     * kept otherwise — and with nothing highlighted yet, everything else is kept (desktop: `with_cuts`).
     */
    fun accept(list: List<Suggestion>) {
        if (list.isEmpty() || tokens.isEmpty()) return
        sel = null; anchor = null
        var new = ranges
        if (mode == Mode.CUT) for (s in list) new = Cuts.cleanRanges(new + listOf(s.range), tokens.size)
        else {
            if (new.isEmpty()) new = listOf(0..(tokens.size - 1))
            for (s in list) new = subtract(new, s.range)
        }
        apply(new)
    }

    /** The passages left as they are, and not proposed again. */
    fun refuse(list: List<Suggestion>) {
        if (list.isEmpty()) return
        dismissed.addAll(list.map { it.key }); refusals++
        runCatching {
            val o = Atomic.read(adsFile)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            Atomic.write(adsFile, o.put("dismissed", JSONArray(dismissed.sorted())).toString())
        }
    }

    /**
     * The proposals worked out again (desktop: `ad_proposals`, `ad_ranges`): SponsorBlock's
     * passages first, when they have come, then the text's that overlap none of them in time.
     */
    fun loadSuggestions() {
        val o = Atomic.read(adsFile)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        dismissed = o.optJSONArray("dismissed")?.let { a -> (0 until a.length()).map { a.getString(it) }.toHashSet() } ?: HashSet()
        val remote = ArrayList<Triple<Double, Double, String>>()
        o.optJSONArray("sponsorblock")?.let { a ->
            for (k in 0 until a.length()) {
                val x = a.optJSONObject(k) ?: continue
                val s = x.optDouble("start", -1.0); val e = x.optDouble("end", -1.0)
                if (s >= 0 && e > s) remote += Triple(s, e, x.optString("category", "sponsor"))
            }
        }
        val text = Ads.inTranscript(tokens).map { tokens[it.first].start to tokens[it.last].end }
        suggestions = Ads.proposals(remote, text).mapNotNull { x ->
            Ads.range(tokens, x.start, x.end)?.let { Suggestion(x.key, it, x.remote, x.category) }
        }
        refusals++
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
            return Workshop(tokens, paragraphs, o.optBoolean("estimated", true), duration, selectionFile).also { it.load(); it.loadSuggestions() }
        }

        /**
         * Beside the selection, as on the desktop: `{video, checked, sponsorblock, dismissed}` —
         * the fetched video's id and SponsorBlock's answer (written by the build that fetches),
         * and the proposals dismissed.
         */
        const val ADS_FILE = "ads.json"
    }
}
