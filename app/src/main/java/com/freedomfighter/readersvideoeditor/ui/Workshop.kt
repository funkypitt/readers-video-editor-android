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
import com.freedomfighter.readersvideoeditor.cut.Spread
import com.freedomfighter.readersvideoeditor.cut.Token
import com.freedomfighter.readersvideoeditor.data.Atomic
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Mode { KEEP, CUT }
enum class Tool { LISTEN, HIGHLIGHT, STRIKE, ERASE }

/**
 * A passage proposed as a cut because it looks like an advertisement. [remote]: marked as a
 * sponsor message by the viewers of the video ([category] says which kind); otherwise found by
 * its words. [key] names it across openings, by its times (`sb:`/`tx:` start-end), so that a dismissal is remembered.
 */
data class Suggestion(val key: String, val range: IntRange, val remote: Boolean, val category: String = "")

/**
 * The tokens of a transcribed project, its paragraphs, and what the person marked on them.
 *
 * As on the desktop (1.14+), each token holds `0` (nothing), `1` ([MARKED]: kept in [Mode.KEEP],
 * cut in [Mode.CUT]), or `2` ([STRUCK]: struck out with the second pen inside what is kept, so
 * a single word or hesitation can be removed from a kept sentence with a straight 30 ms cut).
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
    var struck by mutableStateOf<List<IntRange>>(emptyList()); private set
    var mode by mutableStateOf(Mode.KEEP)
    /** The passage selected on the page (first word..last word), waiting to be marked, struck, or erased. */
    var sel by mutableStateOf<IntRange?>(null)
    /** With the two-touch gesture: the tool in hand, and the first word touched, waiting for the last. */
    var tool by mutableStateOf(Tool.HIGHLIGHT)
    var anchor by mutableStateOf<Int?>(null)
    /** Whether two separate kept passages fade to black (or crossfade 0.5 s) at their join; removals stay straight cuts. */
    var betweenFade by mutableStateOf(false)
    var square by mutableStateOf(false)
    /** Bumped at every change of what is marked: the paragraphs restyle on it. */
    var version by mutableIntStateOf(0); private set
    /** The pieces of the edit, worked out after each change; null while that is being done. */
    var cuts by mutableStateOf<List<Cut>?>(emptyList())

    private val undo = ArrayDeque<ByteArray>()
    private val redo = ArrayDeque<ByteArray>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    private var marks = ByteArray(tokens.size)

    /** The passages that look like advertisements, those dismissed, and a counter the screen follows. */
    var suggestions by mutableStateOf<List<Suggestion>>(emptyList()); private set
    private var dismissed = HashSet<String>()
    var refusals by mutableIntStateOf(0); private set
    private val adsFile = File(selectionFile.parentFile, ADS_FILE)

    fun isMarked(i: Int): Boolean = i in marks.indices && marks[i] == MARKED
    fun isStruck(i: Int): Boolean = i in marks.indices && marks[i] == STRUCK

    /** Paragraph [k] as the token indices [first, end). */
    fun paragraph(k: Int): IntRange = paragraphs[k] until (if (k + 1 < paragraphs.size) paragraphs[k + 1] else tokens.size)

    /** Changes [mode], clearing any keep-only [STRUCK] marks in an undoable step when switching to [Mode.CUT]. */
    fun changeMode(newMode: Mode) {
        if (newMode == mode) return
        mode = newMode
        if (newMode == Mode.CUT && tool == Tool.STRIKE) tool = Tool.HIGHLIGHT
        if (newMode == Mode.CUT && marks.any { it == STRUCK }) {
            val next = marks.copyOf()
            for (i in next.indices) if (next[i] == STRUCK) next[i] = NONE
            applyMarks(next, record = true)
        }
    }

    /** The two-touch gesture: a word touched with a pen or the eraser, the first of a passage or its last. */
    fun touch(i: Int) {
        if (tool == Tool.LISTEN) return
        val a = anchor
        if (a == null) { anchor = i; return }
        anchor = null
        val range = minOf(a, i)..maxOf(a, i)
        val pen = when {
            tool == Tool.ERASE -> NONE
            tool == Tool.STRIKE && mode == Mode.KEEP -> STRUCK
            else -> MARKED
        }
        paintRange(range, pen)
    }

    /** Highlights the selected passage, and lets go of the selection. */
    fun markSelected() { val r = sel ?: return; sel = null; paintRange(r, MARKED) }

    /** Strikes out the selected passage inside what is kept (keep mode), and lets go of the selection. */
    fun strikeSelected() {
        val r = sel ?: return
        sel = null
        paintRange(r, if (mode == Mode.KEEP) STRUCK else MARKED)
    }

    /** Takes any mark off the selected passage, and lets go of the selection. */
    fun eraseSelected() { val r = sel ?: return; sel = null; paintRange(r, NONE) }

    /** Clears all marks on the page in one undoable step. */
    fun clearAll() {
        sel = null; anchor = null
        if (marks.any { it != NONE }) applyMarks(ByteArray(tokens.size), record = true)
    }

    fun anyMarked(r: IntRange): Boolean = r.any { isMarked(it) }
    fun allMarked(r: IntRange): Boolean = !r.isEmpty() && r.all { isMarked(it) }
    fun anyStruck(r: IntRange): Boolean = r.any { isStruck(it) }
    fun allStruck(r: IntRange): Boolean = !r.isEmpty() && r.all { isStruck(it) }
    fun anyTouched(r: IntRange): Boolean = r.any { it in marks.indices && marks[it] != NONE }

    private fun paintRange(r: IntRange, value: Byte) {
        if (tokens.isEmpty()) return
        val lo = r.first.coerceIn(0, tokens.size - 1)
        val hi = r.last.coerceIn(0, tokens.size - 1)
        if (hi < lo) return
        val next = marks.copyOf()
        var changed = false
        for (i in lo..hi) if (next[i] != value) { next[i] = value; changed = true }
        if (changed) applyMarks(next, record = true)
    }

    private fun applyMarks(next: ByteArray, record: Boolean) {
        if (next.contentEquals(marks)) return
        if (record) {
            undo.addLast(marks.copyOf())
            if (undo.size > 100) undo.removeFirst()
            redo.clear()
        }
        setMarks(next)
    }

    private fun setMarks(next: ByteArray) {
        marks = next
        ranges = spansOf(next, MARKED)
        struck = spansOf(next, STRUCK)
        version++
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
    }

    private fun spansOf(arr: ByteArray, target: Byte): List<IntRange> {
        val out = ArrayList<IntRange>()
        var a = -1
        for (i in 0..arr.size) {
            val on = i < arr.size && arr[i] == target
            if (on && a < 0) a = i
            else if (!on && a >= 0) { out += a..(i - 1); a = -1 }
        }
        return out
    }

    /** True when at least two kept passages are separated by unhighlighted (non-struck) text. */
    fun hasPassageJoins(): Boolean {
        if (mode != Mode.KEEP) return false
        val clean = Cuts.cleanRanges(ranges, tokens.size)
        if (clean.size < 2) return false
        for (idx in 1 until clean.size) {
            val a = clean[idx - 1].last + 1
            val b = clean[idx].first - 1
            if (a <= b && (a..b).any { marks[it] != STRUCK }) return true
        }
        return false
    }

    // ---- passages that look like advertisements ----

    /** Whether the passage is out of the edit as things stand: struck through, or left out of what is kept. */
    fun isCut(r: IntRange): Boolean =
        if (mode == Mode.CUT) allMarked(r) else ranges.isNotEmpty() && !anyMarked(r)

    /** The proposals still waiting for an answer: neither dismissed nor already out of the edit. */
    fun pending(): List<Suggestion> = suggestions.filter { it.key !in dismissed && !isCut(it.range) }

    /**
     * The passages cut, in one step that undo takes back, as an ordinary cut would leave the
     * highlighting: marked in [Mode.CUT]; struck out with [STRUCK] inside what is kept in [Mode.KEEP]
     * (and with nothing highlighted yet, everything else is kept first, matching desktop `with_cuts`).
     */
    fun accept(list: List<Suggestion>) {
        if (list.isEmpty() || tokens.isEmpty()) return
        sel = null; anchor = null
        val next = marks.copyOf()
        if (mode == Mode.CUT) {
            for (s in list) for (i in s.range) if (i in next.indices) next[i] = MARKED
        } else {
            if (next.none { it == MARKED }) for (i in next.indices) next[i] = MARKED
            for (s in list) for (i in s.range) if (i in next.indices && next[i] == MARKED) next[i] = STRUCK
        }
        applyMarks(next, record = true)
    }

    /** The passages left as they are, and not proposed again. */
    fun refuse(list: List<Suggestion>) {
        if (list.isEmpty()) return
        dismissed.addAll(list.map { it.key })
        val snapshot = dismissed.sorted()
        refusals++
        val writeDisk = {
            synchronized(adsFile) {
                runCatching {
                    val o = Atomic.read(adsFile)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
                    Atomic.write(adsFile, o.put("dismissed", JSONArray(snapshot)).toString())
                }
            }
        }
        // In unit tests (JVM without Looper) write synchronously so immediate reload sees it; on Android use IO thread.
        if (android.os.Looper.getMainLooper() == null) writeDisk()
        else kotlin.concurrent.thread(name = "ads-refuse", isDaemon = true) { writeDisk() }
    }

    /**
     * The proposals worked out again (desktop: `ad_proposals`, `ad_ranges`): SponsorBlock's
     * passages first, when they have come, then the text's that overlap none of them in time.
     */
    fun loadSuggestions() {
        val o = synchronized(adsFile) { Atomic.read(adsFile)?.let { runCatching { JSONObject(it) }.getOrNull() } } ?: JSONObject()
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

    fun undo() { val prev = undo.removeLastOrNull() ?: return; redo.addLast(marks.copyOf()); setMarks(prev) }
    fun redo() { val next = redo.removeLastOrNull() ?: return; undo.addLast(marks.copyOf()); setMarks(next) }

    /** The pieces of the edit for what is highlighted now (reads the sound around each edge). */
    fun computeCuts(sound: Sound?): List<Cut> {
        if (mode == Mode.CUT && Cuts.cleanRanges(ranges, tokens.size).isEmpty()) return emptyList()
        val curMarks = marks
        val removed = if (mode == Mode.KEEP && struck.isNotEmpty()) BooleanArray(tokens.size) { curMarks[it] == STRUCK } else null
        val pfade = if (mode == Mode.KEEP && betweenFade && hasPassageJoins()) C.PASSAGE_FADE else 0.0
        return Cuts.compute(
            sound, tokens, ranges, C.SOUND_FADE, duration,
            inverse = mode == Mode.CUT, estimated = estimated,
            removed = removed, passageFade = pfade,
        )
    }

    /** Plain-text transcript grouped into the page's paragraphs, for saving or sharing. */
    fun plainTranscript(): String = (0 until paragraphs.size).mapNotNull { k ->
        val words = paragraph(k).mapNotNull { tokens[it].text }
        if (words.isEmpty()) null else Spread.joinWords(words)
    }.joinToString("\n\n") + "\n"

    /** Token indices matching [query] (case- and curly-apostrophe-insensitive, single word or phrase). */
    fun findMatches(query: String): List<Int> {
        val parts = query.trim().lowercase().replace('’', '\'').split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        val wordIdx = tokens.indices.filter { tokens[it].text != null }
        val norm = wordIdx.map { tokens[it].text!!.lowercase().replace('’', '\'') }
        val out = ArrayList<Int>()
        if (parts.size == 1) {
            val needle = parts[0]
            for (k in wordIdx.indices) if (norm[k].contains(needle)) out += wordIdx[k]
        } else {
            val m = parts.size
            for (k in 0..wordIdx.size - m) {
                var ok = true
                for (j in 0 until m) {
                    val w = norm[k + j]
                    val p = parts[j]
                    val match = when (j) {
                        0 -> w.endsWith(p) || w.contains(p)
                        m - 1 -> w.startsWith(p) || w.contains(p)
                        else -> w.trim { !it.isLetterOrDigit() } == p.trim { !it.isLetterOrDigit() }
                    }
                    if (!match) { ok = false; break }
                }
                if (ok) out += wordIdx[k]
            }
        }
        return out
    }

    // ---- kept on disk: selection.json ----

    @Synchronized
    fun save() {
        val curMode = mode
        val curRanges = ranges
        val curStruck = if (curMode == Mode.KEEP) struck else emptyList()
        val curBetween = betweenFade
        val curSquare = square
        val r = JSONArray(); for (x in curRanges) r.put(JSONArray().put(x.first).put(x.last))
        val st = JSONArray(); for (x in curStruck) st.put(JSONArray().put(x.first).put(x.last))
        Atomic.write(
            selectionFile,
            JSONObject()
                .put("mode", if (curMode == Mode.CUT) "cut" else "keep")
                .put("ranges", r)
                .put("struck", st)
                .put("between", if (curBetween) "fade" else "straight")
                .put("square", curSquare)
                .toString(),
        )
    }

    private fun load() {
        val o = Atomic.read(selectionFile)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        mode = if (o.optString("mode") == "cut") Mode.CUT else Mode.KEEP
        betweenFade = when {
            o.has("between") -> o.optString("between") == "fade"
            else -> false
        }
        square = o.optBoolean("square", false)
        val next = ByteArray(tokens.size)
        val a = o.optJSONArray("ranges") ?: JSONArray()
        for (k in 0 until a.length()) {
            val p = a.optJSONArray(k) ?: continue
            val lo = minOf(p.optInt(0), p.optInt(1)).coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
            val hi = maxOf(p.optInt(0), p.optInt(1)).coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
            for (i in lo..hi) if (i in next.indices) next[i] = MARKED
        }
        if (mode == Mode.KEEP) {
            val st = o.optJSONArray("struck") ?: JSONArray()
            for (k in 0 until st.length()) {
                val p = st.optJSONArray(k) ?: continue
                val lo = minOf(p.optInt(0), p.optInt(1)).coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
                val hi = maxOf(p.optInt(0), p.optInt(1)).coerceIn(0, (tokens.size - 1).coerceAtLeast(0))
                for (i in lo..hi) if (i in next.indices) next[i] = STRUCK
            }
        }
        setMarks(next)
    }

    companion object {
        private const val NONE: Byte = 0
        private const val MARKED: Byte = 1
        private const val STRUCK: Byte = 2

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
