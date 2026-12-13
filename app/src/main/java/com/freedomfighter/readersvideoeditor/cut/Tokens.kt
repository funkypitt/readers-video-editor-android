package com.freedomfighter.readersvideoeditor.cut

/**
 * A token of the page: a word with its times, or a passage without words ([text] null) long
 * enough to be marked like a word. [sentence] numbers the sentence (−1 for a passage).
 */
data class Token(val text: String?, val start: Double, val end: Double, val sentence: Int)

/** A word as the transcription gives it, before it becomes a token: its times may still move. */
class Word(var text: String, var start: Double, var end: Double, val sentence: Int)

/** A phrase with its times and nothing finer: a subtitle cue, or a segment whisper heard. */
data class Cue(val start: Double, val end: Double, val text: String)

object Tokens {
    /** Words → tokens, with the passages "without words" (desktop: `tokens_from_words`). */
    fun fromWords(words: List<Word>, duration: Double): List<Token> {
        var prev = 0.0
        for (w in words) { w.start = maxOf(w.start, prev); prev = w.start }
        for ((i, w) in words.withIndex()) {
            w.end = maxOf(w.end, w.start + 0.01)
            if (i + 1 < words.size && w.end > words[i + 1].start) w.end = maxOf(w.start, words[i + 1].start)
        }
        if (duration > 0) for (w in words) { w.start = minOf(w.start, duration); w.end = minOf(w.end, duration) }
        val tokens = ArrayList<Token>()
        var cursor = 0.0
        for (w in words) {
            if (w.start - cursor >= C.PAUSE_GAP) tokens += Token(null, Py.round3(cursor), Py.round3(w.start), -1)
            tokens += Token(w.text, Py.round3(w.start), Py.round3(w.end), w.sentence)
            cursor = w.end
        }
        if (duration - cursor >= C.PAUSE_GAP) tokens += Token(null, Py.round3(cursor), Py.round3(duration), -1)
        return placeEdges(tokens, duration)
    }

    /** A passage at the very start or end of the file from [C.EDGE_GAP] on (desktop: `place_edges`). */
    fun placeEdges(tokens: List<Token>, duration: Double): List<Token> {
        var t = tokens
        if (t.isNotEmpty() && t[0].text != null && t[0].start >= C.EDGE_GAP) t = listOf(Token(null, 0.0, t[0].start, -1)) + t
        if (t.isNotEmpty() && t.last().text != null && duration - t.last().end >= C.EDGE_GAP)
            t = t + Token(null, t.last().end, Py.round3(duration), -1)
        return t
    }

    /**
     * Phrases → tokens: the words of each phrase spread over the moments the voice speaks inside
     * it, measured in the sound against the recording's room floor, the ends of sentences on its
     * punctuation (or cues when unpunctuated) with paragraph breathing (desktop: `tokens_from_srt`).
     */
    fun fromCues(cues: List<Cue>, sound: Sound, duration: Double): List<Token> {
        val sr = sound.rate
        val texts = cues.map { Spread.wordsOf(it.text) }
        val count = texts.sumOf { it.size }
        val punctuated = texts.sumOf { ws -> ws.count { Spread.strength(it) == 2 } } * C.SRT_SENTENCE_WORDS >= count
        val words = ArrayList<Word>()
        var sentence = 0
        var since = 0
        val level = Speech.voiceThreshold(sound)
        for ((idx, cue) in cues.withIndex()) {
            val ws = texts[idx]
            val a = maxOf(0L, (cue.start * sr).toLong())
            val b = minOf(sound.frames, (cue.end * sr).toLong())
            val moments = if (b - a > sr / 10) {
                Speech.moments(sound.read(a, (b - a).toInt()), sr, level).map { doubleArrayOf(cue.start + it[0], cue.start + it[1]) }
            } else listOf(doubleArrayOf(cue.start, cue.end))
            var ended = false
            for (p in Spread.spreadWords(ws, moments)) {
                words += Word(p.word, p.start, p.end, sentence)
                ended = Spread.strength(p.word) == 2
                since = if (ended) 0 else since + 1
                if (ended) sentence++
            }
            if (!ended && (!punctuated || since >= C.SRT_SENTENCE_WORDS)) {
                sentence++
                since = 0
            }
        }
        return fromWords(breathe(words), duration)
    }

    /**
     * Words placed from subtitles or phrase segments → the same, with the 0.25 s breath the page's
     * paragraph rule needs after 900 characters when a sentence ends without a measured pause
     * (desktop: `breathe`).
     */
    fun breathe(words: List<Word>): List<Word> {
        var chars = 0
        val need = 0.25
        for ((i, w) in words.withIndex()) {
            if (i > 0) {
                val prev = words[i - 1]
                var gap = maxOf(0.0, w.start - prev.end)
                val newSentence = w.sentence != prev.sentence
                if (newSentence && chars >= 900 && gap < need) {
                    prev.end -= minOf(need - gap, 0.6 * (prev.end - prev.start))
                    w.start += minOf(maxOf(0.0, need + 0.001 - (w.start - prev.end)), 0.6 * (w.end - w.start))
                    gap = w.start - prev.end
                }
                if (gap >= C.PAUSE_GAP || Ads.startsParagraph(gap, newSentence, chars)) chars = 0
            }
            chars += w.text.length + 1
        }
        return words
    }

    private val SRT_CUE = Regex(
        """(?:(\d+):)?(\d\d):(\d\d)[,.](\d{1,3})\s*-->\s*(?:(\d+):)?(\d\d):(\d\d)[,.](\d{1,3})[^\n]*\n(.*)""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val SRT_TAGS = Regex("""</?(?:[biu]|font\b[^>]*)>|\{\\[^}]*\}""", RegexOption.IGNORE_CASE)

    /** SRT (or the cue lines of a WebVTT) → [Cue]s sorted by time (desktop: `read_srt`). */
    fun readSrt(rawIn: String): List<Cue> {
        val raw = rawIn.removePrefix("\uFEFF").replace("\r", "")
        val cues = ArrayList<Cue>()
        for (block in raw.split(Regex("""\n\s*\n"""))) {
            val m = SRT_CUE.find(block) ?: continue
            val g = m.groupValues
            val h1 = g[1].toIntOrNull() ?: 0
            val start = h1 * 3600.0 + g[2].toInt() * 60.0 + g[3].toInt() + g[4].padEnd(3, '0').toInt() / 1000.0
            val h2 = g[5].toIntOrNull() ?: 0
            val end = h2 * 3600.0 + g[6].toInt() * 60.0 + g[7].toInt() + g[8].padEnd(3, '0').toInt() / 1000.0
            val text = Py.split(SRT_TAGS.replace(g[9], "")).joinToString(" ")
            if (text.isNotEmpty() && end > start) cues += Cue(start, end, text)
        }
        cues.sortWith(compareBy<Cue> { it.start }.thenBy { it.end }.thenBy { it.text })
        return cues
    }

    /**
     * A word that lasts too long (whisper stretched it over a pause or some music) brought back to
     * a plausible length on the side of its reliable neighbour (desktop: `repair_word_timings`).
     * Words are grouped by [Word.sentence], which holds the segment's number at this stage.
     */
    fun repairWordTimings(words: List<Word>): List<Word> {
        val bySeg = LinkedHashMap<Int, MutableList<Word>>()
        for (w in words) bySeg.getOrPut(w.sentence) { ArrayList() } += w
        for (ws in bySeg.values) {
            if (ws.size < 2) continue
            val durs = ws.map { it.end - it.start }.sorted()
            val limit = maxOf(C.WORD_MAX_DUR, C.WORD_RATIO * durs[durs.size / 2])
            for ((i, w) in ws.withIndex()) {
                if (w.end - w.start <= limit) continue
                val est = maxOf(0.25, w.text.length / C.WORD_CPS)
                val prevGap = if (i > 0) w.start - ws[i - 1].end else 999.0
                val nextGap = if (i + 1 < ws.size) ws[i + 1].start - w.end else 999.0
                when {
                    nextGap < 2.0 -> w.start = maxOf(w.end - est, if (i > 0) ws[i - 1].end else 0.0)
                    prevGap < 2.0 -> w.end = minOf(w.start + est, if (i + 1 < ws.size) ws[i + 1].start else w.end)
                    else -> w.end = w.start + est
                }
            }
        }
        return words
    }
}
